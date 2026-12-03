package com.example.llm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufModelInfo(
    val uriString: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val ggufVersion: Int,
    val tensorCount: Long,
    val modelName: String,
    val architecture: String,
    val quantization: String,
    val maxContextLength: Int,
    val blockCount: Int,
    val embeddingLength: Int
) {
    val fileSizeMb: Long
        get() = (fileSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)

    val shortBadge: String
        get() {
            val base = modelName.ifBlank { fileName.removeSuffix(".gguf") }.take(22)
            return if (quantization.isNotBlank()) "$base • $quantization" else base
        }
}

object GgufMetadataReader {

    private const val GGUF_MAGIC_LE = 0x46554747 // "GGUF" in little-endian

    fun inspect(context: Context, uri: Uri): Result<GgufModelInfo> {
        return try {
            val (displayName, reportedSize) = queryFileMeta(context, uri)
            if (!displayName.lowercase().endsWith(".gguf")) {
                return Result.failure(
                    IllegalArgumentException("الملف المختار ($displayName) ليس بصيغة .gguf صالحة.")
                )
            }

            val sizeBytes = reportedSize.takeIf { it > 0L } ?: run {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            }

            context.contentResolver.openInputStream(uri)?.use { rawStream ->
                val bis = BufferedInputStream(rawStream, 16 * 1024)
                val magic = readIntLE(bis)
                if (magic != GGUF_MAGIC_LE) {
                    return Result.failure(
                        IllegalArgumentException("ترويسة الملف لا تطابق معيار GGUF (Magic غير صالح).")
                    )
                }

                val version = readIntLE(bis)
                if (version !in 1..4) {
                    return Result.failure(
                        IllegalArgumentException("إصدار GGUF غير مدعوم ($version).")
                    )
                }

                val tensorCount = if (version >= 2) readLongLE(bis) else readIntLE(bis).toLong()
                val kvCount = if (version >= 2) readLongLE(bis) else readIntLE(bis).toLong()

                val metadata = mutableMapOf<String, String>()
                val pairsToRead = kvCount.coerceIn(0L, 128L).toInt()
                for (i in 0 until pairsToRead) {
                    val key = readGgufString(bis, version, maxBytes = 256) ?: break
                    val valueType = readIntLE(bis)
                    val valueStr = readGgufValueAsString(bis, valueType, version) ?: break
                    if (key.startsWith("general.") ||
                        key.endsWith(".context_length") ||
                        key.endsWith(".block_count") ||
                        key.endsWith(".embedding_length")
                    ) {
                        metadata[key] = valueStr
                    }
                }

                val arch = metadata["general.architecture"].orEmpty().ifBlank { "llama" }
                val modelName = metadata["general.name"].orEmpty()
                    .ifBlank { displayName.removeSuffix(".gguf") }
                val fileTypeCode = metadata["general.file_type"]?.toIntOrNull()
                val quantLabel = mapFileTypeToQuant(fileTypeCode)
                    .ifBlank { inferQuantFromFilename(displayName) }

                val ctxLen = metadata["$arch.context_length"]?.toIntOrNull() ?: 2048
                val blocks = metadata["$arch.block_count"]?.toIntOrNull() ?: 0
                val embd = metadata["$arch.embedding_length"]?.toIntOrNull() ?: 0

                Result.success(
                    GgufModelInfo(
                        uriString = uri.toString(),
                        fileName = displayName,
                        fileSizeBytes = sizeBytes,
                        ggufVersion = version,
                        tensorCount = tensorCount,
                        modelName = modelName,
                        architecture = arch,
                        quantization = quantLabel,
                        maxContextLength = ctxLen,
                        blockCount = blocks,
                        embeddingLength = embd
                    )
                )
            } ?: Result.failure(IllegalStateException("تعذّر فتح الملف المختار للقراءة."))
        } catch (e: EOFException) {
            Result.failure(IllegalArgumentException("ملف GGUF غير مكتمل أو تالف."))
        } catch (e: SecurityException) {
            Result.failure(IllegalStateException("انتهت صلاحية الوصول إلى الملف. أعد اختيار ملف GGUF."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun queryFileMeta(context: Context, uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "model.gguf"
        var size = -1L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private fun readExact(stream: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = stream.read(buf, offset, count - offset)
            if (read < 0) throw EOFException("Unexpected EOF while reading GGUF header")
            offset += read
        }
        return buf
    }

    private fun skipExact(stream: InputStream, count: Long) {
        var remaining = count
        val scratch = ByteArray(4096)
        while (remaining > 0) {
            val toRead = minOf(remaining, scratch.size.toLong()).toInt()
            val r = stream.read(scratch, 0, toRead)
            if (r < 0) throw EOFException("Unexpected EOF skipping GGUF value")
            remaining -= r
        }
    }

    private fun readIntLE(stream: InputStream): Int {
        return ByteBuffer.wrap(readExact(stream, 4)).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun readLongLE(stream: InputStream): Long {
        return ByteBuffer.wrap(readExact(stream, 8)).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun readGgufString(stream: InputStream, version: Int, maxBytes: Int): String? {
        val lenLong = if (version >= 2) readLongLE(stream) else readIntLE(stream).toLong()
        if (lenLong < 0 || lenLong > 4_000_000L) return null
        val len = lenLong.toInt()
        if (len <= maxBytes) {
            val bytes = readExact(stream, len)
            return String(bytes, Charsets.UTF_8)
        } else {
            val preview = readExact(stream, maxBytes)
            skipExact(stream, (len - maxBytes).toLong())
            return String(preview, Charsets.UTF_8)
        }
    }

    private fun readGgufValueAsString(stream: InputStream, valueType: Int, version: Int): String? {
        return when (valueType) {
            0 -> (stream.read().takeIf { it >= 0 } ?: return null).toString() // UINT8
            1 -> (stream.read().takeIf { it >= 0 }?.toByte() ?: return null).toString() // INT8
            2 -> ByteBuffer.wrap(readExact(stream, 2)).order(ByteOrder.LITTLE_ENDIAN).short.toInt().and(0xFFFF).toString() // UINT16
            3 -> ByteBuffer.wrap(readExact(stream, 2)).order(ByteOrder.LITTLE_ENDIAN).short.toString() // INT16
            4 -> (readIntLE(stream).toLong() and 0xFFFFFFFFL).toString() // UINT32
            5 -> readIntLE(stream).toString() // INT32
            6 -> ByteBuffer.wrap(readExact(stream, 4)).order(ByteOrder.LITTLE_ENDIAN).float.toString() // FLOAT32
            7 -> (stream.read() != 0).toString() // BOOL
            8 -> readGgufString(stream, version, maxBytes = 512) // STRING
            9 -> {
                // ARRAY: skip elements safely (e.g. tokenizer vocab arrays can be large)
                val elemType = readIntLE(stream)
                val count = if (version >= 2) readLongLE(stream) else readIntLE(stream).toLong()
                if (count < 0 || count > 500_000L) return null
                for (j in 0 until count) {
                    skipGgufValue(stream, elemType, version)
                }
                "[array:$count]"
            }
            10 -> readLongLE(stream).toString() // UINT64
            11 -> readLongLE(stream).toString() // INT64
            12 -> ByteBuffer.wrap(readExact(stream, 8)).order(ByteOrder.LITTLE_ENDIAN).double.toString() // FLOAT64
            else -> null
        }
    }

    private fun skipGgufValue(stream: InputStream, valueType: Int, version: Int) {
        when (valueType) {
            0, 1, 7 -> skipExact(stream, 1)
            2, 3 -> skipExact(stream, 2)
            4, 5, 6 -> skipExact(stream, 4)
            8 -> {
                val len = if (version >= 2) readLongLE(stream) else readIntLE(stream).toLong()
                if (len > 0) skipExact(stream, len)
            }
            9 -> {
                val elemType = readIntLE(stream)
                val count = if (version >= 2) readLongLE(stream) else readIntLE(stream).toLong()
                for (j in 0 until count) skipGgufValue(stream, elemType, version)
            }
            10, 11, 12 -> skipExact(stream, 8)
        }
    }

    private fun mapFileTypeToQuant(fileType: Int?): String = when (fileType) {
        0 -> "F32"
        1 -> "F16"
        2 -> "Q4_0"
        3 -> "Q4_1"
        7 -> "Q8_0"
        8 -> "Q5_0"
        9 -> "Q5_1"
        10 -> "Q2_K"
        11 -> "Q3_K_S"
        12 -> "Q3_K_M"
        13 -> "Q3_K_L"
        14 -> "Q4_K_S"
        15 -> "Q4_K_M"
        16 -> "Q5_K_S"
        17 -> "Q5_K_M"
        18 -> "Q6_K"
        26 -> "IQ4_NL"
        30 -> "BF16"
        else -> ""
    }

    private fun inferQuantFromFilename(name: String): String {
        val regex = Regex("(Q[2-8]_[0-9A-Z_]+|IQ[1-4]_[A-Z_]+|F16|BF16)", RegexOption.IGNORE_CASE)
        return regex.find(name)?.value?.uppercase() ?: "GGUF"
    }
}
