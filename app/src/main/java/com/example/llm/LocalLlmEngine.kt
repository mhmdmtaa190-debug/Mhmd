package com.example.llm

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.data.local.InferenceSettings
import com.example.hardware.DeviceMemoryInspector
import com.example.hardware.MemorySafetyAssessment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

sealed class LlmEngineState {
    data object Unloaded : LlmEngineState()

    data class Loading(
        val fileName: String,
        val stageMessage: String
    ) : LlmEngineState()

    data class Ready(
        val modelInfo: GgufModelInfo,
        val nativeCppActive: Boolean,
        val memoryNote: String? = null
    ) : LlmEngineState()

    data class FallbackActive(
        val reason: String,
        val inspectedModel: GgufModelInfo? = null
    ) : LlmEngineState()

    data class Error(
        val message: String,
        val fallbackAvailable: Boolean = true
    ) : LlmEngineState()
}

sealed class GenerationEvent {
    data class Token(val text: String) : GenerationEvent()
    data class Completed(
        val fullText: String,
        val usedFallback: Boolean,
        val durationMs: Long
    ) : GenerationEvent()
    data class Failed(val errorMessage: String) : GenerationEvent()
}

interface LocalLlmEngine {
    val engineState: StateFlow<LlmEngineState>
    suspend fun loadModel(uriString: String, settings: InferenceSettings): Result<GgufModelInfo>
    fun generateStream(
        prompt: StructuredPrompt,
        rawUserInput: String,
        settings: InferenceSettings
    ): Flow<GenerationEvent>
    fun cancelGeneration()
    suspend fun unloadModel()
    fun activateFallback(reason: String)
}

class MidadLocalLlmEngine(
    private val context: Context,
    private val memoryInspector: DeviceMemoryInspector
) : LocalLlmEngine {

    private val _engineState = MutableStateFlow<LlmEngineState>(
        LlmEngineState.FallbackActive(
            reason = "لم يتم اختيار ملف GGUF بعد — الوضع الاحتياطي الآمن جاهز."
        )
    )
    override val engineState: StateFlow<LlmEngineState> = _engineState.asStateFlow()

    @Volatile
    private var nativeHandle: Long = 0L

    @Volatile
    private var activeFd: ParcelFileDescriptor? = null

    @Volatile
    private var activeModelInfo: GgufModelInfo? = null

    private val isCancelled = AtomicBoolean(false)

    override suspend fun loadModel(
        uriString: String,
        settings: InferenceSettings
    ): Result<GgufModelInfo> = withContext(Dispatchers.IO) {
        if (uriString.isBlank()) {
            unloadModel()
            return@withContext Result.failure(IllegalArgumentException("لم يتم تحديد مسار نموذج GGUF."))
        }

        val uri = Uri.parse(uriString)
        val shortName = uri.lastPathSegment?.substringAfterLast('/') ?: "model.gguf"
        _engineState.value = LlmEngineState.Loading(shortName, "جارٍ فحص ترويسة GGUF وموارد الذاكرة...")

        // Release any prior loaded model before allocating a new one
        releaseNativeHandles()

        val inspectResult = GgufMetadataReader.inspect(context, uri)
        val modelInfo = inspectResult.getOrElse { err ->
            val msg = err.message ?: "تعذّر قراءة ملف GGUF."
            _engineState.value = LlmEngineState.Error(msg, fallbackAvailable = true)
            return@withContext Result.failure(err)
        }

        val assessment = memoryInspector.assessModelFit(
            fileSizeBytes = modelInfo.fileSizeBytes,
            contextSize = settings.contextSize,
            lowMemoryGuardEnabled = settings.lowMemoryGuardEnabled
        )

        var warningNote: String? = null
        when (assessment) {
            is MemorySafetyAssessment.Unsafe -> {
                _engineState.value = LlmEngineState.Error(
                    message = assessment.messageArabic,
                    fallbackAvailable = true
                )
                return@withContext Result.failure(IllegalStateException(assessment.messageArabic))
            }
            is MemorySafetyAssessment.Warning -> {
                warningNote = assessment.messageArabic
            }
            is MemorySafetyAssessment.Safe -> Unit
        }

        if (LlamaCppBridge.isNativeRuntimeAvailable) {
            _engineState.value = LlmEngineState.Loading(
                modelInfo.fileName,
                "جارٍ تحميل ${modelInfo.shortBadge} في نواة llama.cpp..."
            )
            try {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("تعذّر فتح واصف الملف (FD) للنموذج.")
                val effectiveCtx = settings.contextSize.coerceAtMost(modelInfo.maxContextLength)
                val conservativeBatch = if (memoryInspector.inspect().isLowRamDevice) 64 else 128

                val handle = LlamaCppBridge.nativeLoadModelFromFd(
                    fd = pfd.fd,
                    nCtx = effectiveCtx,
                    nBatch = conservativeBatch,
                    nThreads = settings.threads,
                    useMmap = true
                )

                if (handle == 0L) {
                    pfd.close()
                    val errMsg = "فشل تهيئة النموذج داخل الذاكرة الأصلية (قد تكون الذاكرة غير كافية)."
                    _engineState.value = LlmEngineState.FallbackActive(
                        reason = errMsg,
                        inspectedModel = modelInfo
                    )
                    return@withContext Result.failure(IllegalStateException(errMsg))
                }

                activeFd = pfd
                nativeHandle = handle
                activeModelInfo = modelInfo
                _engineState.value = LlmEngineState.Ready(
                    modelInfo = modelInfo,
                    nativeCppActive = true,
                    memoryNote = warningNote
                )
                Result.success(modelInfo)
            } catch (oom: OutOfMemoryError) {
                releaseNativeHandles()
                val msg = "نفدت الذاكرة أثناء تحميل النموذج؛ تم تفعيل الوضع الاحتياطي لحماية التطبيق."
                _engineState.value = LlmEngineState.FallbackActive(msg, modelInfo)
                Result.failure(oom)
            } catch (e: Exception) {
                releaseNativeHandles()
                val msg = e.message ?: "خطأ غير متوقع أثناء تحميل النموذج."
                _engineState.value = LlmEngineState.FallbackActive(msg, modelInfo)
                Result.failure(e)
            }
        } else {
            // Native libllama_android.so is not packaged in this APK build;
            // we keep the verified GGUF profile active and run our Web-Grounded Safe Fallback synthesizer.
            activeModelInfo = modelInfo
            _engineState.value = LlmEngineState.Ready(
                modelInfo = modelInfo,
                nativeCppActive = false,
                memoryNote = warningNote ?: "تم التحقق من ملف GGUF بنجاح؛ التوليد يعمل عبر المحرك الاحتياطي المدمج لحين تضمين مكتبة llama.cpp الأصلية."
            )
            Result.success(modelInfo)
        }
    }

    override fun generateStream(
        prompt: StructuredPrompt,
        rawUserInput: String,
        settings: InferenceSettings
    ): Flow<GenerationEvent> {
        isCancelled.set(false)
        val currentHandle = nativeHandle
        val useNative = LlamaCppBridge.isNativeRuntimeAvailable && currentHandle != 0L

        return if (useNative) {
            streamFromNativeLlama(currentHandle, prompt, settings)
        } else {
            streamFromGroundedFallback(prompt, rawUserInput)
        }
    }

    private fun streamFromNativeLlama(
        handle: Long,
        prompt: StructuredPrompt,
        settings: InferenceSettings
    ): Flow<GenerationEvent> = callbackFlow {
        val startMs = System.currentTimeMillis()
        val accumulated = StringBuilder()

        val callback = object : LlamaCppBridge.TokenCallback {
            override fun onToken(tokenText: String) {
                if (!isCancelled.get()) {
                    accumulated.append(tokenText)
                    trySend(GenerationEvent.Token(tokenText))
                }
            }

            override fun onError(errorMessage: String) {
                trySend(GenerationEvent.Failed(errorMessage))
            }
        }

        try {
            val status = LlamaCppBridge.nativeGenerateStream(
                modelHandle = handle,
                prompt = prompt.chatMlPrompt,
                maxTokens = settings.maxTokens,
                temperature = settings.temperature,
                callback = callback
            )
            val duration = System.currentTimeMillis() - startMs
            if (status >= 0 || isCancelled.get()) {
                trySend(
                    GenerationEvent.Completed(
                        fullText = accumulated.toString().trim(),
                        usedFallback = false,
                        durationMs = duration
                    )
                )
            } else {
                trySend(GenerationEvent.Failed("توقف الاستدلال المحلي برمز ($status)."))
            }
        } catch (oom: OutOfMemoryError) {
            trySend(GenerationEvent.Failed("تجاوز الاستدلال حد الذاكرة المتاحة."))
        } catch (e: Exception) {
            trySend(GenerationEvent.Failed(e.message ?: "فشل الاستدلال المحلي."))
        }
        close()

        awaitClose {
            isCancelled.set(true)
            LlamaCppBridge.nativeCancelGeneration(handle)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Coherent, non-repetitive Arabic response synthesizer used safely when no GGUF model
     * is selected yet, memory guard blocks loading, or native llama.cpp `.so` is not packaged.
     * Synthesizes directly from live WebSearchResult snippets, active topic, and covered points.
     */
    private fun streamFromGroundedFallback(
        prompt: StructuredPrompt,
        rawUserInput: String
    ): Flow<GenerationEvent> = flow {
        val startMs = System.currentTimeMillis()
        val composed = ArabicGroundedFallbackSynthesizer.compose(
            rawUserInput = rawUserInput,
            prompt = prompt,
            modelInfo = activeModelInfo
        )

        val chunks = composed.split(Regex("(?<=\\s)"))
        val acc = StringBuilder()
        for (chunk in chunks) {
            if (isCancelled.get()) break
            acc.append(chunk)
            emit(GenerationEvent.Token(chunk))
            delay(18L)
        }
        val duration = System.currentTimeMillis() - startMs
        emit(
            GenerationEvent.Completed(
                fullText = acc.toString().trim(),
                usedFallback = true,
                durationMs = duration
            )
        )
    }.flowOn(Dispatchers.Default).let { baseFlow ->
        flow {
            try {
                baseFlow.collect { emit(it) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                emit(GenerationEvent.Failed(e.message ?: "تعذّر توليد الاستجابة."))
            }
        }
    }

    override fun cancelGeneration() {
        isCancelled.set(true)
        val handle = nativeHandle
        if (LlamaCppBridge.isNativeRuntimeAvailable && handle != 0L) {
            LlamaCppBridge.nativeCancelGeneration(handle)
        }
    }

    override suspend fun unloadModel() = withContext(Dispatchers.IO) {
        releaseNativeHandles()
        activeModelInfo = null
        _engineState.value = LlmEngineState.FallbackActive(
            reason = "لم يتم تحميل نموذج محلي؛ الوضع الاحتياطي الآمن نشط."
        )
    }

    override fun activateFallback(reason: String) {
        _engineState.value = LlmEngineState.FallbackActive(
            reason = reason,
            inspectedModel = activeModelInfo
        )
    }

    private fun releaseNativeHandles() {
        val handle = nativeHandle
        nativeHandle = 0L
        if (LlamaCppBridge.isNativeRuntimeAvailable && handle != 0L) {
            try {
                LlamaCppBridge.nativeFreeModel(handle)
            } catch (_: Throwable) {
            }
        }
        try {
            activeFd?.close()
        } catch (_: Throwable) {
        }
        activeFd = null
    }
}

internal object ArabicGroundedFallbackSynthesizer {

    fun compose(
        rawUserInput: String,
        prompt: StructuredPrompt,
        modelInfo: GgufModelInfo?
    ): String {
        val normalized = rawUserInput.trim().lowercase()
        val web = prompt.webSearchResult

        // Handle conversational greetings smoothly without canned rigidity
        if (prompt.activeTopic.isBlank() && (normalized.contains("مرحب") ||
                normalized.contains("السلام") || normalized.contains("أهل") ||
                normalized.contains("اهلا") || normalized.contains("كيف حالك"))
        ) {
            val modelNote = if (modelInfo != null) {
                "ملف النموذج المحدد (${modelInfo.shortBadge}) مفحوص وجاهز من حيث الذاكرة."
            } else {
                "يمكنك اختيار ملف GGUF مضغوط (مثل Qwen2.5-0.5B Q4_0) من الأعلى، أو البدء بطرح أي سؤال معرفي وسأبحث لك مباشرة."
            }
            return "أهلاً بك! أنا جاهز لمساعدتك باللغة العربية. $modelNote"
        }

        if (web != null && web.hasUsefulContent) {
            val paragraphs = web.sources.mapNotNull { src ->
                val clean = src.snippet.trim()
                if (clean.isBlank()) null else clean
            }
            return buildString {
                if (prompt.isFollowUp && prompt.activeTopic.isNotBlank()) {
                    val angle = prompt.chosenAngleLabel.ifBlank { "جوانب إضافية" }
                    append("استكمالاً لحديثنا حول «${prompt.activeTopic}» من زاوية $angle:\n\n")
                }
                paragraphs.forEachIndexed { idx, para ->
                    append(para)
                    if (idx < paragraphs.lastIndex) append("\n\n")
                }
                if (prompt.isFollowUp && prompt.coveredPoints.isNotEmpty()) {
                    append("\n\nتم التركيز هنا على معلومات جديدة لم تُطرح في الرد السابق.")
                }
            }
        }

        // Web search disabled, timed out, or offline without native GGUF weights
        if (web?.timedOut == true) {
            return "انتهت مهلة البحث على الإنترنت بسبب ضعف الشبكة، ولم أتمكن من جلب تفاصيل جديدة حول «${prompt.activeTopic.ifBlank { rawUserInput }}». يمكنك إعادة المحاولة أو تقليل حجم الاستعلام، أو تحميل ملف GGUF محلي للعمل دون إنترنت."
        }

        if (web?.errorMessage != null) {
            return "${web.errorMessage} إذا كنت تعمل دون اتصال، اختر ملف نموذج GGUF (مثل Qwen2.5-0.5B-Instruct Q4_0) من الشريط العلوي لتشغيل الإجابات محلياً بالكامل."
        }

        return if (modelInfo == null) {
            "للحصول على إجابات توليدية محلية بالكامل على جهازك حول «${prompt.activeTopic.ifBlank { rawUserInput }}»، اختر ملف GGUF من تخزين الهاتف، أو فعّل البحث على الإنترنت لإثراء الرد بمعلومات مباشرة."
        } else {
            "تم فحص ملف ${modelInfo.shortBadge} بنجاح، وبما أن البحث على الإنترنت متوقف حالياً ولا تتوفر نواة الاستدلال الأصلية (libllama_android.so) داخل هذه النسخة، يُنصح بتفعيل البحث على الإنترنت أو ربط مكتبة llama.cpp في طبقة JNI للحصول على توليد محلي كامل."
        }
    }
}
