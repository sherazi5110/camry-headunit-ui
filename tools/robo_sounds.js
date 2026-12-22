#!/usr/bin/env node
/*
 * Makes Pip's robotic non-verbal sounds (laughs, sighs, gasps, snores...) into web/sounds/.
 *
 * Voice parts come from eSpeak (meSpeak 2.0.2), the same engine as Pip's robot voice, so
 * they match it. Each clip is then made more robotic: a buzzy ring modulator, a short
 * metallic echo and a lower, crunchier sample rate. Snores and breaths are synthesised
 * (low buzz + filtered noise), because eSpeak can't snore.
 *
 * The sounds are committed, so the build doesn't need this. To make them again:
 *   npm install mespeak@2.0.2 && node tools/robo_sounds.js
 */
const fs = require('fs');
const path = require('path');

let m;
try { m = require(process.env.MESPEAK || 'mespeak'); } catch (e) { console.error('Install mespeak first: npm install mespeak@2.0.2'); process.exit(1); }
const base = path.dirname(require.resolve(process.env.MESPEAK || 'mespeak'));
const pkg = fs.existsSync(path.join(base, 'voices')) ? base : path.join(base, '..');
const cfg = fs.existsSync(path.join(pkg, 'mespeak_config.json')) ? path.join(pkg, 'mespeak_config.json') : path.join(pkg, 'src', 'mespeak_config.json');
m.loadConfig(require(cfg));
m.loadVoice(require(path.join(pkg, 'voices', 'en', 'en.json')));

const SR = 22050, OUT_SR = 16000;
const OUT = path.join(__dirname, '..', 'web', 'sounds');

/* ---------- building blocks ---------- */
function speak(text, o) {
  const r = m.speak(text, Object.assign({ pitch: 90, speed: 175, variant: 'f2', rawdata: 'array' }, o || {}));
  if (!r) throw new Error('eSpeak gave nothing for ' + text);
  const b = Buffer.from(r), n = (b.length - 44) >> 1, x = new Float32Array(n);
  for (let i = 0; i < n; i++) x[i] = b.readInt16LE(44 + i * 2) / 32768;
  return trim(x);
}

function trim(x) {
  let a = 0, z = x.length - 1;
  while (a < z && Math.abs(x[a]) < .01) a++;
  while (z > a && Math.abs(x[z]) < .01) z--;
  return x.slice(Math.max(0, a - 200), Math.min(x.length, z + 400));
}

const sil = (s) => new Float32Array(Math.round(s * SR));
function cat(...parts) { const n = parts.reduce((t, p) => t + p.length, 0), y = new Float32Array(n); let o = 0; for (const p of parts) { y.set(p, o); o += p.length; } return y; }
function mix(a, b, at, gain) { const o = Math.round((at || 0) * SR), n = Math.max(a.length, o + b.length), y = new Float32Array(n); y.set(a); for (let i = 0; i < b.length; i++) y[o + i] += b[i] * (gain == null ? 1 : gain); return y; }

/* Changes pitch and speed together (like playing a tape faster). */
function rate(x, k) { const n = Math.floor(x.length / k), y = new Float32Array(n); for (let i = 0; i < n; i++) { const p = i * k, j = Math.floor(p), f = p - j; y[i] = (x[j] || 0) * (1 - f) + (x[j + 1] || 0) * f; } return y; }

/* A beep that slides from f1 to f2. */
function beep(f1, f2, dur, vol, wave) {
  const n = Math.round(dur * SR), y = new Float32Array(n); let ph = 0;
  for (let i = 0; i < n; i++) {
    const t = i / n, f = f1 * Math.pow(f2 / f1, t); ph += 2 * Math.PI * f / SR;
    const s = wave === 'square' ? Math.sign(Math.sin(ph)) * .6 : wave === 'saw' ? ((ph / Math.PI) % 2) - 1 : Math.sin(ph);
    const env = Math.min(1, i / (SR * .008)) * Math.min(1, (n - i) / (SR * .03));
    y[i] = s * env * vol;
  }
  return y;
}

/* Filtered noise with a loudness shape (breath, hiss). */
let seed = 12345;
const rnd = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff * 2 - 1; };
function breath(dur, lo, hi, shape, vol) {
  const n = Math.round(dur * SR), y = new Float32Array(n);
  let l = 0, h = 0; const al = 1 - Math.exp(-2 * Math.PI * hi / SR), ah = 1 - Math.exp(-2 * Math.PI * lo / SR);
  for (let i = 0; i < n; i++) { const v = rnd(); l += al * (v - l); h += ah * (l - h); y[i] = (l - h) * shape(i / n) * vol * 3; }
  return y;
}

/* Low robotic buzz (the rattle of a snore, the "zzz"). */
function buzz(dur, f1, f2, shape, vol, grit) {
  const n = Math.round(dur * SR), y = new Float32Array(n); let ph = 0;
  for (let i = 0; i < n; i++) { const t = i / n; ph += 2 * Math.PI * (f1 + (f2 - f1) * t) / SR; const saw = ((ph / Math.PI) % 2) - 1; y[i] = (saw * .7 + rnd() * (grit || .15)) * shape(t) * vol; }
  return lowpass(y, 1800);
}

function lowpass(x, fc) { const a = 1 - Math.exp(-2 * Math.PI * fc / SR), y = new Float32Array(x.length); let s = 0; for (let i = 0; i < x.length; i++) { s += a * (x[i] - s); y[i] = s; } return y; }

/* The robot treatment: ring modulator buzz, metallic comb echo, crunchy sample rate. */
function robot(x, o) {
  o = Object.assign({ ring: 55, depth: .45, comb: .006, fb: .4, hold: 2, bits: 10 }, o || {});
  const y = new Float32Array(x.length), d = Math.round(o.comb * SR);
  for (let i = 0; i < x.length; i++) {
    let v = x[i] * (1 - o.depth + o.depth * Math.sin(2 * Math.PI * o.ring * i / SR));
    if (i >= d) v += o.fb * y[i - d];
    y[i] = v;
  }
  const q = Math.pow(2, o.bits - 1);
  for (let i = 0; i < y.length; i += o.hold) { const v = Math.round(y[i] * q) / q; for (let k = 0; k < o.hold && i + k < y.length; k++) y[i + k] = v; }
  return lowpass(y, 6000);
}

function save(name, x) {
  let peak = 0; for (const v of x) peak = Math.max(peak, Math.abs(v));
  const g = peak > 0 ? .85 / peak : 1, k = SR / OUT_SR, n = Math.floor(x.length / k);
  const b = Buffer.alloc(44 + n * 2);
  b.write('RIFF', 0); b.writeUInt32LE(36 + n * 2, 4); b.write('WAVE', 8); b.write('fmt ', 12); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22);
  b.writeUInt32LE(OUT_SR, 24); b.writeUInt32LE(OUT_SR * 2, 28); b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34); b.write('data', 36); b.writeUInt32LE(n * 2, 40);
  for (let i = 0; i < n; i++) { const p = i * k, j = Math.floor(p), f = p - j; const v = ((x[j] || 0) * (1 - f) + (x[j + 1] || 0) * f) * g; b.writeInt16LE(Math.max(-32767, Math.min(32767, Math.round(v * 32767))), 44 + i * 2); }
  fs.writeFileSync(path.join(OUT, name + '.wav'), b);
  return n / OUT_SR;
}

/* ---------- the sounds ---------- */
const up = (t) => Math.min(1, t * 4), down = (t) => Math.min(1, (1 - t) * 3);
const hill = (t) => Math.sin(Math.PI * t);
const S = {};
// Laughs: fast and high, with little beeps.
S.laugh1 = () => mix(robot(speak('ha ha ha ha', { pitch: 95, speed: 230 })), beep(1400, 2000, .12, .25), .05);
S.laugh2 = () => robot(rate(speak('he he he he he', { pitch: 99, speed: 240 }), 1.12));
S.laugh3 = () => { const a = robot(speak('ha ha ha', { pitch: 92, speed: 220 })); return mix(a, beep(900, 1800, .25, .25, 'square'), a.length / SR - .1); };
S.laugh4 = () => robot(cat(speak('bwa ha ha ha', { pitch: 70, speed: 200 })), { ring: 40 });
S.laugh5 = () => robot(cat(speak('hihihihi', { pitch: 99, speed: 260 })), { ring: 70 });
// Giggles: short and shy.
S.giggle1 = () => robot(rate(speak('hee hee', { pitch: 99, speed: 230 }), 1.2));
S.giggle2 = () => robot(rate(speak('tee hee hee', { pitch: 99, speed: 220 }), 1.15));
S.giggle3 = () => mix(robot(rate(speak('hehe', { pitch: 99, speed: 250 }), 1.25)), beep(1800, 2400, .08, .2), .02);
// Sighs: a falling robot voice over a breath.
const sighBreath = (d) => breath(d, 300, 2600, (t) => up(t) * Math.pow(1 - t, 1.5), .16);
S.sigh1 = () => { const v = robot(speak('haaaah', { pitch: 55, speed: 110 }), { ring: 35, depth: .35 }); return mix(sighBreath(1.1), rate(v, .92), .1, 1); };
S.sigh2 = () => { const v = robot(speak('oh well', { pitch: 50, speed: 120 }), { ring: 35 }); return mix(sighBreath(1.3), v, .05, 1); };
S.sigh3 = () => mix(robot(speak('hmmmm', { pitch: 45, speed: 100 }), { ring: 30 }), sighBreath(1.0), .3, .8);
// Gasps: a quick intake and a rising beep.
S.gasp1 = () => mix(breath(.25, 800, 4000, hill, .25), robot(speak('huh!', { pitch: 99, speed: 220 })), .15);
S.gasp2 = () => mix(robot(speak('oh!', { pitch: 99, speed: 210 })), beep(600, 1800, .18, .3), 0);
S.gasp3 = () => mix(breath(.2, 900, 4500, hill, .25), robot(speak('whoa!', { pitch: 95, speed: 200 })), .12);
// Groans: low and slow.
S.groan1 = () => robot(rate(speak('uuuurgh', { pitch: 25, speed: 90 }), .9), { ring: 28, depth: .5 });
S.groan2 = () => robot(speak('ugh', { pitch: 30, speed: 110 }), { ring: 30 });
S.groan3 = () => robot(rate(speak('ohhhh no', { pitch: 30, speed: 100 }), .92), { ring: 26 });
// Thinking hums.
S.hmm1 = () => robot(speak('hmmm?', { pitch: 70, speed: 150 }), { ring: 45 });
S.hmm2 = () => robot(speak('mm hmm', { pitch: 75, speed: 170 }));
S.hmm3 = () => mix(robot(speak('hmmmmm', { pitch: 60, speed: 120 }), { ring: 40 }), beep(500, 700, .3, .12, 'square'), .5);
// Yawns: rising then falling vowel, slowed down, with breath.
S.yawn1 = () => mix(robot(rate(speak('aaaaah', { pitch: 70, speed: 80 }), .8), { ring: 30 }), breath(1.6, 300, 2000, hill, .1), 0);
S.yawn2 = () => mix(robot(rate(speak('hoaaaah hmm', { pitch: 60, speed: 90 }), .85), { ring: 30 }), breath(1.4, 300, 1800, hill, .09), .1);
// Snores: robot rattle on the way in, a soft "zzz" buzz and whistle on the way out.
const snore = (f, whistle, len) => {
  const inn = mix(buzz(1.15 * len, f, f * 1.2, (t) => up(t) * down(t), .6, .25), breath(1.15 * len, 150, 900, (t) => up(t) * down(t), .18), 0);
  const zzz = buzz(1.3 * len, 130, 120, (t) => up(t) * Math.pow(1 - t, 1.2), .25, .1), hiss = breath(1.3 * len, 2500, 7000, (t) => up(t) * Math.pow(1 - t, 1.2), .1);
  let out = mix(zzz, hiss, 0, 1);
  if (whistle) out = mix(out, beep(1400, 900, .9 * len, .1), .1);
  return robot(cat(inn, sil(.25), out, sil(.3)), { ring: 32, depth: .3, comb: .009, fb: .3 });
};
S.snore1 = () => snore(52, false, 1);
S.snore2 = () => snore(46, true, 1.1);
S.snore3 = () => snore(60, false, .9);
// Throat clears.
S.throat1 = () => robot(speak('ahem', { pitch: 50, speed: 160 }), { ring: 38 });
S.throat2 = () => robot(speak('ahem hem', { pitch: 55, speed: 180 }), { ring: 38 });
// Little words.
S.wow1 = () => robot(speak('wow!', { pitch: 95, speed: 170 }));
S.ooh1 = () => robot(speak('oooh!', { pitch: 92, speed: 150 }));
S.aww1 = () => robot(rate(speak('awww', { pitch: 80, speed: 120 }), .95), { ring: 40 });
S.uhoh1 = () => mix(robot(speak('uh oh', { pitch: 85, speed: 170 })), beep(900, 600, .2, .2), .45);
S.yay1 = () => mix(robot(speak('yay!', { pitch: 99, speed: 190 })), beep(1200, 2200, .2, .25), .2);
S.yay2 = () => robot(speak('woo hoo!', { pitch: 99, speed: 200 }));
S.hmph1 = () => robot(speak('hmph!', { pitch: 60, speed: 200 }), { ring: 35 });
S.nom1 = () => robot(speak('nom nom nom', { pitch: 90, speed: 210 }));
S.yum1 = () => robot(speak('mmmm', { pitch: 85, speed: 140 }), { ring: 45 });
S.boop1 = () => robot(speak('beep boop', { pitch: 95, speed: 190 }), { ring: 60 });

fs.mkdirSync(OUT, { recursive: true });
for (const f of fs.readdirSync(OUT)) if (f.endsWith('.wav')) fs.unlinkSync(path.join(OUT, f));
const index = {};
for (const name of Object.keys(S)) {
  const secs = save(name, S[name]());
  const group = name.replace(/\d+$/, '');
  (index[group] = index[group] || []).push(name + '.wav');
  console.log(name.padEnd(9), secs.toFixed(2) + ' s');
}
fs.writeFileSync(path.join(OUT, 'index.json'), JSON.stringify(index));
console.log(Object.keys(S).length + ' sounds in web/sounds');
