package com.camryhu.companion

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads and finds the two model files. They live in
 *   /sdcard/Android/data/com.camryhu.launcher/files/models/
 * so you can also copy them there with adb instead (see companion/ANDROID.md).
 */
class ModelManager(private val context: Context) {

    data class Voice(val id: String, val label: String, val onnx: String, val bytes: Long) {
        val archive get() = "$id.tar.bz2"
        val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$archive"
    }

    sealed class Status {
        object Missing : Status()
        data class Downloading(val what: String, val done: Long, val total: Long) : Status()
        data class Failed(val why: String) : Status()
        object Ready : Status()
    }

    val dir: File = (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }

    private val _llm = MutableStateFlow<Status>(Status.Missing)
    private val _voice = MutableStateFlow<Status>(Status.Missing)
    val llmStatus: StateFlow<Status> = _llm
    val voiceStatus: StateFlow<Status> = _voice

    val llmFile get() = File(dir, LLM_FILE)

    var voice: Voice
        get() = VOICES.firstOrNull { it.id == prefs.getString("voice", null) } ?: VOICES[0]
        set(v) { prefs.edit().putString("voice", v.id).apply() }
    private val prefs = context.getSharedPreferences("companion_models", Context.MODE_PRIVATE)

    fun voiceDir(v: Voice = voice) = File(dir, v.id)
    fun voiceModel(v: Voice = voice) = File(voiceDir(v), v.onnx)
    fun voiceTokens(v: Voice = voice) = File(voiceDir(v), "tokens.txt")
    fun espeakData(v: Voice = voice) = File(voiceDir(v), "espeak-ng-data")

    fun llmReady() = llmFile.length() == LLM_BYTES || (llmFile.length() > 50_000_000 && isGguf(llmFile))
    fun voiceReady(v: Voice = voice) = voiceModel(v).isFile && voiceTokens(v).isFile && File(espeakData(v), "phontab").isFile

    fun refresh() {
        _llm.value = if (llmReady()) Status.Ready else Status.Missing
        _voice.value = if (voiceReady()) Status.Ready else Status.Missing
    }

    init { refresh() }

    /** Downloads whatever is missing. Safe to call again: partial downloads resume. */
    suspend fun downloadMissing() = withContext(Dispatchers.IO) {
        if (!voiceReady()) downloadVoice(voice)
        if (!llmReady()) downloadLlm()
        refresh()
    }

    private fun downloadLlm() {
        runCatching {
            val part = File(dir, "$LLM_FILE.part")
            fetch(LLM_URL, part, LLM_BYTES) { d, t -> _llm.value = Status.Downloading("SmolLM2-135M", d, t) }
            if (part.length() != LLM_BYTES) error("size ${part.length()} != $LLM_BYTES")
            if (sha256(part) != LLM_SHA256) { part.delete(); error("checksum mismatch, deleted") }
            if (!part.renameTo(llmFile)) error("rename failed")
        }.onFailure { _llm.value = Status.Failed(it.message ?: it.toString()) }
    }

    private fun downloadVoice(v: Voice) {
        runCatching {
            val part = File(dir, "${v.archive}.part")
            fetch(v.url, part, v.bytes) { d, t -> _voice.value = Status.Downloading(v.label, d, t) }
            extractVoice(part, dir)
            part.delete()
            if (!voiceReady(v)) error("archive did not contain the voice")
        }.onFailure { _voice.value = Status.Failed(it.message ?: it.toString()) }
    }

    /** Unpacks the voice, keeping only English eSpeak data (saves ~17 MB of storage). */
    private fun extractVoice(archive: File, into: File) {
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(archive.inputStream(), 1 shl 16))).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                val name = e.name
                if (name.contains("..")) continue
                val keep = !name.contains("espeak-ng-data/") ||
                    !name.endsWith("_dict") || name.endsWith("/en_dict")
                val out = File(into, name)
                if (e.isDirectory) { out.mkdirs(); continue }
                if (!keep) continue
                out.parentFile?.mkdirs()
                FileOutputStream(out).use { tar.copyTo(it, 1 shl 16) }
            }
        }
    }

    /** HTTP download with resume (Range) and progress. */
    private fun fetch(url: String, part: File, expected: Long, progress: (Long, Long) -> Unit) {
        var have = if (part.exists()) part.length() else 0L
        if (have >= expected && expected > 0) return
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            if (have > 0) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = conn.responseCode
            if (code == 200) have = 0L else if (code != 206) error("HTTP $code")
            val total = if (expected > 0) expected else have + conn.contentLengthLong
            RandomAccessFile(part, "rw").use { raf ->
                raf.setLength(have)
                raf.seek(have)
                conn.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        raf.write(buf, 0, n)
                        have += n
                        if (have - last > 512 * 1024) { progress(have, total); last = have }
                    }
                }
            }
            progress(have, total)
        } finally {
            conn.disconnect()
        }
    }

    private fun isGguf(f: File) = runCatching {
        val magic = ByteArray(4)
        f.inputStream().use { it.read(magic) } == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
    }.getOrDefault(false)

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val LLM_FILE = "SmolLM2-135M-Instruct-Q4_K_M.gguf"
        const val LLM_URL = "https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/$LLM_FILE"
        const val LLM_BYTES = 105_454_432L
        const val LLM_SHA256 = "2e8040ceae7815abe0dcb3540b9995eaa1fa0d2ca9e797d0a635ae4433c68c2d"

        /** Piper VITS voices, int8-quantised by sherpa-onnx (~19 MB model each). */
        val VOICES = listOf(
            // Default: with speaker 4 and voicePitch 1.3 it sounds like a cheerful kid (~315 Hz).
            Voice("vits-piper-en_GB-southern_english_female-medium-int8", "Southern English", "en_GB-southern_english_female-medium.onnx", 23_714_066),
            Voice("vits-piper-en_US-amy-medium-int8", "Amy (US, warm)", "en_US-amy-medium.onnx", 21_028_122),
            Voice("vits-piper-en_GB-alba-medium-int8", "Alba (Scottish)", "en_GB-alba-medium.onnx", 21_104_326),
            Voice("vits-piper-en_US-hfc_female-medium-int8", "HFC (US, bright)", "en_US-hfc_female-medium.onnx", 21_021_379),
        )
    }
}
