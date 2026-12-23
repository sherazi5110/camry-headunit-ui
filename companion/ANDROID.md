# Car Buddy: the native Android companion

This is a Kotlin companion that keeps the car entertained on its own. It calls for attention, tells fresh jokes, gossip and micro-stories, makes cute noises, sings and dances, and it doesn't need a tap or a voice command to do any of it. It is built into CamryHU.apk as the **Car Buddy** app (package `com.camryhu.companion`).

The two jobs are split between two engines:

- **Writing:** a tiny local LLM, SmolLM2-135M through llama.cpp and JNI.
- **Talking:** a neural Piper voice through sherpa-onnx.

They never sit in RAM together.

## 1. Architecture

```
 launcher process (com.camryhu.launcher)                          ":llm" process (short-lived)
 ┌──────────────────────────────────────────────────────────┐    ┌──────────────────────────────┐
 │ CompanionActivity ── CompanionViewModel (StateFlow) ──┐   │    │ LlmWorkerService             │
 │   CompanionView (your 2D renderer: CompanionAnimator)  │   │    │  LlamaEngine (JNI)           │
 │                                                        ▼   │    │   load SmolLM2 Q4_K_M        │
 │ CompanionService (foreground)                CompanionHub  │    │   BatchWriter: 8 lines       │
 │  ├─ AutonomousScheduler ── MoodEngine (1 s ticks)          │    │    seeds → generate → clean  │
 │  └─ CompanionBrain                                         │    │    → dedup → re-roll         │
 │      ├─ LineStore (queue + last 15 lines, SharedPrefs)    ◄┼────┤   llama_free + model_free    │
 │      ├─ NeuralVoice (sherpa-onnx Piper) → PcmPlayer       │ Messenger  process exits         │
 │      ├─ SoundBank (res/raw clips)  Synth (songs, beats)    │    └──────────────────────────────┘
 │      ├─ AudioFocusHelper (transient may-duck)              │
 │      └─ LlmClient ─── bind / request / unbind ─────────────┼──►
 └──────────────────────────────────────────────────────────┘
```

| File | What it does |
|---|---|
| `CompanionBrain.kt` | Performs every action, one at a time: talk, attention call, sing, dance, react, sleep. It runs the batch-and-unload lifecycle, synthesises the next line ahead of time, and drives lip-sync. It exposes `ui: StateFlow<CompanionUi>`, `mouth: StateFlow<Float>` and `cues: SharedFlow<Cue>`. |
| `AutonomousScheduler.kt` | A coroutine loop that ticks the mood every second and picks actions from timers, cooldowns and thresholds. It goes quiet late at night and during calls. |
| `MoodEngine.kt` | Tracks `boredom`, `energy` and `playfulness` (0–100). Boredom rises when Pip is ignored, energy drains (naps recharge it), and playfulness follows the time of day. |
| `SeedGenerator.kt` | The Mad-Libs prompt builder. It picks a character, a road-trip situation, an object, a place, a twist, a tone and a hook, and avoids the last 6 picks from each list. |
| `LineFilter.kt` + `LineStore.kt` | Cleans up LLM output and rejects a line if: <br>• it opens with the same 3 words as a recent line<br>• it shares too many words with one (Jaccard > 0.45, overlap > 0.5, lightly stemmed)<br>• it sounds like an assistant<br>• it got stuck repeating a word<br><br>It remembers the last 15 spoken lines in SharedPreferences. |
| `BatchWriter.kt` | The write → clean → filter → re-roll loop (2 re-rolls per line). |
| `LlamaNative.kt` + `cpp/` | The JNI bridge to llama.cpp b13639. `llm_core.cpp` holds the whole lifecycle in plain C++. |
| `LlmBatch.kt` | `LlmWorkerService`, which runs in the `:llm` process, and `LlmClient`, which binds to it. |
| `CompanionAudio.kt` | Holds the audio pieces:<br>• `NeuralVoice`: sherpa-onnx, loaded and unloaded on demand<br>• `PcmPlayer`: AudioTrack plus lip-sync envelope<br>• `SystemVoice`: Android TTS, used only as a fallback<br>• `SoundBank`: SoundPool clips<br>• `Synth`: melodies and dance beats |
| `AudioFocusHelper.kt` | Requests `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` and releases it right away when done. Pip stops talking if navigation or a call needs the speaker. |
| `ModelManager.kt` | Downloads the models with resume and checks the size and SHA-256, or finds files you copied with adb. |
| `CompanionService.kt`, `CompanionViewModel.kt`, `CompanionActivity.kt`, `CompanionView.kt` | The Android plumbing, plus a stand-in Canvas character. |

### Memory lifecycle (sequential, LMK-safe)

1. **Normal running.** The voice is loaded, plus the queue and the animation. There is no LLM anywhere.
2. **Queue running low.** When fewer than 4 lines are queued, `refill()` checks free RAM first (it skips if under 220 MB). It then unloads the voice and binds `LlmWorkerService` in its own `:llm` process.
3. **Writing the batch.** The worker loads SmolLM2 with no mmap, writes 8 lines, then calls `llama_free(ctx)` and `llama_model_free(model)`. It sends the lines back and kills its own process, so the OS gets every byte back.
4. **Back to normal.** The voice reloads lazily on the next line.

One line is always synthesised ahead of time, so Pip can still talk while a batch runs. If the Low Memory Killer takes the `:llm` process, only that batch is lost. The launcher keeps running and Pip falls back to its built-in lines.

Measured on a PC with the real tokenizer and a model of the same shape and size:

| Part | RAM |
|---|---|
| SmolLM2-135M Q4_K_M session (weights, KV cache for n_ctx=128, compute buffers) | about 132 MB |
| Piper amy-medium-int8 voice, loaded | about 50 MB |
| Piper voice, while speaking a long sentence | up to about 130 MB |

Prompts are 27 tokens on average and 41 at most, so the full 80-token reply always fits in n_ctx=128.

## 2. Gradle and native build

`build.gradle` (root):

```groovy
plugins {
    id 'com.android.application' version '8.5.2' apply false
    id 'org.jetbrains.kotlin.android' version '1.9.24' apply false
}
```

`gradle.properties` needs `android.useAndroidX=true`.

In `app/build.gradle`:

- **AAR download.** The sherpa-onnx AAR isn't on Maven Central, so the build script downloads `sherpa-onnx-1.12.40.aar` from GitHub releases into `app/libs/` once.
  - Version **1.12.40** is deliberate: 2.x dropped the built-in eSpeak phonemizer that Piper voices use.
- **NDK and CMake settings:**

```groovy
android {
    defaultConfig {
        minSdk 26          // the head unit is Android 9 (API 28); 26+ is required for AudioFocusRequest
        targetSdk 28
        ndk { abiFilters 'arm64-v8a', 'armeabi-v7a' }
        externalNativeBuild { cmake { arguments '-DCMAKE_BUILD_TYPE=Release'; cppFlags '-O3' } }
    }
    externalNativeBuild { cmake { path 'src/main/cpp/CMakeLists.txt'; version '3.22.1' } }
    packaging { jniLibs { useLegacyPackaging true } }
    kotlinOptions { jvmTarget = '17' }
}

dependencies {
    implementation files("libs/sherpa-onnx-1.12.40.aar")
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1'
    implementation 'androidx.activity:activity-ktx:1.9.3'
    implementation 'androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7'
    implementation 'androidx.lifecycle:lifecycle-runtime-ktx:2.8.7'
    implementation 'org.apache.commons:commons-compress:1.27.1'   // unpacks the .tar.bz2 voice
}
```

`app/src/main/cpp/CMakeLists.txt` does the following:

- Fetches llama.cpp tag **b13639** with FetchContent. It is pinned because llama.cpp's C API changes often.
- Builds it static and CPU-only, with no tools, server, curl or OpenMP.
- Sets `GGML_NATIVE OFF`, so the code runs on the head unit's Cortex-A53, which has no dotprod.
- Links everything into `libcompanion_llm.so`.

In this llama.cpp version, `use_mmap = false` is spelled `load_mode = LLAMA_LOAD_MODE_NONE`. The same CMakeLists also builds on a Linux PC for testing (`cmake -S app/src/main/cpp -B build-host`).

## 3. Model files

They live in `/sdcard/Android/data/com.camryhu.launcher/files/models/`.

| Model | File | Size | Source |
|---|---|---|---|
| LLM | `SmolLM2-135M-Instruct-Q4_K_M.gguf` | 105,454,432 bytes (SHA-256 `2e8040ce…68c2d`) | `https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/SmolLM2-135M-Instruct-Q4_K_M.gguf` |
| Voice (default) | `vits-piper-en_GB-southern_english_female-medium-int8/` (`en_GB-southern_english_female-medium.onnx`, `tokens.txt`, `espeak-ng-data/`), speaker 4 | 24 MB download | `https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_GB-southern_english_female-medium-int8.tar.bz2` |
| Other voices | `vits-piper-en_US-amy-medium-int8`, `vits-piper-en_GB-alba-medium-int8`, `vits-piper-en_US-hfc_female-medium-int8` | about 21 MB each | same release page |

Samples of all four voices are in `companion/voice-samples/`.

**Child-like voice.** Piper has no child voices, so `CompanionConfig.voicePitch` (default 1.3) synthesises each line 1.3× slower and plays it back 1.3× faster. Pitch and voice size go up and the pace stays the same, at no extra cost. With speaker 4 that gives about 315 Hz, which is in the range of a child's voice (roughly 250–400 Hz). Samples at ×1.0, ×1.2, ×1.3 and ×1.4 are in `companion/voice-samples/younger/`.

Why these choices:

- **int8 medium voices:** they are 22 kHz and natural-sounding, at a third of the size of the float versions.
- **Not Kokoro:** even the int8 Kokoro is 103 MB to download and about 250–400 MB in RAM, which leaves no room for the LLM.
- **Q4_0 instead of Q4_K_M:** `SmolLM2-135M-Instruct-Q4_0.gguf` (92 MB) is a little faster on ARM. Change `LLM_FILE`, `LLM_BYTES` and `LLM_SHA256` in `ModelManager.kt` to use it.

**Option A: let the app download them.** Open Car Buddy and tap **Download voice + brain**. Downloads resume if the connection drops.

**Option B: copy them with adb** from a computer. Download the two files first, then run these in order:

```bash
adb shell mkdir -p /sdcard/Android/data/com.camryhu.launcher/files/models
```

```bash
adb push SmolLM2-135M-Instruct-Q4_K_M.gguf /sdcard/Android/data/com.camryhu.launcher/files/models/
```

```bash
tar xjf vits-piper-en_GB-southern_english_female-medium-int8.tar.bz2
```

```bash
adb push vits-piper-en_GB-southern_english_female-medium-int8 /sdcard/Android/data/com.camryhu.launcher/files/models/
```

Until the voice is present, Pip falls back to Android's built-in TTS. Until the LLM is present, Pip uses its built-in lines.

## 4. Manifest

```xml
<application android:largeHeap="true" ...>
    <activity android:name="com.camryhu.companion.CompanionActivity" android:label="Car Buddy" ... />
    <service android:name="com.camryhu.companion.CompanionService" android:exported="false" />
    <service android:name="com.camryhu.companion.LlmWorkerService" android:exported="false"
             android:process=":llm" />
</application>
```

`largeHeap` only raises the **Java** heap limit. llama.cpp and onnxruntime allocate **native** memory, which it doesn't cover. That's why the real protection here is the separate `:llm` process plus the unload steps.

## 5. Hooking up your own 2D character

Implement `CompanionAnimator` and collect the three flows:

```kotlin
class MyRenderer : CompanionAnimator {
    override fun onState(ui: CompanionUi) { /* ui.state: IDLE, ATTENTION, TALKING, REACTING, SINGING, DANCING, THINKING, HAPPY, SLEEPING
                                              ui.text (bubble / lyric), ui.clip, ui.style (dance), ui.bpm, ui.mood */ }
    override fun onMouth(level: Float) { /* 0..1 lip-sync, ~30 times a second */ }
    override fun onCue(cue: Cue) { /* Beat(n, bpm), Syllable(text, ms, pitch), Sound(clip), Touch(kind) */ }
}

lifecycleScope.launch {
    repeatOnLifecycle(Lifecycle.State.STARTED) {
        launch { vm.ui.collect(renderer::onState) }
        launch { vm.mouth.collect(renderer::onMouth) }
        launch { vm.cues.collect(renderer::onCue) }
    }
}
```

Send touches back with `vm.touch("pet" | "poke" | "tickle")`, and commands with `vm.command("joke" | "gossip" | "story" | "sing" | "dance" | "sleep" | "wake")`.

Other apps can send the same commands with adb, for example:

```bash
adb shell am startservice -n com.camryhu.launcher/com.camryhu.companion.CompanionService -a com.camryhu.companion.CMD --es cmd joke
```

## 6. Tuning (`CompanionConfig.kt`)

| Setting | Default | Notes |
|---|---|---|
| `nCtx` / `nThreads` / `useMmap` | 128 / 2 / false | `useMmap = true` lowers RSS (weights paged from flash) |
| `temperature` / `repeatPenalty` / `minP` / `topK` / `maxTokens` | 0.85 / 1.2 / 0.08 / 40 / 80 | |
| `batchSize` / `refillBelow` / `batchCooldownMs` | 8 / 4 / 90 s | |
| `unloadVoiceForBatch` | true | strict: voice and LLM never loaded together |
| `minFreeRamMb` | 220 | skips a batch when the system is short |
| `chatGapMs` / `attentionAfterMs` | 45–120 s / 2 min | how chatty it is |
| `quietHours` | 22:00–05:59 | fewer words, no songs or dances, naps |

## 7. RAM tips for a 512 MB-class budget

- **Let the separate `:llm` process do its job.** Don't load the LLM in the launcher process. The exit at the end of each batch is what guarantees the memory comes back.
- **Free RAM is checked before each batch.** If Android reports low memory, Pip skips the batch and uses its queue and built-in lines instead.
- **`onTrimMemory`** drops the prepared line, and at the critical level it also unloads the voice.
- **2 threads for llama.cpp and for the voice.** That keeps the UI smooth and the head unit cool. The worker thread also runs at background priority.
- **`useMmap = true`** is the next step if memory is still tight. Batches get a little slower, but the weights no longer count as resident memory.
- **On a 32-bit (armeabi-v7a) system,** everything uses a little less RAM, but speed roughly halves.
