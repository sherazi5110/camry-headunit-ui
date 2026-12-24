/* Pip's mind: the follow-up layer.
   - A body that changes: thirst, bladder, tummy, sweat, room mess, screen-tired eyes, fidgets, grumpiness.
   - Everything Pip does changes that body (a workout makes it sweaty and thirsty, drinks fill the bladder,
     cooking makes a mess, games tire the eyes, cola gives a sugar rush...).
   - Games, ball, tricks and target practice have results that depend on practice (skills level up),
     with personal records, win and loss streaks.
   - After each activity it decides what follows, and why: drink after sport, toilet after drinks, food coma
     after a big meal, rematch or rage-quit after a loss, retry a failed trick, rest the eyes after screens,
     move after sitting too long, let off steam when grumpy, get inspired by what it read or watched.
   - Plans for later ("I'll practise and beat it later", "dishes after my rest", "football when I'm better").
   - It learns what you like: pats during an activity make it pick that more, pokes make it pick it less.
   - It can tell you what it's thinking, and the Showcase shows its body and its last decisions.
   Mixed into Pip by Buddy.html (window.PIP_MIXINS), after brain.js. */
(function () {
  'use strict';
  var MIN = 60000, KEY = 'pip.mind';
  function clamp(v) { return Math.max(0, Math.min(100, v)); }
  function hm(t) { var d = new Date(t), h = d.getHours(), m = d.getMinutes(); return ((h + 11) % 12 + 1) + ':' + (m < 10 ? '0' : '') + m + (h < 12 ? 'am' : 'pm'); }
  function rnd(a, b) { return a + Math.random() * (b - a); }
  var BODY = ['thirst', 'bladder', 'full', 'sweat', 'mess', 'eyes', 'restless', 'grumpy'];
  var BODYNAME = { thirst: 'Thirst', bladder: 'Bladder', full: 'Tummy full', sweat: 'Sweat', mess: 'Room mess', eyes: 'Tired eyes', restless: 'Fidgety', grumpy: 'Grumpy' };

  /* What one 7-second act of each family does to the body. */
  var FX = {
    workout: { thirst: 9, sweat: 20, restless: -18, grumpy: -4 },
    ball: { thirst: 8, sweat: 15, restless: -16, mess: 4 },
    tricks: { thirst: 4, sweat: 8, restless: -14 },
    martial: { thirst: 6, sweat: 14, restless: -15, grumpy: -12, mess: 2 },
    clean: { thirst: 3, sweat: 6, mess: -28 },
    phone: { eyes: 14, restless: 6 },
    games: { eyes: 17, restless: 7 },
    hyper: { thirst: 7, sweat: 12, restless: -30 },
    window: { eyes: -25, restless: -3, grumpy: -6 },
    cook: { mess: 20 },
    drink: { thirst: -60, bladder: 26 },
    read: { eyes: 7, restless: 6, grumpy: -8 },
    drive: { restless: -4 },
    bored: { restless: 4 },
    needs: {}, sick: {}, firstaid: {}
  };
  /* The same for the older, longer activities. [family it counts as, how many acts it is worth, extra effects] */
  var LIFEFX = {
    football: ['ball', 3, { thirst: -60, sweat: -40 }], exercise: ['workout', 3, { thirst: -60, sweat: -40 }], gaming: ['games', 2], chase: ['hyper', 1.5], hideseek: ['hyper', 1],
    juggle: ['tricks', 1], bubbles: ['tricks', .5], magic: ['tricks', .5], tv: ['read', 1, { eyes: 25, restless: 6 }], movie: ['read', 1, { eyes: 25 }], reading: ['read', 2],
    snack: ['eat', 0, { full: 35, mess: 8 }], cook: ['cook', 1, { full: 50, mess: 12 }], wee: ['toilet', 0], nap: ['rest', 0, { eyes: -100, restless: -20 }], doze: ['rest', 0, { eyes: -60 }],
    sleep: ['rest', 0, { eyes: -100, restless: -30, grumpy: -40 }], paint: ['craft', 0, { mess: 18, restless: -8 }], builder: ['craft', 0, { mess: 18, sweat: 8, restless: -10 }],
    carpenter: ['craft', 0, { mess: 20, sweat: 8, restless: -10 }], mechanic: ['craft', 0, { mess: 16, sweat: 6, restless: -8 }], housepaint: ['craft', 0, { mess: 18, sweat: 8, restless: -10 }],
    scientist: ['craft', 0, { mess: 14 }], garden: ['craft', 0, { mess: 6, sweat: 10, thirst: 10, restless: -10 }], cards: ['social', 0], rps: ['social', 0], pet: ['social', 0]
  };
  var SPORT = { workout: 1, ball: 1, tricks: 1, martial: 1, hyper: 1 };
  var SCREEN = { phone: 1, games: 1 };

  /* Lines, picked without repeats (bag). {c} = cause, {g} = game, {s} = score. */
  var L = {
    toilet: ['Uh oh. All that {c}... I REALLY need the toilet! 🚽', 'Hold on, hold on! Toilet emergency! 🚽💨', 'Too much {c}... be right back! 🏃🚽'],
    sportDrink: ['Phew! I\'m all sweaty after {c}! Water time 💧', '*pant pant* {c} made me so thirsty! Glug time 💦', 'Hot and sweaty! I need a big drink after {c} 🥵💧'],
    thirsty: ['My mouth is as dry as the outback! 🏜️ Drink time.', 'I\'m thirsty! Time for a drink 🥤', 'Gulp... I could really use a drink.'],
    calm: ['Okay... deep breaths. I need to calm down. 😮‍💨', 'Hmph. Fresh air. Then I\'m fine. 😤', 'I\'m not mad. I\'m just... looking out the window. 😑'],
    shower: ['Phew, stinky robot! Shower time 🚿', 'I\'m dripping! A quick shower, then I\'m fresh ✨', 'Sweaty bolts rust! Shower! 🚿'],
    rage: ['ARGH! {g} is rigged! I QUIT! 😤🎮', 'Lost AGAIN?! That\'s it, controller down! 😡', 'Nope. No more {g}. It\'s cheating, I know it! 😤'],
    rematch: ['Lost {s}... One more go! I almost had it! 🎮', 'Rematch! I know how to beat it now! 😤🎮', 'Best of three! Come on! 🎮'],
    won: ['Won {s}! 🏆 Who\'s the champion? Me!', 'YES! {g}: won {s}! 🏆😎', 'Victory! {s}! I\'m getting good at this 🎮✨'],
    streak: ['{n} wins in a row! I\'m unstoppable! 🔥🏆', 'That\'s {n} in a row! Call me the {g} legend! 👑'],
    retry: ['Wobbly landing! Let me try that again 🤸', 'Oops, not quite! Again! 💪', 'Almost! One more try...'],
    nailed: ['NAILED IT! Third time lucky! 🎉', 'YES! Practice pays off! 🎉🤸', 'Did you see that?! Perfect! ✨'],
    giveup: ['Hmph. I\'ll practise that one later. 😤', 'My legs are jelly. I\'ll try again later! 🫠'],
    coma: ['So... full... food coma... 😴🍽️', 'I ate too much {c}. Need a little lie down... 😪', 'Ooof. My tummy\'s like a balloon. Nap time... 🎈😴'],
    dishes: ['That was yummy! Now... the dishes 🧽', 'Cooking made a mess! Cleaning up after myself 🧹', 'Chef rule number one: clean as you go! 🧽✨'],
    mess: ['Look at this mess from {c}! Cleaning time 🧹', 'Eww, my room is a pigsty! Tidy up time! 🧹', 'Can\'t relax in this mess. Cleaning! 🧽'],
    eyes: ['My eyes are going square from the screen 😵‍💫 Resting them: look far away for 20 seconds!', 'Screen break! 20-20-20 rule: look at something far away 👀🌳', 'Too much screen... my eyes need a holiday. Window time 🪟'],
    restless: ['I\'ve been sitting still too long! I need to MOVE! 🏃', 'My legs are fidgety! Time to burn some energy ⚡', 'Too much sitting! Let\'s get active! 💪'],
    tired: ['Phew... I\'m worn out. Little nap 😴', 'All that {c} wiped me out. Quick rest... 💤'],
    steam: ['Grr. I need to let off some steam. Punching bag time 🥊', 'Still grumpy. Boxing will help! 🥊😤'],
    proudClean: ['All sparkly! Look how clean my room is ✨', 'Spotless! I\'m a cleaning machine 🧽✨', 'Ahh, a clean room. So much better! ✨'],
    hungry: ['My tummy is rumbling... 🍽️ Snack time!', 'Grrrumble... was that me? I need food! 🍕'],
    bored: ['I\'m bored... 😑', 'Nothing to do...'],
    sugar: ['SUGAR RUSH!! WHEEEE ⚡⚡', 'That cola went straight to my bolts! ZOOM! ⚡🥤'],
    crash: ['Sugar crash... 😵 That cola was a bad idea...', 'Ughh. Up like a rocket, down like a rock. 😪'],
    inspiredBall: ['Watching sport makes me want to play! ⚽ Let\'s go!', 'That match was awesome! My turn! 🏀'],
    inspiredCook: ['That cookbook gave me an idea... let\'s cook! 👨‍🍳', 'Reading recipes made me hungry. To the kitchen! 🍳'],
    sad: ['That story was so sad... 🥺 I need a hug.', 'Sniff... sad book. Can I have a pat? 🥺'],
    scared: ['That was scary! 😨 I\'m leaving the lights on tonight...', 'Eek! Did you hear that? 😱 ...it was nothing. Probably.'],
    arrive: ['We made it! Time to stretch my legs 🦵', 'Ahh, parked! Big stretch after that drive 🙆'],
    holdIt: ['Uh oh... should have gone to the toilet before we left. 😬 I\'ll hold it!', 'Note to self: toilet BEFORE car trips. 😣'],
    record: ['New record: {s}! 🏅', 'Personal best! {s}! 🏅💪'],
    level: ['Level up! My {g} is now level {n}! ⭐', 'I\'m getting better at {g}! Level {n}! ⭐'],
    rematchLater: ['I\'ve been practising... rematch with {g}! 😤🎮', 'Remember when {g} beat me? Revenge time! 🎮'],
    practiseLater: ['Time to practise {g} like I said I would! 💪', 'Practice time: {g}! I won\'t give up! 🤸'],
    dishesLater: ['Rested! Now the dishes, like I promised 🧽', 'Okay, okay, cleaning up now! 🧹'],
    better: ['I feel better today! Football like I promised! ⚽😄', 'All better! Time to play, as promised! ⚽']
  };
  function fill(s, v) { return s.replace(/\{(\w)\}/g, function (m, k) { return v[k] != null ? v[k] : ''; }); }

  var M = {};
  /* ---------- state ---------- */
  M.B = function () {
    if (this._mind) return this._mind;
    var s = null; try { s = JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (e) { s = null; }
    var d = { thirst: 30, bladder: 20, full: 50, sweat: 0, mess: 20, eyes: 10, restless: 30, grumpy: 0, skill: {}, rec: {}, like: {}, intents: [], log: [], streak: {}, cause: {}, at: Date.now(), drinks: 0, day: new Date().toDateString() };
    s = s || {}; Object.keys(d).forEach(function (k) { if (s[k] == null) s[k] = d[k]; });
    this._mind = s;
    /* time away: a night of sleep rests the eyes and the temper, the body gets thirsty and needs the loo */
    var away = Math.min(12 * 60, (Date.now() - (s.at || Date.now())) / MIN);
    if (away > 30) { s.thirst = clamp(s.thirst + away * .08); s.bladder = clamp(s.bladder + away * .05); s.full = clamp(s.full - away * .25); s.sweat = 0; s.eyes = clamp(s.eyes - away * 2); s.grumpy = clamp(s.grumpy - away * .5); s.restless = clamp(40 + (s.restless - 40) * .3); }
    s.at = Date.now();
    return s;
  };
  M.mSave = function () { var s = this.B(); s.at = Date.now(); try { localStorage.setItem(KEY, JSON.stringify(s)); } catch (e) { /* full */ } };
  M.mAdd = function (fx, k, cause) {
    var s = this.B(); k = k == null ? 1 : k;
    Object.keys(fx || {}).forEach(function (n) { if (BODY.indexOf(n) < 0) return; s[n] = clamp(s[n] + fx[n] * k); if (cause && fx[n] > 0) s.cause[n] = cause; });
  };
  M.mLog = function (text) { var s = this.B(); s.log.push({ t: Date.now(), x: text }); if (s.log.length > 14) s.log.shift(); this.mSave(); };
  M.mLine = function (key, v) { return fill(this.bag ? this.bag('mind.' + key, L[key]) : this.pick(L[key]), v || {}); };

  /* Every tick: the body drifts with time. */
  M.mindTick = function (now, moving) {
    var s = this.B(), mins = Math.min(5, (now - (this.mindT || now)) / MIN); this.mindT = now;
    if (s.day !== new Date(now).toDateString()) { s.day = new Date(now).toDateString(); s.drinks = 0; }
    if (mins <= 0) return;
    var asleep = ['sleep', 'nap', 'doze'].indexOf(this.mood) >= 0, hot = (this.car().outTemp || 0) >= 30, act = this.activity;
    var still = !act || act === 'quiet' || act === 'mood' || act === 'tv' || act === 'reading' || act === 'movie' || act === 'listen' || moving;
    s.thirst = clamp(s.thirst + (asleep ? .08 : .28) * (hot ? 1.6 : 1) * mins);
    s.bladder = clamp(s.bladder + .05 * mins);
    s.full = clamp(s.full - .25 * mins);
    s.sweat = clamp(s.sweat - 1.5 * mins);
    s.eyes = clamp(s.eyes - (asleep ? 3 : .8) * mins);
    s.restless = clamp(s.restless + (asleep ? -.6 : still ? .2 : 0) * mins);
    s.grumpy = clamp(s.grumpy - .5 * mins);
    s.mess = clamp(s.mess + .01 * mins);
    if (now - (this.mindSaved || 0) > 30000) { this.mindSaved = now; this.mSave(); }
  };

  /* ---------- skills and results ---------- */
  M.mSkill = function (key) { var s = this.B(); return s.skill[key] != null ? s.skill[key] : 20; };
  M.mLevel = function (key) { return 1 + Math.floor(this.mSkill(key) / 20); };
  M.mPractise = function (key, failed) {
    var s = this.B(), was = this.mLevel(key);
    s.skill[key] = Math.min(100, this.mSkill(key) + 4 * (1 - this.mSkill(key) / 100) + (failed ? 1.2 : 0));
    return this.mLevel(key) > was ? this.mLevel(key) : 0;
  };
  function moveName(id) { var a = (window.PIP_ACTS || {})[id]; return a ? a.move : id; }
  /* How likely Pip is to pull something off: practice, plus how it feels right now. */
  M.mChance = function (key, base) {
    var s = this.B(), n = this.needs || {};
    return Math.max(.05, Math.min(.92, base + (this.mSkill(key) / 100) * .55 - (s.eyes > 70 ? .1 : 0) - ((n.energy || 60) < 25 ? .12 : 0) - (s.grumpy > 60 ? .08 : 0)));
  };
  function variants(id, test) { var a = window.PIP_ACTS[id], pre = id.replace(/\.\d+$/, '.'); return Object.keys(window.PIP_ACTS).filter(function (x) { return x.indexOf(pre) === 0 && test(window.PIP_ACTS[x].v || {}, a.v || {}); }); }
  /* Decided before the act starts, so the animation shows the same result Pip talks about afterwards:
     swaps in the variant that ends that way (game won, lost, rage quit or close call; ball nailed or missed). */
  M.mPlan = function (id) {
    var a = window.PIP_ACTS[id]; if (!a) return id;
    var key = a.fam + '.' + id.split('.')[1], s = this.B(), st = s.streak[key] || { w: 0, l: 0 }, pick = function (l) { return l.length ? l[Math.floor(Math.random() * l.length)] : id; };
    if (a.fam === 'games') {
      var win = Math.random() < this.mChance(key, .28);
      var end = win ? (Math.random() < .3 ? 'close' : 'win') : (st.l >= 2 && s.grumpy >= 30 ? 'rage' : 'lose');
      return pick(variants(id, function (v) { return v.end === end; }));
    }
    if (a.fam === 'ball') { var hit = Math.random() < this.mChance(key, .35); return pick(variants(id, function (v, v0) { return v.win === hit && v.turn === v0.turn; })); }
    if (a.fam === 'martial' && /target|draw|rapid/i.test(a.move)) { var bull = Math.random() < this.mChance(key, .3); return pick(variants(id, function (v) { return bull ? v.face === 'fight' : v.face === 'determined'; })); }
    if (a.fam === 'tricks' && !/bow|robot|moonwalk/i.test(a.move)) { this.mindTrick = this.mindTrick || {}; this.mindTrick[id] = Math.random() < this.mChance(key, .45); }
    return id;
  };
  /* The result of an act that has played. */
  M.mResult = function (id) {
    var a = (window.PIP_ACTS || {})[id]; if (!a) return null;
    var fam = a.fam, mv = a.move, v = a.v || {}, key = fam + '.' + id.split('.')[1], s = this.B(), sk = this.mSkill(key);
    var r = { fam: fam, move: mv, key: key, id: id };
    if (fam === 'games') {
      r.win = v.end === 'win' || v.end === 'close'; r.rage = v.end === 'rage';
      if (/racing/i.test(mv)) { var place = r.win ? 1 : 2 + Math.floor(Math.random() * 3); r.score = place === 1 ? '1st place' : place + (place === 2 ? 'nd' : place === 3 ? 'rd' : 'th') + ' place'; }
      else { var a1 = (v.end === 'close' ? 3 : 2) + Math.floor(Math.random() * 3), b1 = v.end === 'close' ? a1 - 1 : Math.floor(Math.random() * a1); r.score = r.win ? a1 + '-' + b1 : b1 + '-' + a1; }
    } else if (fam === 'ball' && /shoot|dunk|hoop|goal/i.test(mv)) {
      r.win = !!v.win; r.count = r.win ? 4 + Math.floor(Math.random() * 3) : 1 + Math.floor(Math.random() * 3); r.score = r.count + ' out of 6';
      var bs = s.rec[key] || 0; if (r.count > bs) { s.rec[key] = r.count; r.record = bs > 0; }
    } else if (fam === 'ball' || (fam === 'workout' && /burpee|jumping|star|squat|skipping|high-knees|lunges|calf/i.test(id))) {
      r.win = fam === 'ball' ? !!v.win : true;
      var c = Math.round((fam === 'ball' ? 6 : 10) + sk * (fam === 'ball' ? .3 : .25) + rnd(-4, 6)); if (!r.win) c = Math.round(c * .4); r.count = Math.max(2, c);
      var u = { 'keepy-uppy': 'keepy-uppies', header: 'headers', dribble: 'touches', 'basketball-dribble': 'bounces', 'spin-on-finger': 'seconds of ball spinning', crossover: 'crossovers', 'rainbow-flick': 'flicks' }[id.split('.')[1]];
      r.score = r.count + ' ' + (u || mv.toLowerCase());
      var best = s.rec[key] || 0; if (r.win && r.count > best) { s.rec[key] = r.count; r.record = best > 0; }
    } else if (fam === 'tricks' && this.mindTrick && this.mindTrick[id] != null) {
      r.win = this.mindTrick[id]; r.trick = true; delete this.mindTrick[id];
    } else if (fam === 'martial' && /target|draw|rapid/i.test(mv)) {
      r.win = v.face === 'fight'; r.score = r.win ? 'the bullseye' : '3 out of 5';
    } else return { fam: fam, move: mv, key: key, id: id, none: true };
    r.level = this.mPractise(key, r.win === false);
    var st = s.streak[key] || { w: 0, l: 0 };
    if (r.win === true) { st.w++; st.l = 0; } else if (r.win === false) { st.l++; st.w = 0; }
    s.streak[key] = st; r.streak = st;
    return r;
  };

  /* ---------- what Pip is doing now, and finishing it ---------- */
  M.mBegin = function (rec) {
    if (this.mindCur) this.mindFinish(Date.now());
    rec.at = Date.now(); rec.via = this.mindVia || null; this.mindVia = null;
    this.mindCur = rec;
  };
  M.mindFinish = function (now) {
    var c = this.mindCur; if (!c) return null; this.mindCur = null;
    var s = this.B(), frac = Math.min(1, Math.max(0, (now - c.at) / Math.max(5000, c.len || 30000))), out = { fam: c.fam, life: c.life, frac: frac, via: c.via, at: now, results: [] };
    if (frac < .15) return null;
    var self = this, T = this.bToday ? this.bToday() : {};
    if (c.ids) {
      c.ids.forEach(function (id, i) {
        if (frac < (i + 1) / c.ids.length * .85) return;
        var a = (window.PIP_ACTS || {})[id]; if (!a) return;
        self.mAdd(FX[a.fam], 1, ({ workout: 'the workout', ball: 'ball games', tricks: 'my tricks', martial: 'training', hyper: 'running around', clean: 'cleaning', cook: 'cooking ' + (self.mealName || 'lunch').toLowerCase(), phone: 'my phone', games: 'video games', drink: a.move.toLowerCase() })[a.fam]);
        if (a.fam === 'drink') { s.drinks++; s.cause.bladder = s.drinks > 1 ? s.drinks + ' drinks' : a.move.toLowerCase(); T.drankAt = now; if (/milkshake|hot chocolate/i.test(a.move)) s.full = clamp(s.full + 12); if (/cola/i.test(a.move)) { s.restless = clamp(s.restless + 35); out.sugar = true; } out.drink = a.move; }
        if (a.fam === 'cook' && /\.1$/.test(id)) { s.full = clamp(s.full + 55); s.cause.full = a.move.toLowerCase(); out.ate = a.move; }
        if (a.fam === 'needs' && /toilet/.test(id)) { s.bladder = 0; s.drinks = 0; T.weeAt = now; }
        if (a.fam === 'read') out.read = a.move;
        if (a.fam === 'clean' && frac > .8) out.cleaned = true;
        var r = self.mResult(id); if (r && !r.none) out.results.push(r);
      });
    } else if (c.life && LIFEFX[c.life]) {
      var lf = LIFEFX[c.life]; out.fam = lf[0];
      if (FX[lf[0]] && lf[1]) this.mAdd(FX[lf[0]], lf[1] * frac, c.life);
      if (lf[2]) this.mAdd(lf[2], frac, c.life);
      if (c.life === 'wee') { s.bladder = 0; s.drinks = 0; T.weeAt = now; }
      if (c.life === 'snack' || c.life === 'cook') out.ate = c.life === 'cook' ? 'my cooking' : 'snacks';
      if (c.life === 'tv') out.read = 'TV';
    }
    out.last = out.results[out.results.length - 1] || null;
    this.mSave();
    this.mindRes = out;
    var lvl = out.results.filter(function (r) { return r.level; })[0];
    if (lvl && this.log) this.log('did', 'got to level ' + lvl.level + ' at ' + lvl.move.toLowerCase());
    return out;
  };

  /* ---------- deciding what comes next ---------- */
  var DRINKPICK = function (self, after) {
    var h = self.simHour != null && self.simOn && self.simOn() ? self.simHour : new Date().getHours(), t = self.car().outTemp;
    if (after) return (t || 0) >= 28 ? ['Water', 'Water', 'Lemonade'] : ['Water'];
    if ((t || 0) >= 30) return ['Water', 'Lemonade', 'Orange juice', 'Water'];
    if (t != null && t <= 14) return h >= 17 ? ['Hot chocolate', 'Milk'] : ['Tea', 'Hot chocolate'];
    if (h < 11) return ['Tea', 'Orange juice', 'Milk'];
    if (h >= 17) return ['Milk', 'Water', 'Hot chocolate'];       /* no tea or cola late: it would keep Pip up */
    return ['Water', 'Orange juice', 'Lemonade', 'Milkshake', 'Fizzy cola', 'Water'];
  };
  function actsOf(fam, re) { return ((window.PIP_ACTFAMS || {})[fam] || []).filter(function (x) { return !re || re.test(x); }); }
  function q1(fam, re) { var a = actsOf(fam, re); return a.length ? [a[Math.floor(Math.random() * a.length)]] : null; }
  function slug(s) { return String(s).toLowerCase().replace(/[^a-z0-9]+/g, '-'); }

  /* How much Pip likes a family (learned from pats and pokes), 0.4 to 1.8. */
  M.mLike = function (fam) { var v = this.B().like[fam]; return v == null ? 1 : v; };
  M.mLiked = function (fam, d) { if (!fam) return; var s = this.B(); s.like[fam] = Math.max(.4, Math.min(1.8, this.mLike(fam) + d)); this.mSave(); };

  /* How the body and what Pip has learned you like push the day planner towards (or away from) a family, with the reason. */
  M.mNeedK = function (fam) {
    var s = this.B(), m = 1, why = '';
    if (fam === 'drink') { m = .3 + s.thirst / 40; why = 'thirst ' + Math.round(s.thirst) + '%'; }
    else if (fam === 'clean') { m = .3 + s.mess / 45; why = 'room mess ' + Math.round(s.mess) + '%'; }
    else if (SPORT[fam]) { m = (.6 + s.restless / 90) * (s.sweat > 60 ? .4 : 1); why = s.sweat > 60 ? 'already sweaty' : 'fidgety ' + Math.round(s.restless) + '%'; }
    else if (SCREEN[fam]) { m = s.eyes > 65 ? .25 : 1; why = 'tired eyes'; }
    else if (fam === 'window') { m = s.eyes > 55 ? 2 : 1; why = 'resting tired eyes'; }
    else if (fam === 'needs') { m = s.bladder > 60 ? 3 : .6; why = 'bladder ' + Math.round(s.bladder) + '%'; }
    else if (fam === 'cook') { m = s.full > 70 ? .2 : 1; why = 'still full'; }
    else if (fam === 'read') { m = s.restless > 80 ? .5 : 1; why = 'too fidgety to sit'; }
    var lk = this.mLike(fam);
    if (Math.abs(lk - 1) >= .15) why += (why ? ', ' : '') + (lk > 1 ? 'you seem to like it' : 'you poked me last time');
    return [m * lk, why];
  };

  /* Every candidate next step gets a score; the best one over the bar wins. Each has a reason. */
  M.mindDecide = function (res, now, moving) {
    var s = this.B(), n = this.needs || {}, C = [], self = this, ph = this.phase ? this.phase() : 'afternoon';
    var night = ph === 'night', sick = this.sickToday && this.sickToday(), hurt = this.hurtNow ? this.hurtNow() : 0;
    var around = moving || now - (this.lastTouch || 0) < 30 * MIN;
    var last = res && res.last, fam = res && res.fam, chainN = this.mindChainN || 0;
    function add(score, key, o) { o.key = key; o.score = score + Math.random() * 6; C.push(o); }
    var canMove = !moving && !sick && hurt < 5 && !night && (n.energy == null || n.energy > 30);

    /* the car: leaving with a full bladder, arriving after a long drive */
    if (moving) {
      if (s.bladder >= 60 && !this.mindHeld) { add(90, 'holdIt', { face: 'worried', say: ['holdIt'], why: 'left with a full bladder' }); }
      return this.mPick(C, 40);
    }
    if (this.mindArrived) {
      var arr = this.mindArrived;
      if (s.bladder >= 55) add(98, 'toilet', { face: 'worried', say: ['toilet', { c: 'holding it in the car' }], q: q1('needs', /toilet/), why: 'held it the whole drive' });
      else if (!sick && arr > 20 * MIN) add(72, 'arrive', { face: 'happy', say: ['arrive'], q: q1('workout', /big-stretch|toe-touches|side-bends|torso-twists/), why: 'sat in the car for ' + Math.round(arr / MIN) + ' min' });
    }

    /* the body's urgent needs */
    if (s.bladder >= 80) add(100, 'toilet', { face: 'worried', say: ['toilet', { c: s.cause.bladder || 'water' }], q: q1('needs', /toilet/), why: 'bladder ' + Math.round(s.bladder) + '% after ' + (s.cause.bladder || 'drinks') });
    if (res && SPORT[fam] && s.sweat >= 35 && s.thirst >= 50) add(92, 'sportDrink', { face: 'sweaty', say: ['sportDrink', { c: s.cause.thirst || 'that' }], q: this.mDrinkQ(DRINKPICK(this, true)), why: 'sweaty and thirsty after ' + (s.cause.thirst || 'sport'), then: !night && canMove ? { k: 'cooldown', at: 0, face: 'chill', say: 'Cool-down stretch... ahh 🙆', q: q1('workout', /big-stretch|toe-touches|tree-pose|shoulder-rolls/), why: 'stretching after sport', pr: 30 } : null });
    else if (s.thirst >= 75) add(82, 'thirsty', { face: 'happy', say: ['thirsty'], q: this.mDrinkQ(DRINKPICK(this, false)), why: 'thirst ' + Math.round(s.thirst) + '%' + (s.cause.thirst ? ' (' + s.cause.thirst + ')' : '') });
    if (s.sweat >= 70 && !night && !(res && SPORT[fam] && s.thirst >= 50)) add(63, 'shower', { face: 'sweaty', say: ['shower'], shower: 1, why: 'sweat ' + Math.round(s.sweat) + '% after ' + (s.cause.sweat || 'exercise') });
    if ((n.energy || 100) < 22 && res) add(74, 'tired', { face: 'sleepy', say: ['tired', { c: s.cause.thirst || 'that' }], life: 'nap', why: 'energy ' + Math.round(n.energy) + '%' });

    /* results: wins, losses, records, retries */
    if (last && last.fam === 'games') {
      var g = last.move, st = last.streak || {};
      if (last.win === false && (st.l >= 3 || st.l >= 2 && s.grumpy >= 30)) {
        add(86, 'rage', { face: last.rage ? 'sulky' : 'angry', say: last.rage ? ['calm'] : ['rage', { g: g }], q: q1('window', /look-outside|watch-the-weather|wave-at-a-bird/), why: 'lost ' + g + ' ' + st.l + ' times in a row', diary: 'rage-quit ' + g.toLowerCase() + ' after losing ' + st.l + ' in a row',
          intent: { k: 'rematch.' + last.key, at: now + rnd(60, 120) * MIN, face: 'proud', say: ['rematchLater', { g: g }], q: [last.id], why: 'promised a rematch with ' + g, pr: 25, fam: 'games' } });
        C[C.length - 1].grumpy = 30;
      } else if (last.win === false && chainN < 2 && s.eyes < 80 && (n.energy || 100) > 25) {
        add(70, 'rematch', { face: 'proud', say: ['rematch', { s: last.score, g: g }], q: [last.id.replace(/\.\d+$/, '.' + Math.floor(Math.random() * 4))].filter(function (x) { return window.PIP_ACTS[x]; }).concat([last.id]).slice(0, 1), why: 'lost ' + g + ' ' + last.score + ', wants a rematch' });
        C[C.length - 1].grumpy = 15;
      } else if (last.win) {
        if (st.w >= 3) add(52, 'streak', { face: 'proud', say: ['streak', { n: st.w, g: g }], why: st.w + ' wins in a row at ' + g, diary: 'won ' + st.w + ' games of ' + g.toLowerCase() + ' in a row' });
        else add(46, 'won', { face: 'proud', say: ['won', { s: last.score, g: g }], why: 'won ' + g + ' ' + last.score, diary: 'beat ' + g.toLowerCase() + ' ' + last.score });
        C[C.length - 1].grumpy = -20;
      }
    }
    if (last && last.trick) {
      var tries = (res.via && /^retry(\d)/.exec(res.via)) ? +/^retry(\d)/.exec(res.via)[1] : 0;
      if (!last.win && tries < 2 && canMove) { add(73, 'retry' + (tries + 1), { face: 'proud', say: ['retry'], q: [last.id], why: 'fell on the ' + last.move.toLowerCase() + ', try ' + (tries + 2) }); C[C.length - 1].grumpy = 8; }
      else if (!last.win) add(48, 'giveup', { face: 'sulky', say: ['giveup'], why: 'failed the ' + last.move.toLowerCase() + ' 3 times', intent: { k: 'practise.' + last.key, at: now + rnd(40, 90) * MIN, face: 'proud', say: ['practiseLater', { g: last.move.toLowerCase() }], q: [last.id], why: 'practising the ' + last.move.toLowerCase() + ' as planned', pr: 20, fam: last.fam, via: 'retry0' } });
      else if (tries > 0) add(66, 'nailed', { face: 'celebrate', say: ['nailed'], why: 'landed the ' + last.move.toLowerCase() + ' on try ' + (tries + 1), diary: 'finally landed a ' + last.move.toLowerCase() });
    }
    var recs = res ? res.results.filter(function (r) { return r.record; }) : [];
    if (recs.length) add(50, 'record', { face: 'proud', say: ['record', { s: recs[0].score }], why: 'beat its record at ' + recs[0].move, diary: 'set a new record: ' + recs[0].score });
    var lv = res ? res.results.filter(function (r) { return r.level; })[0] : null;
    if (lv) add(49, 'level', { face: 'proud', say: ['level', { g: lv.move.toLowerCase(), n: lv.level }], why: 'practice paid off at ' + lv.move });
    if (last && last.fam === 'martial' && last.score) add(44, 'hits', { face: last.win ? 'proud' : 'happy', say: last.win ? 'Hit the bullseye! 🎯 My aim is getting better!' : '3 out of 5. Not bad! More practice 🎯', why: 'target practice: ' + last.score });

    /* food, mess, eyes, fidgets */
    if (res && res.sugar) add(80, 'sugar', { face: 'excited', say: ['sugar'], q: q1('hyper', /leap|bunny|zig-zag|run-laps/), why: 'fizzy cola: sugar rush', intent: { k: 'crash', at: now + rnd(4, 8) * MIN, face: 'sleepy', say: ['crash'], life: 'doze', why: 'sugar crash after the cola', pr: 30 } });
    if (res && res.ate && s.full >= 80 && ['lunch', 'slump', 'afternoon', 'evening'].indexOf(ph) >= 0 && (n.energy || 100) < 75)
      add(76, 'coma', { face: 'sleepy', say: ['coma', { c: (s.cause.full || 'food') }], life: 'doze', why: 'tummy ' + Math.round(s.full) + '% full after ' + (s.cause.full || 'eating'), diary: 'had a food coma after ' + (s.cause.full || 'eating'),
        intent: s.mess >= 45 ? { k: 'dishes', at: now + rnd(15, 25) * MIN, face: 'happy', say: ['dishesLater'], q: (q1('clean', /sweep|mop|wipe|tidy/) || []), why: 'promised to do the dishes', pr: 20, fam: 'clean' } : null });
    else if (res && res.ate && s.mess >= 50) add(64, 'dishes', { face: 'happy', say: ['dishes'], q: q1('clean', /sweep|mop|wipe|tidy/), why: 'cooking made a mess (' + Math.round(s.mess) + '%)' });
    if (s.mess >= 70 && !night && !sick) add(62, 'mess', { face: 'worried', say: ['mess', { c: s.cause.mess || 'everything' }], fam: 'clean', n: 2, why: 'room mess ' + Math.round(s.mess) + '% from ' + (s.cause.mess || 'the day') });
    if (res && res.cleaned && s.mess < 30) add(47, 'proudClean', { face: 'proud', say: ['proudClean'], why: 'just cleaned the room', diary: 'made my room sparkle' });
    if (s.eyes >= 70 && !night) add(68 + (s.eyes - 70) * 1.2, 'eyes', { face: 'sleepy', say: ['eyes'], q: q1('window', /look-outside|wave-at-a-bird|count-the-cars|watch-the-weather/), why: 'eyes ' + Math.round(s.eyes) + '% tired from ' + (s.cause.eyes || 'screens') });
    if (s.restless >= 75 && canMove) {
      var opts = ['hyper', 'ball', 'tricks', 'workout'], best = null, bs = 0;
      opts.forEach(function (f) { var v = self.mLike(f) * rnd(.6, 1.4); if (v > bs) { bs = v; best = f; } });
      add(60, 'restless', { face: 'excited', say: ['restless'], fam: best, n: 1, why: 'fidgety ' + Math.round(s.restless) + '% after sitting still (picked ' + best + ', likes it ' + this.mLike(best).toFixed(1) + 'x)' });
    }
    if (s.grumpy >= 60 && canMove && !(this.silent && this.silent()) && !(last && last.fam === 'games')) add(56, 'steam', { face: 'angry', say: ['steam'], q: q1('martial', /jab|hook|uppercut|block|kick/), why: 'grumpy ' + Math.round(s.grumpy) + '%' });
    if ((n.hunger || 100) < 25 && !night) add(61, 'hungry', { face: 'hungry', say: ['hungry'], life: 'snack', why: 'hunger ' + Math.round(n.hunger) + '%' });

    /* inspired by what it just read or watched */
    if (res && res.read) {
      if (/sport/i.test(res.read) && canMove) add(58, 'inspiredBall', { face: 'excited', say: ['inspiredBall'], fam: 'ball', n: 2, why: 'watched sport on TV' });
      if (/cookbook/i.test(res.read) && (n.hunger || 100) < 75 && !night) add(57, 'inspiredCook', { face: 'happy', say: ['inspiredCook'], meal: 1, why: 'read a cookbook while a bit hungry' });
      if (/sad/i.test(res.read)) add(55, 'sad', { face: 'sad', say: ['sad'], life: around ? 'attention' : null, why: 'read a sad story' });
      if (/scary|spooky/i.test(res.read)) add(53, 'scared', { face: 'scared', say: ['scared'], why: 'watched something scary' });
    }
    if ((n.fun || 100) < 25 && !night && res) add(42, 'bored', { face: 'bored', say: null, fam: 'bored', n: 1, why: 'fun ' + Math.round(n.fun) + '%' });

    /* plans made earlier */
    var due = s.intents.filter(function (it) { return it.at <= now && !(it.cond === 'notSick' && sick) && !(SPORT[it.fam] && !canMove); });
    due.forEach(function (it) { add(50 + (it.pr || 0), 'intent', { face: it.face, say: it.say, q: it.q, life: it.life, fam: it.famRun, why: it.why, intentK: it.k, via: it.via }); });
    s.intents = s.intents.filter(function (it) { return now - it.at < 8 * 3600000; });

    if (night) C = C.filter(function (c) { return /toilet|thirsty|tired|intent/.test(c.key) && !c.fam; });
    if (sick) C = C.filter(function (c) { return !c.fam || c.fam === 'bored'; });
    return this.mPick(C, chainN >= 3 ? 80 : 40);
  };
  M.mPick = function (C, bar) { C.sort(function (a, b) { return b.score - a.score; }); return C[0] && C[0].score >= bar ? C[0] : null; };
  M.mDrinkQ = function (names) {
    var nm = this.pick(names), ids = actsOf('drink').filter(function (x) { return x.indexOf('drink.' + slug(nm) + '.') === 0; });
    return ids.length ? [this.pick(ids)] : q1('drink', /water/);
  };

  /* Carries out a decision: says why, then (after the line) starts the next thing. */
  M.mindRun = function (d, now) {
    var s = this.B(), self = this, res = function (x) { return Array.isArray(x) ? self.mLine(x[0], x[1]) : x; };
    d.say = res(d.say); if (d.intent) d.intent.say = d.intent.say; if (d.grumpy) s.grumpy = clamp(s.grumpy + d.grumpy);
    if (d.key === 'holdIt') this.mindHeld = true;
    this.mLog(hm(now) + ' · ' + d.why + (d.q || d.life || d.fam || d.meal || d.shower ? ' → ' + this.mLabel(d) : ''));
    if (d.diary && this.log) this.log('did', d.diary);
    if (d.intent) { s.intents = s.intents.filter(function (it) { return it.k !== d.intent.k; }); s.intents.push(d.intent); if (s.intents.length > 5) s.intents.shift(); }
    if (d.then) { var th = d.then; th.at = now; s.intents = s.intents.filter(function (it) { return it.k !== th.k; }); s.intents.push(th); }
    if (d.intentK) s.intents = s.intents.filter(function (it) { return it.k !== d.intentK; });
    this.mSave();
    var go = d.q || d.life || d.fam || d.meal || d.shower;
    this.mindChainN = go ? (this.mindChainN || 0) + 1 : this.mindChainN || 0;
    if (d.say) { this.noVia = true; this.play(d.face || 'happy', d.say, go ? 4200 : 6500); this.noVia = false; }
    if (go) this.mindNext = { d: d, at: now + (d.say ? 4300 : 0) };
    this.lastPlan = { pick: d.key, top: 'follow-up', why: d.why };
    this.nextRandom = Math.max(this.nextRandom || 0, now + 30000);
  };
  M.mLabel = function (d) {
    if (d.shower) return 'a shower';
    if (d.q && d.q[0] && window.PIP_ACTS[d.q[0]]) return window.PIP_ACTS[d.q[0]].move;
    if (d.meal) return 'cook a meal';
    if (d.fam) return ((window.PIP_ACTF || {})[d.fam] || {}).label || d.fam;
    return ({ nap: 'a nap', doze: 'a doze', snack: 'a snack', attention: 'ask you for a hug' })[d.life] || d.life;
  };
  M.mStart = function (d, now) {
    this.mindVia = d.via || d.key;
    var id = null;
    if (d.shower) { this.mindVia = null; this.mShower(); return true; }
    if (d.q && d.q.length) { this.actQueue = d.q.slice(); id = 'x_' + window.PIP_ACTS[d.q[0]].fam + '_q'; }
    else if (d.meal && this.brainDo) { var h = this.phase(); id = this.brainDo('meal:' + (h === 'waking' || h === 'morning' ? 'breakfast' : h === 'evening' || h === 'night' ? 'dinner' : 'lunch'), 'meal'); }
    else if (d.fam) { if (d.n) { this.actQueue = this.actPick(d.fam, d.n); id = 'x_' + d.fam + '_q'; } else id = 'x_' + d.fam; }
    else if (d.life && this.constructor.LIFE[d.life]) id = d.life;
    if (!id) { this.mindVia = null; return false; }
    this.lastPlan = { pick: id, top: 'follow-up: ' + d.key, why: d.why };
    this.startLife(id, now);
    return true;
  };

  /* Called from brainDue every tick. Returns true when it started something (or is about to). */
  M.mindStep = function (now, moving) {
    if (this.airborne || this.grab || this.state.more || this.waiting || this.chainName) return false;
    var asleep = ['sleep', 'nap', 'doze'].indexOf(this.mood) >= 0;
    /* the car: count the trip, notice arriving */
    if (moving) { this.mindDrive = this.mindDrive || now; this.mindStop = 0; }
    else if (this.mindDrive) { this.mindStop = this.mindStop || now; if (now - this.mindStop > 15000) { this.mindArrived = this.mindStop - this.mindDrive; this.mindDrive = 0; this.mindHeld = false; } }
    /* a line was said: now start the next thing */
    if (this.mindNext) {
      var nx = this.mindNext;
      if (now - (this.userT || 0) < 20000) { this.mindNext = null; return false; } /* you tapped something: drop the plan */
      if (now < nx.at) return true;
      if (this.showing && this.mood !== (nx.d.face || 'happy')) { if (now - nx.at > 20000) this.mindNext = null; return true; }
      this.mindNext = null;
      return this.mStart(nx.d, now);
    }
    /* something just finished: work out what it did to the body, and what follows */
    if (this.mindCur && !this.activity && !this.showing) this.mindFinish(now);
    if (asleep || this.activity && ['quiet', 'mood'].indexOf(this.activity) < 0 || this.showing) return false;
    if (now - (this.userT || 0) < 45000) return false;
    var res = this.mindRes && now - this.mindRes.at < 3 * MIN ? this.mindRes : null;
    /* nothing just ended: urgent needs every 30 s; everything else when the planner is about to choose anyway */
    var near = !!res || !!this.mindArrived || now >= (this.nextRandom || 0) - 5000;
    if (!near) { if (now - (this.mindAt || 0) < 30000) return false; this.mindAt = now; }
    this.mindRes = null;
    var d = this.mindDecide(res, now, moving);
    this.mindArrived = 0;
    if (!d) { if (res) this.mindChainN = 0; return false; }
    if (!near && d.score < 80 && d.key !== 'intent') return false;
    this.mindRun(d, now);
    return true;
  };

  /* A shower and a towel rub (the same pictures as after football). */
  M.mShower = function () {
    var self = this, s = this.B(); s.sweat = 0; this.mSave();
    this.activity = 'shower'; this.mBegin({ life: 'shower', len: 15000 });
    this.runChain('shower', [
      { m: 'chill', say: false, tools: ['shower'], sfx: 'shower', fx: 'shower', fxEvery: 60, bubble: 'Quick shower! 🚿 La la laaa...', ms: 7000 },
      { m: 'shy', say: false, tools: ['towel'], sfx: 'towel', bubble: 'Rub rub rub! 🧺', ms: 3500 },
      { m: 'fresh', say: this.pick(['Squeaky clean! ✨', 'Fresh as a daisy! 🌼', 'Ahh, much better! ✨']), ms: 4000 }
    ], function () { self.activity = null; self.setFace('neutral'); });
  };

  /* A failed trick: wobble, nearly fall over, dizzy. */
  M.mStumble = function () {
    var x = this.bx || 0, b = this.$('bd-breath'); if (!b) return;
    if (this.faceOnly) this.faceOnly(this.constructor.MOODS.dizzy ? 'dizzy' : 'worried');
    this.bubble(this.pick(['Whoa-whoa-whoa! 😵', 'Wobble wobble... oof! 😵‍💫', 'Uh oh... *thud* 🙃']));
    if (this.sfx) this.sfx('boing');
    var a = b.animate([0, -9, 7, -12, 10, -4, 0].map(function (d, i) { return { transform: 'translateX(' + x + 'px) translateY(' + (i === 4 ? 30 : 0) + 'px) rotate(' + d + 'deg)', transformOrigin: '960px 640px' }; }), { duration: 1300, easing: 'ease-in-out' });
    (this.sceneAs = this.sceneAs || []).push(a);
  };

  /* ---------- what Pip is thinking ---------- */
  M.mindThought = function () {
    var s = this.B(), n = this.needs || {}, f = [];
    if (s.bladder >= 60) f.push('I need the toilet soon');
    if (s.thirst >= 60) f.push('I\'m thirsty');
    if ((n.hunger || 100) < 30) f.push('I\'m hungry');
    if (s.full >= 80) f.push('I\'m stuffed');
    if (s.sweat >= 40) f.push('I\'m sweaty');
    if ((n.energy || 100) < 30) f.push('I\'m sleepy');
    if (s.eyes >= 60) f.push('my eyes are tired');
    if (s.restless >= 65) f.push('I\'m fidgety');
    if (s.grumpy >= 50) f.push('I\'m grumpy');
    if (s.mess >= 60) f.push('my room is messy');
    if ((n.fun || 100) < 30) f.push('I\'m bored');
    if ((n.social || 100) < 30) f.push('I miss you');
    var txt = f.length ? f.slice(0, 3).join(', ').replace(/, ([^,]*)$/, ' and $1') + '.' : 'I feel great right now!';
    txt = txt.charAt(0).toUpperCase() + txt.slice(1);
    var lg = s.log[s.log.length - 1];
    if (lg && Date.now() - lg.t < 2 * 3600000) txt += ' Last thing I decided: ' + lg.x.replace(/^[^·]*· /, '') + '.';
    var it = s.intents.slice().sort(function (a, b) { return a.at - b.at; })[0];
    if (it) txt += ' Later: ' + it.why + ' (around ' + hm(Math.max(Date.now(), it.at)) + ').';
    var sk = Object.keys(s.skill).sort(function (a, b) { return s.skill[b] - s.skill[a]; })[0];
    if (sk && Math.random() < .5) txt += ' I\'m best at ' + sk.split('.')[1].replace(/-/g, ' ') + ' (level ' + this.mLevel(sk) + ').';
    return txt;
  };
  M.mindAnswer = function () { this.play('smart', '💭 ' + this.mindThought(), 11000); };
  M.mindBars = function () {
    var s = this.B(), bad = { thirst: 1, bladder: 1, sweat: 1, mess: 1, eyes: 1, restless: 1, grumpy: 1 };
    return BODY.map(function (k) { var v = Math.round(s[k]); var c = bad[k] ? (v > 75 ? '#FF5A3C' : v > 50 ? '#FFB547' : '#3EE8FF') : '#3EE8FF'; return { label: BODYNAME[k], val: String(v), bar: 'width: ' + v + '%; background: ' + c }; });
  };
  M.mindLines = function () {
    var s = this.B(), out = s.log.slice(-6).reverse().map(function (l) { return { text: l.x }; });
    s.intents.forEach(function (it) { out.push({ text: '⏳ plans: ' + it.why + ' (' + hm(Math.max(Date.now(), it.at)) + ')' }); });
    if (!out.length) out.push({ text: 'No decisions yet. Pip decides after each activity.' });
    return out;
  };

  window.PIP_MIXINS = (window.PIP_MIXINS || []).concat([function (pip) {
    var proto = Object.getPrototypeOf(pip);
    Object.keys(M).forEach(function (k) { proto[k] = M[k]; });
    /* remember what Pip is doing, so the end of it can be worked out */
    var run0 = proto.actRun;
    if (run0) proto.actRun = function () { this.mindManual = true; var r = run0.apply(this, arguments); this.mindManual = false; return r; };
    var sc0 = proto.actScene;
    if (sc0) proto.actScene = function () {
      var self = this, q = this.actQueue ? this.actQueue.slice() : null;
      if (q && !this.mindManual) { q = q.map(function (id) { return self.mPlan(id); }); this.actQueue = q.slice(); }
      var r = sc0.apply(this, arguments);
      if (q && q.length && window.PIP_ACTS[q[0]]) {
        this.mBegin({ fam: window.PIP_ACTS[q[0]].fam, ids: q, len: r });
        var ms = (r - 800) / q.length;
        q.forEach(function (id, i) { if (self.mindTrick && self.mindTrick[id] === false) self.later(i * ms + 5300, function () { self.mStumble(); }); });
      }
      return r;
    };
    var sl0 = proto.startLife;
    proto.startLife = function (id, now) {
      if (!this.mindVia) {
        this.mindChainN = 0;
        var fm = id && /^x_([a-z]+)$/.exec(id);
        if (fm) { var k2 = this.mNeedK(fm[1]); if ((k2[0] >= 1.5 || k2[0] <= .5) && k2[1]) this.mLog(hm(Date.now()) + ' · chose ' + (((window.PIP_ACTF || {})[fm[1]] || {}).label || fm[1]) + ' (' + k2[1] + ')'); }
      }
      if (id && id.indexOf('x_') !== 0 && ['quiet', 'mood', 'act'].indexOf(id) < 0) { var via = this.mindVia; this.mBegin({ life: id, len: 40000 }); this.mindCur.via = via; }
      if (id && id.indexOf('x_') !== 0) this.mindVia = null;
      var r = sl0.apply(this, arguments);
      if (this.mindCur && this.mindCur.life === id) this.mindCur.len = Math.max(10000, (this.nextRandom || 0) - Date.now() - 40000);
      return r;
    };
    /* the follow-up layer runs first in the tick, before the timetable */
    var bd0 = proto.brainDue;
    proto.brainDue = function (now, moving) {
      try { this.mindTick(now, moving); } catch (e) { /* keep going */ }
      var went = false; try { went = this.mindStep(now, moving); } catch (e) { went = false; this.mindNext = null; }
      if (went) return true;
      return bd0 ? bd0.call(this, now, moving) : null;
    };
    /* learning what you like: kindness during an activity makes Pip choose it more; hurting makes it choose it less */
    function curFam(self) { var c = self.mindCur; if (c) return c.fam || (LIFEFX[c.life] || [])[0]; var r = self.mindRes; return r && Date.now() - r.at < 90000 ? r.fam : null; }
    ['pat', 'pet', 'stroke'].forEach(function (k) { var f0 = proto[k]; if (!f0) return; proto[k] = function () { this.mLiked(curFam(this), .05); var s = this.B(); s.grumpy = clamp(s.grumpy - 6); return f0.apply(this, arguments); }; });
    var h0 = proto.hurt; if (h0) proto.hurt = function (part, amt) { this.mLiked(curFam(this), -.08 * (amt || 1)); var s = this.B(); s.grumpy = clamp(s.grumpy + 7 * (amt || 1)); return h0.apply(this, arguments); };
    /* the planner: what Pip's body feels and what you like change its choices too */
    var L2 = window.PIP_LIFE2 || {};
    Object.keys(L2).forEach(function (k) {
      var n0 = L2[k].need, fam = k.slice(2);
      L2[k].need = function (n) { var base = n0 ? n0(n) : 1, p = window.__pip; if (!p || !p.mNeedK) return base; return base * p.mNeedK(fam)[0]; };
    });
    /* a sick day: plan to play once better */
    var sick0 = proto.healthMorning;
    if (sick0) proto.healthMorning = function () {
      var r = sick0.apply(this, arguments);
      if (r && r[0] === 'sick') { var s = this.B(), t = new Date(); t.setDate(t.getDate() + 1); t.setHours(8, 30, 0, 0); s.intents = s.intents.filter(function (x) { return x.k !== 'better'; }); s.intents.push({ k: 'better', at: t.getTime(), cond: 'notSick', face: 'excited', say: ['better'], fam: 'ball', famRun: 'ball', why: 'play football once better, as promised', pr: 25 }); this.mSave(); }
      return r;
    };
  }]);
  /* names the Showcase uses */
  window.PIP_MIND = { body: BODY, fx: FX, lines: L };
})();
