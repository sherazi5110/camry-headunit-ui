/* Live data for the pages, fed by the Android app (MainActivity pushes
 * Live._set({...}) patches). In a plain browser there is no HU bridge, so
 * Live.isApp is false and the designs keep their demo values. */
/* Your own theme colour (Pip page, Customise): replaces the accent colour on every page. */
(function () {
  function hex(c) { var m = /^#([0-9a-f]{6})$/i.exec(c || ''); return m ? [parseInt(m[1].slice(0, 2), 16), parseInt(m[1].slice(2, 4), 16), parseInt(m[1].slice(4), 16)] : null; }
  function apply() {
    var c = null; try { c = localStorage.getItem('hu.accent'); } catch (e) {}
    var el = document.getElementById('hu-accent');
    var rgb = hex(c);
    if (!rgb) { if (el) el.remove(); return; }
    if (!el) { el = document.createElement('style'); el.id = 'hu-accent'; (document.head || document.documentElement).appendChild(el); }
    var r = rgb.join(','), dark = 'rgb(' + rgb.map(function (v) { return Math.round(v * .62); }).join(',') + ')';
    el.textContent = ':root,.th-root,.th-root.th-day,.th-root.th-night,.th-root.th-gr{--accent:' + c + ' !important;--accent-glow:rgba(' + r + ',.5) !important;' +
      '--on:rgba(' + r + ',.18) !important;--prog:linear-gradient(90deg,' + dark + ',' + c + ') !important;--hu-acc:' + c + ' !important}';
  }
  window.huApplyAccent = apply;
  apply();
  window.addEventListener('storage', function (e) { if (!e.key || e.key === 'hu.accent') apply(); });
})();

(function () {
  'use strict';
  var isApp = !!(window.HU && HU.state);
  var listeners = [];
  var Live = {
    isApp: isApp,
    s: {},
    on: function (fn) { listeners.push(fn); return function () { listeners = listeners.filter(function (f) { return f !== fn; }); }; },
    _set: function (patch) {
      for (var k in patch) Live.s[k] = patch[k];
      derive(Live.s);
      if ('doors' in patch) doorPopup(Live.s.doors);
      if ('lite' in patch) document.documentElement.classList.toggle('hu-lite', !!patch.lite);
      for (var i = 0; i < listeners.length; i++) {
        try { listeners[i](Live.s, patch); } catch (e) { console.error(e); }
      }
      motion();
    },
    /** Speed in km/h: CAN bus if fresh, else GPS, else null (unknown). */
    speed: function () {
      var s = Live.s, now = Date.now();
      if (s.canSpeed != null && now - (s.canSpeedAt || 0) < 4000) return s.canSpeed;
      if (s.gps && s.gps.speed != null && now - (s.gps.at || 0) < 6000) return s.gps.speed;
      return null;
    },
    /** Where speed() comes from: 'car', 'gps' or null. */
    speedSource: function () {
      var s = Live.s, now = Date.now();
      if (s.canSpeed != null && now - (s.canSpeedAt || 0) < 4000) return 'car';
      if (s.gps && s.gps.speed != null && now - (s.gps.at || 0) < 6000) return 'gps';
      return null;
    },
    /** Learned meaning of the car's gear / drive-mode numbers ('gear' or 'mode'). */
    learned: function (kind) { return readMap(kind); },
    /** Tell the app what the current raw number means, e.g. learn('gear', 'P'). */
    learn: function (kind, name) {
      var raw = kind === 'gear' ? Live.s.gearRaw : Live.s.driveModeRaw;
      if (raw == null) return false;
      var m = readMap(kind);
      for (var k in m) if (m[k] === name) delete m[k];
      m[raw] = name;
      try { localStorage.setItem('hu.map.' + kind, JSON.stringify(m)); } catch (e) {}
      Live._set({});
      return true;
    },
    forget: function (kind) { try { localStorage.removeItem('hu.map.' + kind); } catch (e) {} Live._set({}); },
    media: function (action) { if (isApp && HU.media) HU.media(action); },
    open: function (label) { if (isApp) HU.openApp(label); }
  };
  window.Live = Live;

  /* The CAN box sends the gear and drive mode as plain numbers whose meaning
   * differs between boxes. Use what the driver taught us in Car settings,
   * then letters sent as text codes, then the most common numbering. */
  var GEAR_GUESS = { 0: 'P', 1: 'R', 2: 'N', 3: 'D', 4: 'B', 5: 'S' };
  var MODE_GUESS = { 0: 'Normal', 1: 'Eco', 2: 'Sport' };
  function readMap(kind) {
    try { return JSON.parse(localStorage.getItem('hu.map.' + kind) || '{}') || {}; } catch (e) { return {}; }
  }
  /* Door pop-up: the car seen from above, open doors swung out, shown over
   * any page while a door, the boot or the bonnet is open. The car is right-
   * hand drive, so the driver's door is front right. */
  var DOORS = [
    ['fr', 'Driver door', 'top2_door_fr.png', 84.27, 25.33, 21.55, '65.8% 0%', -50],
    ['rr', 'Rear right door', 'top2_door_rr.png', 84.08, 49.58, 14.56, '98.7% 0%', -50],
    ['fl', 'Front passenger door', 'top2_door_fl.png', 1.17, 26.75, 21.75, '32.1% 0%', 50],
    ['rl', 'Rear left door', 'top2_door_rl.png', 8.16, 50.67, 14.76, '0% 0%', 50]
  ];
  var pop = null, popHide = 0;
  function buildPopup() {
    var el = document.createElement('div');
    el.className = 'hu-door-pop';
    el.setAttribute('role', 'status');
    el.setAttribute('aria-live', 'polite');
    var car = '<div class="hu-door-car"><img src="img/top2_body.png" alt="">';
    DOORS.forEach(function (d) {
      car += '<img class="hu-door" data-k="' + d[0] + '" src="img/' + d[2] + '" alt="" style="left:' + d[3] + '%;top:' + d[4] + '%;width:' + d[5] + '%;transform-origin:' + d[6] + '">';
    });
    car += '<div class="hu-boot" data-k="trunk"></div><div class="hu-boot hu-bonnet" data-k="hood"></div></div>';
    el.innerHTML = car + '<div class="hu-door-text"><div class="hu-door-title"></div><div class="hu-door-sub"></div></div>';
    document.body.appendChild(el);
    return el;
  }
  function doorPopup(d) {
    if (!document.body || /Settings\.html/.test(location.pathname)) return;
    var keys = ['fr', 'fl', 'rr', 'rl', 'trunk', 'hood'];
    var names = { fr: 'Driver door', fl: 'Front passenger door', rr: 'Rear right door', rl: 'Rear left door', trunk: 'Boot', hood: 'Bonnet' };
    var open = d ? keys.filter(function (k) { return !!d[k]; }) : [];
    if (!pop) { if (!open.length) return; pop = buildPopup(); }
    clearTimeout(popHide);
    if (!open.length) {
      pop.querySelector('.hu-door-title').textContent = 'All closed';
      pop.querySelector('.hu-door-sub').textContent = '';
      [].forEach.call(pop.querySelectorAll('[data-k]'), function (n) { n.classList.remove('open'); });
      popHide = setTimeout(function () { pop.classList.remove('show'); }, 900);
      return;
    }
    DOORS.forEach(function (x) {
      var n = pop.querySelector('[data-k="' + x[0] + '"]'), o = !!d[x[0]];
      n.classList.toggle('open', o);
      n.style.transform = 'rotate(' + (o ? x[7] : 0) + 'deg)';
    });
    ['trunk', 'hood'].forEach(function (k) { pop.querySelector('[data-k="' + k + '"]').classList.toggle('open', !!d[k]); });
    pop.querySelector('.hu-door-title').textContent = open.length === 1 ? names[open[0]] + ' open' : open.length + ' open';
    pop.querySelector('.hu-door-sub').textContent = open.length === 1 ? 'Close it to hide this' : open.map(function (k) { return names[k]; }).join(', ');
    void pop.offsetWidth;
    pop.classList.add('show');
  }

  /* Ambient lights follow the drive mode when turned on in the Lights page. */
  var lastMode = null;
  function followDriveMode(s) {
    var m = s.modeName;
    if (!m || m === lastMode) return;
    var first = lastMode === null;
    lastMode = m;
    if (first || !isApp || !HU.ambient) return;
    try { if (localStorage.getItem('hu.ambient.match') !== '1') return; } catch (e) { return; }
    var a = s.ambient || {};
    var rgb = m === 'Sport' ? 'e0182d' : m === 'Eco' ? '2fd36b' : (a.rgb || 'ffffff');
    HU.ambient(JSON.stringify({ cmd: 'color', zone: 'all', rgb: rgb, temp: m !== 'Normal' }));
  }

  function derive(s) {
    var g = s.gearRaw;
    if (g == null) s.gearName = null;
    else {
      var gm = readMap('gear');
      s.gearName = gm[g] || ('PRNDSB'.indexOf(String.fromCharCode(g)) >= 0 && g > 64 ? String.fromCharCode(g) : GEAR_GUESS[g] || null);
      s.gearSure = !!gm[g];
    }
    var d = s.driveModeRaw;
    if (d == null) s.modeName = null;
    else {
      var mm = readMap('mode');
      s.modeName = mm[d] || MODE_GUESS[d] || null;
      s.modeSure = !!mm[d];
    }
    followDriveMode(s);
  }

  /* Animations that show the car moving run at a rate that follows the
   * real speed, and stop when the car stops. Ambient ones (clouds, stars,
   * energy arrows) are left alone. */
  var MOTION = { approach: 1, lane: 1, tread: 1, bob: 1, cvspin: 1, rdash: 1, par: 1 };
  var REF_KMH = 60; // speed the designs were animated for
  var lastRate = -1;
  function motion() {
    if (!isApp || !document.getAnimations) return;
    var v = Live.speed();
    var rate = v == null ? 0 : Math.max(0, Math.min(2.5, v / REF_KMH));
    if (rate > 0 && rate < 0.08) rate = 0.08;
    if (v != null && v < 1) rate = 0;
    var anims = document.getAnimations();
    var changed = Math.abs(rate - lastRate) > 0.02;
    for (var i = 0; i < anims.length; i++) {
      var a = anims[i];
      if (!MOTION[a.animationName]) continue;
      if (changed || a.playbackRate !== rate) {
        if (rate === 0) { if (a.playState !== 'paused') a.pause(); }
        else { a.updatePlaybackRate ? a.updatePlaybackRate(rate) : (a.playbackRate = rate); if (a.playState === 'paused') a.play(); }
      }
    }
    lastRate = rate;
  }
  // New animations appear when parts of a page re-render.
  if (isApp) setInterval(motion, 700);

  if (isApp) {
    try { Live._set(JSON.parse(HU.state() || '{}')); } catch (e) { console.error(e); }
    document.documentElement.classList.add('hu-app');
  }
})();

/* Smooth pages and touch.
 * - The page background takes the theme's colour from the very first frame, so moving between
 *   pages never flashes black (or white); the new page fades in and the old one fades out.
 * - Buttons react the moment a finger lands (a small press-in and brighten), not when the tap
 *   ends, then spring back. Big areas and things positioned with transforms only brighten. */
(function () {
  var de = document.documentElement;
  try {
    var t = localStorage.getItem('hu.theme') || 'gr', h = new Date().getHours();
    var day = t === 'day' || (t === 'auto' && h >= 6 && h < 18);
    de.style.setProperty('--hu-pagebg', t === 'gr' ? '#0E0F12' : day ? '#E3ECF8' : '#0A1534');
  } catch (e) {}
  de.classList.add('hu-enter');
  setTimeout(function () { de.classList.remove('hu-enter'); }, 600);
  window.addEventListener('pageshow', function () { de.classList.remove('hu-leave'); });

  /* Links to another page: fade out first, then go. */
  document.addEventListener('click', function (e) {
    if (e.defaultPrevented || e.button) return;
    var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
    if (!a || a.target || a.hasAttribute('download')) return;
    var href = a.getAttribute('href');
    if (!href || href.charAt(0) === '#' || /^[a-z]+:/i.test(href) && a.origin !== location.origin) return;
    e.preventDefault();
    de.classList.add('hu-leave');
    setTimeout(function () { location.href = a.href; }, 120);
  }, true);

  var pressed = null, pressAt = 0;
  function target(n) {
    while (n && n !== document.body && n.nodeType === 1) {
      if (n.tagName === 'BUTTON' || n.tagName === 'A' || n.getAttribute('role') === 'button') return n;
      n = n.parentNode;
    }
    return null;
  }
  function release() {
    var n = pressed; if (!n) return; pressed = null;
    setTimeout(function () {
      n.classList.remove('hu-press', 'hu-press-glow'); n.classList.add('hu-rel');
      setTimeout(function () { n.classList.remove('hu-rel'); }, 240);
    }, Math.max(0, 80 - (Date.now() - pressAt)));
  }
  document.addEventListener('pointerdown', function (e) {
    if (!e.isPrimary) return;
    release();
    var n = target(e.target); if (!n || n.disabled) return;
    var r = n.getBoundingClientRect();
    var moved = getComputedStyle(n).transform !== 'none';
    n.classList.remove('hu-rel');
    n.classList.add(moved || r.width * r.height > 380 * 380 ? 'hu-press-glow' : 'hu-press');
    pressed = n; pressAt = Date.now();
  }, true);
  document.addEventListener('pointerup', release, true);
  document.addEventListener('pointercancel', release, true); // the finger started scrolling
})();
