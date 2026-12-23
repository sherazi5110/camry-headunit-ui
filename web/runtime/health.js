/* Pip's health: bruises that fade over three days, bandages, a memory of being hurt (grudges, the silent
   treatment, going to bed to recover), and the odd sick day with medicine at set times.
   Mixed into Pip by Buddy.html (window.PIP_MIXINS). */
(function () {
  'use strict';
  var DAY = 86400000, BRUISE_DAYS = 3;
  var KEY = 'pip.health';

  /* Where a bruise may go on each part, as % of that part's box (kept off the visor). */
  var SPOTS = {
    head: [[22, 6, 78, 20]], torso: [[22, 38, 62, 72]], armL: [[30, 14, 70, 50]], armR: [[30, 14, 70, 50]], legL: [[28, 18, 72, 50]], legR: [[28, 18, 72, 50]]
  };
  var PARTEL = { head: '#bd-shell', torso: '#bd-torso', armL: '#bd-armL .bd-hand', armR: '#bd-armR .bd-hand', legL: '#bd-footL', legR: '#bd-footR' };
  var PARTNAME = { head: 'head', torso: 'tummy', armL: 'arm', armR: 'arm', legL: 'leg', legR: 'leg' };

  function css() {
    if (document.getElementById('bd-healthCss')) return;
    var st = document.createElement('style'); st.id = 'bd-healthCss';
    st.textContent = '.bd-bruise{position:absolute;border-radius:50%;pointer-events:none;z-index:3;mix-blend-mode:multiply}' +
      '.bd-band{position:absolute;pointer-events:none;z-index:4;border-radius:40px;background:linear-gradient(180deg,#F6D2AE,#E8B98C);box-shadow:0 3px 0 rgba(0,0,0,.18);border:3px solid #B98A5E}' +
      '.bd-band::before{content:"";position:absolute;left:34%;right:34%;top:14%;bottom:14%;border-radius:8px;background:#FBE7D3}' +
      '.bd-band::after{content:"";position:absolute;left:10%;top:30%;width:8%;height:40%;background:radial-gradient(circle,#C9A27A 30%,transparent 34%) 0 0/100% 50%;box-shadow:0 0 0 0 transparent}' +
      '.bd-nobody .bd-bruise,.bd-nobody .bd-band{display:none}';
    document.head.appendChild(st);
  }

  var M = {};
  M.H = function () {
    if (!this.hState) { try { this.hState = JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (e) { this.hState = null; } }
    if (!this.hState) this.hState = { bruises: [], hurt: 0, hurtT: Date.now(), hits: [], silentUntil: 0, sick: null, meds: {}, told: '' };
    return this.hState;
  };
  M.hSave = function () { try { localStorage.setItem(KEY, JSON.stringify(this.hState)); } catch (e) { /* storage full */ } };
  /* Hurt points fade by one every 20 minutes. */
  M.hurtNow = function () {
    var h = this.H(), now = Date.now();
    h.hurt = Math.max(0, h.hurt - (now - (h.hurtT || now)) / 1200000); h.hurtT = now;
    return h.hurt;
  };

  /* Draws bruises and bandages on the body, faded by age. */
  M.healthDraw = function () {
    var h = this.H(), now = Date.now();
    h.bruises = h.bruises.filter(function (b) { return now - b.at < BRUISE_DAYS * DAY; });
    document.querySelectorAll('.bd-bruise,.bd-band').forEach(function (e) { e.remove(); });
    h.bruises.forEach(function (b) {
      var host = document.querySelector(PARTEL[b.p]); if (!host) return;
      var age = (now - b.at) / DAY, k = Math.max(0, 1 - age / BRUISE_DAYS);
      /* fresh: purple-blue; a day old: blue-green; then yellow-green as it heals */
      var col = age < 1 ? '88,40,150' : age < 2 ? '60,110,120' : '150,150,60';
      var d = document.createElement('div'); d.className = 'bd-bruise';
      d.style.cssText = 'left:' + (b.x - b.s / 2) + '%;top:' + (b.y - b.s / 2) + '%;width:' + b.s + '%;height:' + (b.s * .8) + '%;opacity:' + (0.25 + .7 * k).toFixed(2) +
        ';background:radial-gradient(ellipse at 50% 50%,rgba(' + col + ',.85) 0%,rgba(' + col + ',.55) 38%,rgba(' + col + ',.18) 62%,transparent 72%)';
      host.appendChild(d);
      if (b.band && now - b.band < DAY) {
        var g = document.createElement('div'); g.className = 'bd-band';
        g.style.cssText = 'left:' + (b.x - b.s * .7) + '%;top:' + (b.y - b.s * .2) + '%;width:' + (b.s * 1.4) + '%;height:' + Math.max(8, b.s * .42) + '%;transform:rotate(' + (b.r || -18) + 'deg)';
        host.appendChild(g);
      }
    });
    this.hSave();
  };

  /* Something hurt Pip: a bruise, hurt points, and what it remembers. */
  M.hurt = function (part, amount, why) {
    var h = this.H(), now = Date.now();
    var hurt = this.hurtNow() + amount; h.hurt = hurt;
    h.hits.push({ t: now, why: why, p: part }); if (h.hits.length > 60) h.hits.shift();
    var sp = SPOTS[part] || SPOTS.torso, r = sp[0];
    if (amount >= 1 && h.bruises.length < 9) h.bruises.push({ p: part, at: now, x: r[0] + Math.random() * (r[2] - r[0]), y: r[1] + Math.random() * (r[3] - r[1]), s: 18 + Math.random() * 12, r: Math.round(Math.random() * 50 - 25) });
    this.healthDraw();
    if (this.log) this.log('hurt', why);
    var self = this;
    clearTimeout(this.hurtT2);
    /* the reaction waits for the current one (the landing, the "ow!") to finish */
    this.hurtT2 = setTimeout(function () { self.hurtReact(part); }, 5200);
  };
  M.hurtReact = function (part) {
    if (this.airborne || this.grab) return;
    var h = this.H(), hurt = this.hurtNow(), now = Date.now();
    var today = h.hits.filter(function (x) { return now - x.t < DAY; }).length;
    if (hurt >= 9) {
      h.silentUntil = now + 6 * 60000; this.hSave();
      this.play('angry', this.pick(['That\'s it. I\'m going to bed to recover. 😤🤕', 'Too many bumps today. I need a lie down. 🤕', 'I\'m hurt and I\'m going to rest. Hmph.']), 6000);
      var self = this;
      setTimeout(function () { if (!self.airborne) { self.activity = 'x_firstaid'; self.actFamily('firstaid', 1); } }, 6000);
      setTimeout(function () { if (!self.airborne && self.mood !== 'sleep') { self.activity = 'nap'; self.startLife('nap'); } }, 14500);
      return;
    }
    if (hurt >= 6) {
      h.silentUntil = now + 3 * 60000; this.hSave();
      this.play('sulky', today >= 6 ? 'You\'ve hurt me ' + today + ' times today. I\'m not talking to you. 😤' : 'Hmph. I\'m not talking to you for a bit. 😤', 6000);
      return;
    }
    if (hurt >= 3 && this.bodyOn() && !this.showing) {
      var v = { head: 0, armL: 1, armR: 1, legL: 2, legR: 2, torso: 1 }[part] || 0;
      var id = (window.PIP_ACTFAMS.firstaid || []).filter(function (x) { return /put-on-a-bandage\.\d$/.test(x); })[v];
      if (id) { this.activity = 'x_firstaid'; this.actRun(id); }
      return;
    }
    if (hurt >= 1.5) this.play('sulky', this.pick(['Ow... please be gentle with me. 🥺', 'That hurt, you know. 😢', 'I\'ll remember that! 😠']), 5000);
  };
  /* A bandage goes on the newest bruise of that part (or any part). */
  M.healthBandage = function (part) {
    var h = this.H(), now = Date.now(), list = h.bruises.filter(function (b) { return b.p === part && !b.band; });
    if (!list.length) list = h.bruises.filter(function (b) { return !b.band; });
    if (!list.length) { h.bruises.push({ p: part, at: now - DAY * .5, x: 50, y: part === 'head' ? 14 : 34, s: 16, band: now, r: -18 }); }
    else list[list.length - 1].band = now;
    this.healthDraw();
  };
  M.healthMed = function () {
    var h = this.H(); h.meds = h.meds || {}; var d = new Date().toDateString();
    h.meds[d] = (h.meds[d] || 0) + 1; this.hSave(); this.need('comfort', 8);
  };
  M.silent = function () { return Date.now() < (this.H().silentUntil || 0); };

  /* Sick days: about one day in fifteen (the same all day), more likely after a rough day or in the cold. */
  M.sickToday = function () {
    var h = this.H(), d = new Date().toDateString();
    if (h.sick && h.sick.day === d) return h.sick.on;
    var seed = 0; for (var i = 0; i < d.length; i++) seed = (seed * 31 + d.charCodeAt(i)) % 100000;
    var chance = 7, yHits = h.hits.filter(function (x) { return Date.now() - x.t < 2 * DAY && Date.now() - x.t > DAY * .3; }).length;
    if (yHits >= 6) chance += 25;
    var s = this.car ? this.car() : {}; if (s.outTemp != null && s.outTemp <= 8) chance += 8;
    var on = (seed % 100) < chance;
    if (this.simSick) on = true;
    h.sick = { day: d, on: on }; this.hSave();
    return on;
  };
  /* Medicine times on a sick day. */
  M.medDue = function (now) {
    if (!this.sickToday()) return false;
    var h = this.H(), d = new Date(now), mins = this.simHour != null && this.simOn && this.simOn() ? Math.round(this.simHour * 60) : d.getHours() * 60 + d.getMinutes();
    var taken = (h.meds || {})[d.toDateString()] || 0;
    var slots = [8 * 60 + 30, 13 * 60, 18 * 60 + 30];
    var due = slots.filter(function (m) { return mins >= m; }).length;
    return taken < due;
  };

  /* Once a day: what Pip remembers from yesterday. */
  M.healthMorning = function () {
    var h = this.H(), d = new Date().toDateString();
    if (h.told === d) return null;
    var now = Date.now(), y = h.hits.filter(function (x) { return now - x.t < 1.6 * DAY && now - x.t > 3600000 && new Date(x.t).toDateString() !== d; });
    h.told = d; this.hSave();
    if (this.sickToday()) return ['sick', this.pick(['I don\'t feel very well today... 🤒 I might need to rest.', 'Achoo... I think I\'m sick today. 🤧 Medicine time later.'])];
    if (y.length >= 3) return ['sulky', 'You hurt me ' + y.length + ' times yesterday. I still have a bruise... be gentle today? 🥺'];
    if (h.bruises.length) return ['proud', 'My bruise is getting better! See? Healing up. 💪'];
    return null;
  };

  window.PIP_MIXINS = (window.PIP_MIXINS || []).concat([function (pip) {
    var proto = Object.getPrototypeOf(pip);
    Object.keys(M).forEach(function (k) { proto[k] = M[k]; });
    css();
    /* the silent treatment: speech is muted and bubbles become sulky faces */
    var say0 = proto.say, bub0 = proto.bubble;
    proto.say = function (t) { if (t && this.silent && this.silent() && !this.hForce) return say0.call(this, null); return say0.call(this, t); };
    proto.bubble = function (t) { if (t && this.silent && this.silent() && !this.hForce) return bub0.call(this, this.pick(['...', '😤', 'Hmph.', '🙄', '*silence*'])); return bub0.call(this, t); };
    /* hurt sources */
    var poke0 = proto.poke; proto.poke = function (side) { poke0.call(this, side); this.hurt('head', 1, 'poked my eye'); };
    var land0 = proto.landed; proto.landed = function () { var hard = this.hardest || 0, wall = this.wallHits || 0, shook = this.shook || 0; land0.call(this); var parts = ['head', 'armL', 'armR', 'legL', 'legR', 'torso']; if (wall) this.hurt(this.pick(parts), 2.5, 'threw me at the wall'); else if (hard > 2200) this.hurt(this.pick(parts), 1.5, 'threw me hard'); else if (shook > 10) this.hurt('head', .8, 'shook me'); };
    if (proto.breakDown) { var brk0 = proto.breakDown; proto.breakDown = function () { var r = brk0.apply(this, arguments); this.hurt('torso', 3, 'broke me into pieces'); return r; }; }
    var tum0 = proto.tummy; proto.tummy = function () { var now = Date.now(); this.tumTaps = (this.tumTaps || []).filter(function (t) { return now - t < 2500; }).concat([now]); if (this.tumTaps.length >= 5) { this.tumTaps = []; this.hurt('torso', 1.2, 'kept hitting my tummy'); } return tum0.apply(this, arguments); };
    /* kindness heals: pats and strokes take hurt away, and can end the silent treatment */
    ['pat', 'pet'].forEach(function (k) {
      var f0 = proto[k]; if (!f0) return;
      proto[k] = function () {
        var h = this.H(), was = this.silent();
        h.hurt = Math.max(0, this.hurtNow() - 1.5);
        if (was) { h.kind = (h.kind || 0) + 1; if (h.kind >= 3 || h.hurt < 2) { h.silentUntil = 0; h.kind = 0; this.hSave(); this.hForce = true; this.play('love', this.pick(['Okay... I forgive you. But be gentle! 💙', 'Fine. Friends again. 🥺💙', 'Aww. Apology accepted. 💙']), 6000); this.hForce = false; return; } }
        this.hSave();
        return f0.apply(this, arguments);
      };
    });
    /* sick days: droopier, more rest */
    var need0 = proto.needsTick; if (need0) proto.needsTick = function (now) { var r = need0.call(this, now); if (this.sickToday() && this.needs) this.needs.energy = Math.min(this.needs.energy, 55); return r; };
    setTimeout(function () { try { pip.healthDraw(); } catch (e) { /* body not ready */ } }, 1500);
    /* redraw once an hour so bruises fade, and after each turn (parts get new pictures but keep children) */
    setInterval(function () { try { pip.healthDraw(); } catch (e) { /* ignore */ } }, 3600000);
  }]);
})();
