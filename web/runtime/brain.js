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
    ['How many legs does a spider have?', 'Eight! 🕷️', ['Six', 'Ten']],
    ['What\'s the biggest planet?', 'Jupiter! 🪐', ['Saturn', 'Earth']],
    ['What do bees make?', 'Honey! 🍯', ['Milk', 'Jam']],
    ['Which animal is the fastest on land?', 'The cheetah! 🐆', ['The lion', 'The horse']],
    ['How many wheels does a tricycle have?', 'Three! 🚲', ['Two', 'Four']],
    ['What colour do you get mixing blue and yellow?', 'Green! 💚', ['Purple', 'Orange']],
    ['What\'s the capital of Australia?', 'Canberra! 🇦🇺', ['Sydney', 'Melbourne']],
    ['Which bird can\'t fly but runs really fast in Australia?', 'The emu! 🦤', ['The kiwi', 'The penguin']],
    ['How many days in a leap year?', '366! 📅', ['365', '360']],
    ['What\'s frozen water called?', 'Ice! 🧊', ['Steam', 'Snow']],
    ['Which planet is called the Red Planet?', 'Mars! 🔴', ['Venus', 'Jupiter']],
    ['What do caterpillars turn into?', 'Butterflies! 🦋', ['Bees', 'Beetles']],
    ['How many hours in a day?', '24! ⏰', ['12', '48']],
    ['What gas do plants breathe in?', 'Carbon dioxide! 🌱', ['Oxygen', 'Helium']],
    ['What\'s the largest ocean?', 'The Pacific! 🌊', ['The Atlantic', 'The Indian']],
    ['Which animal has a pouch and hops?', 'A kangaroo! 🦘', ['A koala', 'A wombat']],
    ['What does a hybrid car use besides petrol?', 'Electricity! ⚡', ['Wind', 'Water']],
    ['How many sides does a hexagon have?', 'Six! ⬡', ['Five', 'Eight']],
    ['What is the hottest planet?', 'Venus! Even hotter than Mercury! 🔥', ['Mercury', 'Mars']],
    ['What\'s the tallest animal?', 'The giraffe! 🦒', ['The elephant', 'The camel']],
    ['How many colours in a rainbow?', 'Seven! 🌈', ['Five', 'Nine']],
    ['What do you call a baby kangaroo?', 'A joey! 🦘', ['A cub', 'A pup']],
    ['Which way does the sun rise?', 'In the east! 🌅', ['In the west', 'In the north']],
    ['What\'s 7 times 8?', '56! 🧮', ['54', '64']],
    ['What\'s the biggest reef in the world?', 'The Great Barrier Reef! 🐠', ['Ningaloo', 'The Coral Sea']],
    ['How many continents are there?', 'Seven! 🌍', ['Five', 'Nine']],
    ['What sound does a kookaburra make?', 'It laughs! Koo-koo-ka-ka-ka! 😆', ['It barks', 'It hoots']],
    ['How many minutes in an hour?', 'Sixty! ⏱️', ['100', '30']],
    ['What is the Northern Territory\'s capital?', 'the city! 🐊', ['the centre', 'the river town']],
    ['What\'s the opposite of north?', 'South! 🧭', ['East', 'West']]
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
      /* No listening: each question shows big answer buttons to tap. No tap, and Pip tells the answer itself. */
      var qs = [this.deck('trivia', TRIVIA), this.deck('trivia', TRIVIA), this.deck('trivia', TRIVIA)], score = 0;
      this.play('smart', 'Quiz time! 🧠 Tap the right answer!', 5000);
      var ask = function (i) {
        if (i >= qs.length) { self.choices(null); self.play('proud', score === qs.length ? 'All ' + score + ' right! You\'re a genius! 🏆' : 'You got ' + score + ' out of ' + qs.length + '! 🏆', 5000); at(5500, function () { self.rideOn = false; }); return; }
        var q = qs[i], right = q[1].replace(/[!.].*$/, '').trim(), opts = [right].concat(q[2] || []).sort(function () { return Math.random() - .5; }), done = false;
        var reveal = function (pick) {
          if (done) return; done = true; clearTimeout(self.quizT);
          var ok = pick === right; if (ok) score++;
          self.choices(opts, null, right, pick);
          self.faceOnly(pick == null ? 'excited' : ok ? 'celebrate' : 'cheeky');
          var line = pick == null ? q[1] : ok ? self.pick(['Yes! ', 'Correct! ', 'You got it! ']) + q[1] : 'Nope! It\'s ' + q[1];
          self.bubble(line); self.say(line.replace(/ [^ ]*$/, function (e) { return /[a-z0-9]/i.test(e) ? e : ''; })); self.sfx(ok ? 'ding' : 'buzz');
          at(4200, function () { ask(i + 1); });
        };
        self.faceOnly('curious'); self.bubble(q[0]); self.say(q[0]);
        self.choices(opts, reveal);
        clearTimeout(self.quizT); self.quizT = setTimeout(function () { if (self.rideOn) reveal(null); }, 14000);
      };
      at(4500, function () { ask(0); });
      return 75000;
    }
    if (kind === 'wyr') {
      var w = [this.deck('wyr', WYR), this.deck('wyr', WYR)];
      var wyr = function (i) {
        if (i >= w.length) { self.choices(null); self.rideOn = false; return; }
        var q = w[i], m = /^Would you rather (.+?) or (.+?)\?/.exec(q), done = false;
        var cap = function (x) { return x.charAt(0).toUpperCase() + x.slice(1); };
        var opts = m ? [cap(m[1]), cap(m[2])] : ['The first one', 'The second one'], mine = Math.random() < .5 ? 0 : 1;
        var answer = function (pick) {
          if (done) return; done = true; clearTimeout(self.quizT);
          self.choices(opts, null, opts[mine], pick);
          var line = pick == null ? 'I pick: ' + opts[mine].toLowerCase() + '! 😎' : pick === opts[mine] ? self.pick(['Me too! High five! 🙌', 'Same! Great minds! 😎']) : self.pick(['Ooh! I\'d pick ' + opts[mine].toLowerCase() + '! 😆', 'Really? I\'d go ' + opts[mine].toLowerCase() + '! 🤔']);
          self.faceOnly(pick == null || pick === opts[mine] ? 'excited' : 'cheeky'); self.bubble(line); self.say(line);
          at(5000, function () { wyr(i + 1); });
        };
        self.faceOnly('thinking'); self.bubble(q); self.say(q); self.choices(opts, answer);
        clearTimeout(self.quizT); self.quizT = setTimeout(function () { if (self.rideOn) answer(null); }, 14000);
      };
      wyr(0);
      return 45000;
    }
    if (kind === 'spy') {
      var s = this.pick(SPY), thing = s[1].replace(/[!.].*$/, '').replace(/^an? |^the /, '').trim(), done = false;
      var opts = [thing].concat(SPY.filter(function (x) { return x !== s; }).sort(function () { return Math.random() - .5; }).slice(0, 2).map(function (x) { return x[1].replace(/[!.].*$/, '').replace(/^an? |^the /, '').trim(); }));
      opts.sort(function () { return Math.random() - .5; }); opts = opts.map(function (x) { return x.charAt(0).toUpperCase() + x.slice(1); }); thing = thing.charAt(0).toUpperCase() + thing.slice(1);
      this.play('cheeky', 'I spy with my little eye... something ' + s[0] + '! 👀 Tap your guess!', 9000);
      var spyEnd = function (pick) {
        if (done) return; done = true; clearTimeout(self.quizT); self.choices(opts, null, thing, pick);
        var line = pick == null ? 'Give up? It\'s... ' + s[1] : pick === thing ? 'Yes! It\'s ' + s[1] : 'Nope! It\'s ' + s[1];
        self.bubble(line); self.say(line); self.faceOnly(pick === thing ? 'celebrate' : 'laugh'); if (pick === thing) self.sfx('ding');
        at(5000, function () { self.choices(null); self.rideOn = false; });
      };
      at(2500, function () { self.choices(opts, spyEnd); });
      clearTimeout(self.quizT); self.quizT = setTimeout(function () { if (self.rideOn) spyEnd(null); }, 16000);
      return 22000;
    }
    if (kind === 'count') {
      this.play('excited', 'Let\'s count white cars for one minute! Tap the button for each one! 🚗', 6000);
      var n = 0; at(1500, function () { self.choices(['🚗 White car! (0)'], function () { n++; self.sfx('pop'); var b = document.querySelector('.bd-choiceLay .bd-choice'); if (b) b.textContent = '🚗 White car! (' + n + ')'; return true; }); });
      at(30000, function () { self.bubble('Halfway! How many so far? 🤔'); self.say('Halfway! How many so far?'); });
      at(62000, function () { self.faceOnly('celebrate'); var me = 4 + Math.floor(Math.random() * 9); self.choices(null); self.bubble(n ? 'Time! You got ' + n + ', I counted ' + me + '. ' + (n >= me ? 'You win! 🏁' : 'I win! 😎') : 'Time! I counted ' + me + '. Did you beat me? 🏁'); self.sfx('fanfare'); self.rideOn = false; });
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
  /* Big tappable answer buttons on the right of the screen (no listening). opts: labels; onPick(label) is called once,
     or keeps the buttons when it returns true (a tap counter). right/pick colour the answer after it is given. null clears. */
  M.choices = function (opts, onPick, right, pick) {
    /* their own layer on top, so nothing else that clears the play layer takes the buttons away */
    var root = this.$ && this.$('bd-root'); if (!root) return;
    var lay = root.querySelector('.bd-choiceLay');
    if (!lay) { lay = document.createElement('div'); lay.className = 'bd-choiceLay'; lay.style.cssText = 'position:absolute;left:0;top:0;width:1920px;height:720px;pointer-events:none;z-index:40'; root.appendChild(lay); }
    [].slice.call(lay.querySelectorAll('.bd-choice')).forEach(function (e) { e.remove(); });
    if (!opts) return;
    var self = this, h = opts.length > 2 ? 104 : 120, gap = 18, top = 360 - (opts.length * h + (opts.length - 1) * gap) / 2;
    opts.forEach(function (o, i) {
      var b = document.createElement('button'); b.type = 'button'; b.className = 'bd-rps bd-choice';
      var col = right == null ? 'rgba(14,22,34,.94)' : o === right ? '#2FD27A' : o === pick ? '#E0444E' : 'rgba(14,22,34,.6)';
      b.style.cssText = 'left:1290px;top:' + (top + i * (h + gap)) + 'px;width:580px;height:' + h + 'px;font-size:' + (o.length > 26 ? 30 : 38) + 'px;line-height:1.15;padding:8px 18px;color:' + (right != null && (o === right) ? '#04210F' : '#fff') + ';background:' + col + ';white-space:normal;text-align:center;font-weight:700';
      b.textContent = (right != null && o === right ? '✅ ' : right != null && o === pick ? '❌ ' : '') + o;
      if (onPick) b.addEventListener('click', function (ev) { ev.stopPropagation(); if (self.touched) self.touched(); if (onPick(o) !== true) onPick = null; });
      lay.appendChild(b);
    });
  };
  M.rideStop = function () { clearTimeout(this.quizT); this.choices(null); (this.rideTs || []).forEach(clearTimeout); this.rideTs = []; this.rideOn = false; var lay = this.playLayer && this.playLayer(); if (lay) lay.innerHTML = ''; };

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
