package com.camryhu.companion;

/** JNI to libcompanion_llm.so (llama.cpp + app/src/main/cpp/llm_core.cpp). Used by Pip's chat brain. */
public final class LlamaNative {
    public static final boolean AVAILABLE;
    static {
        boolean ok;
        try { System.loadLibrary("companion_llm"); ok = true; } catch (Throwable e) { ok = false; }
        AVAILABLE = ok;
    }
    private LlamaNative() {}

    public static native long nativeLoad(String path, int nCtx, int nThreads, boolean useMmap);
    public static native int nativeCountTokens(long handle, String prompt);
    public static native byte[] nativeGenerate(long handle, String prompt, int maxTokens, float temperature, float repeatPenalty,
                                               float minP, int topK, int seed);
    /** Called with the reply so far after every token; return false to stop. */
    public interface Listener { boolean text(byte[] utf8SoFar); }
    public static native byte[] nativeGenerateStream(long handle, String prompt, int maxTokens, float temperature, float repeatPenalty,
                                                     float minP, int topK, int seed, Listener listener);
    public static native void nativeCancel(long handle);
    public static native void nativeFree(long handle);
}
