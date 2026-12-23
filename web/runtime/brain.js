/* Pip's daily brain: things at set times (breakfast, workout, lunch, cleaning, dinner, reading, diary),
   drinks through the day, reminders for the driver to drink water, medicine on sick days, a diary of
   everything Pip did today, and hands-free games for the ride.
   Mixed into Pip by Buddy.html (window.PIP_MIXINS). */
(function () {
  'use strict';
  var MIN = 60000;

  /* [id, from, to (minutes after midnight), what, days (optional, 0 = Sunday)] */
  var SCHEDULE = [
    ['window_am', 6 * 60 + 30, 8 * 60, 'x_window'],
    ['breakfast', 7 * 60 + 15, 9 * 60 + 30, 'meal:breakfast'],
    ['workout', 7 * 60 + 40, 10 * 60 + 30, 'x_workout'],
    ['bigclean', 10 * 60, 12 * 60, 'x_clean', [6]],
    ['drink_am', 10 * 60 + 30, 11 * 60 + 30, 'drink:am'],
    ['lunch', 12 * 60 + 15, 14 * 60, 'meal:lunch'],
    ['drink_pm', 15 * 60 + 15, 16 * 60 + 15, 'drink:pm'],
    ['ballgame', 16 * 60, 17 * 60 + 30, 'x_ball', [1, 3, 5, 6, 0]],
    ['tidy', 16 * 60 + 30, 18 * 60, 'x_clean'],
    ['dinner', 18 * 60 + 15, 20 * 60, 'meal:dinner'],
    ['window_pm', 19 * 60, 20 * 60, 'x_window'],
    ['evening', 20 * 60, 21 * 60 + 15, 'x_read'],
    ['diary', 20 * 60 + 45, 21 * 60 + 45, 'diary']
  ];
  var MEALS = { breakfast: ['Pancakes', 'Fried eggs', 'Toast', 'Fruit salad'], lunch: ['Soup', 'Noodles', 'Pizza', 'Toast'], dinner: ['BBQ sausages', 'Noodles', 'Soup', 'Pizza'] };
  var DRINKS = { am: ['Tea', 'Milk', 'Orange juice', 'Water'], pm: ['Lemonade', 'Milkshake', 'Water', 'Orange juice'], hot: ['Water', 'Lemonade', 'Water'], any: ['Water', 'Water', 'Tea', 'Orange juice', 'Milk'] };
  function slug(s) { return s.toLowerCase().replace(/[^a-z0-9]+/g, '-'); }
  function hm(t) { var d = new Date(t), h = d.getHours(), m = d.getMinutes(); return ((h + 11) % 12 + 1) + ':' + (m < 10 ? '0' : '') + m + (h < 12 ? 'am' : 'pm'); }

  var M = {};
  M.bToday = function () { var T = this.memory().today; T.sched = T.sched || {}; T.diary2 = T.diary2 || []; return T; };

  /* Called every tick, just before the planner. Returns a life id to start now, or null. */
  M.brainDue = function (now, moving) {
    var said = this.brainCar(now);
    if (said) return null;
    if (this.airborne || this.grab || this.showing || this.waiting || this.chainName || this.state.more) return null;
    if (['sleep', 'nap', 'doze'].indexOf(this.mood) >= 0) return null;
    if (now - (this.userT || 0) < 45000) return null;
    if (now - (this.brainAt || 0) < 20000) return null;
    this.brainAt = now;
    var d = new Date(now), mins = d.getHours() * 60 + d.getMinutes(), T = this.bToday(), self = this;
    if (this.simHour != null && this.simOn && this.simOn()) mins = Math.round(this.simHour * 60);

    /* morning: what Pip remembers about yesterday, or that it feels poorly */
    if (mins >= 6 * 60 && !T.sched.morningMsg) {
      T.sched.morningMsg = now; this.memSave();
      var msg = this.healthMorning && this.healthMorning();
      if (msg) { this.play(msg[0], msg[1], 8000); this.nextRandom = now + 30000; return null; }
    }
    /* the driver: a sip of water every hour (every 40 minutes when it's hot), only when someone is around */
    var hot = (this.car().outTemp || 0) >= 30, gap = (hot ? 40 : 60) * MIN;
    var around = moving || now - (this.lastTouch || 0) < 30 * MIN;
    if (around && mins >= 7 * 60 && mins <= 22 * 60 && now - (T.waterTold || this.bootAt || now) > gap && !(this.silent && this.silent())) {
      T.waterTold = now; this.memSave();
      this.play('happy', this.pick(['Reminder: have a sip of water! 💧 Your brain is 75% water, you know.', 'Water break! 💧 Stay hydrated, ' + (this.driverName ? this.driverName() : 'buddy') + '!', 'Have you had some water lately? 💧 I just had mine!', hot ? 'It\'s ' + Math.round(this.car().outTemp) + '° out! Drink some water! 💧🥵' : 'Glug glug! Time for some water. 💧']), 7000);
      if (!moving && this.bodyOn()) { var w = (window.PIP_ACTFAMS.drink || []).filter(function (x) { return /^drink\.water\./.test(x); }); if (w.length) setTimeout(function () { if (!self.showing && !self.airborne) { self.activity = 'x_drink'; self.actRun(self.pick(w)); } }, 7500); }
      return null;
    }
    /* sick day medicine */
    if (!moving && this.medDue && this.medDue(now)) { var md = (window.PIP_ACTFAMS.sick || []).filter(function (x) { return /medicine-on-a-spoon|pill-with-water/.test(x); }); this.actQueue = [this.pick(md)]; return 'x_sick_q'; }
    if (moving) {
      /* while driving: hands-free games now and then */
      if (now - (T.rideAt || 0) > 25 * MIN && Math.random() < .25) { T.rideAt = now; return 'x_ride'; }
      return null;
    }
    if (this.sickToday && this.sickToday()) {
      /* sick: mostly rest, a cough or a shiver now and then */
      if (now - (T.sickRest || 0) > 50 * MIN) { T.sickRest = now; this.memSave(); return 'nap'; }
      return null;
    }
    /* the timetable */
    var day = d.getDay();
    for (var i = 0; i < SCHEDULE.length; i++) {
      var s = SCHEDULE[i];
      if (T.sched[s[0]] || mins < s[1] || mins > s[2]) continue;
      if (s[4] && s[4].indexOf(day) < 0) continue;
      if (s[0] === 'workout' && T.did && T.did.indexOf('x_workout') >= 0) { T.sched[s[0]] = now; continue; }
      T.sched[s[0]] = now; this.memSave();
      return this.brainDo(s[3], s[0]);
    }
    /* drinks through the day, toilet after a while */
    if (mins >= 7 * 60 && mins <= 21 * 60 && now - (T.drankAt || 0) > 100 * MIN) { T.drankAt = now; return this.brainDo('drink:' + (hot ? 'hot' : 'any'), 'drink'); }
    if (mins >= 8 * 60 && now - (T.weeAt || now - 60 * MIN) > 190 * MIN) { T.weeAt = now; var t = (window.PIP_ACTFAMS.needs || []).filter(function (x) { return /need-the-toilet/.test(x); }); if (t.length) { this.actQueue = [this.pick(t)]; return 'x_needs_q'; } }
    return null;
  };
  /* ---------- the car: speed records, distance today, range comparisons, rest breaks ---------- */
  var PLACES = [[25, 'to the next suburb and back'], [45, 'to the springs and back'], [110, 'to the national park'], [130, 'to the small town and back'], [250, 'to the big park'], [320, 'to the river town'], [640, 'to the river town and back'], [1000, 'to the next town']];
  M.brainCar = function (now) {
    var v = this.speed(), T = this.bToday(), dt = Math.min(5, (now - (this.carT || now)) / 1000); this.carT = now;
    if (v == null) return false;
    /* distance and time on the road today */
    T.km = (T.km || 0) + v * dt / 3600;
    if (v > 5) { this.driveFrom = this.driveFrom || now; this.stillFrom = 0; } else { this.stillFrom = this.stillFrom || now; if (now - this.stillFrom > 10 * MIN) this.driveFrom = 0; }
    if (this.showing || this.airborne || this.waiting || this.chainName) return false;
    var self = this, go = function (key, gap, face, text) { if (now - ((T.cc || (T.cc = {}))[key] || 0) < gap) return false; T.cc[key] = now; self.memSave(); self.play(face, text, 7000); self.nextRandom = now + 40000; return true; };
    /* a new top speed today, on the open road */
    var best = T.best || 0;
    if (v >= 80 && v > best + 4) { T.best = Math.round(v); if (best >= 60 && go('best', 20 * MIN, 'excited', this.pick(['New top speed today: ' + T.best + ' km/h! 🏁 Wheee!', T.best + ' km/h! My antenna is flapping in the wind! 💨', 'Whoa, ' + T.best + '! Open road, NT style! 🛣️']))) return true; }
    /* very fast: a gentle word (the NT open-road limit is usually 130, many roads are 100 or 110) */
    if (v >= 135 && go('fast', 10 * MIN, 'scared', this.pick(['Eek! ' + Math.round(v) + ' km/h! Can we slow down a bit? 😰', 'Too fast for me! My bolts are rattling! 🔩😬']))) return true;
    /* a rest break every two hours (driver fatigue) */
    if (this.driveFrom && now - this.driveFrom > 120 * MIN && go('rest', 30 * MIN, 'worried', this.pick(['We\'ve been driving for two hours! Time for a rest stop? ☕ Stop, revive, survive!', 'Two hours on the road! Let\'s stretch our legs soon. 🦵☕']))) return true;
    /* distance milestones */
    var km = Math.floor(T.km || 0), mile = [50, 100, 200, 300, 500].filter(function (k) { return km >= k && !(T.miles || []).includes(k); })[0];
    if (mile) { T.miles = (T.miles || []).concat([mile]); this.log('did', 'went ' + mile + ' km in the car with you'); if (go('mile' + mile, 0, 'celebrate', this.pick(['We\'ve driven ' + mile + ' km today! 🎉 Road trip!', mile + ' km today! My wheels... I mean your wheels... are happy! 🚗💨']))) return true; }
    /* range: how far we could go, now and then while stopped or cruising */
    var r = this.range();
    if (r != null && r > 120 && v < 90 && Math.random() < .002) {
      var pl = PLACES.filter(function (x) { return x[0] <= r; }).pop();
      if (pl && go('range', 90 * MIN, 'smart', this.pick([Math.round(r) + ' km in the tank! That\'s enough to get ' + pl[1] + '! ⛽', 'We could drive ' + pl[1] + ' with ' + Math.round(r) + ' km of fuel! 🗺️']))) return true;
    }
    return false;
  };
  /* Turns a timetable entry into something to start. */
  M.brainDo = function (what, id) {
    var self = this;
    if (what.indexOf('meal:') === 0) {
      var dish = this.pick(MEALS[what.slice(5)]), base = 'cook.' + slug(dish) + '.';
      this.actQueue = [base + '0', base + '1']; this.mealName = dish;
      this.bToday().drankAt = this.bToday().drankAt || Date.now() - 60 * MIN;
      return 'x_cook_q';
    }
    if (what.indexOf('drink:') === 0) {
      var dr = this.pick(DRINKS[what.slice(6)] || DRINKS.any), ids = (window.PIP_ACTFAMS.drink || []).filter(function (x) { return x.indexOf('drink.' + slug(dr) + '.') === 0; });
      this.bToday().drankAt = Date.now();
      if (ids.length) { this.actQueue = [this.pick(ids)]; return 'x_drink_q'; }
      return 'x_drink';
    }
    if (what === 'diary') { setTimeout(function () { self.diaryTime(); }, 10); return 'quiet'; }
    return what;
  };

  /* ---------- the diary: everything Pip did today, with times ---------- */
  M.dayDid = function () { return this.bToday().diary2; };
  M.dayRecap = function (max) {
    var L = this.dayDid(); if (!L.length) return 'Not much yet today! The day is young. 😊';
    var pick = L.slice(-(max || 6));
    return 'Today I ' + pick.map(function (x, i) { return (i === pick.length - 1 && pick.length > 1 ? 'and ' : '') + x.x + ' (' + hm(x.t) + ')'; }).join(', ') + '. ' + (L.length > pick.length ? 'That\'s ' + L.length + ' things! ' : '') + '😊';
  };
  M.diaryTime = function () {
    this.showTools(['book']); this.setPose('hold');
    var txt = this.dayRecap(7), h = this.H ? this.H() : null, now = Date.now();
    var hits = h ? h.hits.filter(function (x) { return now - x.t < 86400000 && new Date(x.t).toDateString() === new Date().toDateString(); }).length : 0;
    if (hits) txt += hits >= 4 ? ' Also... I got hurt ' + hits + ' times. 😢' : ' One bump, but I\'m OK. 🩹';
    this.play('smart', '📔 Dear diary... ' + txt, Math.min(22000, 5000 + txt.length * 60));
    this.log('did', 'wrote in my diary');
  };

  /* ---------- hands-free ride games ---------- */
  var TRIVIA = [
    ['How many legs does a spider have?', 'Eight! 🕷️'], ['What\'s the biggest planet?', 'Jupiter! 🪐'], ['What do bees make?', 'Honey! 🍯'],
    ['Which animal is the fastest on land?', 'The cheetah! 🐆'], ['How many wheels does a tricycle have?', 'Three! 🚲'], ['What colour do you get mixing blue and yellow?', 'Green! 💚'],
    ['What\'s the capital of Australia?', 'Canberra! 🇦🇺'], ['Which bird can\'t fly but runs really fast in Australia?', 'The emu! 🦤'], ['How many days in a leap year?', '366! 📅'],
    ['What\'s frozen water called?', 'Ice! 🧊'], ['Which planet is called the Red Planet?', 'Mars! 🔴'], ['What do caterpillars turn into?', 'Butterflies! 🦋'],
    ['How many hours in a day?', '24! ⏰'], ['What gas do plants breathe in?', 'Carbon dioxide! 🌱'], ['What\'s the largest ocean?', 'The Pacific! 🌊'],
    ['Which animal has a pouch and hops?', 'A kangaroo! 🦘'], ['What does a hybrid car use besides petrol?', 'Electricity! ⚡'], ['How many sides does a hexagon have?', 'Six! ⬡'],
    ['What is the hottest planet?', 'Venus! Even hotter than Mercury! 🔥'], ['What\'s the tallest animal?', 'The giraffe! 🦒'], ['How many colours in a rainbow?', 'Seven! 🌈'],
    ['What do you call a baby kangaroo?', 'A joey! 🦘'], ['Which way does the sun rise?', 'In the east! 🌅'], ['What\'s 7 times 8?', '56! 🧮'],
    ['What\'s the biggest reef in the world?', 'The Great Barrier Reef! 🐠'], ['How many continents are there?', 'Seven! 🌍'], ['What sound does a kookaburra make?', 'It laughs! Koo-koo-ka-ka-ka! 😆'],
    ['How many minutes in an hour?', 'Sixty! ⏱️'], ['What is the Northern Territory\'s capital?', 'the city! 🐊'], ['What\'s the opposite of north?', 'South! 🧭']
  ];
  var WYR = [
    'Would you rather fly like a bird or swim like a dolphin? 🐦🐬', 'Would you rather have a pet dinosaur or a pet dragon? 🦖🐉', 'Would you rather eat only pizza or only ice cream forever? 🍕🍦',
    'Would you rather be super fast or super strong? ⚡💪', 'Would you rather live on the moon or under the sea? 🌙🌊', 'Would you rather talk to animals or speak every language? 🐶🗣️',
    'Would you rather drive a rocket car or a submarine car? 🚀🚗', 'Would you rather never be cold or never be hot? 🥶🥵', 'Would you rather have a robot friend or a robot chef? 🤖🍳',
    'Would you rather be invisible or be able to teleport? 👻✨', 'Would you rather explore space or the jungle? 🪐🌴', 'Would you rather have wings or a tail? 🪽'
  ];
  var WYR_PIP = ['I pick the first one! Obviously. 😎', 'The second one! Final answer. 🤔', 'Hmm... both! Is that allowed? 😆', 'Definitely the first! Easy choice.'];
  var SPY = [['green', 'a tree! 🌳'], ['white', 'a line on the road! 〰️'], ['blue', 'the sky! 🌤️'], ['grey', 'the road! 🛣️'], ['red', 'a brake light! 🔴'], ['yellow', 'a road sign! ⚠️'], ['black', 'a tyre! ⚫'], ['silver', 'a car! 🚙']];
  var BINGO = ['🚚 Truck', '🐄 Cow', '🌉 Bridge', '🔴 Red car', '🦘 Roo sign', '⛽ Servo', '🚌 Bus', '🏍️ Motorbike', '🚦 Traffic light'];

  M.rideGame = function (kind) {
    var self = this, games = ['trivia', 'wyr', 'spy', 'bingo', 'count'];
    kind = kind || this.bag('ride.game', games);
    this.log('did', ({ trivia: 'played trivia with you', wyr: 'played Would You Rather', spy: 'played I Spy', bingo: 'played road bingo', count: 'counted cars with you' })[kind]);
    var at = function (ms, fn) { self.rideTs.push(setTimeout(function () { if (self.rideOn) fn(); }, ms)); };
    this.rideStop(); this.rideOn = true; this.rideTs = [];
    if (kind === 'trivia') {
      var qs = [this.deck('trivia', TRIVIA), this.deck('trivia', TRIVIA), this.deck('trivia', TRIVIA)];
      this.play('smart', 'Quiz time! 🧠 Shout out the answer!', 5000);
      qs.forEach(function (q, i) { at(4500 + i * 15000, function () { self.faceOnly('curious'); self.bubble(q[0]); self.say(q[0]); }); at(13000 + i * 15000, function () { self.faceOnly('excited'); self.bubble(q[1]); self.say(q[1]); self.sfx('ding'); }); });
      at(49000, function () { self.play('proud', 'You\'re so smart! 🏆', 5000); self.rideOn = false; });
      return 52000;
    }
    if (kind === 'wyr') {
      var w = [this.deck('wyr', WYR), this.deck('wyr', WYR)];
      w.forEach(function (q, i) { at(i * 16000, function () { self.faceOnly('thinking'); self.bubble(q); self.say(q); }); at(i * 16000 + 9000, function () { self.faceOnly('cheeky'); var a = self.pick(WYR_PIP); self.bubble(a); self.say(a); }); });
      at(32000, function () { self.rideOn = false; });
      return 33000;
    }
    if (kind === 'spy') {
      var s = this.pick(SPY);
      this.play('cheeky', 'I spy with my little eye... something ' + s[0] + '! 👀', 9000);
      at(12000, function () { self.bubble('Give up? It\'s... ' + s[1]); self.say('Give up? It\'s ' + s[1]); self.faceOnly('laugh'); });
      at(20000, function () { self.rideOn = false; });
      return 21000;
    }
    if (kind === 'count') {
      this.play('excited', 'Let\'s count white cars for one minute! Ready... go! 🚗', 6000);
      at(30000, function () { self.bubble('Halfway! How many so far? 🤔'); self.say('Halfway! How many so far?'); });
      at(62000, function () { self.faceOnly('celebrate'); self.bubble('Time! I counted ' + (4 + Math.floor(Math.random() * 9)) + '. Did you beat me? 🏁'); self.sfx('fanfare'); self.rideOn = false; });
      return 64000;
    }
    /* bingo: big tiles a passenger can tap; Pip ticks them off too sometimes */
    var lay = this.playLayer(); var picks = BINGO.slice().sort(function () { return Math.random() - .5; }).slice(0, 6), got = {};
    this.play('excited', 'Road bingo! 🎯 Tap a square when you spot it! (Passengers only, driver eyes on the road!)', 8000);
    if (lay) {
      lay.innerHTML = '';
      picks.forEach(function (p, i) {
        var b = document.createElement('button'); b.type = 'button'; b.className = 'bd-rps'; b.style.cssText = 'left:' + (1300 + (i % 3) * 200) + 'px;top:' + (290 + Math.floor(i / 3) * 135) + 'px;width:186px;height:120px;font-size:28px;line-height:1.15;padding:6px;color:#fff;background:rgba(14,22,34,.92);white-space:normal';
        b.textContent = p;
        b.addEventListener('click', function () { if (got[i]) return; got[i] = 1; b.style.background = '#2FD27A'; b.style.color = '#04210F'; b.textContent = '✅ ' + p.replace(/^\S+\s/, ''); self.sfx('ding'); self.faceOnly('excited'); self.bubble(self.pick(['Spotted! ✅', 'Nice eyes! 👀', 'Tick! ✅'])); if (Object.keys(got).length === picks.length) { self.faceOnly('celebrate'); self.bubble('BINGO! 🎉 You win!'); self.say('Bingo! You win!'); self.spawn('confetti'); setTimeout(function () { self.rideStop(); }, 4000); } });
        lay.appendChild(b);
      });
    }
    at(90000, function () { self.bubble('Bingo time\'s up! Good spotting! 🎯'); self.rideStop(); });
    return 92000;
  };
  M.rideStop = function () { (this.rideTs || []).forEach(clearTimeout); this.rideTs = []; this.rideOn = false; var lay = this.playLayer && this.playLayer(); if (lay) lay.innerHTML = ''; };

  window.PIP_LIFE2 = window.PIP_LIFE2 || {};
  window.PIP_LIFE2.x_ride = { w: 1.6, drive: 1, time: { night: .5 }, need: function (n) { return n.fun < 60 ? 1.5 : .9; } };
  window.PIP_LIFENAMES = window.PIP_LIFENAMES || {};
  window.PIP_LIFENAMES.x_ride = 'Ride games (quiz, I spy, bingo...)';

  window.PIP_MIXINS = (window.PIP_MIXINS || []).concat([function (pip) {
    var proto = Object.getPrototypeOf(pip);
    Object.keys(M).forEach(function (k) { proto[k] = M[k]; });
    pip.bootAt = Date.now();
    /* the diary keeps everything Pip did today (saved), as well as the short-term log */
    var log0 = proto.log;
    proto.log = function (kind, text) {
      if (log0) log0.call(this, kind, text);
      if (kind === 'did' && text) { try { var D = this.bToday().diary2, last = D[D.length - 1]; if (!last || last.x !== text || Date.now() - last.t > 600000) { D.push({ t: Date.now(), x: text }); if (D.length > 80) D.shift(); this.memSave(); } } catch (e) { /* ignore */ } }
    };
    /* queued family sessions from the timetable (x_cook_q etc. keep the queue made by brainDo) */
    var fam0 = proto.actFamily;
    proto.actFamily = function (fam, n) {
      if (fam === 'ride') { this.say(null); return this.rideGame(); }
      var m = /^(.*)_q$/.exec(fam);
      if (m && this.actQueue && this.actQueue.length) { var q = this.actQueue; this.actFam = m[1]; this.noVia = true; this.play('act'); this.noVia = false; return q.length * 7000 + 1500; }
      if (m) fam = m[1];
      return fam0.call(this, fam, n);
    };
    /* the recall ("what do you remember?") also says what Pip did today */
    var rec0 = proto.recall;
    if (rec0) proto.recall = function () { rec0.call(this); var self = this; setTimeout(function () { if (!self.showing) self.play('smart', self.dayRecap(5), 12000); }, 14000); };
  }]);
})();
