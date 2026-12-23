package com.camryhu.companion

import java.io.File

/** JNI to libcompanion_llm.so (llama.cpp b13639 + app/src/main/cpp/llm_core.cpp). */
object LlamaNative {
    val available: Boolean = runCatching { System.loadLibrary("companion_llm") }.isSuccess

    @JvmStatic external fun nativeLoad(path: String, nCtx: Int, nThreads: Int, useMmap: Boolean): Long
    @JvmStatic external fun nativeCountTokens(handle: Long, prompt: String): Int
    @JvmStatic external fun nativeGenerate(
        handle: Long, prompt: String, maxTokens: Int, temperature: Float, repeatPenalty: Float,
        minP: Float, topK: Int, seed: Int,
    ): ByteArray?
    @JvmStatic external fun nativeCancel(handle: Long)
    @JvmStatic external fun nativeFree(handle: Long)
}

/** The real engine: one loaded llama.cpp session. Always close() it (frees context, then model). */
class LlamaEngine private constructor(private var handle: Long, private val cfg: CompanionConfig) : LlmEngine, AutoCloseable {
    override fun countTokens(prompt: String) = LlamaNative.nativeCountTokens(handle, prompt)

    override fun generate(prompt: String, maxTokens: Int, seed: Int): String {
        val bytes = LlamaNative.nativeGenerate(
            handle, prompt, maxTokens, cfg.temperature, cfg.repeatPenalty, cfg.minP, cfg.topK, seed,
        ) ?: return ""
        return String(bytes, Charsets.UTF_8)
    }

    fun cancel() { if (handle != 0L) LlamaNative.nativeCancel(handle) }

    override fun close() {
        if (handle != 0L) {
            LlamaNative.nativeFree(handle)  // llama_free(ctx) + llama_model_free(model)
            handle = 0L
        }
    }

    companion object {
        fun open(modelPath: String, cfg: CompanionConfig): LlamaEngine? {
            if (!LlamaNative.available || !File(modelPath).isFile) return null
            val h = LlamaNative.nativeLoad(modelPath, cfg.nCtx, cfg.nThreads, cfg.useMmap)
            return if (h == 0L) null else LlamaEngine(h, cfg)
        }
    }
}
