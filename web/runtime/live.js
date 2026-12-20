/* Live data for the pages, fed by the Android app (MainActivity pushes
 * Live._set({...}) patches). In a plain browser there is no HU bridge, so
 * Live.isApp is false and the designs keep their demo values. */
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
      if ('lite' in patch) document.documentElement.classList.toggle('hu-lite', !!patch.lite);
      for (var i = 0; i < listeners.length; i++) {
        try { listeners[i](Live.s); } catch (e) { console.error(e); }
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
    media: function (action) { if (isApp && HU.media) HU.media(action); },
    open: function (label) { if (isApp) HU.openApp(label); }
  };
  window.Live = Live;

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
