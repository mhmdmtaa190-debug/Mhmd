package com.example.llm

/**
 * Documented JNI wrapper bridge to llama.cpp native runtime (`libllama_android.so`).
 *
 * Supports 32-bit `armeabi-v7a` and 64-bit `arm64-v8a` targets using POSIX `fd` passed from Android SAF
 * (`ContentResolver.openFileDescriptor(uri, "r")`) with `mmap` enabled and conservative context sizes
 * for 2 GB RAM devices.
 *
 * When `libllama_android.so` is not bundled in `jniLibs`, [isNativeRuntimeAvailable] safely evaluates
 * to `false` without crashing so [MidadLocalLlmEngine] activates its Web-Grounded Safe Fallback mode.
 */
object LlamaCppBridge {

    interface TokenCallback {
        fun onToken(tokenText: String)
        fun onError(errorMessage: String)
    }

    val isNativeRuntimeAvailable: Boolean

    init {
        isNativeRuntimeAvailable = try {
            System.loadLibrary("llama_android")
            nativeInitBackend()
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    external fun nativeInitBackend()

    external fun nativeLoadModelFromFd(
        fd: Int,
        nCtx: Int,
        nBatch: Int,
        nThreads: Int,
        useMmap: Boolean
    ): Long

    external fun nativeGenerateStream(
        modelHandle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        callback: TokenCallback
    ): Int

    external fun nativeCancelGeneration(modelHandle: Long)

    external fun nativeFreeModel(modelHandle: Long)

    external fun nativeGetSystemInfo(): String
}
