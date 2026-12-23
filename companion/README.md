# companion.py: a tiny talking companion for 512 MB devices

> For the head unit itself, use the native Android version instead: **Car Buddy**, built into CamryHU.apk. See [ANDROID.md](ANDROID.md). This Python version is for a separate Linux board such as a Raspberry Pi.

One file, `companion.py`. A small local LLM writes gossip, jokes, micro-stories and attention calls in batches. Piper speaks them in a natural voice. A mood engine decides on its own when to chat, sing, dance, make cute noises or nap. It also streams `EVENT:` lines your 2D renderer can animate to.

## How the memory budget works

```
 ┌───────────── main process (~40–50 MB + voice ~100–150 MB when loaded) ─────────────┐
 │  mood ticks ─► scheduler ─► speak / sing / dance / clips ─► EVENT: lines to renderer │
 │        ▲                                                                            │
 │   line queue ◄─── 5–10 fresh lines ───┐                                             │
 └───────────────────────────────────────┼─────────────────────────────────────────────┘
                                         │ (pipe)
            short-lived child process: load SmolLM2-135M Q4 (~100 MB) → write batch → exit
```

- **The LLM only runs inside a child process.** When the child exits, the OS gets all of its memory back. Just deleting the model inside one long-running Python process doesn't reliably do that.
- **While the child runs, the voice is unloaded** (`unload_tts_during_generation=True`) and no speech is synthesised (`exclusive_models=True`). Pip keeps going with clips and animation, plus `THINKING` events.
- The peak is therefore about max(LLM child, voice) plus around 45 MB, never both models at once.

Measured in testing, with a stand-in model of the same size: parent around 40–47 MB, generator child about 97 MB.

## 1. Install

The commands below are for Debian / Raspberry Pi OS / Ubuntu on **64-bit ARM (aarch64) or x86-64**. On 32-bit armv7 there are no onnxruntime wheels, so use the Piper **binary** release and `--tts cli` (see the tips below).

```bash
sudo apt-get update
```

```bash
sudo apt-get install -y python3-venv python3-dev build-essential cmake alsa-utils libportaudio2
```

```bash
python3 -m venv ~/companion-venv
```

```bash
source ~/companion-venv/bin/activate
```

```bash
pip install --upgrade pip
```

```bash
pip install --no-cache-dir numpy piper-tts
```

`llama-cpp-python` compiles C++. On a 512 MB board, add temporary swap first (see the tips below) and build on one core:

```bash
CMAKE_BUILD_PARALLEL_LEVEL=1 pip install --no-cache-dir llama-cpp-python
```

Optional, only if you want PortAudio output instead of `aplay`:

```bash
pip install --no-cache-dir sounddevice
```

## 2. Download the models (about 170 MB in total)

```bash
mkdir -p models sounds
```

The LLM, SmolLM2-135M-Instruct at Q4_K_M (105 MB):

```bash
wget -O models/SmolLM2-135M-Instruct-Q4_K_M.gguf https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/SmolLM2-135M-Instruct-Q4_K_M.gguf
```

The voice, Piper en_US-amy-medium (63 MB plus its config):

```bash
wget -O models/en_US-amy-medium.onnx https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/medium/en_US-amy-medium.onnx
```

```bash
wget -O models/en_US-amy-medium.onnx.json https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/medium/en_US-amy-medium.onnx.json
```

Smaller or faster LLM files from the same repository: `SmolLM2-135M-Instruct-Q4_0.gguf` (92 MB; llama.cpp repacks Q4_0 for faster ARM inference) and `SmolLM2-135M-Instruct-IQ3_M.gguf` (90 MB).

## 3. Run

Check libraries, model files, audio and RAM:

```bash
python3 companion.py --check
```

Make the cute reaction clips (hehe, hmmm, ufff, wow, oh, yawn, yay, aww) with Piper. Run this once; they're pitched up a little:

```bash
python3 companion.py --make-clips
```

Write one batch of lines and print it, along with the child's peak RAM:

```bash
python3 companion.py --gen-test
```

Start the companion:

```bash
python3 companion.py
```

While it runs, type `pet`, `poke`, `feed`, `play`, `talk`, `joke`, `gossip`, `story`, `sing`, `dance`, `sleep`, `wake`, `status` or `quit`.

Your renderer can send the same commands as UDP JSON. For example, with `--listen-port 5006`, send `{"cmd": "pet"}` to 127.0.0.1:5006.

You can replace any clip in `sounds/` with your own 16-bit mono `.wav`. The file names are `hehe.wav`, `hmmm.wav`, `ufff.wav`, `wow.wav`, `oh.wav`, `yawn.wav`, `yay.wav` and `aww.wav`.

## 4. Hooking up your 2D renderer

Every event is printed as `EVENT:<NAME> {json}`. Add `--events-udp 127.0.0.1:5005` to also get `{"event": NAME, ...}` datagrams. To drive a renderer in the same process, subclass `AnimationBridge` and override `on_event()`.

| Event | Payload | Suggested animation |
|---|---|---|
| `IDLE` | – | idle loop / breathing |
| `MOOD` | mood, boredom, energy, affection | change idle set (happy, bored, sleepy, lonely, excited, calm) |
| `TALK_START` | text, kind, duration, frame_ms, mouth[] | talk state; drive the mouth from `mouth` (0–1 every 50 ms) |
| `TALK_END` | – | close mouth |
| `VOCAL` | clip | short reaction pose (giggle, ponder, sigh, gasp...) |
| `SING` / `SYLLABLE` / `SING_END` | duration, bpm / text, duration, freq | sing pose; open the mouth on each syllable |
| `DANCE` / `BEAT` / `DANCE_END` | bpm, beats, style / n | dance cycle; hit a pose on every beat |
| `HAPPY` `SAD` `SURPRISED` `LAUGH` | – | one-shot expressions |
| `ATTENTION` | – | wave, jump, knock on the screen |
| `SLEEP` / `WAKE` | – | nap loop / stretch |
| `THINKING` | – | the LLM is writing: thinking pose, ellipsis bubble |

## 5. How the lines stay fresh

1. **Seeds:** each prompt gets a random character, object, place, twist, tone and hook, for example "Tiny story: a nervous traffic cone loses a jar of pickles in the laundromat, and it ended in a dance-off". Seeds avoid the last 6 picks from each list.
2. **Sampler:** `temperature=0.85`, `repeat_penalty=1.2` (llama.cpp's name for repetition penalty), `min_p=0.08`, `top_k=40`, `max_tokens=90`, and a new random seed for every call.
3. **Filter:** lines are cleaned up (no "Sure! Here's a joke:", at most 2 sentences), then rejected and re-rolled with new seeds if they:
   - open with the same 3 words as one of the last 10 lines,
   - share more than 50% of their content words with one,
   - are too short, or
   - sound like an assistant.

   The filter runs inside the child, and again before speaking, against what was said meanwhile.
4. **Token budget:** with `n_ctx=128`, the prompt is about 30 tokens including the ChatML wrapper. The reply budget is cut automatically (`n_ctx - prompt - 2`) so it never overflows the context.

## 6. RAM-saving tips for a 512 MB device

- **Use a 64-bit OS** (aarch64) and a "Lite" or headless image. Stop desktop services. Expect about 300–350 MB free after boot.
- **Turn on zram** as a safety net. It compresses RAM, which is far better than swapping to an SD card: `sudo apt-get install -y zram-tools`, then set `PERCENT=50` in `/etc/default/zramswap`.
- **Use temporary swap only for building llama-cpp-python**, then remove it. Run these in order:

```bash
sudo fallocate -l 1G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
```

```bash
sudo swapoff /swapfile && sudo rm /swapfile
```

- **Limit threads** so each runtime doesn't allocate per-core buffers. Run with `OMP_NUM_THREADS=1 python3 companion.py --threads 2`.
- **`--mmap`:** by default the weights are read into RAM (`use_mmap=False`), which gives predictable speed. With `--mmap`, the kernel pages them in from disk and can drop them under pressure. That lowers the child's RSS but makes it slower on SD cards.
- **`--tts cli`:** runs the Piper binary once per line instead of keeping the ONNX voice in Python. It uses the least RAM, but each line starts about 0.5–1 s later. Get the binary from the Piper GitHub releases page. This is the way to go on armv7.
- **Keep `n_ctx=128` and `n_batch=32`:** the KV cache for 128 tokens on SmolLM2-135M is only about 3 MB. Even `--n-ctx 256` adds only about 3 MB more, if you want longer stories.
- **`--batch-size 5`** shortens each LLM visit (less time with the voice unloaded). 10 means fewer visits.
- **Audio:** `aplay` (alsa-utils) has the smallest footprint. Skip sounddevice/PortAudio unless you need it.
- **Avoid Kokoro-82M on 512 MB.** Even quantised, its ONNX runtime plus phonemiser typically sits around 250–400 MB, which leaves no room for the LLM. Piper medium voices are the right size.
- **Run it as a service** with a memory cap, so a runaway can't freeze the board. Add `MemoryMax=420M` under `[Service]` in its systemd unit.
- **`status`** prints the current RSS and whether a batch is being written. **`--gen-test`** shows the generator child's peak.

## 7. Files

```
companion.py     the whole program (config, seeds, filter, generator, TTS, audio, synth, events, mood, scheduler)
models/          GGUF model + Piper voice (.onnx and .onnx.json)
sounds/          reaction clips (made by --make-clips or your own)
```
