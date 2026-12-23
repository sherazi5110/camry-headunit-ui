#!/usr/bin/env python3
"""Makes Pip's little reaction sounds (laughs, giggles, sighs, gasps, yawns...) into web/sounds/,
in Pip's own cute voice: Piper "Amy" (via sherpa-onnx), spoken slower and played 1.4x higher,
the same trick the app uses for Pip's speech. No robot effects, no echo.
Snores and breaths are soft filtered noise, because a voice model can't snore.

The sounds are committed, so the build doesn't need this. To make them again:
    pip install sherpa-onnx==1.12.40 numpy
    (download vits-piper-en_US-amy-medium-int8 from the sherpa-onnx "tts-models" release)
    python3 tools/cute_sounds.py path/to/vits-piper-en_US-amy-medium-int8
"""
import json, os, sys, wave
import numpy as np
import sherpa_onnx

d = sys.argv[1] if len(sys.argv) > 1 else 'vits-piper-en_US-amy-medium-int8'
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'web', 'sounds')
PITCH = 1.4
tts = sherpa_onnx.OfflineTts(sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
    vits=sherpa_onnx.OfflineTtsVitsModelConfig(model=f'{d}/en_US-amy-medium.onnx', tokens=f'{d}/tokens.txt',
                                               data_dir=f'{d}/espeak-ng-data', noise_scale=0.8, noise_scale_w=0.9), num_threads=4)))
rng = np.random.default_rng(7)


def say(text, speed=1.0, pitch=1.0):
    a = tts.generate(text, sid=0, speed=speed / (PITCH * pitch))
    x = np.array(a.samples, dtype=np.float32)
    nz = np.where(np.abs(x) > 0.01)[0]
    x = x[max(0, nz[0] - 150): nz[-1] + 600] if len(nz) else x
    n = int(len(x) / (PITCH * pitch))  # play faster = higher and cuter
    return np.interp(np.linspace(0, len(x) - 1, n), np.arange(len(x)), x).astype(np.float32), a.sample_rate


def breath(sec, sr, lo=300, hi=1400, up=True):
    """Soft breath: noise through a gentle band filter, swelling in and out."""
    n = int(sec * sr)
    x = rng.standard_normal(n).astype(np.float32)
    f = np.fft.rfft(x); fr = np.fft.rfftfreq(n, 1 / sr)
    f *= np.exp(-((fr - (lo + hi) / 2) / ((hi - lo) / 2)) ** 2)
    x = np.fft.irfft(f, n).astype(np.float32)
    env = np.sin(np.linspace(0, np.pi, n)) ** 1.5
    return x / (np.abs(x).max() + 1e-6) * env * (0.35 if up else 0.28)


def finish(x, sr):
    fade = min(int(sr * 0.03), len(x) // 4)
    x = x.copy(); x[:fade] *= np.linspace(0, 1, fade); x[-fade:] *= np.linspace(1, 0, fade)
    return x / max(1e-3, np.abs(x).max()) * 0.8


def lowpass(x, sr, cut):
    n = len(x); f = np.fft.rfft(x); fr = np.fft.rfftfreq(n, 1 / sr)
    f *= 1 / (1 + (fr / cut) ** 6)
    return np.fft.irfft(f, n).astype(np.float32)


def hum(vowel='Uhhh.', speed=0.35, pitch=1.0, breathy=True):
    """A real closed-mouth "hmmm": a long sung vowel in Pip's voice with the mouth sounds filtered away.
    (Speech voices spell "Hmmm" out as letters, "aitch em em", so it can't simply be read.)"""
    x, sr = say(vowel, speed, pitch)
    x = lowpass(x, sr, 650)
    x = x / (np.abs(x).max() + 1e-6)
    if breathy:
        h = breath(0.09, sr, 600, 2500) * 0.5
        x = np.concatenate([h, x])
    return x, sr


def glide(x, a, b):
    """Bends the pitch smoothly from a to b (1.0 = unchanged): a rising "hmm?" or a falling one."""
    n = int(len(x) / ((a + b) / 2))
    rate = np.linspace(a, b, n)
    pos = np.cumsum(rate); pos = pos / pos[-1] * (len(x) - 1)
    return np.interp(pos, np.arange(len(x)), x).astype(np.float32)


def cat(*parts, gap=0.0, sr=22050):
    out = []
    for p in parts:
        out.append(p); out.append(np.zeros(int(gap * sr), np.float32))
    return np.concatenate(out[:-1])


S = {}
S['laugh1'] = lambda: say('Hahaha!', 1.1)
S['laugh2'] = lambda: say('Hehehehe!', 1.2, 1.05)
S['laugh3'] = lambda: say('Ahaha, haha!', 1.05)
S['laugh4'] = lambda: say('Hahahaha!', 1.25, 0.95)
S['laugh5'] = lambda: say('Hihihi!', 1.2, 1.08)
S['giggle1'] = lambda: say('Hehe!', 1.15, 1.05)
S['giggle2'] = lambda: say('Tee hee!', 1.05, 1.05)
S['giggle3'] = lambda: say('Hihi!', 1.2, 1.1)
S['sigh1'] = lambda: say('Haaah.', 0.8, 0.95)
S['sigh2'] = lambda: (lambda b, h: (cat(b, h[0] * 0.8, gap=0.02), h[1]))(breath(0.5, 22050, 300, 1500), hum('Uhhh.', 0.45, 0.92, False))
S['sigh3'] = lambda: say('Ohhh, well.', 0.85, 0.95)
S['gasp1'] = lambda: say('Oh!', 1.0, 1.08)
S['gasp2'] = lambda: say('Ah!', 1.0, 1.1)
S['gasp3'] = lambda: say('Whoa!', 1.0, 1.05)
S['groan1'] = lambda: say('Ugh.', 0.85, 0.95)
S['groan2'] = lambda: say('Uhhh.', 0.8, 0.95)
S['groan3'] = lambda: say('Ohh, no.', 0.85, 0.95)
S['hmm1'] = lambda: (lambda h: (glide(h[0], 0.95, 1.25), h[1]))(hum('Uhh.', 0.4, 1.0))
S['hmm2'] = lambda: (lambda h: (glide(h[0], 1.05, 0.9), h[1]))(hum('Uhhhh.', 0.3, 1.0))
S['hmm3'] = lambda: (lambda a, b: (cat(a[0][: int(len(a[0]) * .6)], b[0], gap=0.06), a[1]))(hum('Uhh.', 0.5, 1.0, False), hum('Uh?', 0.5, 1.08))
S['yawn1'] = lambda: (lambda a, b: (cat(a[0], b[0] * 0.7, gap=0.05), a[1]))(say('Haaaahhh.', 0.6, 0.95), hum('Uhh.', 0.5, 0.9, False))
S['yawn2'] = lambda: (lambda a, b: (cat(a[0], b[0] * 0.7, gap=0.05), a[1]))(say('Aaahhh.', 0.6, 0.95), hum('Uhh.', 0.55, 0.88, False))
S['throat1'] = lambda: say('Ahem!', 1.0)
S['throat2'] = lambda: say('Ahem, ahem.', 1.0)
S['wow1'] = lambda: say('Wooow!', 0.95, 1.05)
S['ooh1'] = lambda: say('Ooooh!', 0.9, 1.05)
S['aww1'] = lambda: say('Awww.', 0.9)
S['uhoh1'] = lambda: say('Uh oh!', 1.0, 1.05)
S['yay1'] = lambda: say('Yaaay!', 1.0, 1.08)
S['yay2'] = lambda: say('Yippee!', 1.05, 1.08)
S['hmph1'] = lambda: say('Humph!', 1.0)
S['nom1'] = lambda: say('Nom nom nom!', 1.15, 1.05)
S['yum1'] = lambda: say('Yummy!', 1.0, 1.08)
S['boop1'] = lambda: say('Boop!', 1.0, 1.15)


def snore(k):
    sr = 22050
    ins = breath(1.1 + 0.15 * k, sr, 250, 900 + 150 * k)
    out = breath(1.0 + 0.1 * k, sr, 400, 1600, up=False)
    mm, _ = hum('Uhh.', 0.6, 0.85, False)
    return cat(ins, out * 0.9, mm[: int(0.3 * sr)] * 0.25, gap=0.15), sr


groups = {}
for name, fn in S.items():
    x, sr = fn()
    x = finish(x, sr)
    with wave.open(os.path.join(OUT, name + '.wav'), 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr); w.writeframes((x * 32767).astype(np.int16).tobytes())
    groups.setdefault(name.rstrip('0123456789'), []).append(name + '.wav')
    print(name, f'{len(x) / sr:.2f}s')
for k in (1, 2, 3):
    x, sr = snore(k)
    x = finish(x, sr) * 0.7
    with wave.open(os.path.join(OUT, f'snore{k}.wav'), 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(sr); w.writeframes((x * 32767).astype(np.int16).tobytes())
    groups.setdefault('snore', []).append(f'snore{k}.wav')
json.dump(groups, open(os.path.join(OUT, 'index.json'), 'w'), separators=(',', ':'))
print('groups', {k: len(v) for k, v in groups.items()})
