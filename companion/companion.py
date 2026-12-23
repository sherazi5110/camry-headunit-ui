#!/usr/bin/env python3
"""
companion.py - a tiny autonomous voice companion for 512 MB devices.

What it does
  * Talks on its own: gossip, jokes, micro-stories and attention calls written by a
    tiny local LLM (SmolLM2-135M-Instruct, Q4 GGUF) and spoken by Piper TTS.
  * Never holds the LLM and the voice in RAM at the same time if you don't want it to:
    lines are written in small batches by a short-lived child process. When the child
    exits, every byte it used goes back to the OS. The speaking loop runs from a queue.
  * Keeps every line fresh: Mad-Libs seeds go into each prompt, the sampler is tuned
    against repeats, and a filter re-rolls lines that open with the same 3 words or
    share too many words with the last 10.
  * Lives on its own: boredom, energy, affection and a mood tick over time and choose
    what it does next: ask for attention, chat, sing, dance, make cute noises, nap.
  * Tells your 2D renderer what to animate: one line per event on stdout
    ("EVENT:DANCE {...json...}") and/or JSON over UDP.

Run
  python3 companion.py                      # normal run
  python3 companion.py --check              # check libraries, models, audio, RAM
  python3 companion.py --make-clips         # make hehe/hmmm/ufff/wow/oh .wav clips with Piper
  python3 companion.py --gen-test           # write one batch of lines and print them
  python3 companion.py --no-llm             # run with the built-in lines only

Type while it runs (or send {"cmd": "..."} over UDP to --listen-port):
  pet  poke  feed  play  talk  joke  gossip  story  sing  dance  sleep  wake  status  quit

Only the standard library and numpy are needed for the core. llama-cpp-python, piper-tts
and sounddevice are optional at import time: each part degrades gracefully when missing.
"""

from __future__ import annotations

import argparse
import collections
import ctypes
import gc
import io
import json
import logging
import math
import multiprocessing as mp
import os
import queue
import random
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import wave
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Callable, Dict, List, Optional, Sequence, Tuple

try:
    import numpy as np
except ImportError:  # numpy is the one hard requirement
    print("numpy is required: pip install numpy", file=sys.stderr)
    raise

HERE = Path(__file__).resolve().parent
log = logging.getLogger("companion")


# =============================================================================
# 1. Configuration
# =============================================================================

@dataclass
class Config:
    # ---- files -------------------------------------------------------------
    llm_path: str = str(HERE / "models" / "SmolLM2-135M-Instruct-Q4_K_M.gguf")
    voice_path: str = str(HERE / "models" / "en_US-amy-medium.onnx")
    sounds_dir: str = str(HERE / "sounds")

    # ---- LLM (runs only inside the short-lived generator process) -----------
    n_ctx: int = 128                 # prompt + reply must fit; prompts are kept ~30 tokens
    n_threads: int = 2
    n_batch: int = 32                # small batch = small scratch buffers
    use_mmap: bool = False           # False = read weights into RAM (predictable). True = page in from disk (lower RSS)
    temperature: float = 0.85
    repetition_penalty: float = 1.2  # llama.cpp calls this repeat_penalty
    min_p: float = 0.08
    top_k: int = 40
    top_p: float = 1.0               # min_p does the trimming
    max_tokens: int = 90
    batch_size: int = 8              # lines written per LLM visit (5-10)
    max_rerolls: int = 3             # new seeds per line if the filter rejects it
    gen_timeout_s: float = 180.0
    refill_below: int = 3            # visit the LLM when fewer lines than this are queued
    gen_cooldown_s: float = 45.0     # rest between LLM visits

    # ---- memory policy -------------------------------------------------------
    exclusive_models: bool = True            # never synthesise speech while the LLM is loaded
    unload_tts_during_generation: bool = True  # also drop the voice from RAM while the LLM works

    # ---- TTS -----------------------------------------------------------------
    tts_backend: str = "python"      # "python" (piper-tts in this process), "cli" (piper binary per line), "none"
    piper_bin: str = "piper"
    length_scale: float = 1.0        # >1 slower, <1 faster
    noise_scale: float = 0.667       # expressiveness
    noise_w: float = 0.8             # rhythm variation
    sentence_silence: float = 0.12

    # ---- audio out -----------------------------------------------------------
    audio_backend: str = "auto"      # "auto", "sounddevice", "aplay", "none"
    volume: float = 0.9

    # ---- events to the renderer ---------------------------------------------
    events_stdout: bool = True
    events_udp: Optional[str] = None  # "127.0.0.1:5005"
    listen_port: int = 0              # UDP port for {"cmd": "pet"} from the renderer (0 = off)

    # ---- behaviour timing (seconds) -------------------------------------------
    tick_s: float = 1.0
    attention_after_s: float = 90.0
    chat_gap_s: Tuple[float, float] = (25.0, 60.0)
    sing_cooldown_s: float = 180.0
    dance_cooldown_s: float = 150.0
    noise_cooldown_s: float = 20.0
    attention_cooldown_s: float = 75.0

    # ---- misc ------------------------------------------------------------------
    use_llm: bool = True
    seed: Optional[int] = None


# =============================================================================
# 2. Small utilities
# =============================================================================

def rss_mb(pid: Optional[int] = None) -> float:
    """Resident memory of a process in MB (Linux), or -1."""
    try:
        with open(f"/proc/{pid or 'self'}/status") as f:
            for line in f:
                if line.startswith("VmRSS:"):
                    return int(line.split()[1]) / 1024.0
    except OSError:
        pass
    return -1.0


def trim_heap() -> None:
    """Hand freed heap pages back to the OS (glibc only; harmless elsewhere)."""
    gc.collect()
    try:
        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except Exception:
        pass


def pcm_to_float(pcm: np.ndarray) -> np.ndarray:
    return pcm.astype(np.float32) / 32768.0


def float_to_pcm(x: np.ndarray, volume: float = 1.0) -> np.ndarray:
    return (np.clip(x * volume, -1.0, 1.0) * 32767.0).astype(np.int16)


def pitch_up(pcm: np.ndarray, factor: float) -> np.ndarray:
    """Cheap 'cute' pitch shift by resampling (also shortens the clip)."""
    if factor == 1.0 or len(pcm) < 2:
        return pcm
    n = int(len(pcm) / factor)
    idx = np.linspace(0, len(pcm) - 1, n, dtype=np.float32)
    return np.interp(idx, np.arange(len(pcm), dtype=np.float32), pcm.astype(np.float32)).astype(np.int16)


def mouth_envelope(pcm: np.ndarray, sr: int, frame_ms: int = 50) -> List[float]:
    """Mouth openness 0..1 per frame, for lip-sync in the renderer."""
    hop = max(1, int(sr * frame_ms / 1000))
    if len(pcm) < hop:
        return [0.0]
    x = pcm_to_float(pcm[: len(pcm) // hop * hop]).reshape(-1, hop)
    rms = np.sqrt((x * x).mean(axis=1))
    peak = float(rms.max()) or 1.0
    return [round(float(v) / peak, 2) for v in rms]


def read_wav(path: Path) -> Tuple[np.ndarray, int]:
    with wave.open(str(path), "rb") as w:
        sr, ch, sw = w.getframerate(), w.getnchannels(), w.getsampwidth()
        raw = w.readframes(w.getnframes())
    if sw != 2:
        raise ValueError(f"{path}: only 16-bit WAV is supported")
    pcm = np.frombuffer(raw, dtype=np.int16)
    if ch > 1:
        pcm = pcm.reshape(-1, ch).mean(axis=1).astype(np.int16)
    return pcm, sr


def write_wav(path: Path, pcm: np.ndarray, sr: int) -> None:
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(sr)
        w.writeframes(pcm.astype(np.int16).tobytes())


# =============================================================================
# 3. Seeds and prompts (Mad-Libs style, so every line is about something new)
# =============================================================================

class SeedBank:
    CHARACTERS = [
        "a grumpy toaster", "the neighbour's cat", "a retired pirate", "a nervous traffic cone",
        "a penguin who jogs", "my left sock", "a wizard who sells insurance", "a sleepy dragon",
        "the moon", "a robot vacuum", "a goose with a briefcase", "a tiny dinosaur", "a polite crocodile",
        "a ghost who is afraid of the dark", "a cactus with a fringe", "a lighthouse keeper", "a shy volcano",
        "an overconfident pigeon", "a kettle with opinions", "a snail on roller skates",
    ]
    OBJECTS = [
        "a rubber duck", "a banana", "a trombone", "a slice of pizza", "a lost umbrella", "a disco ball",
        "a teacup", "a jar of pickles", "a paper crown", "a squeaky shoe", "a treasure map", "a birthday cake",
        "a single noodle", "a glitter pen", "a tiny hat", "a library card", "a jelly bean", "a kite",
    ]
    LOCATIONS = [
        "the fridge", "a bus stop", "the library", "a volcano", "the laundromat", "the car park",
        "the bathtub", "a spaceship", "the supermarket", "the beach", "a treehouse", "the post office",
        "a cloud", "the dentist", "a petrol station", "the zoo", "a sandcastle", "the roof",
    ]
    TWISTS = [
        "but it was all a dream", "and nobody noticed", "because of one sneeze", "then it rained spaghetti",
        "and the cat was in charge", "but it was a Tuesday", "and everyone clapped", "until a duck said no",
        "and it became famous", "but the map was upside down", "then the lights went out",
        "and it learned to whistle", "but it was secretly a robot", "and it ended in a dance-off",
    ]
    TONES = ["silly", "cheeky", "sweet", "dramatic", "mysterious", "cosy"]
    ATTENTION_HOOKS = [
        "a new trick", "a secret", "a funny noise", "a tiny dance", "a riddle", "a song idea",
        "a staring contest", "something shiny", "a game",
    ]

    def __init__(self, rng: random.Random):
        self.rng = rng
        self._recent: Dict[str, collections.deque] = collections.defaultdict(lambda: collections.deque(maxlen=6))

    def pick(self, name: str, pool: Sequence[str]) -> str:
        """Random choice that avoids the last few picks from the same pool."""
        recent = self._recent[name]
        options = [p for p in pool if p not in recent] or list(pool)
        choice = self.rng.choice(options)
        recent.append(choice)
        return choice

    def seeds(self) -> Dict[str, str]:
        return {
            "char": self.pick("char", self.CHARACTERS),
            "obj": self.pick("obj", self.OBJECTS),
            "loc": self.pick("loc", self.LOCATIONS),
            "twist": self.pick("twist", self.TWISTS),
            "tone": self.pick("tone", self.TONES),
            "hook": self.pick("hook", self.ATTENTION_HOOKS),
        }


class PromptFactory:
    """Short prompts: n_ctx=128 leaves ~35 tokens for the prompt after a 90-token reply."""

    TEMPLATES = {
        "joke": [
            "Tell one short {tone} joke about {char} and {obj}.",
            "One-line joke: {char} walks into {loc} with {obj}.",
        ],
        "gossip": [
            "Share {tone} gossip: {char} at {loc} with {obj}, {twist}.",
            "Whisper silly gossip about {char} and {obj}, {twist}.",
        ],
        "story": [
            "Two-sentence {tone} story: {char} finds {obj} at {loc}, {twist}.",
            "Tiny story: {char} loses {obj} in {loc}, {twist}.",
        ],
        "attention": [
            "Playfully ask your friend to come see {hook}. One line.",
            "Cutely call your friend over for {hook}. One sentence.",
        ],
    }

    CHATML = "<|im_start|>user\n{msg}<|im_end|>\n<|im_start|>assistant\n"

    def __init__(self, seeds: SeedBank, rng: random.Random):
        self.seeds, self.rng = seeds, rng

    def make(self, kind: str) -> Tuple[str, Dict[str, str]]:
        s = self.seeds.seeds()
        msg = self.rng.choice(self.TEMPLATES[kind]).format(**s)
        return self.CHATML.format(msg=msg), s

    def shorter(self, kind: str) -> Tuple[str, Dict[str, str]]:
        """A fallback prompt without the twist, for when the token budget is tight."""
        s = self.seeds.seeds()
        msg = {"joke": "Tell a short joke about {char}.", "gossip": "Silly gossip about {char}.",
               "story": "Tiny story about {char} and {obj}.", "attention": "Call your friend to play."}[kind].format(**s)
        return self.CHATML.format(msg=msg), s


# =============================================================================
# 4. Anti-repetition: clean-up, opening filter, overlap filter
# =============================================================================

_WORD = re.compile(r"[a-z']+")
_PREAMBLE = re.compile(r"^(sure|okay|ok|here'?s|here is|alright|of course)[^a-z]{0,3}(a |an |one |your )?"
                       r"(short |silly |funny |tiny |little )?(joke|story|gossip|line)?[:!.,\-\s]*", re.I)


def clean_line(text: str, max_chars: int = 230) -> str:
    t = text.replace("\n", " ").strip()
    t = re.sub(r"<\|.*?\|>", "", t)
    for _ in range(3):  # "Sure! Here's a joke:" has two openers
        t = _PREAMBLE.sub("", t).strip()
    t = t.strip(" \"'*-")
    t = re.sub(r"\s+", " ", t)
    # keep at most two sentences
    parts = re.split(r"(?<=[.!?])\s+", t)
    t = " ".join(parts[:2]).strip()
    if len(t) > max_chars:
        t = t[:max_chars].rsplit(" ", 1)[0].rstrip(",;:") + "..."
    if t and t[-1] not in ".!?…":
        t += "."
    return t


class RepetitionGuard:
    """Blocks lines that open like a recent one or share too many words with it."""

    STOP = set("a an the and or but of to in on at is it was i you he she they we my your for with this that".split())

    def __init__(self, history: int = 10, opening_words: int = 3, max_overlap: float = 0.5):
        self.recent: collections.deque = collections.deque(maxlen=history)
        self.opening_words, self.max_overlap = opening_words, max_overlap

    @staticmethod
    def words(text: str) -> List[str]:
        return _WORD.findall(text.lower())

    def opening(self, text: str) -> Tuple[str, ...]:
        return tuple(self.words(text)[: self.opening_words])

    def content(self, text: str) -> set:
        return {w for w in self.words(text) if w not in self.STOP and len(w) > 2}

    def reason_rejected(self, text: str) -> Optional[str]:
        w = self.words(text)
        if len(w) < 5:
            return "too short"
        if any(bad in text.lower() for bad in ("assistant", "as an ai", "i cannot", "i can't", "language model")):
            return "assistant talk"
        op, cs = self.opening(text), self.content(text)
        for old in self.recent:
            if len(op) == self.opening_words and op == self.opening(old):
                return "same opening"
            oc = self.content(old)
            if cs and oc and len(cs & oc) / max(1, min(len(cs), len(oc))) > self.max_overlap:
                return "too similar"
        return None

    def is_fresh(self, text: str) -> bool:
        return self.reason_rejected(text) is None

    def add(self, text: str) -> None:
        self.recent.append(text)


# =============================================================================
# 5. Batch generation in a short-lived child process (the LLM never lives long)
# =============================================================================

def _generate_batch_worker(cfg_dict: dict, kinds: List[str], recent: List[str], seed: int, conn) -> None:
    """Runs in a separate process: load the LLM, write lines, send them back, exit."""
    out: List[Tuple[str, str]] = []
    stats = {"rejected": 0, "error": None, "rss_mb": -1.0}
    try:
        from llama_cpp import Llama  # imported here so the parent never pays for it

        cfg = Config(**cfg_dict)
        rng = random.Random(seed)
        prompts = PromptFactory(SeedBank(rng), rng)
        guard = RepetitionGuard()
        for r in recent[-10:]:
            guard.add(r)

        llm = Llama(model_path=cfg.llm_path, n_ctx=cfg.n_ctx, n_threads=cfg.n_threads, n_batch=cfg.n_batch,
                    use_mmap=cfg.use_mmap, use_mlock=False, n_gpu_layers=0, verbose=False)
        stats["rss_mb"] = rss_mb()

        def complete(prompt: str, max_tokens: int) -> str:
            kw = dict(max_tokens=max_tokens, temperature=cfg.temperature, top_p=cfg.top_p, top_k=cfg.top_k,
                      repeat_penalty=cfg.repetition_penalty, min_p=cfg.min_p, seed=rng.randrange(1 << 30),
                      stop=["<|im_end|>", "<|im_start|>", "\n\n"])
            try:
                res = llm.create_completion(prompt, **kw)
            except TypeError:  # older llama-cpp-python without min_p / seed
                kw.pop("min_p", None)
                kw.pop("seed", None)
                res = llm.create_completion(prompt, **kw)
            return res["choices"][0]["text"]

        for kind in kinds:
            for attempt in range(cfg.max_rerolls + 1):
                prompt, _ = prompts.make(kind)
                n_prompt = len(llm.tokenize(prompt.encode("utf-8"), add_bos=True, special=True))
                budget = min(cfg.max_tokens, cfg.n_ctx - n_prompt - 2)
                if budget < 24:
                    prompt, _ = prompts.shorter(kind)
                    n_prompt = len(llm.tokenize(prompt.encode("utf-8"), add_bos=True, special=True))
                    budget = min(cfg.max_tokens, cfg.n_ctx - n_prompt - 2)
                if budget < 12:
                    break
                line = clean_line(complete(prompt, budget))
                why = guard.reason_rejected(line)
                if why is None:
                    guard.add(line)
                    out.append((kind, line))
                    break
                stats["rejected"] += 1
            llm.reset()
        stats["rss_mb"] = max(stats["rss_mb"], rss_mb())
        del llm
    except Exception as e:  # report, don't crash the parent
        stats["error"] = f"{type(e).__name__}: {e}"
    try:
        conn.send((out, stats))
    finally:
        conn.close()


class LineQueue:
    """Thread-safe queue of ready-to-speak lines, by kind."""

    def __init__(self):
        self._lock = threading.Lock()
        self._items: collections.deque = collections.deque()

    def put_many(self, items: Sequence[Tuple[str, str]]) -> None:
        with self._lock:
            self._items.extend(items)

    def take(self, kinds: Sequence[str]) -> Optional[Tuple[str, str]]:
        with self._lock:
            for i, (k, t) in enumerate(self._items):
                if k in kinds:
                    del self._items[i]
                    return k, t
        return None

    def count(self, kind: Optional[str] = None) -> int:
        with self._lock:
            return sum(1 for k, _ in self._items if kind is None or k == kind)

    def texts(self) -> List[str]:
        with self._lock:
            return [t for _, t in self._items]


class LineGenerator(threading.Thread):
    """Keeps the queue topped up by visiting the LLM in a child process now and then."""

    KINDS = ("joke", "gossip", "story", "attention")

    def __init__(self, cfg: Config, lines: LineQueue, spoken: RepetitionGuard, heavy_lock: threading.Lock,
                 on_start: Callable[[], None], on_end: Callable[[], None]):
        super().__init__(daemon=True, name="line-generator")
        self.cfg, self.lines, self.spoken = cfg, lines, spoken
        self.heavy_lock, self.on_start, self.on_end = heavy_lock, on_start, on_end
        self.active = threading.Event()
        self.stop_flag = threading.Event()
        self.wake = threading.Event()
        self.last_run = 0.0
        self.ctx = mp.get_context("spawn")  # fresh interpreter: nothing inherited, everything freed on exit

    def plan(self) -> List[str]:
        """What to write: top up the emptiest kinds first, then mix."""
        n = self.cfg.batch_size
        need = sorted(self.KINDS, key=lambda k: self.lines.count(k))
        kinds = [need[i % len(need)] for i in range(n)]
        random.shuffle(kinds)
        return kinds

    def run_batch(self) -> int:
        kinds = self.plan()
        recent = list(self.spoken.recent) + self.lines.texts()
        parent, child = self.ctx.Pipe(duplex=False)
        with self.heavy_lock if self.cfg.exclusive_models else _nullcontext():
            self.active.set()
            self.on_start()
            t0 = time.time()
            proc = self.ctx.Process(target=_generate_batch_worker, daemon=True,
                                    args=(asdict(self.cfg), kinds, recent, random.randrange(1 << 30), child))
            proc.start()
            child.close()
            got: List[Tuple[str, str]] = []
            stats: dict = {}
            try:
                if parent.poll(self.cfg.gen_timeout_s):
                    got, stats = parent.recv()
                else:
                    log.warning("generator timed out; killing it")
            except EOFError:
                log.warning("generator exited without answering")
            proc.join(5)
            if proc.is_alive():
                proc.kill()
                proc.join(2)
            self.active.clear()
            self.on_end()
        if stats.get("error"):
            log.warning("generator error: %s", stats["error"])
        # Re-check against what was spoken while the child worked.
        fresh = [(k, t) for k, t in got if self.spoken.is_fresh(t)]
        self.lines.put_many(fresh)
        log.info("LLM batch: %d new lines (%d rejected by the filter) in %.1fs, child RSS %.0f MB",
                 len(fresh), stats.get("rejected", 0) + len(got) - len(fresh), time.time() - t0, stats.get("rss_mb", -1))
        self.last_run = time.time()
        return len(fresh)

    def run(self) -> None:
        if not Path(self.cfg.llm_path).exists():
            log.warning("LLM model not found at %s - using built-in lines only", self.cfg.llm_path)
            return
        while not self.stop_flag.is_set():
            low = self.lines.count() < self.cfg.refill_below
            rested = time.time() - self.last_run > self.cfg.gen_cooldown_s
            if low and rested:
                try:
                    self.run_batch()
                except Exception as e:
                    log.exception("batch failed: %s", e)
                    self.last_run = time.time()
            self.wake.wait(5.0)
            self.wake.clear()


class _nullcontext:
    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


# Built-in lines: used before the first batch arrives, or with --no-llm.
FALLBACK_LINES = {
    "joke": [
        "Why did the toaster go to school? It wanted to be a little more well-bread.",
        "I told a joke to the fridge. It gave me the cold shoulder.",
        "What do robots eat for a snack? Microchips, of course!",
        "Why was the broom late? It over-swept.",
        "I tried to catch fog yesterday. I mist.",
    ],
    "gossip": [
        "Psst, the moon has been staring at the sea all night. Something's going on there.",
        "Rumour says the kettle and the toaster are no longer on speaking terms.",
        "Don't tell anyone, but the houseplant has been leaning towards the window again.",
        "I heard the pigeons are planning a very serious meeting about crumbs.",
    ],
    "story": [
        "A tiny snail wanted to see the sea. Three summers later, it waved at the waves and said, worth it.",
        "Once a cloud forgot how to rain. So it giggled instead, and everyone got sunshine.",
        "A lost sock found a new friend in the dryer. They spun happily ever after.",
    ],
    "attention": [
        "Hey! Hey you! Come here, I have something very important to show you.",
        "Psst, are you there? I'm bored and I've been practising a new face.",
        "Helloooo? I'll do a little dance if you come and say hi.",
        "I've been waiting sooo long. Come play with me?",
    ],
}


# =============================================================================
# 6. Audio out, TTS, reaction clips, singing, dance beats
# =============================================================================

class AudioOut:
    """Plays int16 mono audio through sounddevice, aplay, or nowhere (just waits)."""

    def __init__(self, backend: str = "auto", volume: float = 1.0):
        self.volume = volume
        self.sd = None
        self.proc: Optional[subprocess.Popen] = None
        self.backend = self._choose(backend)
        log.info("audio backend: %s", self.backend)

    def _choose(self, want: str) -> str:
        if want in ("auto", "sounddevice"):
            try:
                import sounddevice as sd  # needs libportaudio2
                sd.query_devices()
                self.sd = sd
                return "sounddevice"
            except Exception:
                if want == "sounddevice":
                    log.warning("sounddevice not usable, falling back")
        if want in ("auto", "aplay", "sounddevice") and shutil.which("aplay"):
            return "aplay"
        return "none"

    def play(self, pcm: np.ndarray, sr: int, block: bool = True) -> Optional[threading.Thread]:
        if self.volume != 1.0:
            pcm = float_to_pcm(pcm_to_float(pcm), self.volume)
        if not block:
            t = threading.Thread(target=self.play, args=(pcm, sr, True), daemon=True)
            t.start()
            return t
        dur = len(pcm) / float(sr)
        if self.backend == "sounddevice":
            self.sd.play(pcm, sr)
            self.sd.wait()
        elif self.backend == "aplay":
            self.proc = subprocess.Popen(["aplay", "-q", "-t", "raw", "-f", "S16_LE", "-c", "1", "-r", str(sr)],
                                         stdin=subprocess.PIPE, stderr=subprocess.DEVNULL)
            try:
                self.proc.stdin.write(pcm.tobytes())
                self.proc.stdin.close()
                self.proc.wait(timeout=dur + 5)
            except Exception:
                self.proc.kill()
            self.proc = None
        else:
            time.sleep(dur)
        return None

    def play_wav(self, path: Path, block: bool = True) -> Optional[threading.Thread]:
        pcm, sr = read_wav(path)
        return self.play(pcm, sr, block)

    def stop(self) -> None:
        if self.backend == "sounddevice" and self.sd:
            self.sd.stop()
        if self.proc:
            self.proc.kill()


class PiperTTS:
    """Piper voice with load/unload so it can step aside while the LLM works.

    Works with piper-tts 1.2 (synthesize_stream_raw), 1.3+ (synthesize -> AudioChunk) and the
    renamed 'piper_tts' package. backend="cli" runs the piper binary per line instead, so the
    ONNX model is never resident in this process at all (slower start per line, least RAM).
    """

    def __init__(self, cfg: Config):
        self.cfg = cfg
        self.voice = None
        self.mod = None
        self.lock = threading.Lock()
        self.sr = self._sample_rate_from_json()

    def _sample_rate_from_json(self) -> int:
        try:
            with open(self.cfg.voice_path + ".json") as f:
                return int(json.load(f)["audio"]["sample_rate"])
        except Exception:
            return 22050

    @property
    def available(self) -> bool:
        if self.cfg.tts_backend == "none" or not Path(self.cfg.voice_path).exists():
            return False
        if self.cfg.tts_backend == "cli":
            return shutil.which(self.cfg.piper_bin) is not None
        return True

    def load(self) -> bool:
        if self.cfg.tts_backend != "python" or self.voice is not None:
            return self.voice is not None or self.cfg.tts_backend == "cli"
        try:
            try:
                import piper_tts as mod  # piper-tts >= 1.4
            except ImportError:
                import piper as mod  # piper-tts 1.2 / 1.3
            self.mod = mod
            self.voice = mod.PiperVoice.load(self.cfg.voice_path)
            self.sr = int(self.voice.config.sample_rate)
            log.info("voice loaded (RSS %.0f MB)", rss_mb())
            return True
        except Exception as e:
            log.warning("could not load Piper voice: %s", e)
            self.voice = None
            return False

    def unload(self) -> None:
        with self.lock:
            if self.voice is not None:
                self.voice = None
                trim_heap()
                log.info("voice unloaded (RSS %.0f MB)", rss_mb())

    def synth(self, text: str) -> Optional[Tuple[np.ndarray, int]]:
        if not self.available:
            return None
        with self.lock:
            if self.cfg.tts_backend == "cli":
                return self._synth_cli(text)
            if self.voice is None and not self.load():
                return None
            return self._synth_python(text)

    def _synth_python(self, text: str) -> Optional[Tuple[np.ndarray, int]]:
        v, c = self.voice, self.cfg
        # piper-tts >= 1.3
        SynthesisConfig = getattr(self.mod, "SynthesisConfig", None)
        if SynthesisConfig is not None:
            try:
                fields = getattr(SynthesisConfig, "__dataclass_fields__", {})
                kw = dict(length_scale=c.length_scale, noise_scale=c.noise_scale, noise_w_scale=c.noise_w)
                if "sentence_silence" in fields:
                    kw["sentence_silence"] = c.sentence_silence
                chunks = list(v.synthesize(text, syn_config=SynthesisConfig(**kw)))
                if not chunks:
                    return None
                pcm = np.concatenate([np.frombuffer(ch.audio_int16_bytes, dtype=np.int16) for ch in chunks])
                return pcm, int(chunks[0].sample_rate)
            except TypeError:
                pass
        # piper-tts 1.2
        if hasattr(v, "synthesize_stream_raw"):
            raw = b"".join(v.synthesize_stream_raw(text, length_scale=c.length_scale, noise_scale=c.noise_scale,
                                                    noise_w=c.noise_w, sentence_silence=c.sentence_silence))
            return np.frombuffer(raw, dtype=np.int16), self.sr
        # last resort: in-memory WAV
        buf = io.BytesIO()
        with wave.open(buf, "wb") as w:
            v.synthesize(text, w)
        buf.seek(0)
        with wave.open(buf, "rb") as r:
            return np.frombuffer(r.readframes(r.getnframes()), dtype=np.int16), r.getframerate()

    def _synth_cli(self, text: str) -> Optional[Tuple[np.ndarray, int]]:
        c = self.cfg
        cmd = [c.piper_bin, "--model", c.voice_path, "--output_raw", "--length_scale", str(c.length_scale),
               "--noise_scale", str(c.noise_scale), "--noise_w", str(c.noise_w),
               "--sentence_silence", str(c.sentence_silence)]
        try:
            res = subprocess.run(cmd, input=text.encode("utf-8"), capture_output=True, timeout=60)
            if res.returncode != 0 or not res.stdout:
                log.warning("piper cli failed: %s", res.stderr.decode(errors="ignore")[-200:])
                return None
            return np.frombuffer(res.stdout, dtype=np.int16), self.sr
        except Exception as e:
            log.warning("piper cli error: %s", e)
            return None


class Reactions:
    """Short non-verbal clips (hehe, hmmm, ufff, wow, oh?) read from disk each time: no resident RAM."""

    CLIPS = {
        "hehe": "hehe.wav", "hmmm": "hmmm.wav", "ufff": "ufff.wav", "wow": "wow.wav", "oh": "oh.wav",
        "yawn": "yawn.wav", "yay": "yay.wav", "aww": "aww.wav",
    }
    # Words Piper says for --make-clips, and how much to pitch them up for cuteness.
    SAY = {
        "hehe": ("Hehe! Hehehe!", 1.18), "hmmm": ("Hmmmmm...", 1.08), "ufff": ("Ufff.", 1.1), "wow": ("Wooow!", 1.15),
        "oh": ("Oh?", 1.15), "yawn": ("Haaaaah... mmm.", 1.0), "yay": ("Yaaay!", 1.2), "aww": ("Awww.", 1.12),
    }

    def __init__(self, cfg: Config, audio: AudioOut):
        self.dir = Path(cfg.sounds_dir)
        self.audio = audio

    def has(self, name: str) -> bool:
        return (self.dir / self.CLIPS.get(name, name + ".wav")).exists()

    def play(self, name: str, block: bool = True) -> float:
        """Plays a clip; returns its length in seconds (0 if missing)."""
        path = self.dir / self.CLIPS.get(name, name + ".wav")
        if not path.exists():
            return 0.0
        try:
            pcm, sr = read_wav(path)
        except Exception as e:
            log.warning("bad clip %s: %s", path, e)
            return 0.0
        self.audio.play(pcm, sr, block)
        return len(pcm) / float(sr)

    def make_all(self, tts: PiperTTS) -> None:
        self.dir.mkdir(parents=True, exist_ok=True)
        for name, (text, factor) in self.SAY.items():
            out = tts.synth(text)
            if not out:
                print(f"  {name}: TTS unavailable")
                continue
            pcm, sr = out
            write_wav(self.dir / self.CLIPS[name], pitch_up(pcm, factor), sr)
            print(f"  wrote {self.dir / self.CLIPS[name]}")


class Synth:
    """Tiny numpy synthesiser for songs, chimes and dance beats (22.05 kHz mono)."""

    SR = 22050
    SCALES = {"major_pent": [0, 2, 4, 7, 9], "minor_pent": [0, 3, 5, 7, 10], "major": [0, 2, 4, 5, 7, 9, 11]}
    SYLLABLES = ["la", "da", "doo", "bee", "na", "ooh", "ba", "dee", "lu", "pa"]

    def __init__(self, rng: random.Random):
        self.rng = rng

    def tone(self, freq: float, dur: float, vib: float = 0.006) -> np.ndarray:
        n = int(self.SR * dur)
        t = np.arange(n, dtype=np.float32) / self.SR
        f = freq * (1 + vib * np.sin(2 * np.pi * 5.5 * t))
        ph = 2 * np.pi * np.cumsum(f) / self.SR
        x = np.sin(ph) + 0.35 * np.sin(2 * ph) + 0.12 * np.sin(3 * ph)
        a, r = min(int(0.02 * self.SR), n // 4), min(int(0.12 * self.SR), n // 2)
        env = np.ones(n, dtype=np.float32)
        env[:a] = np.linspace(0, 1, a, dtype=np.float32)
        env[n - r:] *= np.linspace(1, 0, r, dtype=np.float32)
        return (x * env * 0.3).astype(np.float32)

    def song(self, notes: int = 10, bpm: int = 110) -> Tuple[np.ndarray, List[Tuple[float, float, str, float]]]:
        """A short tune from a repeating motif. Returns audio and (start, length, syllable, freq) per note."""
        scale = self.SCALES[self.rng.choice(list(self.SCALES))]
        root = self.rng.choice([440.0, 494.0, 523.0, 587.0])
        beat = 60.0 / bpm
        motif = [self.rng.randrange(len(scale)) for _ in range(4)]
        steps = (motif + [m + self.rng.choice([-1, 0, 1, 2]) for m in motif] + motif)[:notes]
        timeline, chunks, t = [], [], 0.0
        for i, st in enumerate(steps):
            octv, deg = divmod(st, len(scale))
            freq = root * 2 ** ((scale[deg] + 12 * octv) / 12.0)
            dur = beat * self.rng.choice([0.5, 0.5, 1.0, 1.0, 1.5]) if i < len(steps) - 1 else beat * 2
            chunks.append(self.tone(freq, dur))
            timeline.append((t, dur, self.rng.choice(self.SYLLABLES), freq))
            t += dur
        return float_to_pcm(np.concatenate(chunks)), timeline

    def chime(self) -> np.ndarray:
        return float_to_pcm(np.concatenate([self.tone(f, 0.12, 0) for f in (1046.5, 1318.5, 1568.0)]))

    def beat(self, bpm: int, bars: int = 4) -> Tuple[np.ndarray, float]:
        """Kick on 1 and 3, clap on 2 and 4, little hi-hats. Returns audio and seconds per beat."""
        spb = 60.0 / bpm
        n = int(self.SR * spb * 4 * bars)
        out = np.zeros(n, dtype=np.float32)
        kn = int(0.18 * self.SR)
        kt = np.arange(kn, dtype=np.float32) / self.SR
        kick = np.sin(2 * np.pi * (50 + 120 * np.exp(-kt * 30)) * kt) * np.exp(-kt * 18)
        hn = int(0.04 * self.SR)
        noise = np.random.default_rng(self.rng.randrange(1 << 30)).uniform(-1, 1, int(0.12 * self.SR)).astype(np.float32)
        clap = noise * np.exp(-np.arange(len(noise), dtype=np.float32) / self.SR * 30)
        hat = noise[:hn] * np.exp(-np.arange(hn, dtype=np.float32) / self.SR * 120) * 0.3
        for b in range(bars * 4):
            s = int(b * spb * self.SR)
            snd = kick if b % 2 == 0 else clap * 0.5
            out[s:s + len(snd)] += snd[: max(0, n - s)]
            h = s + int(spb * self.SR / 2)
            out[h:h + hn] += hat[: max(0, n - h)]
        return float_to_pcm(out * 0.6), spb


# =============================================================================
# 7. Events for the 2D renderer
# =============================================================================

class AnimationBridge:
    """
    Every event is one line on stdout:  EVENT:<NAME> {"json": "payload"}
    and/or a JSON datagram {"event": NAME, ...} to --events-udp host:port.

    Events and payloads (hook your sprite/skeletal states to these):
      IDLE {}                                   back to idle loop
      MOOD {"mood", "boredom", "energy", "affection"}
      TALK_START {"text", "kind", "duration", "frame_ms", "mouth": [0..1 per frame]}
      TALK_END {}
      VOCAL {"clip"}                            hehe / hmmm / ufff / wow / oh ...
      SING {"duration", "bpm"}   SYLLABLE {"text", "duration", "freq"}   SING_END {}
      DANCE {"bpm", "beats", "style"}   BEAT {"n"}   DANCE_END {}
      HAPPY {} SAD {} SURPRISED {} LAUGH {}     one-shot reactions
      ATTENTION {}                              wave / jump to get noticed
      SLEEP {}  WAKE {}  THINKING {}             THINKING = the LLM is writing (show a 'busy' pose)
    """

    def __init__(self, cfg: Config):
        self.stdout = cfg.events_stdout
        self.sock = None
        self.addr = None
        if cfg.events_udp:
            host, port = cfg.events_udp.rsplit(":", 1)
            self.addr = (host, int(port))
            self.sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self._lock = threading.Lock()

    def emit(self, name: str, **payload) -> None:
        with self._lock:
            if self.stdout:
                sys.stdout.write(f"EVENT:{name} {json.dumps(payload, separators=(',', ':'))}\n")
                sys.stdout.flush()
            if self.sock:
                try:
                    self.sock.sendto(json.dumps(dict(event=name, **payload)).encode(), self.addr)
                except OSError:
                    pass
        self.on_event(name, payload)

    # ---- placeholder hook: override or monkey-patch to drive your renderer in-process ----
    def on_event(self, name: str, payload: dict) -> None:
        """e.g. renderer.set_state(name.lower(), **payload)"""
        pass


# =============================================================================
# 8. Mood state machine
# =============================================================================

class MoodState:
    """Internal drives that tick without any input. All values 0..100."""

    def __init__(self):
        self.boredom = 20.0
        self.energy = 80.0
        self.affection = 60.0
        self.current_mood = "calm"
        self.sleeping = False
        self.last_user = time.time()

    @staticmethod
    def _c(v: float) -> float:
        return max(0.0, min(100.0, v))

    def tick(self, dt: float) -> None:
        idle = time.time() - self.last_user
        if self.sleeping:
            self.energy = self._c(self.energy + 1.2 * dt)   # recharge while napping
            self.boredom = self._c(self.boredom - 0.3 * dt)
        else:
            self.boredom = self._c(self.boredom + (0.35 if idle > 30 else 0.1) * dt)
            self.energy = self._c(self.energy - 0.05 * dt)
            self.affection = self._c(self.affection - (0.04 if idle > 120 else 0.01) * dt)
        self.current_mood = self.derive()

    def derive(self) -> str:
        if self.sleeping or self.energy < 20:
            return "sleepy"
        if self.boredom > 75:
            return "bored"
        if self.affection < 25:
            return "lonely"
        if self.energy > 70 and self.affection > 60 and self.boredom < 50:
            return "excited"
        if self.affection > 50:
            return "happy"
        return "calm"

    # ---- effects of actions and of the user --------------------------------------
    def did(self, action: str) -> None:
        eff = {"chat": (-25, -3, 0), "sing": (-30, -6, 2), "dance": (-35, -12, 2), "noise": (-5, 0, 0),
               "attention": (-8, -1, 0)}.get(action, (0, 0, 0))
        self.boredom, self.energy, self.affection = (self._c(self.boredom + eff[0]), self._c(self.energy + eff[1]),
                                                     self._c(self.affection + eff[2]))

    def user(self, kind: str) -> None:
        self.last_user = time.time()
        eff = {"pet": (-15, 2, 12), "poke": (-10, 4, -2), "feed": (-5, 25, 8), "play": (-30, -8, 10),
               "talk": (-20, 1, 6)}.get(kind, (-10, 0, 3))
        self.boredom, self.energy, self.affection = (self._c(self.boredom + eff[0]), self._c(self.energy + eff[1]),
                                                     self._c(self.affection + eff[2]))
        self.current_mood = self.derive()

    def snapshot(self) -> dict:
        return {"mood": self.current_mood, "boredom": round(self.boredom), "energy": round(self.energy),
                "affection": round(self.affection)}


# =============================================================================
# 9. The companion: scheduler + actions
# =============================================================================

class Companion:
    def __init__(self, cfg: Config):
        self.cfg = cfg
        self.rng = random.Random(cfg.seed)
        self.events = AnimationBridge(cfg)
        self.audio = AudioOut(cfg.audio_backend, cfg.volume)
        self.tts = PiperTTS(cfg)
        self.reactions = Reactions(cfg, self.audio)
        self.synth = Synth(self.rng)
        self.mood = MoodState()
        self.lines = LineQueue()
        self.spoken = RepetitionGuard(history=10)
        self.heavy_lock = threading.Lock()   # LLM batch vs speech synthesis
        self.busy = threading.Lock()         # one action at a time
        self.commands: "queue.Queue[str]" = queue.Queue()
        self.stop = threading.Event()
        self.next_chat = time.time() + self.rng.uniform(8, 15)
        self.last = collections.defaultdict(float)
        self.fallback = {k: list(v) for k, v in FALLBACK_LINES.items()}
        for v in self.fallback.values():
            self.rng.shuffle(v)
        self.gen: Optional[LineGenerator] = None
        if cfg.use_llm:
            self.gen = LineGenerator(cfg, self.lines, self.spoken, self.heavy_lock,
                                     on_start=self._gen_start, on_end=self._gen_end)

    # ---- generator hooks ---------------------------------------------------------
    def _gen_start(self) -> None:
        if self.cfg.unload_tts_during_generation:
            self.tts.unload()
        self.events.emit("THINKING")

    def _gen_end(self) -> None:
        trim_heap()
        self.events.emit("IDLE")

    @property
    def generating(self) -> bool:
        return bool(self.gen and self.gen.active.is_set())

    # ---- getting a line ------------------------------------------------------------
    def get_line(self, kinds: Sequence[str]) -> Tuple[str, str]:
        got = self.lines.take(kinds)
        if self.gen:
            self.gen.wake.set()
        if got:
            return got
        kind = self.rng.choice(list(kinds))
        pool = self.fallback[kind]
        for _ in range(len(pool)):
            t = pool.pop(0)
            pool.append(t)
            if self.spoken.is_fresh(t):
                return kind, t
        return kind, pool[0]

    # ---- speaking --------------------------------------------------------------------
    def speak(self, text: str, kind: str = "chat", pre: Optional[str] = None, post: Optional[str] = None,
              anim: Optional[str] = None) -> None:
        """Optional clip, talk animation with lip-sync envelope, the line, optional clip, idle."""
        if pre:
            self.vocal(pre)
        # Respect the memory policy: don't synthesise while the LLM child is loaded.
        if self.cfg.exclusive_models and not self.heavy_lock.acquire(timeout=0.1):
            # The LLM is busy: say it with body language and a clip instead, try the words later.
            self.events.emit("THINKING")
            self.vocal(self.rng.choice(["hmmm", "oh"]))
            self.lines.put_many([(kind, text)])
            return
        try:
            out = self.tts.synth(text)
        finally:
            if self.cfg.exclusive_models:
                self.heavy_lock.release()
        if anim:
            self.events.emit(anim)
        self.spoken.add(text)
        if out is None:
            dur = max(1.5, len(text.split()) * 0.33)
            self.events.emit("TALK_START", text=text, kind=kind, duration=round(dur, 2), frame_ms=0, mouth=[])
            print(f"[{kind}] {text}", file=sys.stderr)
            time.sleep(dur)
        else:
            pcm, sr = out
            self.events.emit("TALK_START", text=text, kind=kind, duration=round(len(pcm) / sr, 2), frame_ms=50,
                             mouth=mouth_envelope(pcm, sr, 50))
            self.audio.play(pcm, sr, block=True)
        self.events.emit("TALK_END")
        if post:
            self.vocal(post)
        self.events.emit("IDLE")

    def vocal(self, clip: str) -> None:
        self.events.emit("VOCAL", clip=clip)
        if not self.reactions.play(clip):
            time.sleep(0.4)  # missing clip: keep the animation timing anyway

    # ---- actions ---------------------------------------------------------------------
    def act_attention(self) -> None:
        self.events.emit("ATTENTION")
        _, t = self.get_line(["attention"])
        self.speak(t, "attention", pre=self.rng.choice(["oh", "hmmm", None]))
        self.mood.did("attention")
        self.last["attention"] = time.time()

    def act_chat(self, kind: Optional[str] = None) -> None:
        m = self.mood.current_mood
        weights = {"joke": 3, "gossip": 2, "story": 2}
        if m == "excited":
            weights["joke"] += 2
        if m in ("calm", "sleepy"):
            weights["story"] += 2
        if m == "bored":
            weights["gossip"] += 2
        kinds = [kind] if kind else [self.rng.choices(list(weights), list(weights.values()))[0]]
        k, t = self.get_line(kinds)
        if k == "joke":
            self.speak(t, k, pre=None, post="hehe", anim="HAPPY")
            self.events.emit("LAUGH")
        elif k == "gossip":
            self.speak(t, k, pre="oh", post=self.rng.choice(["hehe", "hmmm"]), anim="SURPRISED")
        else:
            self.speak(t, k, pre=self.rng.choice(["hmmm", None]), post=self.rng.choice(["wow", None]))
        self.mood.did("chat")
        lo, hi = self.cfg.chat_gap_s
        self.next_chat = time.time() + self.rng.uniform(lo, hi)

    def act_sing(self) -> None:
        bpm = self.rng.choice([96, 108, 120])
        pcm, timeline = self.synth.song(self.rng.randint(8, 12), bpm)
        dur = len(pcm) / Synth.SR
        self.events.emit("SING", duration=round(dur, 2), bpm=bpm)
        t0 = time.time()
        player = self.audio.play(pcm, Synth.SR, block=False)
        for start, length, syl, freq in timeline:   # syllables land on their notes
            wait = t0 + start - time.time()
            if wait > 0:
                time.sleep(wait)
            self.events.emit("SYLLABLE", text=syl, duration=round(length, 3), freq=round(freq, 1))
        if player:
            player.join()
        self.events.emit("SING_END")
        self.vocal(self.rng.choice(["yay", "hehe"]))
        self.events.emit("IDLE")
        self.mood.did("sing")
        self.last["sing"] = time.time()

    def act_dance(self) -> None:
        bpm = self.rng.choice([100, 112, 124])
        style = self.rng.choice(["bounce", "robot", "wiggle", "spin", "shuffle"])
        pcm, spb = self.synth.beat(bpm, bars=4)
        beats = 16
        self.vocal("wow")
        self.events.emit("DANCE", bpm=bpm, beats=beats, style=style)
        t0 = time.time()
        player = self.audio.play(pcm, Synth.SR, block=False)
        for n in range(beats):
            wait = t0 + n * spb - time.time()
            if wait > 0:
                time.sleep(wait)
            self.events.emit("BEAT", n=n)
        if player:
            player.join()
        self.events.emit("DANCE_END")
        self.events.emit("HAPPY")
        self.vocal("hehe")
        self.events.emit("IDLE")
        self.mood.did("dance")
        self.last["dance"] = time.time()

    def act_noise(self) -> None:
        m = self.mood.current_mood
        clip = {"sleepy": "yawn", "bored": "ufff", "lonely": "aww", "excited": "hehe", "happy": "hehe"}.get(m, "hmmm")
        if self.rng.random() < 0.3:
            clip = self.rng.choice(["hmmm", "oh", "ufff", "wow", "hehe"])
        self.vocal(clip)
        self.events.emit("IDLE")
        self.mood.did("noise")
        self.last["noise"] = time.time()

    def act_sleep(self) -> None:
        self.vocal("yawn")
        self.events.emit("SLEEP")
        self.mood.sleeping = True

    def act_wake(self) -> None:
        self.mood.sleeping = False
        self.events.emit("WAKE")
        self.vocal("wow")
        self.events.emit("IDLE")

    # ---- the scheduler ------------------------------------------------------------------
    def choose(self) -> Optional[Callable[[], None]]:
        """Picks the next autonomous action from timers and mood, or None to just idle."""
        now, m, c = time.time(), self.mood, self.cfg
        cool = lambda key, s: now - self.last[key] > s
        if m.sleeping:
            return self.act_wake if m.energy > 75 else None
        if m.energy < 15:
            return self.act_sleep
        idle = now - m.last_user
        if idle > c.attention_after_s and m.boredom > 50 and cool("attention", c.attention_cooldown_s):
            return self.act_attention
        options: List[Tuple[Callable[[], None], float]] = []
        if now >= self.next_chat:
            options.append((self.act_chat, 3.0 + (2 if m.current_mood in ("bored", "lonely") else 0)))
        if cool("sing", c.sing_cooldown_s) and m.energy > 40 and m.current_mood in ("happy", "excited", "calm"):
            options.append((self.act_sing, 1.5 if m.current_mood != "calm" else 0.6))
        if cool("dance", c.dance_cooldown_s) and m.energy > 55 and m.current_mood in ("excited", "happy", "bored"):
            options.append((self.act_dance, 1.8 if m.current_mood == "excited" else 0.8))
        if cool("noise", c.noise_cooldown_s):
            options.append((self.act_noise, 0.6 + (1.0 if m.current_mood in ("bored", "sleepy") else 0)))
        if not options:
            return None
        # Each tick there's only a small chance to act, so it feels alive, not mechanical.
        if self.rng.random() > (0.35 if now >= self.next_chat else 0.06):
            return None
        fns, ws = zip(*options)
        return self.rng.choices(fns, ws)[0]

    def handle(self, cmd: str) -> None:
        cmd = cmd.strip().lower()
        if not cmd:
            return
        if cmd in ("quit", "exit"):
            self.stop.set()
            return
        if cmd == "status":
            print(json.dumps(dict(self.mood.snapshot(), queued=self.lines.count(), rss_mb=round(rss_mb()),
                                  generating=self.generating)), file=sys.stderr)
            return
        if cmd in ("pet", "poke", "feed", "play", "talk"):
            was_sleeping = self.mood.sleeping
            self.mood.user(cmd)
            if was_sleeping and cmd in ("poke", "talk", "play"):
                self.act_wake()
            elif cmd == "pet":
                self.events.emit("HAPPY")
                self.vocal("hehe")
            elif cmd == "poke":
                self.events.emit("SURPRISED")
                self.vocal("oh")
            elif cmd == "feed":
                self.events.emit("HAPPY")
                self.vocal("yay")
            elif cmd == "play":
                self.act_dance()
            elif cmd == "talk":
                self.act_chat()
            self.events.emit("IDLE")
            return
        acts = {"joke": lambda: self.act_chat("joke"), "gossip": lambda: self.act_chat("gossip"),
                "story": lambda: self.act_chat("story"), "sing": self.act_sing, "dance": self.act_dance,
                "sleep": self.act_sleep, "wake": self.act_wake, "attention": self.act_attention}
        if cmd in acts:
            self.mood.user("talk")
            acts[cmd]()
        else:
            print(f"unknown command: {cmd}", file=sys.stderr)

    # ---- input threads ------------------------------------------------------------------
    def _stdin_reader(self) -> None:
        for line in sys.stdin:
            self.commands.put(line)
            if self.stop.is_set():
                break

    def _udp_reader(self, port: int) -> None:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.bind(("127.0.0.1", port))
        s.settimeout(1.0)
        while not self.stop.is_set():
            try:
                data, _ = s.recvfrom(2048)
                msg = json.loads(data.decode("utf-8"))
                if isinstance(msg, dict) and "cmd" in msg:
                    self.commands.put(str(msg["cmd"]))
            except socket.timeout:
                continue
            except Exception:
                continue

    # ---- main loop -------------------------------------------------------------------------
    def run(self) -> None:
        log.info("starting (RSS %.0f MB)", rss_mb())
        if self.tts.available and self.cfg.tts_backend == "python" and not (self.gen and self.cfg.unload_tts_during_generation):
            self.tts.load()  # if the voice is dropped during generation, load it lazily instead
        if self.gen:
            self.gen.start()
        if sys.stdin is not None and not sys.stdin.closed:
            threading.Thread(target=self._stdin_reader, daemon=True, name="stdin").start()
        if self.cfg.listen_port:
            threading.Thread(target=self._udp_reader, args=(self.cfg.listen_port,), daemon=True, name="udp").start()
        self.events.emit("WAKE")
        self.vocal("wow")
        self.events.emit("IDLE")
        last_mood, last_t = None, time.time()
        try:
            while not self.stop.is_set():
                now = time.time()
                self.mood.tick(now - last_t)
                last_t = now
                if self.mood.current_mood != last_mood:
                    last_mood = self.mood.current_mood
                    self.events.emit("MOOD", **self.mood.snapshot())
                try:
                    cmd = self.commands.get(timeout=self.cfg.tick_s)
                    self.handle(cmd)
                    continue
                except queue.Empty:
                    pass
                action = self.choose()
                if action:
                    action()
        except KeyboardInterrupt:
            pass
        finally:
            self.stop.set()
            if self.gen:
                self.gen.stop_flag.set()
                self.gen.wake.set()
            self.audio.stop()
            self.events.emit("SLEEP")
            log.info("bye")


# =============================================================================
# 10. CLI
# =============================================================================

def check(cfg: Config) -> None:
    def ok(b: bool) -> str:
        return "OK " if b else "-- "
    print(f"python {sys.version.split()[0]}  RSS now {rss_mb():.0f} MB")
    try:
        with open("/proc/meminfo") as f:
            mi = {l.split(":")[0]: int(l.split()[1]) // 1024 for l in f}
        print(f"RAM total {mi.get('MemTotal')} MB, available {mi.get('MemAvailable')} MB, swap {mi.get('SwapTotal')} MB")
    except OSError:
        pass
    for mod in ("numpy", "llama_cpp", "piper_tts", "piper", "sounddevice", "onnxruntime"):
        try:
            __import__(mod)
            print(ok(True) + mod)
        except Exception as e:
            print(ok(False) + f"{mod} ({type(e).__name__})")
    print(ok(Path(cfg.llm_path).exists()) + f"LLM  {cfg.llm_path}")
    print(ok(Path(cfg.voice_path).exists()) + f"voice {cfg.voice_path}")
    print(ok(Path(cfg.voice_path + '.json').exists()) + f"voice config {cfg.voice_path}.json")
    print(ok(shutil.which("aplay") is not None) + "aplay")
    r = Reactions(cfg, AudioOut("none"))
    print("clips: " + ", ".join(f"{n}{'' if r.has(n) else '(missing)'}" for n in Reactions.CLIPS))


def gen_test(cfg: Config) -> None:
    lines, spoken = LineQueue(), RepetitionGuard()
    g = LineGenerator(cfg, lines, spoken, threading.Lock(), on_start=lambda: None, on_end=lambda: None)
    t0 = time.time()
    g.run_batch()
    try:
        import resource
        peak = resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss / 1024.0
        print(f"child peak RSS {peak:.0f} MB, parent RSS {rss_mb():.0f} MB, {time.time() - t0:.1f}s")
    except Exception:
        pass
    for k, t in [(k, t) for k in LineGenerator.KINDS for t in [x for kk, x in lines._items if kk == k]]:
        print(f"[{k}] {t}")


def parse_args(argv: Optional[List[str]] = None) -> Tuple[Config, argparse.Namespace]:
    p = argparse.ArgumentParser(description="Tiny autonomous voice companion (512 MB friendly)")
    p.add_argument("--llm", help="path to the GGUF model")
    p.add_argument("--voice", help="path to the Piper .onnx voice")
    p.add_argument("--sounds", help="folder of reaction .wav clips")
    p.add_argument("--tts", choices=["python", "cli", "none"], help="TTS backend")
    p.add_argument("--audio", choices=["auto", "sounddevice", "aplay", "none"], help="audio output")
    p.add_argument("--events-udp", help="also send events as JSON to host:port")
    p.add_argument("--no-stdout-events", action="store_true", help="don't print EVENT: lines")
    p.add_argument("--listen-port", type=int, help="UDP port for commands from the renderer")
    p.add_argument("--n-ctx", type=int)
    p.add_argument("--threads", type=int)
    p.add_argument("--batch-size", type=int)
    p.add_argument("--mmap", action="store_true", help="let llama.cpp mmap the weights (lower RSS)")
    p.add_argument("--keep-voice", action="store_true", help="keep the voice loaded during LLM batches")
    p.add_argument("--no-llm", action="store_true")
    p.add_argument("--seed", type=int)
    p.add_argument("--check", action="store_true")
    p.add_argument("--make-clips", action="store_true")
    p.add_argument("--gen-test", action="store_true")
    p.add_argument("-v", "--verbose", action="store_true")
    a = p.parse_args(argv)
    cfg = Config()
    if a.llm: cfg.llm_path = a.llm
    if a.voice: cfg.voice_path = a.voice
    if a.sounds: cfg.sounds_dir = a.sounds
    if a.tts: cfg.tts_backend = a.tts
    if a.audio: cfg.audio_backend = a.audio
    if a.events_udp: cfg.events_udp = a.events_udp
    if a.no_stdout_events: cfg.events_stdout = False
    if a.listen_port: cfg.listen_port = a.listen_port
    if a.n_ctx: cfg.n_ctx = a.n_ctx
    if a.threads: cfg.n_threads = a.threads
    if a.batch_size: cfg.batch_size = max(1, min(10, a.batch_size))
    if a.mmap: cfg.use_mmap = True
    if a.keep_voice: cfg.unload_tts_during_generation = False
    if a.no_llm: cfg.use_llm = False
    if a.seed is not None: cfg.seed = a.seed
    return cfg, a


def main(argv: Optional[List[str]] = None) -> None:
    cfg, a = parse_args(argv)
    logging.basicConfig(level=logging.DEBUG if a.verbose else logging.INFO, stream=sys.stderr,
                        format="%(asctime)s %(levelname)s %(message)s", datefmt="%H:%M:%S")
    if cfg.seed is not None:
        random.seed(cfg.seed)
    if a.check:
        return check(cfg)
    if a.make_clips:
        tts = PiperTTS(cfg)
        print(f"making clips in {cfg.sounds_dir}")
        return Reactions(cfg, AudioOut("none")).make_all(tts)
    if a.gen_test:
        return gen_test(cfg)
    Companion(cfg).run()


if __name__ == "__main__":
    main()
