package com.example.hardware

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process

data class DeviceHardwareProfile(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowMemorySystem: Boolean,
    val is64BitProcess: Boolean,
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val cpuCores: Int,
    val recommendedContextSize: Int,
    val recommendedThreads: Int
) {
    val isLowRamDevice: Boolean
        get() = totalRamMb <= 2400L || !is64BitProcess || isLowMemorySystem

    val abiBadgeLabel: String
        get() = if (is64BitProcess) "$primaryAbi (64-bit)" else "$primaryAbi (32-bit)"
}

sealed class MemorySafetyAssessment {
    data class Safe(
        val estimatedRequiredMb: Long,
        val availableMb: Long
    ) : MemorySafetyAssessment()

    data class Warning(
        val estimatedRequiredMb: Long,
        val availableMb: Long,
        val messageArabic: String
    ) : MemorySafetyAssessment()

    data class Unsafe(
        val estimatedRequiredMb: Long,
        val availableMb: Long,
        val messageArabic: String
    ) : MemorySafetyAssessment()
}

class DeviceMemoryInspector(private val context: Context) {

    fun inspect(): DeviceHardwareProfile {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)

        val totalMb = memInfo.totalMem / (1024L * 1024L)
        val availMb = memInfo.availMem / (1024L * 1024L)
        val is64Bit = Process.is64Bit()
        val abis = Build.SUPPORTED_ABIS.toList()
        val primaryAbi = abis.firstOrNull() ?: "armeabi-v7a"
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val isConstrained = totalMb <= 2400L || !is64Bit || memInfo.lowMemory
        val recCtx = when {
            totalMb <= 1600L -> 512
            isConstrained -> 768
            else -> 1024
        }
        val recThreads = when {
            cores <= 2 -> 2
            isConstrained -> 2
            else -> cores.coerceAtMost(4)
        }

        return DeviceHardwareProfile(
            totalRamMb = totalMb,
            availableRamMb = availMb,
            isLowMemorySystem = memInfo.lowMemory,
            is64BitProcess = is64Bit,
            primaryAbi = primaryAbi,
            supportedAbis = abis,
            cpuCores = cores,
            recommendedContextSize = recCtx,
            recommendedThreads = recThreads
        )
    }

    /**
     * Conservative memory check for GGUF loading on 2 GB / 32-bit armeabi-v7a devices.
     * Estimates weight footprint + KV cache + compute buffer overhead before attempting load.
     */
    fun assessModelFit(
        fileSizeBytes: Long,
        contextSize: Int,
        lowMemoryGuardEnabled: Boolean
    ): MemorySafetyAssessment {
        val profile = inspect()
        val fileMb = (fileSizeBytes / (1024L * 1024L)).coerceAtLeast(1L)
        // Conservative estimate for 0.5B-1.5B models: KV cache + compute scratchpad (~80MB-220MB)
        val kvAndComputeMb = (contextSize.toLong() * 140L / 1024L).coerceAtLeast(64L) + 60L
        val estimatedMb = fileMb + kvAndComputeMb

        // 32-bit armeabi-v7a processes hit virtual address fragmentation around ~1.2-1.4 GB
        if (!profile.is64BitProcess && estimatedMb > 1250L) {
            val msg = "حجم النموذج والسياق (${estimatedMb} MB) يتجاوز الحد الآمن لعنونة 32-bit (${profile.primaryAbi}). استخدم نموذجاً أصغر مثل Qwen2.5-0.5B Q3_K_M أو Q4_0."
            return if (lowMemoryGuardEnabled) {
                MemorySafetyAssessment.Unsafe(estimatedMb, profile.availableRamMb, msg)
            } else {
                MemorySafetyAssessment.Warning(estimatedMb, profile.availableRamMb, msg)
            }
        }

        if (estimatedMb > profile.availableRamMb + 180L) {
            val msg = "الذاكرة المتاحة (${profile.availableRamMb} MB) قد لا تكفي لتشغيل النموذج (${estimatedMb} MB) بسياق $contextSize دون إغلاق مفاجئ."
            return if (lowMemoryGuardEnabled) {
                MemorySafetyAssessment.Unsafe(estimatedMb, profile.availableRamMb, msg)
            } else {
                MemorySafetyAssessment.Warning(estimatedMb, profile.availableRamMb, msg)
            }
        }

        if (estimatedMb > (profile.availableRamMb * 85L / 100L)) {
            return MemorySafetyAssessment.Warning(
                estimatedRequiredMb = estimatedMb,
                availableMb = profile.availableRamMb,
                messageArabic = "الذاكرة قريبة من الحد الأقصى؛ يُنصح بخفض حجم السياق إلى 512 أو 768."
            )
        }

        return MemorySafetyAssessment.Safe(estimatedMb, profile.availableRamMb)
    }
}
