#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <cstdio>
#include <string>
#include <vector>

#define LOG_TAG "MidadLlamaJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#if MIDAD_HAS_LLAMA_CPP
#include "llama.h"
#endif

struct MidadNativeHandle {
    std::atomic<bool> cancelRequested{false};
    int nCtx = 768;
    int nBatch = 64;
    int nThreads = 2;
#if MIDAD_HAS_LLAMA_CPP
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
#endif
};

extern "C" JNIEXPORT void JNICALL
Java_com_example_llm_LlamaCppBridge_nativeInitBackend(JNIEnv * /*env*/, jobject /*thiz*/) {
#if MIDAD_HAS_LLAMA_CPP
    llama_backend_init();
    LOGI("llama.cpp backend initialized");
#endif
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_llm_LlamaCppBridge_nativeLoadModelFromFd(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jint fd,
        jint n_ctx,
        jint n_batch,
        jint n_threads,
        jboolean use_mmap) {
#if MIDAD_HAS_LLAMA_CPP
    // Map SAF file descriptor via /proc/self/fd/<fd> so llama.cpp can mmap directly
    char fdPath[64];
    std::snprintf(fdPath, sizeof(fdPath), "/proc/self/fd/%d", fd);

    llama_model_params modelParams = llama_model_default_params();
    modelParams.use_mmap = (use_mmap == JNI_TRUE);
    modelParams.use_mlock = false; // Conservative for 2 GB RAM devices

    llama_model *model = llama_model_load_from_file(fdPath, modelParams);
    if (!model) {
        LOGE("Failed to load GGUF model from %s", fdPath);
        return 0L;
    }

    llama_context_params ctxParams = llama_context_default_params();
    ctxParams.n_ctx = static_cast<uint32_t>(n_ctx);
    ctxParams.n_batch = static_cast<uint32_t>(n_batch);
    ctxParams.n_threads = n_threads;
    ctxParams.n_threads_batch = n_threads;

    llama_context *ctx = llama_init_from_model(model, ctxParams);
    if (!ctx) {
        LOGE("Failed to allocate llama_context (n_ctx=%d)", n_ctx);
        llama_model_free(model);
        return 0L;
    }

    auto *handle = new MidadNativeHandle();
    handle->model = model;
    handle->ctx = ctx;
    handle->nCtx = n_ctx;
    handle->nBatch = n_batch;
    handle->nThreads = n_threads;
    return reinterpret_cast<jlong>(handle);
#else
    (void) fd;
    (void) n_ctx;
    (void) n_batch;
    (void) n_threads;
    (void) use_mmap;
    return 0L;
#endif
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_llm_LlamaCppBridge_nativeGenerateStream(
        JNIEnv *env,
        jobject /*thiz*/,
        jlong model_handle,
        jstring prompt,
        jint max_tokens,
        jfloat temperature,
        jobject callback) {
#if MIDAD_HAS_LLAMA_CPP
    auto *handle = reinterpret_cast<MidadNativeHandle *>(model_handle);
    if (!handle || !handle->ctx || !handle->model) return -1;
    handle->cancelRequested.store(false);

    const char *promptChars = env->GetStringUTFChars(prompt, nullptr);
    std::string promptStr(promptChars ? promptChars : "");
    if (promptChars) env->ReleaseStringUTFChars(prompt, promptChars);

    jclass cbClass = env->GetObjectClass(callback);
    jmethodID onTokenMethod = env->GetMethodID(cbClass, "onToken", "(Ljava/lang/String;)V");

    const llama_vocab *vocab = llama_model_get_vocab(handle->model);
    std::vector<llama_token> tokens(promptStr.size() + 32);
    int nTokens = llama_tokenize(
            vocab, promptStr.c_str(), static_cast<int32_t>(promptStr.size()),
            tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    if (nTokens < 0) return -2;
    tokens.resize(nTokens);

    llama_memory_clear(llama_get_memory(handle->ctx), true);
    llama_batch batch = llama_batch_get_one(tokens.data(), nTokens);
    if (llama_decode(handle->ctx, batch) != 0) return -3;

    auto *sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    for (int i = 0; i < max_tokens; ++i) {
        if (handle->cancelRequested.load()) break;
        llama_token next = llama_sampler_sample(sampler, handle->ctx, -1);
        if (llama_vocab_is_eog(vocab, next)) break;

        char piece[128];
        int len = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, true);
        if (len > 0) {
            std::string pieceStr(piece, static_cast<size_t>(len));
            jstring jTok = env->NewStringUTF(pieceStr.c_str());
            env->CallVoidMethod(callback, onTokenMethod, jTok);
            env->DeleteLocalRef(jTok);
        }

        llama_batch nextBatch = llama_batch_get_one(&next, 1);
        if (llama_decode(handle->ctx, nextBatch) != 0) break;
    }

    llama_sampler_free(sampler);
    return 0;
#else
    (void) env;
    (void) model_handle;
    (void) prompt;
    (void) max_tokens;
    (void) temperature;
    (void) callback;
    return -1;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_llm_LlamaCppBridge_nativeCancelGeneration(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong model_handle) {
    auto *handle = reinterpret_cast<MidadNativeHandle *>(model_handle);
    if (handle) {
        handle->cancelRequested.store(true);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_llm_LlamaCppBridge_nativeFreeModel(
        JNIEnv * /*env*/,
        jobject /*thiz*/,
        jlong model_handle) {
    auto *handle = reinterpret_cast<MidadNativeHandle *>(model_handle);
    if (!handle) return;
#if MIDAD_HAS_LLAMA_CPP
    if (handle->ctx) llama_free(handle->ctx);
    if (handle->model) llama_model_free(handle->model);
#endif
    delete handle;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_llm_LlamaCppBridge_nativeGetSystemInfo(JNIEnv *env, jobject /*thiz*/) {
#if MIDAD_HAS_LLAMA_CPP
    return env->NewStringUTF(llama_print_system_info());
#else
    return env->NewStringUTF("JNI bridge ready (link llama.cpp to activate native C++ backend)");
#endif
}
