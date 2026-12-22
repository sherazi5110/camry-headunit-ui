#!/usr/bin/env python3
"""Render Pip's human-like non-verbal sounds with the Mira Piper voice (CC0,
huggingface.co/BTimber/piper-en_US-mira), at build time.

Mira was trained with spare phoneme ids as non-verbal markers, so [laugh],
[sigh], [gasp], [groan] and [clear throat] are performed by the voice itself.
Writes app/src/main/assets/www/mira/<name>.wav and index.json
({group: [file, ...]}). If anything fails the app simply goes without them.

Needs: pip install piper-tts==1.9.2   (run after tools/convert.py, which wipes www)
"""
import io, json, os, re, sys, urllib.request, wave

import numpy as np

REPO = 'https://huggingface.co/BTimber/piper-en_US-mira/resolve/main/'
CACHE = os.path.expanduser('~/.cache/mira')
OUT = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'www', 'mira')

CLIPS = {
    'laugh': ['[laugh]', 'Hehe [laugh]', 'Oh, that is funny [laugh]', '[laugh] Stop it!', 'Ha [laugh]'],
    'sigh': ['[sigh]', 'Oh well [sigh]', '[sigh] Okay.', 'Hmm [sigh]'],
    'gasp': ['[gasp]', '[gasp] Whoa!', '[gasp] Oh my!', '[gasp] No way!'],
    'groan': ['[groan]', 'Ugh [groan]', '[groan] I feel awful.'],
    'throat': ['[clear throat]', '[clear throat] Ahem.', '[clear throat] Attention please.'],
}
TAG = re.compile(r'\[(laugh|sigh|gasp|groan|clear[ _]?throat)\]', re.I)


def fetch(name):
    os.makedirs(CACHE, exist_ok=True)
    path = os.path.join(CACHE, name)
    if not os.path.exists(path):
        print('downloading', name)
        urllib.request.urlretrieve(REPO + name, path)
    return path


def synth(voice, markers, text):
    ph, pos = [], 0
    for m in TAG.finditer(text):
        seg = text[pos:m.start()]
        if seg.strip():
            ph += [p for s in voice.phonemize(seg) for p in s]
        mk = markers.get(m.group(1).lower().replace(' ', '_').replace('clearthroat', 'clear_throat'))
        if mk:
            ph += [mk['char']] * mk['repeat']
        pos = m.end()
    if text[pos:].strip():
        ph += [p for s in voice.phonemize(text[pos:]) for p in s]
    audio = np.asarray(voice.phoneme_ids_to_audio(voice.phonemes_to_ids(ph)), dtype=np.float32).flatten()
    peak = float(np.max(np.abs(audio))) or 1.0
    audio = audio / peak * 0.9
    buf = io.BytesIO()
    w = wave.open(buf, 'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(voice.config.sample_rate)
    w.writeframes((audio * 32767).astype('<i2').tobytes()); w.close()
    return buf.getvalue(), len(audio) / voice.config.sample_rate


def main():
    try:
        from piper import PiperVoice
        model = fetch('en_US-mira-tokens2.onnx'); fetch('en_US-mira-tokens2.onnx.json')
        markers = json.load(open(fetch('markers.json')))
        voice = PiperVoice.load(model)
        os.makedirs(OUT, exist_ok=True)
        index = {}
        for group, lines in CLIPS.items():
            for i, text in enumerate(lines):
                wav, secs = synth(voice, markers, text)
                name = '%s%d.wav' % (group, i + 1)
                open(os.path.join(OUT, name), 'wb').write(wav)
                index.setdefault(group, []).append(name)
                print('%-12s %4.1f s  %s' % (name, secs, text))
        json.dump(index, open(os.path.join(OUT, 'index.json'), 'w'))
    except Exception as e:  # never break the build over sound effects
        print('Mira clips skipped:', e)
        return 0
    return 0


if __name__ == '__main__':
    sys.exit(main())
