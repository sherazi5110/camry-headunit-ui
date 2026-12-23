// llama_jni.cpp - JNI for com.camryhu.companion.LlamaNative. Thin: all logic is in llm_core.cpp.
#include <jni.h>

#include <string>

#include "llm_core.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, "CompanionLLM", __VA_ARGS__)
#else
#define LOGW(...)
#endif

static std::string str(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

static llmcore::Session *sess(jlong h) { return reinterpret_cast<llmcore::Session *>(h); }

extern "C" {

JNIEXPORT jlong JNICALL Java_com_camryhu_companion_LlamaNative_nativeLoad(
        JNIEnv *env, jclass, jstring path, jint nCtx, jint nThreads, jboolean useMmap) {
    llmcore::LoadParams p;
    p.model_path = str(env, path);
    p.n_ctx = nCtx;
    p.n_threads = nThreads;
    p.use_mmap = useMmap;
    std::string err;
    llmcore::Session *s = llmcore::load(p, err);
    if (!s) LOGW("%s", err.c_str());
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT jint JNICALL Java_com_camryhu_companion_LlamaNative_nativeCountTokens(
        JNIEnv *env, jclass, jlong h, jstring prompt) {
    return llmcore::count_tokens(sess(h), str(env, prompt));
}

// Returns UTF-8 bytes (not a jstring: NewStringUTF mangles emoji and other 4-byte characters).
JNIEXPORT jbyteArray JNICALL Java_com_camryhu_companion_LlamaNative_nativeGenerate(
        JNIEnv *env, jclass, jlong h, jstring prompt, jint maxTokens, jfloat temp, jfloat repeatPenalty,
        jfloat minP, jint topK, jint seed) {
    llmcore::SampleParams sp;
    sp.max_tokens = maxTokens;
    sp.temperature = temp;
    sp.repeat_penalty = repeatPenalty;
    sp.min_p = minP;
    sp.top_k = topK;
    sp.seed = (uint32_t) seed;
    std::string err;
    std::string out = llmcore::generate(sess(h), str(env, prompt), sp, err);
    if (!err.empty()) LOGW("%s", err.c_str());
    jbyteArray arr = env->NewByteArray((jsize) out.size());
    if (arr && !out.empty()) env->SetByteArrayRegion(arr, 0, (jsize) out.size(), (const jbyte *) out.data());
    return arr;
}

// Same, but calls listener.text(byte[] replySoFar) after every token; it returns false to stop.
JNIEXPORT jbyteArray JNICALL Java_com_camryhu_companion_LlamaNative_nativeGenerateStream(
        JNIEnv *env, jclass, jlong h, jstring prompt, jint maxTokens, jfloat temp, jfloat repeatPenalty,
        jfloat minP, jint topK, jint seed, jobject listener) {
    llmcore::SampleParams sp;
    sp.max_tokens = maxTokens;
    sp.temperature = temp;
    sp.repeat_penalty = repeatPenalty;
    sp.min_p = minP;
    sp.top_k = topK;
    sp.seed = (uint32_t) seed;
    jmethodID mid = nullptr;
    if (listener) {
        jclass cls = env->GetObjectClass(listener);
        mid = env->GetMethodID(cls, "text", "([B)Z");
        env->DeleteLocalRef(cls);
        if (!mid) { env->ExceptionClear(); listener = nullptr; }
    }
    std::string err;
    std::string out = llmcore::generate(sess(h), str(env, prompt), sp, err, [&](const std::string &so_far) -> bool {
        if (!listener) return true;
        jbyteArray a = env->NewByteArray((jsize) so_far.size());
        if (!a) return true;
        env->SetByteArrayRegion(a, 0, (jsize) so_far.size(), (const jbyte *) so_far.data());
        jboolean go = env->CallBooleanMethod(listener, mid, a);
        env->DeleteLocalRef(a);
        if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
        return go == JNI_TRUE;
    });
    if (!err.empty()) LOGW("%s", err.c_str());
    jbyteArray arr = env->NewByteArray((jsize) out.size());
    if (arr && !out.empty()) env->SetByteArrayRegion(arr, 0, (jsize) out.size(), (const jbyte *) out.data());
    return arr;
}

JNIEXPORT void JNICALL Java_com_camryhu_companion_LlamaNative_nativeCancel(JNIEnv *, jclass, jlong h) {
    if (sess(h)) sess(h)->cancel = true;
}

JNIEXPORT void JNICALL Java_com_camryhu_companion_LlamaNative_nativeFree(JNIEnv *, jclass, jlong h) {
    llmcore::free_session(sess(h));
}

}  // extern "C"
