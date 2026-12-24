/* Pip's action library: hundreds of short (7 second) acts built from a small choreography engine.
   Each family (workout, ball games, tricks, martial arts, cleaning, phone, video games, hyper, body needs,
   window, cooking, drinks, bored, pretend driving, reading/TV, sick care, first aid) has base moves, and each base
   move has variants (speed, facing, outcome or mood), so the same thing rarely looks the same twice.
   Old Android WebView friendly: no optional chaining, no object spread. */
(function () {
  'use strict';
  var ACT_MS = 7000;

  /* ---------- new props, drawn flat to match the existing ones ---------- */
  window.PIP_TOOLS2 = function () {
    return {
      phone: { x: 200, y: 230, w: 90, h: 160, svg: '<svg viewBox="0 0 45 80"><rect x="2" y="2" width="41" height="76" rx="8" fill="#1B1E26" stroke="#0B0D12" stroke-width="3"/><rect x="6" y="6" width="14" height="22" rx="5" fill="#2C3240"/><circle cx="13" cy="12" r="3.4" fill="#0B0D12" stroke="#5A6270" stroke-width="1.2"/><circle cx="13" cy="22" r="3.4" fill="#0B0D12" stroke="#5A6270" stroke-width="1.2"/><circle cx="28" cy="10" r="1.6" fill="#F4F8FF" opacity=".7"/><path d="M14 50h17" stroke="#3A3F4B" stroke-width="2.4" stroke-linecap="round"/></svg>' },
      bball: { x: 180, y: 230, w: 150, h: 150, svg: '<svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="46" fill="#F07A22" stroke="#7A3405" stroke-width="4"/><path d="M4 50h92M50 4v92M17 18c18 16 18 48 0 64M83 18c-18 16-18 48 0 64" stroke="#7A3405" stroke-width="4" fill="none"/></svg>' },
      broom: { x: 220, y: 120, w: 90, h: 480, svg: '<svg viewBox="0 0 45 240"><rect x="19" y="0" width="7" height="170" rx="3" fill="#B07A3F"/><path d="M8 168h29l7 70H1z" fill="#E3B55B" stroke="#8C6420" stroke-width="3"/><path d="M12 180l-3 55M22.5 180v56M33 180l3 55" stroke="#B68A2E" stroke-width="2.5"/><rect x="6" y="162" width="33" height="10" rx="3" fill="#C0392B"/></svg>' },
      duster: { x: 220, y: 200, w: 80, h: 230, svg: '<svg viewBox="0 0 40 115"><rect x="17" y="40" width="6" height="75" rx="3" fill="#6B4A2A"/><g fill="#F28DB2" stroke="#C2557F" stroke-width="2"><ellipse cx="20" cy="22" rx="18" ry="20"/><path d="M6 10q14 -16 28 0M4 26q16 10 32 0" fill="none"/></g></svg>' },
      vacuum: { x: 200, y: 120, w: 230, h: 470, svg: '<svg viewBox="0 0 115 235"><rect x="50" y="0" width="22" height="14" rx="6" fill="#2F3440"/><rect x="56" y="10" width="9" height="140" rx="4" fill="#8A93A3"/><rect x="34" y="120" width="52" height="78" rx="16" fill="#2EA8E0" stroke="#145E80" stroke-width="3"/><rect x="42" y="132" width="36" height="22" rx="8" fill="#9BE3FF" opacity=".8"/><path d="M28 206h66l14 18H14z" fill="#3A3F4B" stroke="#1B1E26" stroke-width="3"/><circle cx="26" cy="228" r="6" fill="#1B1E26"/><circle cx="96" cy="228" r="6" fill="#1B1E26"/></svg>' },
      medicine: { x: 200, y: 240, w: 80, h: 120, svg: '<svg viewBox="0 0 40 60"><rect x="6" y="14" width="28" height="44" rx="5" fill="#F2A33A" stroke="#9A5A0A" stroke-width="2.5" opacity=".95"/><rect x="4" y="2" width="32" height="14" rx="3" fill="#F4F8FF" stroke="#9AA3B2" stroke-width="2.5"/><rect x="10" y="26" width="20" height="18" rx="2" fill="#F4F8FF"/><path d="M20 29v12M14 35h12" stroke="#E5484D" stroke-width="3.4"/></svg>' },
      spoon: { x: 210, y: 240, w: 40, h: 160, svg: '<svg viewBox="0 0 20 80"><rect x="8" y="22" width="4" height="58" rx="2" fill="#C9CED8"/><ellipse cx="10" cy="12" rx="9" ry="12" fill="#C9CED8" stroke="#8A93A3" stroke-width="1.5"/><ellipse cx="10" cy="12" rx="6" ry="8" fill="#E5484D"/></svg>' },
      thermo: { x: 210, y: 240, w: 34, h: 140, svg: '<svg viewBox="0 0 17 70"><rect x="4" y="2" width="9" height="56" rx="4.5" fill="#F4F8FF" stroke="#8A93A3" stroke-width="2"/><rect x="7" y="22" width="3" height="40" fill="#E5484D"/><circle cx="8.5" cy="61" r="7" fill="#E5484D"/></svg>' },
      mug: { x: 200, y: 260, w: 120, h: 110, svg: '<svg viewBox="0 0 60 55"><path d="M44 18h6a9 9 0 0 1 0 18h-6" fill="none" stroke="#F4F8FF" stroke-width="5"/><rect x="4" y="10" width="42" height="42" rx="8" fill="#F4F8FF" stroke="#9AA3B2" stroke-width="2.5"/><rect class="bd-drinkC" x="8" y="14" width="34" height="8" rx="3" fill="#7A4A23"/><path d="M14 9q-4 -5 0 -9M25 9q-4 -5 0 -9M36 9q-4 -5 0 -9" stroke="#DDE3EC" stroke-width="2.5" fill="none" opacity=".7"/></svg>' },
      glass: { x: 210, y: 250, w: 80, h: 120, svg: '<svg viewBox="0 0 40 60"><path d="M4 2h32l-4 56H8z" fill="rgba(200,235,255,.35)" stroke="#BFE6FF" stroke-width="2.5"/><path class="bd-drinkC" d="M6 16h28l-3 40H9z" fill="#5BC8FF" opacity=".85"/><path d="M10 8v40" stroke="#FFFFFF" stroke-width="2" opacity=".6"/></svg>' },
      rope: { x: 0, y: 0, w: 60, h: 120, svg: '<svg viewBox="0 0 30 60"><rect x="9" y="0" width="12" height="40" rx="5" fill="#E5484D" stroke="#8E1F23" stroke-width="2"/><path d="M15 40v20" stroke="#F4F8FF" stroke-width="3"/></svg>' },
      icepack: { x: 210, y: 250, w: 110, h: 80, svg: '<svg viewBox="0 0 55 40"><rect x="2" y="6" width="51" height="30" rx="12" fill="#7FD8FF" stroke="#2A86B8" stroke-width="3"/><path d="M12 14l6 6M30 12l6 6M20 24l6 6" stroke="#FFFFFF" stroke-width="2.5"/></svg>' },
      bandage: { x: 210, y: 250, w: 120, h: 50, svg: '<svg viewBox="0 0 60 25"><rect x="1" y="3" width="58" height="19" rx="9" fill="#F2C9A0" stroke="#B98A5E" stroke-width="2"/><rect x="21" y="5" width="18" height="15" rx="3" fill="#FBE7D3"/><g fill="#C9A27A"><circle cx="9" cy="9" r="1.4"/><circle cx="9" cy="16" r="1.4"/><circle cx="51" cy="9" r="1.4"/><circle cx="51" cy="16" r="1.4"/></g></svg>' },
      sword: { x: 200, y: 150, w: 70, h: 330, svg: '<svg viewBox="0 0 35 165"><path d="M17.5 0l7 14v100h-14V14z" fill="#DDE3EC" stroke="#8A93A3" stroke-width="2"/><path d="M17.5 6v106" stroke="#FFFFFF" stroke-width="2" opacity=".7"/><rect x="2" y="112" width="31" height="8" rx="3" fill="#C9A227" stroke="#7A5E0E" stroke-width="2"/><rect x="13" y="120" width="9" height="34" rx="3" fill="#6B3A1E"/><circle cx="17.5" cy="158" r="6" fill="#C9A227"/></svg>' },
      spatula: { x: 200, y: 200, w: 70, h: 260, svg: '<svg viewBox="0 0 35 130"><rect x="3" y="0" width="29" height="34" rx="5" fill="#3A3F4B"/><path d="M9 8v18M17.5 8v18M26 8v18" stroke="#5A6270" stroke-width="3"/><rect x="15" y="34" width="5" height="60" fill="#8A93A3"/><rect x="12" y="92" width="11" height="36" rx="4" fill="#6B3A1E"/></svg>' },
      foam: { x: 200, y: 200, w: 70, h: 300, svg: '<svg viewBox="0 0 35 150"><rect x="8" y="0" width="19" height="110" rx="9" fill="#5BD06A" stroke="#2C7A36" stroke-width="2"/><rect x="2" y="108" width="31" height="8" rx="3" fill="#2C3240"/><rect x="12" y="116" width="11" height="32" rx="4" fill="#3A3F4B"/></svg>' }
    };
  };
  /* [hand, w, h, dx, dy, rotate] from the fist; items stay upright on screen unless rotated. */
  window.PIP_HELD2 = {
    phone: ['R', 80, 140, 0, -50], bball: ['R', 160, 160, 0, -90], broom: ['R', 90, 480, -10, 200, 12], duster: ['R', 80, 230, 0, -100],
    vacuum: ['R', 230, 470, 30, 205], medicine: ['R', 80, 120, 0, -45], spoon: ['R', 40, 160, 0, -60, -25], thermo: ['R', 30, 130, 0, -50, -35],
    mug: ['R', 130, 120, 10, 20], glass: ['R', 84, 124, -6, 10], rope: ['B', 50, 100, 0, -30],
    icepack: ['R', 110, 80, 0, -30], spatula: ['R', 66, 250, 0, -95], bandage: ['R', 110, 46, 0, -30], sword: ['R', 70, 330, 0, -140], foam: ['R', 66, 290, 0, -120]
  };
  window.PIP_MOODS2 = {
    act: { face: 'happy', anim: ['bob'], tools: [], sound: 'none', show: 'life' }
  };
  /* Families the day planner can pick. need() gets Pip's needs (0-100). */
  window.PIP_LIFE2 = {
    x_workout: { w: 1.6, still: 1, time: { waking: 2.2, morning: 2.2, afternoon: 1, evening: .6, night: .05 }, need: function (n) { return n.energy > 50 ? 1.5 : .3; } },
    x_ball: { w: 1.5, still: 1, time: { morning: 1.4, afternoon: 1.7, evening: .8, night: .1 }, need: function (n) { return n.fun < 60 ? 1.6 : .8; } },
    x_tricks: { w: 1.1, still: 1, time: { morning: 1, afternoon: 1.4, evening: 1.1, night: .1 }, need: function (n) { return n.social < 60 ? 1.4 : .9; } },
    x_martial: { w: 1.1, still: 1, time: { morning: 1.3, afternoon: 1.3, evening: .8, night: .05 }, need: function (n) { return n.energy > 55 ? 1.3 : .3; } },
    x_clean: { w: .9, still: 1, time: { morning: 1.4, afternoon: 1, evening: 1.3, night: .05 }, need: function () { return 1; } },
    x_phone: { w: 1.1, time: { slump: 1.6, afternoon: 1.2, evening: 1.3, night: .4, morning: .6 }, need: function (n) { return n.social < 50 ? 1.5 : 1; } },
    x_games: { w: 1.2, still: 1, time: { afternoon: 1.6, evening: 1.5, slump: 1.2, night: .2 }, need: function (n) { return n.fun < 50 ? 1.7 : .9; } },
    x_hyper: { w: .9, still: 1, time: { morning: 1.3, afternoon: 1.5, evening: .7, night: 0 }, need: function (n) { return n.energy > 70 ? 2 : .2; } },
    x_needs: { w: .7, time: { night: .2 }, need: function () { return 1; } },
    x_window: { w: 1, time: { waking: 2, morning: 1.2, evening: 1.6, night: .8, afternoon: .9 }, need: function () { return 1; } },
    x_cook: { w: .9, still: 1, time: { waking: 1.5, lunch: 2.5, evening: 2, night: .1 }, need: function (n) { return n.hunger < 50 ? 2 : .5; } },
    x_drink: { w: .8, time: {}, need: function () { return 1; } },
    x_bored: { w: .8, time: { slump: 1.8, afternoon: 1, evening: 1, night: .3 }, need: function (n) { return n.fun < 40 ? 2.2 : .4; } },
    x_drive: { w: 2.2, drive: 1, time: { night: .7 }, need: function () { return 1; } },
    x_read: { w: 1, time: { evening: 1.8, night: 1, slump: 1.3, afternoon: .8 }, need: function (n) { return n.energy < 60 ? 1.4 : .8; } }
  };
  window.PIP_LIFENAMES = { x_workout: 'Workout of the day', x_ball: 'Football and basketball', x_tricks: 'Tricks and flips', x_martial: 'Boxing, sword and target practice',
    x_clean: 'Cleaning and vacuuming', x_phone: 'Phone time', x_games: 'Video games', x_hyper: 'Zoom about and hide', x_needs: 'Toilet, smells, sneezes',
    x_window: 'Look out the window', x_cook: 'Cook and eat', x_drink: 'Have a drink', x_bored: 'Bored, then cheers up', x_drive: 'Pretend driving', x_read: 'Books and TV' };
  window.PIP_POSES2 = {
    jack: [150, -150], jackDn: [30, -30], fwd: [-70, 70], reach: [165, -165], tpose: [90, -90], curlUp: [18, 150, { R: 'p' }],
    jab: [95, 40], cross: [-40, -95], upper: [-40, -128], block: [-130, 130], chop: [18, -120], sword: [18, -100], swordUp: [18, -165],
    aim: [18, -90], press: [128, -128], cook: [-30, -40], popcorn: [-62, 18], sideL: [128, -12], sideR: [12, -128], bowArm: [70, 95], phoneUp: [18, 120], phoneLook: [18, 95], selfie: [18, -150], broom: [-40, 40], vac: [18, 25], wipe: [18, -100],
    elbows: [55, -55], heads: [150, -150], lean: [18, -18]
  };

  /* ---------- the engine ---------- */
  /* [shoulder dx, dy, angle] (body units) that put the right hand at the mouth / on top of the head */
  var MOUTH = window.PIP_MOUTH || [-40, -62, 126], HEADT = window.PIP_HEADT || [-60, -330, 175];
  function rx2(p) { return p.bodyRx(); }
  function ctx(p, v) {
    var T = v.tempo || 1;
    var c = {
      v: v, T: T,
      at: function (ms, fn) { p.later(Math.round(ms), function () { try { fn(); } catch (e) { /* keep the act running */ } }); },
      every: function (from, step, until, fn) { var i = 0; for (var t = from; t < until; t += step) { (function (k, tt) { c.at(tt, function () { fn(k); }); })(i++, t); } },
      pose: function (k, ft) { c.armFree(); p.setPose(k, ft); },
      arm: function (s, d, mv) { c.armFree(s); p.arm(s, d, mv); },
      /* moves the whole arm (shoulder shift + angle) so the hand can reach the mouth, ear or top of the head; held items stay upright */
      armT: function (side, kfs, ms, n) {
        var el = p.$('bd-arm' + side); if (!el) return null;
        c.armFree(side);
        var last = kfs[kfs.length - 1];
        el.classList.add('bd-dancer'); el.style.setProperty('--a', last[2] + 'deg'); p.armReach(el, side, last[2]);
        var a = p.anim(el, kfs.map(function (k) { return { transform: 'translate(' + k[0] + 'px,' + k[1] + 'px) rotate(' + k[2] + 'deg)' }; }), { duration: ms || 300, iterations: n || 1, direction: n > 1 ? 'alternate' : 'normal', fill: 'forwards', easing: 'ease-in-out' });
        el._armT = a; return a;
      },
      armFree: function (side) { (side ? [side] : ['L', 'R']).forEach(function (sd) { var el = p.$('bd-arm' + sd); if (el && el._armT) { try { el._armT.cancel(); } catch (e) { /* gone */ } el._armT = null; el.classList.remove('bd-dancer'); } }); },
      /* hand to the mouth (eating, drinking, coughing), to the ear (phone) or onto the head (scratching) */
      toMouth: function (ms) { return c.armT('R', [[0, 0, 40], [MOUTH[0], MOUTH[1], MOUTH[2]]], ms || 350); },
      toHead: function (n) { return c.armT('R', [[HEADT[0], HEADT[1], HEADT[2]], [HEADT[0] + 30, HEADT[1] + 10, HEADT[2] - 12]], 280, n || 12); },
      /* a held item's own angle, turning about the grip (e.g. a sword pointing along the arm) */
      itemRot: function (name, deg, ms) { var t = p.tool(name); if (!t) return; t.style.transformOrigin = t.dataset.grip || '50% 92%'; t.style.transition = 'transform ' + (ms || 200) + 'ms ease-out'; t.style.transform = 'rotate(' + deg + 'deg)'; },
      swing: function (s, degs, ms, n) { return p.armSwing(s, degs, { duration: ms, iterations: n || 1, easing: 'ease-in-out' }); },
      kick: function (s, lift, fwd, ms) { p.kickFoot(s, lift, fwd, ms); },
      hop: function (h, ms, n) { p.hop(h, ms, n); },
      walk: function (rx, ms, face, endDeg) { p.walkX(rx, ms, face, endDeg); },
      home: function (ms) { if (Math.abs(p.bx || 0) > 3) p.walkX(960, ms || 900); },
      turn: function (d, ms) { p.turnTo(d, ms || 350); },
      face: function (f) { p.faceOnly(f); },
      look: function (x, y) { p.look = [x, y]; p.placeEyes(); },
      bub: function (t) { p.bubble(t); },
      say: function (t) { p.say(t); },
      sfx: function (n) { if (n) p.sfx(n); },
      robo: function (n, alt) { if (!p.robo(n) && alt) p.sfx(alt); },
      fx: function (k) { p.spawn(k); },
      feet: function (k) { p.feet(k); },
      tools: function (list) { p.showTools(list); },
      /* whole-body motion (keeps the current walk offset) */
      bm: function (kf, ms, n, origin) {
        var b = p.$('bd-breath'); if (!b) return null;
        if (origin) b.style.transformOrigin = origin;
        var x = p.bx || 0;
        return p.bodyMove(kf.map(function (k) { var o = { transform: 'translate(' + x + 'px,' + (k.y || 0) + 'px) ' + (k.t || '') }; if (k.o != null) o.offset = k.o; return o; }), { duration: ms, iterations: n || 1, easing: 'ease-in-out' });
      },
      squat: function (ms, n, d) { return c.bm([{ t: 'scale(1,1)' }, { t: 'scale(1.05,' + (d || .84) + ')' }, { t: 'scale(1,1)' }], ms, n, '960px 626px'); },
      spin: function (ms, n) { return c.bm([{ t: 'rotate(0deg)' }, { t: 'rotate(360deg)' }], ms, n, '960px 420px'); },
      flip: function (ms, h, back) { return c.bm([{ t: 'rotate(0deg)' }, { y: -(h || 220), t: 'rotate(' + (back ? -180 : 180) + 'deg)', o: .5 }, { t: 'rotate(' + (back ? -360 : 360) + 'deg)' }], ms, 1, '960px 420px'); },
      tilt: function (deg, ms, n) { return c.bm([{ t: 'rotate(0deg)' }, { t: 'rotate(' + deg + 'deg)' }, { t: 'rotate(0deg)' }, { t: 'rotate(' + (-deg) + 'deg)' }, { t: 'rotate(0deg)' }], ms, n, '960px 626px'); },
      prop: function (html, x, y, w, h, o) { return p.prop(html, x, y, w, h, o); },
      fly: function (el, pts, ms, ease) { return p.fly(el, pts, ms, ease); },
      hand: function (side) { try { return p.handPt(side); } catch (e) { return [rx2(p), 700]; } },
      puff: function (x, y, col, n, size, up) { p.puff(x, y, col, n, size, up); },
      ms: function (x) { return Math.round(x / T); }
    };
    return c;
  }

  /* a world ball (rig units: floor at 1082) */
  function ballEl(c, kind) {
    var svg = kind === 'bball' ? window.PIP_TOOLS2().bball.svg : '<svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="46" fill="#F4F8FF" stroke="#1B1E26" stroke-width="4"/><path d="M50 30l16 12-6 19H40l-6-19z" fill="#1B1E26"/><path d="M50 30V8M66 42l20-8M60 61l12 18M40 61l-12 18M34 42l-20-8" stroke="#1B1E26" stroke-width="4"/></svg>';
    return c.prop(svg.replace('<svg ', '<svg width="100%" height="100%" '), 0, 0, 130, 130);
  }
  function hoop(c) {
    return c.prop('<svg width="100%" height="100%" viewBox="0 0 160 390" style="overflow:visible"><rect x="72" y="90" width="16" height="290" fill="#3A3F4B"/><path d="M40 384h80" stroke="#2C3240" stroke-width="14" stroke-linecap="round"/><rect x="10" y="0" width="140" height="96" rx="6" fill="#F4F8FF" stroke="#8A93A3" stroke-width="5"/><rect x="52" y="34" width="56" height="40" fill="none" stroke="#E5484D" stroke-width="5"/><rect x="40" y="92" width="80" height="9" rx="4" fill="#E5482B"/><path d="M44 101l10 60h52l10-60M60 101l6 60M80 101v60M100 101l-6 60M50 126h60M54 148h52" stroke="#DDE3EC" stroke-width="3" fill="none"/></svg>', 1660, 300, 320, 780, { back: 1 });
  }
  function target(c, x) {
    return c.prop('<svg width="100%" height="100%" viewBox="0 0 100 230"><path d="M50 100v128M28 228h44" stroke="#6B4A2A" stroke-width="6"/><circle cx="50" cy="50" r="46" fill="#F4F8FF" stroke="#1B1E26" stroke-width="3"/><circle cx="50" cy="50" r="33" fill="#E5484D"/><circle cx="50" cy="50" r="21" fill="#F4F8FF"/><circle cx="50" cy="50" r="10" fill="#E5484D"/></svg>', x, 622, 200, 460);
  }
  function screen(c, game) {
    /* a TV on legs showing the game: a few moving shapes */
    var inner = {
      race: '<rect x="0" y="0" width="300" height="180" fill="#3A8A3F"/><path d="M110 0h80l60 180H50z" fill="#4A4F5A"/><path class="g1" d="M150 10v30M150 70v30M150 130v30" stroke="#F4F8FF" stroke-width="6"/><rect class="g2" x="128" y="120" width="44" height="50" rx="8" fill="#E5484D"/>',
      jump: '<rect width="300" height="180" fill="#7FD8FF"/><rect y="150" width="300" height="30" fill="#5BAF4A"/><rect class="g1" x="200" y="120" width="40" height="30" fill="#B07A3F"/><rect class="g2" x="60" y="110" width="30" height="40" rx="6" fill="#E5484D"/>',
      space: '<rect width="300" height="180" fill="#0B1030"/><g fill="#FFF"><circle cx="40" cy="30" r="2"/><circle cx="210" cy="60" r="2"/><circle cx="120" cy="20" r="1.5"/><circle cx="270" cy="140" r="2"/></g><path class="g2" d="M150 150l-18 22h36z" fill="#4FD1FF"/><circle class="g1" cx="150" cy="40" r="14" fill="#9B5CF6"/>',
      puzzle: '<rect width="300" height="180" fill="#1B1E26"/><g class="g1"><rect x="120" y="20" width="30" height="30" fill="#F2C94C"/><rect x="150" y="20" width="30" height="30" fill="#F2C94C"/></g><rect x="60" y="140" width="180" height="30" fill="#4FD1FF"/><rect class="g2" x="90" y="110" width="30" height="30" fill="#E5484D"/>',
      footy: '<rect width="300" height="180" fill="#3FAE5A"/><path d="M150 0v180" stroke="#F4F8FF" stroke-width="4"/><circle cx="150" cy="90" r="30" stroke="#F4F8FF" stroke-width="4" fill="none"/><circle class="g1" cx="150" cy="90" r="9" fill="#F4F8FF"/><rect class="g2" x="250" y="60" width="40" height="60" fill="none" stroke="#F4F8FF" stroke-width="4"/>',
      fight: '<rect width="300" height="180" fill="#5B2A86"/><rect y="150" width="300" height="30" fill="#2C1640"/><rect class="g2" x="80" y="90" width="34" height="60" rx="8" fill="#E5484D"/><rect class="g1" x="190" y="90" width="34" height="60" rx="8" fill="#4FD1FF"/>'
    }[game];
    /* the TV on the wall between the windows; Pip walks to the side and plays turned three-quarters (face showing) */
    var el = c.v.p.wallTV('<svg width="100%" height="100%" viewBox="0 0 300 180" preserveAspectRatio="none">' + inner + '</svg>');
    c.walk(2150, 1100, true, -40); c.at(6300, function () { c.walk(960, 700); });
    if (el) {
      var g1 = el.querySelector('.g1'), g2 = el.querySelector('.g2');
      if (g1 && g1.animate) c.at(0, function () { c.v.p.anim(g1, [{ transform: 'translate(0,0)' }, { transform: 'translate(' + (game === 'race' ? '0,40px' : game === 'jump' ? '-160px,0' : game === 'space' ? '60px,30px' : game === 'puzzle' ? '0,90px' : game === 'footy' ? '100px,-20px' : '-50px,0') + ')' }], { duration: 1400, iterations: 5, easing: 'linear' }); });
      if (g2 && g2.animate) c.at(0, function () { c.v.p.anim(g2, [{ transform: 'translate(0,0)' }, { transform: 'translate(' + (game === 'jump' ? '0,-60px' : game === 'race' ? '-40px,0' : game === 'fight' ? '50px,0' : '30px,0') + ')' }, { transform: 'translate(0,0)' }], { duration: 900, iterations: 7 }); });
    }
    return el;
  }

  /* ---------- the families ---------- */
  var F = {};
  var FACINGS = [['front', 0], ['left', -40], ['right', 40]];
  var TEMPOS = [['slow', .8], ['steady', 1], ['fast', 1.3]];

  /* WORKOUT: 20 exercises x 3 speeds x 3 facings */
  F.workout = {
    label: 'Workout',
    vars: function () { var o = []; TEMPOS.forEach(function (t) { FACINGS.forEach(function (f) { o.push({ name: t[0] + ' ' + f[0], tempo: t[1], turn: f[1] }); }); }); return o; },
    start: function (c) { c.tools(['headband']); c.turn(c.v.turn); },
    moves: {
      'Jumping jacks': function (c) { c.every(0, c.ms(700), 6600, function (i) { c.pose(i % 2 ? 'jackDn' : 'jack'); c.hop(40, c.ms(330)); if (i % 4 === 0) c.sfx('tap'); }); c.bub(c.v.count('jumping jacks')); },
      'Squats': function (c) { c.pose('fwd'); c.every(0, c.ms(1300), 6600, function (i) { c.squat(c.ms(1200), 1, .78); if (i === 2) c.face('sweaty'); }); c.bub(c.v.count('squats')); },
      'Arm circles': function (c) { c.pose('tpose'); c.at(300, function () { c.swing('L', [90, 150, 90, 30, 90], c.ms(1200), 5); c.swing('R', [-90, -150, -90, -30, -90], c.ms(1200), 5); }); c.bub('Big circles! Round and round!'); },
      'Toe touches': function (c) { c.look(0, 80); c.every(0, c.ms(1400), 6600, function (i) { c.arm('L', i % 2 ? 10 : 100); c.arm('R', i % 2 ? -10 : -100); c.squat(c.ms(1300), 1, i % 2 ? .7 : .9); }); c.bub('Touch your toes! Stretch!'); },
      'High knees': function (c) { c.pose('swing'); c.every(0, c.ms(330), 6600, function (i) { c.kick(i % 2 ? 'L' : 'R', 210, 0, c.ms(320)); }); c.hop(24, c.ms(330), 18); c.bub('High knees! Up up up!'); },
      'Side bends': function (c) { c.every(0, c.ms(1500), 6600, function (i) { c.pose(i % 2 ? 'sideL' : 'sideR'); c.bm([{ t: 'rotate(0deg)' }, { t: 'rotate(' + (i % 2 ? 20 : -20) + 'deg)', o: .5 }, { t: 'rotate(0deg)' }], c.ms(1400), 1, '960px 626px'); }); c.bub('Bend to the side... and the other!'); },
      'Shadow boxing': function (c) { c.pose('guard'); c.every(300, c.ms(450), 6600, function (i) { c.pose(['jab', 'cross', 'guard', 'upper', 'guard'][i % 5]); if (i % 2 === 0) c.sfx('punch'); }); c.hop(14, c.ms(450), 14); c.bub('Jab! Cross! Float like a butterfly!'); },
      'Dumbbell curls': function (c) { c.tools(['headband', 'dumbbell']); c.every(0, c.ms(1000), 6600, function (i) { c.arm('L', i % 2 ? -125 : 12); c.arm('R', i % 2 ? -12 : 125); if (i === 3) c.face('sweaty'); }); c.bub(c.v.count('curls')); },
      'Overhead press': function (c) { c.tools(['headband', 'dumbbell']); c.every(0, c.ms(1100), 6600, function (i) { c.pose(i % 2 ? 'elbows' : 'press'); if (i === 4) c.face('sweaty'); }); c.bub('Push it up! Strong robot!'); },
      'Skipping rope': function (c) { c.tools(['headband']); c.pose('elbows');
        /* the rope is made once the arms are out, from where the hands really are, so both ends sit in the fists */
        c.at(600, function () {
          var L = c.v.p.handPt('L'), Rr = c.v.p.handPt('R'), x0 = Math.min(L[0], Rr[0]), x1 = Math.max(L[0], Rr[0]), hy = (L[1] + Rr[1]) / 2, top = -140, H = hy - top, down = 1100 - hy;
          var r = c.prop('<svg width="100%" height="100%" viewBox="0 0 1000 1000" preserveAspectRatio="none" style="overflow:visible"><path d="M0 1000 C0 -330 1000 -330 1000 1000" fill="none" stroke="#FFD23E" stroke-width="18" stroke-linecap="round" vector-effect="non-scaling-stroke"/></svg>', x0, top, x1 - x0, H, { back: 1, css: 'transform-origin:50% 100%' });
          if (r) c.v.p.anim(r, [{ transform: 'scaleY(1)' }, { transform: 'scaleY(' + (-down / H).toFixed(3) + ')' }, { transform: 'scaleY(1)' }], { duration: c.ms(700), iterations: 9, easing: 'linear' });
        });
        c.every(c.ms(300), c.ms(700), 6600, function () { c.hop(60, c.ms(300)); c.sfx('tap'); }); c.bub('Skip skip skip!'); },
      'Running on the spot': function (c) { c.pose('swing'); c.every(0, c.ms(300), 6600, function (i) { c.kick(i % 2 ? 'L' : 'R', 130, 0, c.ms(290)); }); c.hop(22, c.ms(300), 22); c.bub('Running! Not going anywhere, but fast!'); },
      'Star jumps': function (c) { c.every(0, c.ms(1100), 6600, function () { c.pose('stretch'); c.hop(150, c.ms(700)); c.at(c.ms(700), function () { c.pose('droop'); }); }); c.bub('Star jump! ⭐'); },
      'Lunges': function (c) { c.turn(80); c.pose('hips'); c.every(300, c.ms(1600), 6600, function (i) { c.kick('R', 30, 220, c.ms(1500)); c.squat(c.ms(1500), 1, .8); }); c.at(6400, function () { c.turn(c.v.turn); }); c.bub('Lunge... and back!'); },
      'Torso twists': function (c) { c.pose('open'); c.every(0, c.ms(900), 6600, function (i) { c.turn(i % 2 ? -55 : 55, c.ms(500)); }); c.at(6400, function () { c.turn(c.v.turn); }); c.bub('Twist! Twist!'); },
      'Calf raises': function (c) { c.pose('hips'); c.bm([{ y: 0 }, { y: -48 }, { y: 0 }], c.ms(900), 7); c.every(0, c.ms(900), 6300, function () { c.kick('L', 30, 0, c.ms(880)); c.kick('R', 30, 0, c.ms(880)); }); c.bub('Up on my tippy toes!'); },
      'Burpees': function (c) { c.every(0, c.ms(1800), 6600, function () { c.pose('fwd'); c.squat(c.ms(700), 1, .7); c.at(c.ms(750), function () { c.pose('up'); c.hop(170, c.ms(700)); }); }); c.bub('Burpees! The hardest one! 😤'); c.at(4500, function () { c.face('sweaty'); }); },
      'Shoulder rolls': function (c) { c.every(0, c.ms(800), 6600, function (i) { c.pose(i % 2 ? 'shrug' : 'rest'); }); c.bub('Roll those shoulders. Ahh, better.'); },
      'Tree pose': function (c) { c.pose('up'); c.kick('L', 140, 40, 6000); c.tilt(5, c.ms(3000), 2); c.face('calm'); c.bub('Tree pose... balance... 🧘'); },
      'Big stretch': function (c) { c.pose('stretch'); c.at(1500, function () { c.tilt(10, c.ms(3000), 1); }); c.robo('yawn', 'yawn'); c.bub('Stretchhhh... 🙆'); },
      'Marching': function (c) { c.pose('swing'); c.every(0, c.ms(500), 6600, function (i) { c.kick(i % 2 ? 'L' : 'R', 170, 0, c.ms(480)); c.arm('L', i % 2 ? 50 : -30); c.arm('R', i % 2 ? 30 : -50); if (i % 2) c.sfx('tap'); }); c.bub('Left, right, left, right!'); },
    }
  };

  /* BALL GAMES: football and basketball, 3 facings x scored or missed */
  F.ball = {
    label: 'Ball games',
    vars: function () { var o = []; FACINGS.forEach(function (f) { o.push({ name: f[0] + ', nailed it', turn: f[1], win: true }, { name: f[0] + ', missed', turn: f[1], win: false }); }); return o; },
    start: function (c) { c.turn(c.v.turn); },
    moves: {
      'Keepy-uppy': function (c) { var b = ballEl(c); var x = rx2(c.v.p) + 130; if (b) c.fly(b, [[x, 950], [x, 950]], 10); c.every(0, 900, 6000, function (i) { c.kick('R', 110, 40, 400); if (b) c.fly(b, [[x, 950], [x + (i % 2 ? 30 : -30), 420], [x, 950]], 880, 'ease-in-out'); c.sfx('kick'); }); c.at(6200, function () { if (!c.v.win && b) c.fly(b, [[x, 950], [x + 500, 952, 360]], 700); c.bub(c.v.win ? 'Eight in a row! 🤩' : 'Oops, it got away! 😅'); }); c.bub('Keepy-uppy! Don\'t let it drop...'); },
      'Shoot at goal': function (c) { var g = c.prop('<svg width="100%" height="100%" viewBox="0 0 300 260"><path d="M10 256V10h280v246" fill="none" stroke="#F4F8FF" stroke-width="12" stroke-linejoin="round"/><path d="M22 22l256 222M278 22L22 244M60 10v246M110 10v246M160 10v246M210 10v246M250 10v246M10 60h280M10 110h280M10 160h280M10 210h280" stroke="#DDE3EC" stroke-width="2.5" opacity=".55"/></svg>', 1640, 760, 360, 322, { back: 1 }); var b = ballEl(c); var x = rx2(c.v.p); if (b) c.fly(b, [[x + 60, 952], [x + 60, 952]], 10); c.walk(x - 160, 900, false); c.at(1300, function () { c.kick('R', 60, 120, 400); c.sfx('kick'); if (b) c.fly(b, c.v.win ? [[x + 60, 952], [1700, 760, 720], [1760, 940, 900]] : [[x + 60, 952], [1720, 560, 720], [2300, 420, 900]], 900); }); c.at(2400, function () { c.face(c.v.win ? 'celebrate' : 'sad'); c.pose(c.v.win ? 'up' : 'cover'); c.bub(c.v.win ? 'GOOOAL! ⚽🎉' : 'Over the bar... 🙈'); if (c.v.win) c.fx('confetti'); }); c.at(5600, function () { c.home(); }); },
      'Dribble': function (c) { var b = ballEl(c); var x = rx2(c.v.p); c.walk(x + 300, 2400); c.at(2600, function () { c.walk(x - 300, 3000); }); c.at(5800, function () { c.home(800); }); if (b) { c.fly(b, [[x - 20, 952], [x + 330, 952, 720]], 2400); c.at(2500, function () { c.fly(b, [[x + 330, 952], [x - 330, 952, 0]], 3000); }); } c.bub('Dribble dribble... nobody can stop me!'); },
      'Header': function (c) { var b = ballEl(c); var x = rx2(c.v.p) - 65; c.pose('hips'); if (b) c.fly(b, [[x, -420], [x, -420]], 10); c.every(0, 1300, 6000, function () { if (b) c.fly(b, [[x, -420], [x, -30], [x - 30, -420]], 1200, 'ease-in-out'); c.at(500, function () { c.hop(40, 300); c.look(0, -90); c.sfx('boing'); }); }); c.at(6200, function () { c.look(0, 0); c.bub(c.v.win ? 'Five headers! Champion! 🏆' : 'Ow... right on the head. 😵'); if (!c.v.win) c.face('dizzy'); }); },
      'Rainbow flick': function (c) { var b = ballEl(c); var x = rx2(c.v.p); if (b) c.fly(b, [[x - 200, 952], [x - 200, 952]], 10); c.at(800, function () { c.kick('R', 140, -60, 600); c.sfx('whoosh'); if (b) c.fly(b, [[x - 200, 952], [x - 40, -80, 180], [x + 260, 952, 360]], 1300); }); c.at(2400, function () { c.face(c.v.win ? 'cool' : 'surprised'); c.bub(c.v.win ? 'Rainbow flick! Did you SEE that? 🌈' : 'It went behind me... where is it?'); }); },
      'Basketball dribble': function (c) { c.tools(['bball']); c.pose('rest'); c.every(0, 600, 6600, function (i) { c.arm('R', i % 2 ? -18 : -60); c.sfx('thud'); var t = c.v.p.tool('bball'); if (t) c.v.p.anim(t, [{ transform: 'translateY(0)' }, { transform: 'translateY(230px)' }, { transform: 'translateY(0)' }], 560); }); c.bub('Bounce, bounce, bounce! 🏀'); },
      'Shoot a hoop': function (c) { hoop(c); var b = ballEl(c, 'bball'); var x = rx2(c.v.p); c.turn(40); c.pose('up'); if (b) c.fly(b, [[x - 65, 380], [x - 65, 380]], 10); c.at(1200, function () { c.hop(80, 500); c.sfx('whoosh'); if (b) c.fly(b, c.v.win ? [[x - 65, 380], [1680, 120, 200], [1750, 370, 360], [1760, 952, 400]] : [[x - 65, 380], [1680, 120, 200], [1880, 330, 360], [2100, 952, 400]], 1500); }); c.at(2800, function () { c.face(c.v.win ? 'proud' : 'sulky'); c.pose(c.v.win ? 'up' : 'droop'); c.bub(c.v.win ? 'Swish! Nothing but net! 🏀' : 'Clang! Off the rim...'); c.sfx(c.v.win ? 'fanfare' : 'thud'); }); },
      'Spin on finger': function (c) { c.tools(['bball']); c.pose('point'); c.arm('R', -165); var t = function () { return c.v.p.tool('bball'); }; c.at(300, function () { var b = t(); if (b) c.v.p.anim(b, [{ transform: 'rotate(0)' }, { transform: 'rotate(360deg)' }], { duration: 400, iterations: c.v.win ? 15 : 7 }); }); c.at(c.v.win ? 6000 : 3000, function () { c.bub(c.v.win ? 'Look, no hands! Well... one finger. 😎' : 'Whoa whoa whoa... it fell! 😅'); if (!c.v.win) c.face('surprised'); }); },
      'Crossover': function (c) { c.tools(['bball']); c.pose('fwd', 'step'); c.every(0, 700, 6600, function (i) { c.walk(rx2(c.v.p) + (i % 2 ? 120 : -120), 600, false); c.sfx('thud'); }); c.at(6300, function () { c.home(500); }); c.bub('Crossover! Ankle breaker! 🏀'); },
      'Slam dunk': function (c) { hoop(c); c.tools(['bball']); c.walk(1460, 1500); c.at(1700, function () { c.pose('up'); c.hop(330, 1100); c.sfx('whoosh'); }); c.at(2300, function () { c.sfx(c.v.win ? 'thud' : 'boing'); c.bub(c.v.win ? 'SLAM DUNK! 💥' : 'Too short! I need springs! 😆'); c.face(c.v.win ? 'celebrate' : 'laugh'); }); c.at(5500, function () { c.home(1200); }); },
    }
  };

  /* TRICKS: 10 tricks x 3 ways */
  F.tricks = {
    label: 'Tricks',
    vars: function () { return [{ name: 'to the left', dir: -1 }, { name: 'to the right', dir: 1 }, { name: 'show-off', dir: 0, extra: true }]; },
    start: function () {},
    moves: {
      'Cartwheel': function (c) { var d = c.v.dir || 1, x = rx2(c.v.p); c.pose('up'); c.at(400, function () { c.walk(x + d * 380, 1500, false); c.bm([{ t: 'rotate(0)' }, { y: -40, t: 'rotate(' + d * 90 + 'deg)', o: .25 }, { y: -90, t: 'rotate(' + d * 180 + 'deg)', o: .5 }, { y: -40, t: 'rotate(' + d * 270 + 'deg)', o: .75 }, { t: 'rotate(' + d * 360 + 'deg)' }], 1500, 1, '960px 420px'); c.sfx('whoosh'); }); c.at(2200, function () { c.bub('Ta-da! 🤸'); c.face('proud'); }); c.at(4500, function () { c.home(1500); }); },
      'Backflip': function (c) { c.pose('up'); c.squat(500, 1, .8); c.at(500, function () { c.flip(1100, 300, c.v.dir < 0); c.sfx('whoosh'); }); c.at(1800, function () { c.pose('hips'); c.face('cool'); c.bub(c.v.extra ? 'Backflip! Nailed the landing! 😎' : 'Flip! 🔄'); }); if (c.v.extra) c.at(3500, function () { c.flip(1100, 300, true); }); },
      'Spin': function (c) { c.pose('tpose'); var n = c.v.extra ? 16 : 10, st = c.v.extra ? 110 : 160; for (var i = 1; i <= n; i++) (function (k) { c.at(k * st, function () { c.turn(k * 90, st); }); })(i); c.at(n * st + 60, function () { c.turn(0, 200); }); c.sfx('whoosh'); c.at(3600, function () { c.face('dizzy'); c.tilt(5, 900, 2); c.bub('Wheee! The room is spinning... 😵‍💫'); }); },
      'Handstand': function (c) { c.pose('up'); c.at(500, function () { c.bm([{ t: 'rotate(0)' }, { y: -55, t: 'rotate(180deg)', o: .15 }, { y: -55, t: 'rotate(' + (180 + (c.v.dir || 1) * 5) + 'deg)', o: .5 }, { y: -55, t: 'rotate(180deg)', o: .85 }, { t: 'rotate(360deg)' }], 5200, 1, '960px 420px'); }); c.at(1200, function () { c.every(0, 600, 3600, function (i) { c.kick(i % 2 ? 'L' : 'R', 40, 0, 560); }); }); c.at(2000, function () { c.bub('Handstand! Everything is upside down! 🙃'); }); },
      'Moonwalk': function (c) { var d = c.v.dir || -1; c.turn(d * 85); c.pose('hips', 'step'); c.at(200, function () { c.walk(rx2(c.v.p) - d * 600, 3600, false); }); c.at(4000, function () { c.turn(0); c.pose('point'); c.bub('Hee-hee! 🕺'); c.sfx('note'); }); c.at(5400, function () { c.home(1200); }); },
      'Robot dance': function (c) { c.every(0, 500, 6600, function (i) { c.pose(['tpose', 'elbows', 'point', 'jackDn', 'curlUp', 'tpose'][i % 6]); c.turn([0, 30, 0, -30][i % 4], 200); c.sfx('beep'); }); c.bub('Doing the robot. Which is just... me. 🤖'); },
      'Balance ball on head': function (c) { var b = ballEl(c); var x = rx2(c.v.p) - 65; c.pose('tpose'); if (b) c.fly(b, [[x, -10], [x + 10, -14, 10], [x - 10, -10, -10], [x, -12]], 6000); c.tilt(4, 2000, 3); c.look(0, -80); c.bub('Balancing... balancing... don\'t breathe! 🤫'); c.at(6000, function () { c.look(0, 0); c.face('proud'); }); },
      'Take a bow': function (c) { c.pose('bowArm'); c.at(300, function () { c.look(0, 90); c.bm([{ t: 'scale(1)' }, { y: 34, t: 'scale(1.05,.84)', o: .5 }, { t: 'scale(1)' }], 1600, 2, '960px 626px'); }); c.at(3600, function () { c.look(0, 0); c.pose('up'); }); c.sfx('crowd'); c.bub('Thank you, thank you! 🙇'); },
      'Somersault': function (c) { var d = c.v.dir || 1; c.squat(500, 1, .75); c.at(500, function () { c.walk(rx2(c.v.p) + d * 300, 1200, false); c.bm([{ y: 0, t: 'rotate(0) scale(.95)' }, { y: -60, t: 'rotate(' + d * 180 + 'deg) scale(.8)' }, { y: 0, t: 'rotate(' + d * 360 + 'deg) scale(1)' }], 1200, 1, '960px 470px'); }); c.at(1900, function () { c.bub('Roly-poly! 🌀'); }); c.at(4400, function () { c.home(1200); }); },
      'Heel click': function (c) { c.every(0, 1500, 6000, function () { c.hop(200, 800); c.at(250, function () { c.kick('L', 60, 60, 400); c.kick('R', 60, -60, 400); c.sfx('tap'); }); }); c.pose('up'); c.bub('Yee-haw! Heel click! 🤠'); }
    }
  };

  /* MARTIAL ARTS, SWORD AND TARGET PRACTICE */
  F.martial = {
    label: 'Fighting practice',
    vars: function () { return [{ name: 'calm', turn: 0, face: 'determined' }, { name: 'fierce, left', turn: -40, face: 'fight' }, { name: 'fierce, right', turn: 40, face: 'fight' }]; },
    start: function (c) { c.turn(c.v.turn); c.face(c.v.face === 'determined' ? 'sporty' : 'fight'); },
    moves: {
      'Jab-cross combo': function (c) { c.v.p.$('bd-rig').classList.add('bd-gloved'); c.every(0, 550, 6600, function (i) { c.pose(['jab', 'cross', 'guard'][i % 3]); if (i % 3 < 2) c.sfx('punch'); }); c.hop(10, 550, 12); c.bub('Jab! Cross! Hi-yah! 🥊'); },
      'Uppercut': function (c) { c.v.p.$('bd-rig').classList.add('bd-gloved'); c.every(0, 1100, 6600, function (i) { c.pose('guard'); c.at(400, function () { c.pose(i % 2 ? 'upper' : 'up'); c.hop(40, 300); c.sfx('punch'); }); }); c.bub('Uppercut to the clouds! ☁️'); },
      'Hook combo': function (c) { c.v.p.$('bd-rig').classList.add('bd-gloved'); c.every(0, 650, 6600, function (i) { c.pose(i % 2 ? 'hug' : 'guard'); c.turn(c.v.turn + (i % 2 ? 25 : -25), 200); if (i % 2) c.sfx('punch'); }); c.bub('Left hook! Right hook!'); },
      'Front kick': function (c) { c.pose('guard'); c.every(300, 1100, 6600, function (i) { c.kick(i % 2 ? 'L' : 'R', 230, i % 2 ? -60 : 60, 700); c.sfx('kick'); }); c.bub('Front kick! Hai! 🦶'); },
      'Side kick': function (c) { c.turn(85); c.pose('guard'); c.every(300, 1300, 6600, function () { c.kick('R', 230, 260, 800); c.bm([{ t: 'rotate(0)' }, { t: 'rotate(-12deg)', o: .4 }, { t: 'rotate(0)' }], 800, 1, '960px 626px'); c.sfx('whoosh'); }); c.at(6500, function () { c.turn(c.v.turn); }); c.bub('Side kick! Very ninja.'); },
      'Roundhouse kick': function (c) { c.pose('guard'); c.every(300, 1800, 6600, function () { [90, 180, 270, 360].forEach(function (a, k) { c.at(k * 140, function () { c.turn(a, 140); }); }); c.at(280, function () { c.kick('R', 230, 200, 600); c.sfx('whoosh'); }); c.at(700, function () { c.turn(c.v.turn, 150); }); }); c.bub('Roundhouse! 🌪️'); },
      'Block and counter': function (c) { c.every(0, 900, 6600, function (i) { c.pose(i % 2 ? 'jab' : 'block'); c.sfx(i % 2 ? 'punch' : 'thud'); }); c.bub('Block! And counter!'); },
      'Karate chop': function (c) { var plank = c.prop('<svg width="100%" height="100%" viewBox="0 0 300 392" style="overflow:visible"><rect x="20" y="230" width="60" height="162" rx="6" fill="#8A93A3" stroke="#4A505C" stroke-width="4"/><rect x="220" y="230" width="60" height="162" rx="6" fill="#8A93A3" stroke="#4A505C" stroke-width="4"/><g class="kc"><rect x="0" y="190" width="300" height="40" rx="4" fill="#C98A4B" stroke="#7A4A23" stroke-width="3"/><path d="M20 202h80M120 216h120" stroke="#A8703A" stroke-width="3"/></g></svg>', 1135, 690, 300, 392); c.turn(30); c.pose('chop'); /* the board sits on two blocks on the floor, right where the hand comes down */ c.at(2000, function () { c.arm('R', -28); c.sfx('chop'); var k = plank && plank.querySelector('.kc'); if (k) c.v.p.anim(k, [{ transform: 'rotate(0)' }, { transform: 'translateY(60px) rotate(8deg)' }], { duration: 300, fill: 'forwards' }); c.face('proud'); c.bub('HI-YAH! Board broken! 🥋'); }); c.at(4000, function () { c.pose('hug'); c.bub('...my hand stings a bit. 😬'); }); },
      'Sword slashes': function (c) { c.tools(['sword']); c.turn(30); c.pose('sword'); c.every(300, 800, 6600, function (i) { c.arm('R', i % 2 ? -128 : -40); c.itemRot('sword', i % 2 ? 20 : 120, 250); c.sfx('whoosh'); }); c.bub('En garde! Swish, swish! ⚔️'); },
      'Sword thrust': function (c) { c.tools(['sword']); c.turn(40); c.arm('R', -40); c.every(300, 1100, 6600, function () { c.arm('R', -90); c.itemRot('sword', 90, 150); c.walk(rx2(c.v.p) + 60, 300, false); c.sfx('whoosh'); c.at(500, function () { c.arm('R', -40); c.itemRot('sword', 45, 200); c.walk(rx2(c.v.p) - 60, 300, false); }); }); c.at(6500, function () { c.turn(c.v.turn); }); c.bub('Lunge! Thrust! Touché!'); },
      'Sword spin': function (c) { c.tools(['sword']); c.pose('swordUp'); c.at(600, function () { for (var k = 1; k <= 12; k++) (function (j) { c.at(j * 150, function () { c.turn(j * 90, 150); }); })(k); c.sfx('whoosh'); }); c.at(2600, function () { c.turn(0, 200); }); c.at(3200, function () { c.pose('sword'); c.face('cool'); c.bub('The spinning blade of Pip! 🌀⚔️'); }); },
      'Sword salute': function (c) { c.tools(['sword']); c.pose('sword'); c.at(900, function () { c.toMouth(500); c.itemRot('sword', -8, 300); }); c.at(2600, function () { c.armFree('R'); c.arm('R', -60); c.itemRot('sword', 120, 400); c.bm([{ t: 'rotate(0)' }, { t: 'rotate(6deg)' }, { t: 'rotate(0)' }], 1400, 1, '960px 626px'); c.bub('A knight always salutes. 🛡️'); }); },
      'Target practice': function (c) { target(c, 1650); c.tools(['blaster']); c.turn(40); c.at(120, function () { c.pose('aim'); }); c.every(800, 1100, 6200, function (i) { c.sfx('pew'); c.fx('spark'); if (i === 3) c.bub(c.v.face === 'fight' ? 'Bullseye! 🎯' : 'Three out of five! 🎯'); }); c.bub('Target practice! Foam darts only. 🎯'); },
      'Quick draw': function (c) { target(c, 1650); c.pose('hips'); c.turn(40); c.at(2200, function () { c.tools(['blaster']); c.pose('aim'); c.sfx('pew'); c.fx('spark'); c.bub('Quick draw! Fastest robot in the West! 🤠'); }); c.at(4000, function () { c.face('cool'); }); },
      'Rapid fire': function (c) { target(c, 1650); c.tools(['blaster']); c.turn(40); c.at(120, function () { c.pose('aim'); }); c.every(600, 260, 5200, function (i) { c.sfx('pew'); c.arm('R', i % 2 ? -86 : -96); }); c.at(5400, function () { c.face('laugh'); c.bub('Pew pew pew! Did I hit anything? 😆'); }); },
    }
  };

  /* CLEANING */
  F.clean = {
    label: 'Cleaning',
    vars: function () { return [{ name: 'humming', hum: true }, { name: 'speedy', tempo: 1.3 }]; },
    start: function (c) { c.face('happy'); },
    moves: {
      'Vacuum left to right': function (c) { c.tools(['vacuum']); c.pose('vac'); c.walk(560, 1200); c.at(1300, function () { c.walk(1700, 4400); c.sfx('buzz'); }); c.every(1300, 900, 6000, function () { c.sfx('buzz'); }); c.bub('Vrrrrrrm! Vacuum time! 🧹'); c.at(6000, function () { c.home(900); }); },
      'Vacuum right to left': function (c) { c.tools(['vacuum']); c.pose('vac'); c.walk(1700, 1300); c.at(1400, function () { c.walk(620, 4400); }); c.every(1400, 900, 6000, function () { c.sfx('buzz'); }); c.bub('Getting every crumb!'); c.at(6000, function () { c.home(900); }); },
      'Vacuum by the bed': function (c) { c.tools(['vacuum']); c.pose('vac'); c.walk(230, 1500); c.at(1600, function () { c.every(0, 700, 4200, function (i) { c.walk(i % 2 ? 170 : 300, 600, false); c.sfx('buzz'); }); }); c.at(4500, function () { c.bub('A sock under the bed! So that\'s where it went! 🧦'); c.face('surprised'); }); c.at(6000, function () { c.home(900); }); },
      'Sweep the floor': function (c) { c.tools(['broom']); c.pose('broom'); c.every(0, 700, 6600, function (i) { c.arm('R', i % 2 ? -10 : -38); c.walk(rx2(c.v.p) + (i % 2 ? 40 : -40), 600, false); c.sfx('brush'); if (i % 3 === 0) c.puff(rx2(c.v.p) + 200, 1060, 'rgba(200,190,170,.6)', 3, 30, 40); }); c.bub('Sweep sweep sweep! 🧹'); c.at(6300, function () { c.home(600); }); },
      'Dust the window': function (c) { c.tools(['duster']); c.walk(2280, 1400); c.at(1500, function () { c.turn(-170); c.pose('wipe'); c.every(0, 400, 4800, function (i) { c.arm('R', i % 2 ? -150 : -100); if (i % 3 === 0) c.puff(2280, 520, 'rgba(230,230,230,.6)', 2, 26, 50); }); }); c.at(5600, function () { c.turn(0); c.bub('Sparkly clean window! ✨'); c.fx('spark'); }); c.at(6000, function () { c.home(900); }); },
      'Dust the bed': function (c) { c.tools(['duster']); c.walk(260, 1400); c.at(1500, function () { c.turn(-60); c.pose('point'); c.every(0, 350, 4300, function (i) { c.arm('R', i % 2 ? 40 : 80); c.puff(60, 900, 'rgba(230,230,230,.6)', 2, 26, 50); }); c.robo('sneeze', 'sneeze'); }); c.at(5000, function () { c.bub('Achoo! Dusty! 🤧'); }); c.at(6000, function () { c.home(900); }); },
      'Mop the floor': function (c) { c.tools(['broom']); c.pose('broom'); c.every(0, 900, 6600, function (i) { c.arm('R', i % 2 ? -12 : -34); c.walk(rx2(c.v.p) + (i % 2 ? 90 : -90), 800, false); c.sfx('water'); if (i % 2) c.puff(rx2(c.v.p) + 200, 1070, 'rgba(120,200,255,.6)', 3, 24, 20); }); c.bub('Mop mop mop... careful, slippery floor! 💦'); c.at(6300, function () { c.home(600); }); },
      'Make the bed': function (c) { c.walk(250, 1500); c.at(1600, function () { c.turn(-70); c.pose('fwd'); c.every(0, 600, 4000, function (i) { c.pose(i % 2 ? 'fwd' : 'surprise'); c.sfx('towel'); }); }); c.at(5000, function () { c.turn(0); c.bub('Bed made! Pillows fluffed! 🛏️'); c.face('proud'); }); c.at(6000, function () { c.home(900); }); },
      'Tidy up toys': function (c) { var box = c.prop('<svg width="100%" height="100%" viewBox="0 0 100 70"><rect x="2" y="10" width="96" height="58" rx="6" fill="#4A7BD8" stroke="#24418A" stroke-width="3"/><rect x="0" y="4" width="100" height="12" rx="4" fill="#5B8FF0"/></svg>', 1380, 950, 220, 140); var toys = ['🧸', '🚗', '🎲'].map(function (e, i) { var t = c.prop('<div style="font-size:90px;line-height:1">' + e + '</div>', 0, 0, 100, 100); if (t) c.fly(t, [[700 + i * 120, 980], [700 + i * 120, 980]], 10); return t; }); toys.forEach(function (t, i) { c.at(800 + i * 1700, function () { c.squat(600, 1, .8); c.sfx('pop'); if (t) c.fly(t, [[700 + i * 120, 980], [1250, 700, 180], [1440, 930, 360]], 900); }); }); c.pose('fwd'); c.bub('Everything back in the toy box! 📦'); },
      'Wipe the screen': function (c) { c.pose('wipe'); c.tools(['tissue']); c.every(0, 380, 6400, function (i) { c.arm('R', i % 2 ? -170 : -120); c.arm('L', i % 2 ? 100 : 150); if (i % 4 === 0) c.sfx('towel'); }); c.at(800, function () { c.bub('Wiping the inside of your screen! Squeaky clean! ✨'); }); }
    }
  };

  /* PHONE */
  F.phone = {
    label: 'Phone time',
    vars: function () { return [{ name: 'happy', face: 'happy' }, { name: 'giggly', face: 'laugh' }, { name: 'curious', face: 'curious' }]; },
    start: function (c) { c.tools(['phone']); c.pose('phoneLook'); c.look(30, 70); c.face(c.v.face); },
    moves: {
      'Scroll and laugh': function (c) { c.every(500, 700, 6000, function () { c.sfx('tap'); }); c.at(3000, function () { c.face('laugh'); c.robo('giggle', 'laugh'); c.bub('Hahaha! A cat in a car seat! 😹'); }); },
      'Take a selfie': function (c) { c.pose('selfie'); c.look(80, -40); c.at(1500, function () { c.face('wink'); }); c.at(2500, function () { c.sfx('pop'); var f = c.prop('<div style="width:100%;height:100%;background:#FFF"></div>', -200, -200, 2400, 1600); if (f) c.v.p.anim(f, [{ opacity: .9 }, { opacity: 0 }], { duration: 400, fill: 'forwards' }); c.bub('Selfie! 📸 Looking good, Pip.'); }); },
      'Phone call': function (c) { c.armT('R', [[20, -40, -140]], 400); c.at(400, function () { c.sfx('bell'); }); c.at(1500, function () { c.bub('Hello? Grandpa Bolt? Yes, I\'m being good! 📞'); }); c.at(4500, function () { c.face('laugh'); c.bub('Love you too! Bye! 💙'); }); },
      'Texting': function (c) { c.every(300, 180, 5000, function () { c.sfx('tap'); }); c.at(5200, function () { c.sfx('ding'); c.bub('Sent! 💬 I told my friend about you!'); }); },
      'Phone game': function (c) { c.pose('mash'); c.every(0, 300, 6000, function (i) { if (i % 3 === 0) c.sfx('beep'); }); c.at(4800, function () { c.face('celebrate'); c.bub('New high score! 📱🏆'); }); },
      'Video call': function (c) { c.pose('selfie'); c.look(70, -30); c.at(600, function () { c.arm('L', 128, 'w'); c.bub('Hi everyone! 👋 This is my driver!'); }); c.at(3500, function () { c.arm('L', 18); c.face('shy'); }); },
      'Check the weather app': function (c) { c.at(800, function () { c.face('thinking'); }); c.at(2500, function () { var w = c.v.p.weatherNow && c.v.p.weatherNow(); c.bub(w && w.temp != null ? 'Weather app says ' + Math.round(w.temp) + '°. ☁️' : 'The weather app says... check outside! 😅'); }); },
      'Music on the phone': function (c) { c.at(500, function () { c.sfx('note'); c.fx('note'); }); c.at(1200, function () { c.pose('groove'); c.bm([{ y: 0 }, { y: -14 }, { y: 0 }], 600, 9); c.bub('My favourite song! 🎶'); }); }
    }
  };

  /* VIDEO GAMES: 6 games x 4 endings */
  F.games = {
    label: 'Video games',
    vars: function () { return [{ name: 'wins', end: 'win' }, { name: 'loses', end: 'lose' }, { name: 'rage quits', end: 'rage' }, { name: 'close call', end: 'close' }]; },
    start: function (c) { c.tools(['controller']); c.pose('mash'); c.turn(30); },
    end: function (c, game) {
      var e = c.v.end;
      c.at(1500, function () { c.face('sporty'); });
      c.at(3500, function () { c.bub(e === 'close' ? 'Ooh ooh ooh... almost... 😬' : 'Come on, come on!'); c.face('worried'); });
      c.at(5600, function () {
        if (e === 'win') { c.face('celebrate'); c.pose('up'); c.robo('yay', 'fanfare'); c.bub('I WON! ' + game + ' champion! 🏆'); }
        else if (e === 'lose') { c.face('sad'); c.pose('droop'); c.bub('Game over... 😢 One more go?'); c.sfx('sad'); }
        else if (e === 'rage') { c.face('angry'); c.pose('up'); c.hop(60, 300, 2); c.sfx('angry'); c.bub('That was NOT fair! 😤 *puts controller down nicely*'); }
        else { c.face('surprised'); c.bub('Phew! Won by ONE point! 😅'); c.sfx('gasp'); }
      });
    },
    moves: {
      'Racing game': function (c) { screen(c, 'race'); c.every(1200, 600, 5400, function (i) { c.tilt(i % 2 ? 8 : -8, 600, 1); }); c.sfx('vroom'); c.bub('Racing! Lean into the corners! 🏎️'); F.games.end(c, 'Racing'); },
      'Platform jumper': function (c) { screen(c, 'jump'); c.every(1200, 900, 5400, function () { c.hop(30, 300); c.sfx('boing'); }); c.bub('Jump! Jump! Get the coin! 🪙'); F.games.end(c, 'Jumper'); },
      'Space shooter': function (c) { screen(c, 'space'); c.every(1200, 400, 5400, function () { c.sfx('pew'); }); c.bub('Pew pew! Space invaders incoming! 🚀'); F.games.end(c, 'Space'); },
      'Block puzzle': function (c) { screen(c, 'puzzle'); c.face('thinking'); c.every(1200, 1200, 5400, function () { c.sfx('tap'); }); c.bub('Hmm... this block goes... here! 🧩'); F.games.end(c, 'Puzzle'); },
      'Football game': function (c) { screen(c, 'footy'); c.every(1200, 700, 5400, function () { c.sfx('tap'); }); c.bub('He shoots... ⚽'); F.games.end(c, 'Footy'); },
      'Fighting game': function (c) { screen(c, 'fight'); c.every(1200, 250, 5400, function (i) { if (i % 2) c.sfx('punch'); }); c.bub('Button mashing! It\'s a strategy! 🎮'); F.games.end(c, 'Fighting'); }
    }
  };

  /* HYPER: zooming about and hiding */
  F.hyper = {
    label: 'Hyper and hiding',
    vars: function () { return [{ name: 'giggly', face: 'silly' }, { name: 'sneaky', face: 'cheeky' }]; },
    start: function (c) { c.face(c.v.face); },
    moves: {
      'Leap across the screen': function (c) { c.pose('up'); var w = [-150, 2300, 100, 960]; w.forEach(function (x, i) { c.at(i * 1600, function () { c.walk(x, 1400); c.hop(200, 700, 2); c.sfx('boing'); }); }); c.bub('Wheeeeee! 🦘'); },
      'Bunny hops': function (c) { c.pose('hug'); c.walk(1700, 3000); c.hop(90, 375, 8); c.at(3200, function () { c.walk(960, 3000); c.hop(90, 375, 8); }); c.bub('Hop hop hop! 🐰'); },
      'Zig-zag dash': function (c) { [200, 1900, 300, 1800, 960].forEach(function (x, i) { c.at(i * 1250, function () { c.walk(x, 1000); c.sfx('whoosh'); }); }); c.pose('swing'); c.bub('Zoom zoom zoom! Can\'t catch me!'); },
      'Run laps': function (c) { c.pose('swing'); c.walk(2300, 1500); c.at(1600, function () { c.walk(-60, 2400); }); c.at(4100, function () { c.walk(960, 1400); }); c.at(5600, function () { c.face('sweaty'); c.bub('Huff... puff... one lap! 🏃'); }); },
      'Hide off the right edge': function (c) { c.walk(3600, 1800); c.at(1900, function () { c.bub('You can\'t see me! 🙈'); }); c.at(3600, function () { c.walk(2990, 600, false); c.turn(-40); c.face('cheeky'); c.bub('Peekaboo! 👀'); }); c.at(5300, function () { c.home(1500); }); },
      'Hide off the left edge': function (c) { c.walk(-1700, 1800); c.at(1900, function () { c.bub('Where did Pip go? Hehe...'); }); c.at(3600, function () { c.walk(-1060, 600, false); c.turn(40); c.face('cheeky'); c.bub('Boo! 👻'); c.sfx('boing'); }); c.at(5300, function () { c.home(1500); }); },
      'Duck down out of sight': function (c) { c.bm([{ y: 0 }, { y: 560, o: .2 }, { y: 560, o: .7 }, { y: 0 }], 6200); c.at(1400, function () { c.bub('Shh... I\'m hiding... 🤫'); }); c.at(4600, function () { c.face('silly'); c.bub('BOO! Did I scare you? 😆'); c.sfx('boing'); }); },
      'Jump out of the top': function (c) { c.pose('stretch'); c.squat(500, 1, .75); c.at(500, function () { c.bm([{ y: 0 }, { y: -900, o: .25 }, { y: -900, o: .6 }, { y: 0 }], 5200); c.sfx('whoosh'); }); c.at(2600, function () { c.bub('I\'m in space! 🚀 ...falling!'); }); c.at(5600, function () { c.sfx('thud'); c.face('dizzy'); }); },
      'Peek round the edge': function (c) { c.walk(3300, 1500); c.at(1600, function () { c.walk(3000, 500, false); c.turn(-40); c.face('cheeky'); }); c.every(2200, 900, 5200, function (i) { c.bm([{ t: 'rotate(0)' }, { t: 'rotate(-10deg)', o: .5 }, { t: 'rotate(0)' }], 850, 1, '960px 626px'); if (i === 1) { c.bub('👀 Peekaboo!'); c.sfx('boing'); } }); c.at(5300, function () { c.home(1500); }); },
    }
  };

  /* BODY NEEDS: toilet, smells, sneezes */
  F.needs = {
    label: 'Body stuff',
    vars: function () { return [{ name: 'polite' }, { name: 'dramatic', big: true }]; },
    start: function () {},
    moves: {
      'Need the toilet': function (c) { c.face('worried'); c.pose('belly', 'step'); c.hop(18, 300, 8); c.bub(c.v.big ? 'I REALLY need to go! 😖 Be right back!' : 'Excuse me, toilet break! 🚽'); c.at(2500, function () { c.walk(3600, 1400); }); c.at(4300, function () { c.sfx('flush'); }); c.at(5000, function () { c.walk(960, 1600); c.face('blissful'); c.bub('Ahh... much better! 😌'); }); },
      'Something smells nice': function (c) { c.turn(-30); c.look(-60, -40); c.face('blissful'); c.pose('hips'); c.bm([{ y: 0, t: 'rotate(0)' }, { y: -24, t: 'rotate(-7deg)' }, { y: 0, t: 'rotate(0)' }], 2000, 3, '960px 626px'); c.every(300, 700, 5600, function (i) { if (i % 3 === 0) c.sfx('sigh'); }); c.at(2200, function () { c.hop(30, 300); }); c.bub(c.v.big ? 'Mmmm! Is someone baking?! 🍪' : 'Ooh, something smells lovely! 👃'); c.at(5800, function () { c.turn(0); c.look(0, 0); }); },
      'Something stinks': function (c) { c.face('sick'); c.toMouth(); c.at(800, function () { c.arm('L', 70, 'w'); c.bub(c.v.big ? 'PEE-YOO! What IS that?! 🤢' : 'Eww... what\'s that smell? 😷'); }); c.at(3500, function () { c.bub('Was it you?! 😆'); c.face('cheeky'); }); },
      'Big sneeze': function (c) { c.face('surprised'); c.at(500, function () { c.bub('Ah... ahh...'); c.look(0, -70); c.arm('L', -120); c.arm('R', 120); }); c.at(1600, function () { c.bub('AAAHHH...'); c.bm([{ t: 'rotate(0)' }, { y: -16, t: 'rotate(-6deg) scale(1,1.04)' }], 600, 1, '960px 626px'); }); c.at(2400, function () { c.robo('sneeze', 'sneeze'); c.look(0, 60); c.pose('tpose'); c.bm([{ y: -16, t: 'rotate(-6deg)' }, { y: 24, t: 'rotate(4deg) scale(1.04,.9)' }, { t: 'rotate(0)' }], 500, 1, '960px 626px'); c.bub('CHOO! 🤧'); c.fx('drip'); }); c.at(4000, function () { c.look(0, 0); c.pose('rest'); c.bub('Bless me! 😅'); }); },
      'Hiccups': function (c) { c.face('hiccup'); c.every(300, 1200, 6600, function () { c.hop(30, 200); c.sfx('hiccup'); }); c.bub('*hic* Oh no... *hic* ...hiccups! 😳'); },
      'Yawn and stretch': function (c) { c.pose('stretch'); c.face('yawn'); c.robo('yawn', 'yawn'); c.tilt(6, 3000, 1); c.bub('Yaaawn... 🥱'); },
      'Scratch my head': function (c) { c.face('confused'); c.look(-30, -40); c.toHead(10); c.bub('Hmm... I forgot what I was doing. 🤔'); c.at(3400, function () { c.armFree('R'); c.arm('R', -18); c.look(0, 0); }); },
      'Itchy back': function (c) { c.turn(180, 400); c.at(450, function () { c.armT('R', [[-20, -60, 160], [10, -30, 140]], 260, 18); }); c.every(500, 400, 5200, function (i) { c.tilt(i % 2 ? 5 : -5, 400, 1); }); c.face('silly'); c.bub('Itchy! Can\'t reach! Ahh, there. 😌'); c.at(5600, function () { c.turn(0); c.face('blissful'); }); },
      'Coughing': function (c) { c.toMouth(); c.every(300, 900, 4000, function () { c.sfx('cough'); c.bm([{ t: 'scale(1)' }, { y: 8, t: 'scale(1,.94)' }, { t: 'scale(1)' }], 300, 1, '960px 626px'); }); c.bub('*cough cough* Excuse me!'); },
    }
  };

  /* WINDOW */
  F.window = {
    label: 'At the window',
    vars: function () { return [{ name: 'right window', wx: 2280 }, { name: 'window corner', wx: 1980 }]; },
    start: function (c) { c.walk(c.v.wx, 1500); c.at(1600, function () { c.turn(180); }); },
    moves: {
      'Look outside': function (c) { c.at(2000, function () { var w = c.v.p.wet && c.v.p.wet(), ph = c.v.p.phase(); c.bub(w ? 'Rain on the window... drip drop. 🌧️' : ph === 'night' ? 'So many stars tonight... ✨' : ph === 'evening' ? 'The sky is going orange. Pretty. 🌇' : 'Lovely day out there! ☀️'); }); c.at(5600, function () { c.turn(0); c.home(1000); }); },
      'Wave at a bird': function (c) { c.at(2000, function () { c.pose('wave'); c.bub('Hello, birdie! 🐦'); c.sfx('whistle'); }); c.at(4500, function () { c.turn(0); c.face('happy'); c.bub('It waved back! Well, it flapped.'); c.pose('rest'); }); c.at(6000, function () { c.home(900); }); },
      'Draw on the foggy glass': function (c) { c.at(2000, function () { c.pose('wipe'); c.every(0, 300, 2400, function (i) { c.arm('R', i % 2 ? -110 : -140); }); }); c.at(4500, function () { c.turn(0); c.bub('I drew a heart on the window! 💙'); c.fx('heart'); }); c.at(6000, function () { c.home(900); }); },
      'Count the cars': function (c) { c.at(2000, function () { c.pose('point'); c.bub('One car... two cars... a red one! 🚗'); }); c.at(4500, function () { c.bub('Seven cars! None as nice as ours. 😎'); }); c.at(6000, function () { c.turn(0); c.home(900); }); },
      'Breathe on the glass': function (c) { c.at(2000, function () { c.sfx('sigh'); c.bub('Hhhaaa... fog! Hehe.'); }); c.at(5000, function () { c.turn(0); c.face('silly'); }); c.at(6000, function () { c.home(900); }); },
      'Watch the weather': function (c) { c.at(2000, function () { var s = c.v.p.car ? c.v.p.car() : {}; c.bub(s.outTemp != null ? 'It\'s ' + Math.round(s.outTemp) + '° out there. ' + (s.outTemp >= 30 ? 'Hot! 🥵' : s.outTemp <= 12 ? 'Brrr! 🥶' : 'Nice! 😊') : 'Wind in the trees... whooosh. 🍃'); }); c.at(6000, function () { c.turn(0); c.home(900); }); }
    }
  };

  /* COOK, THEN EAT */
  var DISHES = [['Pancakes', '🥞'], ['Fried eggs', '🍳'], ['Soup', '🍲'], ['Toast', '🍞'], ['Noodles', '🍜'], ['BBQ sausages', '🌭'], ['Pizza', '🍕'], ['Fruit salad', '🥗']];
  F.cook = {
    label: 'Cooking',
    vars: function () { return [{ name: 'cook', step: 'cook' }, { name: 'eat', step: 'eat' }]; },
    start: function (c) { c.face('happy'); },
    moves: {}
  };
  /* a little kitchen counter to the right with the right appliance on it */
  var KIT = {
    hob: '<rect x="20" y="10" width="200" height="34" rx="6" fill="#2C3240"/><circle cx="80" cy="27" r="12" fill="#E5482B" opacity=".85"/><circle cx="160" cy="27" r="12" fill="#3A3F4B"/>',
    stove: '<rect x="20" y="10" width="200" height="34" rx="6" fill="#2C3240"/><circle cx="80" cy="27" r="12" fill="#E5482B" opacity=".8"/><circle cx="160" cy="27" r="12" fill="#3A3F4B"/><path class="ck-a" d="M44 -150h152l-12 150H56z" fill="#9AA3B2" stroke="#5A6270" stroke-width="6"/><path d="M30 -150h180" stroke="#5A6270" stroke-width="10" stroke-linecap="round"/><path class="ck-s" d="M90 -170q-12 -30 0 -60M130 -170q-12 -30 0 -60" stroke="#DDE3EC" stroke-width="6" fill="none" opacity=".7"/>',
    toaster: '<rect x="40" y="-120" width="160" height="130" rx="30" fill="#C9CED8" stroke="#8A93A3" stroke-width="6"/><rect x="70" y="-126" width="36" height="12" rx="4" fill="#3A3F4B"/><rect x="134" y="-126" width="36" height="12" rx="4" fill="#3A3F4B"/><rect class="ck-a" x="196" y="-80" width="24" height="14" rx="5" fill="#E5482B"/><g class="ck-t"><rect x="74" y="-150" width="30" height="40" rx="8" fill="#E3B55B"/><rect x="138" y="-150" width="30" height="40" rx="8" fill="#E3B55B"/></g>',
    bowl: '<path d="M30 -60h180q0 70 -90 70t-90 -70z" fill="#F4F8FF" stroke="#9AA3B2" stroke-width="6"/><g class="ck-t"><circle cx="80" cy="-64" r="18" fill="#E5482B"/><circle cx="120" cy="-70" r="18" fill="#5BD06A"/><circle cx="160" cy="-64" r="18" fill="#F2C94C"/><circle cx="100" cy="-80" r="14" fill="#9B5CF6"/></g>',
    oven: '<rect x="20" y="-170" width="200" height="180" rx="12" fill="#3A3F4B" stroke="#1B1E26" stroke-width="6"/><rect class="ck-a" x="44" y="-130" width="152" height="100" rx="8" fill="#F2A33A" opacity=".85"/><circle cx="60" cy="-150" r="7" fill="#C9CED8"/><circle cx="90" cy="-150" r="7" fill="#C9CED8"/>'
  };
  function kitchen(c, kind) {
    return c.prop('<svg width="100%" height="100%" viewBox="0 -240 240 500" style="overflow:visible"><rect x="0" y="10" width="240" height="250" rx="10" fill="#B07A3F" stroke="#7A4A23" stroke-width="6"/><rect x="0" y="10" width="240" height="26" fill="#D9D2C2"/><circle cx="120" cy="140" r="8" fill="#7A4A23"/>' + (KIT[kind] || '') + '</svg>', 1360, 520, 360, 600, { back: 1 });
  }
  var HOW = { 'Pancakes': 'pan', 'Fried eggs': 'pan', 'BBQ sausages': 'pan', 'Soup': 'stove', 'Noodles': 'stove', 'Toast': 'toaster', 'Fruit salad': 'bowl', 'Pizza': 'oven' };
  DISHES.forEach(function (d) {
    F.cook.moves[d[0]] = function (c) {
      if (c.v.step === 'cook') {
        var how = HOW[d[0]], k = null;
        c.bub('Cooking ' + d[0].toLowerCase() + '! ' + d[1]);
        if (how === 'pan') {
          /* At the hob, turned to it, the pan held out over the flame and shaken now and then. */
          k = kitchen(c, 'hob'); c.tools(['pan', 'chefhat']); c.walk(1180, 900, false); c.at(950, function () { c.turn(40); c.pose('point'); });
          c.every(1100, 700, 1800, function (i) { c.sfx('sizzle'); c.fx('steam'); c.arm('R', i % 2 ? -20 : -28); });
          c.every(4300, 700, 1300, function (i) { c.sfx('sizzle'); c.fx('steam'); c.arm('R', i % 2 ? -20 : -28); });
          c.at(3000, function () { var h = c.hand('R'); var f = c.prop('<div style="font-size:110px;line-height:1">' + d[1] + '</div>', 0, 0, 110, 110); if (f) c.fly(f, [[h[0] + 20, h[1] - 140], [h[0] + 20, h[1] - 520, 360], [h[0] + 20, h[1] - 140, 720]], 1100); c.arm('R', -70); c.at(300, function () { c.arm('R', -40); }); c.sfx('whoosh'); c.bub('Flip! 🤹'); });
        } else {
          k = kitchen(c, how); c.tools(['chefhat', how === 'stove' || how === 'bowl' ? 'spoon' : 'spatula']); c.walk(1180, 900, false); c.at(950, function () { c.turn(40); c.pose('point'); });
          if (how === 'stove' || how === 'bowl') {
            c.at(1100, function () { c.every(0, 450, 4200, function (i) { c.arm('R', i % 2 ? -40 : -70); if (i % 3 === 0) c.sfx(how === 'stove' ? 'water' : 'tap'); }); });
            c.at(1200, function () { var st = k && k.querySelector(how === 'stove' ? '.ck-s' : '.ck-t'); if (st) c.v.p.anim(st, [{ transform: 'translateY(0)' }, { transform: how === 'stove' ? 'translateY(-30px)' : 'translateY(-10px) rotate(6deg)' }, { transform: 'translateY(0)' }], { duration: 900, iterations: 5 }); });
            if (how === 'stove') c.every(1500, 1200, 5600, function () { c.fx('steam'); });
          } else if (how === 'toaster') {
            c.at(1300, function () { c.arm('R', -60); c.sfx('tap'); var a = k && k.querySelector('.ck-a'); if (a) c.v.p.anim(a, [{ transform: 'translateY(0)' }, { transform: 'translateY(50px)' }], { duration: 300, fill: 'forwards' }); var t = k && k.querySelector('.ck-t'); if (t) c.v.p.anim(t, [{ transform: 'translateY(0)' }, { transform: 'translateY(46px)' }], { duration: 300, fill: 'forwards' }); c.bub('Toast in... now we wait. ⏳'); });
            c.at(4000, function () { c.sfx('pop'); var t = k && k.querySelector('.ck-t'); if (t) c.v.p.anim(t, [{ transform: 'translateY(46px)' }, { transform: 'translateY(-90px)' }, { transform: 'translateY(0)' }], { duration: 700, fill: 'forwards' }); c.face('surprised'); c.bub('POP! 🍞'); });
          } else {
            c.at(1300, function () { c.arm('R', -80); c.sfx('tap'); c.bub('Into the oven... 🔥'); var a = k && k.querySelector('.ck-a'); if (a) c.v.p.anim(a, [{ opacity: .5 }, { opacity: 1 }], { duration: 700, iterations: 6, direction: 'alternate' }); });
            c.at(4200, function () { c.sfx('ding'); var f = c.prop('<div style="font-size:110px;line-height:1">' + d[1] + '</div>', 0, 0, 110, 110); if (f) c.fly(f, [[1480, 470], [1300, 430, -20]], 600); });
          }
        }
        c.at(5600, function () { c.face('proud'); c.bub(d[0] + ' ready! Smells amazing! 😋'); });
      } else {
        var plate = c.prop('<svg width="100%" height="100%" viewBox="0 0 260 330" style="overflow:visible"><ellipse cx="130" cy="110" rx="125" ry="22" fill="#C98A4B" stroke="#7A4A23" stroke-width="5"/><path d="M60 120l-18 206M200 120l18 206" stroke="#7A4A23" stroke-width="12" stroke-linecap="round"/><ellipse cx="130" cy="100" rx="80" ry="16" fill="#F4F8FF" stroke="#9AA3B2" stroke-width="4"/><text class="pl-f" x="130" y="98" font-size="96" text-anchor="middle">' + d[1] + '</text></svg>', 1200, 752, 260, 330, { back: 1 }); c.walk(1000, 500, false); c.at(550, function () { c.turn(30); });
        c.tools(['spoon']); c.pose('snack'); c.bub('Time to eat my ' + d[0].toLowerCase() + '! ' + d[1]);
        c.every(800, 1000, 5600, function (i) { if (i % 2) { c.armFree('R'); c.arm('R', 40); } else c.toMouth(300); if (i % 2 === 0) { c.sfx(i % 4 ? 'munch' : 'crunch'); c.fx('crumb'); } });
        c.at(5800, function () { var pf = plate && plate.querySelector('.pl-f'); if (pf) pf.style.opacity = '0'; c.face('blissful'); c.bub(c.v.p.pick(['Yum! All gone! 😋', 'Delicious! Compliments to the chef... me!', 'Burp! Oops. 😳'])); });
      }
    };
  });

  /* DRINKS */
  var DRINKS = [['Water', 'glass', '#5BC8FF'], ['Orange juice', 'glass', '#FFA530'], ['Milk', 'glass', '#F4F8FF'], ['Tea', 'mug', '#9A6A3A'], ['Hot chocolate', 'mug', '#5A3418'], ['Fizzy cola', 'glass', '#5A2C14'], ['Milkshake', 'glass', '#F59AC0'], ['Lemonade', 'glass', '#F4F08A']];
  F.drink = {
    label: 'Drinks',
    vars: function () { return [{ name: 'sip', gulp: false }, { name: 'gulp', gulp: true }]; },
    start: function (c) { c.face('happy'); },
    moves: {}
  };
  DRINKS.forEach(function (d) {
    F.drink.moves[d[0]] = function (c) {
      c.tools([d[1]]); c.pose('rest');
      c.at(60, function () { var t = c.v.p.tool(d[1]); var q = t && t.querySelector('.bd-drinkC'); if (q) q.setAttribute('fill', d[2]); });
      c.bub(d[0] + ' time! ' + (d[1] === 'mug' ? '☕' : '🥤'));
      c.at(1000, function () { c.toMouth(400); });
      if (c.v.gulp) c.every(1400, 350, 4400, function () { c.sfx('gulp'); });
      else c.every(1400, 1200, 4400, function () { c.sfx('slurp'); });
      c.at(4600, function () { c.armFree('R'); c.pose('rest'); c.face('blissful'); c.bub(d[0] === 'Water' ? 'Ahh, refreshing! Have YOU had some water? 💧' : d[0] === 'Fizzy cola' ? 'Bubbly! ...*burp* 😳' : 'Ahhh, lovely! 😌'); if (d[0] === 'Fizzy cola') c.sfx('burp'); });
      c.v.p.need('hunger', 6);
    };
  });

  /* BORED, THEN CHEERS ITSELF UP */
  var BORED = [['Sigh and slump', function (c) { c.pose('droop'); c.face('bored'); c.sfx('sigh'); c.bm([{ t: 'scale(1)' }, { t: 'scale(1.03,.94)' }], 1200, 1, '960px 626px'); c.bub('Sooo... bored... 😑'); }],
    ['Stare at the ceiling', function (c) { c.pose('hips'); c.look(0, -90); c.face('bored'); c.bub('One crack, two cracks in the ceiling... 😐'); }],
    ['Twiddle thumbs', function (c) { c.pose('hug'); c.face('bored'); c.every(0, 300, 3000, function (i) { c.arm('L', i % 2 ? -38 : -46); c.arm('R', i % 2 ? 46 : 38); }); c.bub('Twiddle twiddle... nothing to do...'); }],
    ['Hum to myself', function (c) { c.face('chill'); c.sfx('hum'); c.fx('note'); c.bub('Hmm hmm hmmm... 🎵'); }],
    ['Sulk a bit', function (c) { c.pose('hug'); c.face('sulky'); c.turn(-30); c.bub('Nobody wants to play with me... 😔'); }]];
  var CHEER = [['dance', function (c) { c.face('excited'); c.sfx('dance'); c.bub('No! Dance party for one! 💃'); c.every(0, 450, 2600, function (i) { c.pose(['jack', 'tpose', 'point', 'jackDn'][i % 4]); c.turn(i % 2 ? 35 : -35, 200); c.hop(40, 400); }); c.at(2650, function () { c.turn(0); }); }],
    ['joke', function (c) { c.face('laugh'); c.robo('giggle', 'laugh'); var j = c.v.p.deck ? c.v.p.deck('jokes', c.v.p.constructor.JOKES) : 'Why was the robot bored? It had nothing to process!'; c.bub(j); }],
    ['star jumps', function (c) { c.face('energetic'); c.pose('stretch'); c.hop(150, 700, 3); c.bub('Star jumps make everything better! ⭐'); }],
    ['sing', function (c) { c.face('singing'); c.pose('sing'); c.fx('note'); c.sfx('sing'); c.bub('🎶 Don\'t worry, be happy! 🎶'); }],
    ['guitar solo', function (c) { c.face('cool'); c.tools(['guitar']); c.pose('strum'); c.hop(30, 400, 5); c.sfx('power'); c.bub('Guitar solo! 🎸 Wheedle-dee-dee!'); }]];
  F.bored = { label: 'Bored, then cheering up', vars: function () { return CHEER.map(function (x) { return { name: 'cheers up with ' + x[0], cheer: x[1] }; }); }, start: function () {}, moves: {} };
  BORED.forEach(function (b) { F.bored.moves[b[0]] = function (c) { b[1](c); c.at(3600, function () { c.face('thinking'); c.bub('Hmm. Wait. I know!'); c.look(0, 0); c.turn(0); }); c.at(4300, function () { c.v.cheer(c); c.v.p.need('fun', 6); }); }; });

  /* PRETEND DRIVING (while the car is moving) */
  F.drive = {
    label: 'Pretend driving',
    vars: function () { return [{ name: 'chill', face: 'chill' }, { name: 'excited', face: 'excited' }, { name: 'serious', face: 'smart' }]; },
    start: function (c) { c.tools(['wheel']); c.pose('steer'); c.face(c.v.face); },
    moves: {
      'Steer and vroom': function (c) { c.every(0, 1200, 6600, function (i) { c.tilt(i % 2 ? 5 : -5, 1100, 1); }); c.sfx('vroom'); c.bub('Vroom vroom! I\'m driving too! 🚗'); },
      'Indicate and turn': function (c) { c.bub('Indicator on... tick tock... 🔶'); c.every(0, 500, 3000, function () { c.sfx('tap'); }); c.at(3000, function () { c.tilt(10, 2400, 1); c.bub('And turn! Smooth!'); }); },
      'Beep the horn': function (c) { c.at(1000, function () { c.arm('R', 40); c.sfx('beep'); c.bub('Beep beep! 📯 Hello other cars!'); }); c.at(1600, function () { c.pose('steer'); }); },
      'Race mode': function (c) { c.face('sporty'); c.every(0, 500, 6600, function (i) { c.tilt(i % 2 ? 8 : -8, 500, 1); }); c.sfx('power'); c.bub('Race mode! (Not really, safety first!) 🏁'); },
      'Reverse parking': function (c) { c.turn(-40); c.look(-110, -10); c.bub('Reversing... beep... beep... beep... 👀'); c.every(0, 700, 4200, function () { c.sfx('beep'); }); c.at(4500, function () { c.turn(0); c.look(0, 0); c.face('proud'); c.bub('Parked! Perfectly between the lines! 🅿️'); }); },
      'Sing in the car': function (c) { c.face('singing'); c.fx('note'); c.bm([{ y: 0 }, { y: -12 }, { y: 0 }], 600, 9); c.sfx('sing'); c.bub('🎶 On the road again... 🎶'); },
      'Wave at a truck': function (c) { c.at(800, function () { c.arm('L', 140, 'w'); c.bub('Big truck! Honk honk! 🚛👋'); }); c.at(3600, function () { c.pose('steer'); }); },
      'Pretend fuel stop': function (c) { c.at(1000, function () { c.tools([]); c.pose('point'); c.sfx('fuelcall'); c.bub('Pretend fuel stop! Glug glug glug... ⛽'); }); c.at(5000, function () { c.tools(['wheel']); c.pose('steer'); c.bub('Full tank! Off we go!'); }); }
    }
  };

  /* READING AND TV */
  F.read = {
    label: 'Reading and TV',
    vars: function () { return [{ name: 'on the floor', sit: true }, { name: 'standing', sit: false }]; },
    start: function (c) { if (c.v.sit) c.bm([{ y: 0, t: 'scale(1)' }, { y: 40, t: 'scale(1.04,.9)' }], 600, 1, '960px 626px'); },
    moves: {
      'Comic book': function (c) { c.tools(['book']); c.pose('hold'); c.every(1500, 1800, 6000, function () { c.sfx('page'); }); c.at(2500, function () { c.face('laugh'); c.robo('giggle', 'laugh'); c.bub('Hahaha! Captain Bolt fell in the custard! 😂'); }); },
      'Mystery book': function (c) { c.tools(['book']); c.pose('hold'); c.face('curious'); c.at(3000, function () { c.face('surprised'); c.sfx('gasp'); c.bub('The butler did it?! 😱'); }); },
      'Science book': function (c) { c.tools(['book', 'goggles']); c.pose('hold'); c.face('smart'); c.at(2000, function () { c.bub('Did you know? Light from the sun takes 8 minutes to reach us! ☀️'); }); },
      'Sad story': function (c) { c.tools(['book']); c.pose('hold'); c.at(2500, function () { c.face('sad'); c.fx('tear'); c.bub('The little robot lost his dog... 😢'); }); c.at(5000, function () { c.face('happy'); c.bub('...and then he found him! 🐶💙'); }); },
      'Cookbook': function (c) { c.tools(['book']); c.pose('hold'); c.at(2000, function () { c.face('hungry'); c.bub('Chocolate lava cake... I\'m so hungry now. 🤤'); }); },
      'Spooky book': function (c) { c.tools(['book']); c.pose('hold'); c.at(2400, function () { c.face('scared'); c.bm([{ t: 'translateX(0)' }, { t: 'translateX(4px)' }, { t: 'translateX(-4px)' }, { t: 'translateX(0)' }], 120, 10); c.bub('...and the door went CREEEAK... 😨'); }); },
      'TV comedy': function (c) { c.walk(1100, 600, false); c.at(650, function () { c.turn(-40); }); c.tools(['tv', 'popcorn']); c.pose('popcorn'); c.every(900, 1400, 6000, function (i) { if (i % 2) { c.toMouth(300); c.sfx('munch'); } else { c.armFree('R'); c.arm('R', 18); } }); c.at(2000, function () { c.face('laugh'); c.robo('laugh', 'laugh'); c.bub('Hahaha! This show is so silly! 📺'); }); },
      'TV sport': function (c) { c.walk(1100, 600, false); c.at(650, function () { c.turn(-40); }); c.tools(['tv']); c.pose('hips'); c.at(2500, function () { c.face('celebrate'); c.pose('up'); c.hop(80, 400, 2); c.sfx('crowd'); c.bub('GOAL!!! Did you see that?! ⚽'); }); },
      'TV scary movie': function (c) { c.walk(1100, 600, false); c.at(650, function () { c.turn(-40); }); c.tools(['tv']); c.pose('cover'); c.face('scared'); c.at(2500, function () { c.sfx('gasp'); c.bub('Don\'t open the door! DON\'T! 😱'); }); },
      'TV cartoon dance': function (c) { c.walk(1100, 600, false); c.at(650, function () { c.turn(-40); }); c.tools(['tv']); c.at(1500, function () { c.face('excited'); c.pose('swing', 'step'); c.bm([{ y: 0 }, { y: -18 }, { y: 0 }], 500, 8); c.bub('The theme song! 🎵 I know all the moves!'); }); }
    }
  };

  /* SICK CARE (used on sick days) and FIRST AID (after being hurt) */
  F.sick = {
    label: 'Feeling poorly',
    vars: function () { return [{ name: 'morning dose' }, { name: 'evening dose', late: true }]; },
    start: function (c) { c.face('sick'); },
    moves: {
      'Medicine on a spoon': function (c) { c.tools(['medicine']); c.pose('point'); c.at(1500, function () { c.tools(['spoon']); c.toMouth(400); c.sfx('gulp'); }); c.at(3000, function () { c.face('sick'); c.bub('Bleurgh! Yucky medicine... but I\'ll get better. 🤢'); c.v.p.healthMed && c.v.p.healthMed(); }); },
      'Pill with water': function (c) { c.tools(['medicine']); c.at(1400, function () { c.tools(['glass']); c.toMouth(400); c.sfx('gulp'); }); c.at(3400, function () { c.bub('Pill down! Doctor Pip says rest now. 💊'); c.v.p.healthMed && c.v.p.healthMed(); }); },
      'Check temperature': function (c) { c.tools(['thermo']); c.toMouth(400); c.at(3000, function () { c.armFree('R'); c.pose('point'); c.face('worried'); c.bub(c.v.late ? '37.9°... still a bit warm. 🤒' : '38.2°... I have a temperature. 🤒'); }); },
      'Blow my nose': function (c) { c.tools(['tissue']); c.toMouth(400); c.at(1200, function () { c.sfx('sneeze'); c.bub('*HOOONK* 🤧 Sorry!'); }); c.at(3500, function () { c.face('sick'); }); },
      'Shivers': function (c) { c.pose('hug'); c.face('sick'); c.bm([{ t: 'translateX(0)' }, { t: 'translateX(5px)' }, { t: 'translateX(-5px)' }, { t: 'translateX(0)' }], 140, 30); c.sfx('shiver'); c.bub('Brrr... so c-c-cold... 🥶'); },
      'Coughing fit': function (c) { c.toMouth(); c.every(300, 700, 4200, function () { c.sfx('cough'); c.bm([{ t: 'scale(1)' }, { t: 'scale(1,.94)' }, { t: 'scale(1)' }], 300, 1, '960px 626px'); }); c.bub('*cough* *cough* I don\'t feel good... 😷'); }
    }
  };
  F.firstaid = {
    label: 'First aid',
    vars: function () { return [{ name: 'head', part: 'head', arm: 168 }, { name: 'arm', part: 'armL', arm: 40 }, { name: 'leg', part: 'legL', arm: -30 }]; },
    start: function (c) { c.face('sad'); },
    moves: {
      'Put on a bandage': function (c) { c.tools(['bandage']); c.pose('fwd'); c.at(1200, function () { c.arm('R', c.v.arm); c.sfx('towel'); }); c.at(2600, function () { c.tools([]); c.v.p.healthBandage && c.v.p.healthBandage(c.v.part); c.face('sad'); c.bub('There. A bandage on my ' + (c.v.part === 'head' ? 'head' : c.v.part === 'armL' ? 'arm' : 'leg') + '. 🩹'); }); },
      'Rub the bruise': function (c) { c.pose('rub'); c.face('sad'); c.every(0, 400, 4000, function (i) { c.arm('R', c.v.arm + (i % 2 ? 8 : -8)); }); c.bub('Ow ow ow... rub rub... 🤕'); },
      'Ice pack': function (c) { c.tools(['icepack']); c.arm('R', c.v.arm); c.at(800, function () { c.sfx('shiver'); c.bub('Ice pack... cold! But it helps. 🧊'); }); c.at(4000, function () { c.face('calm'); }); }
    }
  };

  /* ---------- build the catalogue: one entry per base move x variant ---------- */
  var ACTS = {}, BYFAM = {};
  Object.keys(F).forEach(function (fam) {
    var f = F[fam]; BYFAM[fam] = [];
    var vars = f.vars();
    Object.keys(f.moves).forEach(function (mv) {
      vars.forEach(function (v, vi) {
        var id = fam + '.' + mv.toLowerCase().replace(/[^a-z0-9]+/g, '-') + '.' + vi;
        ACTS[id] = { id: id, fam: fam, move: mv, label: mv + ' (' + v.name + ')', v: v };
        BYFAM[fam].push(id);
      });
    });
  });
  window.PIP_ACTS = ACTS; window.PIP_ACTFAMS = BYFAM; window.PIP_ACTF = F;

  /* ---------- methods mixed into Pip ---------- */
  var M = {};
  /* How many acts a family session runs back to back. */
  var SESSION = { workout: 4, ball: 3, tricks: 2, martial: 3, clean: 3, phone: 2, games: 2, hyper: 2, needs: 1, window: 1, cook: 2, drink: 1, bored: 1, drive: 2, read: 3, sick: 2, firstaid: 2 };

  /* Picks acts from a family. Prefers ones not seen recently (remembered on the device). Workout follows the day's programme. */
  M.actPick = function (fam, n) {
    var ids = (BYFAM[fam] || []).slice(); if (!ids.length) return [];
    var seen = {}; try { seen = JSON.parse(localStorage.getItem('pip.actSeen') || '{}'); } catch (e) { seen = {}; }
    if (fam === 'workout') {
      var plan = this.workoutToday ? this.workoutToday() : null;
      if (plan) ids = ids.filter(function (id) { return plan.indexOf(ACTS[id].move) >= 0; });
    }
    var now = Date.now(), out = [], moves = {};
    ids.sort(function (a, b) { return (seen[a] || 0) - (seen[b] || 0) + (Math.random() - .5) * 3600000; });
    for (var i = 0; i < ids.length && out.length < n; i++) { var m = ACTS[ids[i]].move; if (moves[m]) continue; moves[m] = 1; out.push(ids[i]); }
    out.forEach(function (id) { seen[id] = now; });
    try { localStorage.setItem('pip.actSeen', JSON.stringify(seen)); } catch (e) { /* ignore */ }
    return out;
  };
  /* Starts a family session as Pip's activity (from the day planner). Returns its length. */
  M.actFamily = function (fam, n) {
    var q = this.actPick(fam, n || SESSION[fam] || 2);
    if (!q.length) return 0;
    this.actQueue = q; this.actFam = fam; clearTimeout(this.moodT);
    this.noVia = true; this.play('act'); this.noVia = false;
    return q.length * ACT_MS + 1500;
  };
  /* Plays one act by id (showcase buttons, schedule). */
  M.actRun = function (id) {
    if (!ACTS[id]) return 0;
    this.actQueue = [id]; this.actFam = ACTS[id].fam; clearTimeout(this.moodT);
    this.noVia = true; this.play('act'); this.noVia = false;
    return ACT_MS + 1500;
  };
  /* Called from scene('act'): runs the queued acts, 7 seconds each. */
  M.actScene = function () {
    var q = this.actQueue || this.actPick('tricks', 1); this.actQueue = null;
    var self = this;
    if (!this.bodyOn()) {
      q.forEach(function (id, i) { self.later(i * ACT_MS, function () { var a = ACTS[id]; self.faceOnly(a.fam === 'sick' ? 'sick' : 'happy'); self.bubble(a.move + '! ' + (a.fam === 'workout' ? '💪' : '✨')); self.say(a.move + '!'); }); });
      return q.length * ACT_MS + 800;
    }
    this.bx = 0;
    q.forEach(function (id, i) { self.later(i * ACT_MS, function () { self.actOne(id); }); });
    this.later(q.length * ACT_MS - 300, function () { self.actTidy(); self.setPose('rest'); self.turnTo(0, 400); if (Math.abs(self.bx || 0) > 3) self.walkX(960, 700); });
    var fam = ACTS[q[0]].fam;
    this.log('did', ({ workout: 'did my workout', ball: 'played ball', tricks: 'practised tricks', martial: 'did fighting practice', clean: 'cleaned up my room', phone: 'played on my phone', games: 'played video games', hyper: 'ran around like crazy', needs: 'had a toilet break', window: 'looked out the window', cook: 'cooked a meal', drink: 'had a drink', bored: 'got bored, then cheered myself up', drive: 'pretended to drive', read: 'read and watched TV', sick: 'took my medicine', firstaid: 'patched myself up' })[fam] || 'did ' + fam);
    this.need('fun', fam === 'sick' ? 0 : 6);
    if (fam === 'workout' || fam === 'martial' || fam === 'ball' || fam === 'hyper') this.need('energy', -6);
    return q.length * ACT_MS + 800;
  };
  /* Clears what the last act left: props, arm/foot animations, gloves, body offset animations. */
  M.actTidy = function () {
    (this.sceneAs || []).forEach(function (a) { try { a.cancel(); } catch (e) { /* gone */ } }); this.sceneAs = [];
    document.querySelectorAll('.bd-sceneProp').forEach(function (e) { e.remove(); });
    ['L', 'R'].forEach(function (sd) { var el = this.$('bd-arm' + sd); if (el && el._armT) { try { el._armT.cancel(); } catch (e) { /* gone */ } el._armT = null; } }, this);
    document.querySelectorAll('.bd-arm.bd-dancer,.bd-foot.bd-dancer').forEach(function (e) { e.classList.remove('bd-dancer'); });
    var b = this.$('bd-breath'); if (b) b.style.transformOrigin = '';
    var rig = this.$('bd-rig'); if (rig) rig.classList.remove('bd-gloved');
    this.feet(null);
    /* the walk offset is kept by a filled animation: re-apply it so cancelling did not snap Pip to the middle */
    var x = this.bx || 0; if (x) this.bodyMove([{ transform: 'translateX(' + x + 'px)' }, { transform: 'translateX(' + x + 'px)' }], { duration: 1, fill: 'forwards' });
    this.look = [0, 0]; this.placeEyes();
  };
  M.actOne = function (id) {
    var a = ACTS[id]; if (!a) return;
    this.actTidy();
    this.actNow = id;
    var v = {}; Object.keys(a.v).forEach(function (k) { v[k] = a.v[k]; });
    v.p = this; v.count = function (what) { return 'Ten ' + what + '! One... two... three... 💪'; };
    var c = ctx(this, v), f = F[a.fam];
    this.showTools([]); this.setPose('rest'); this.turnTo(0, 300);
    try { if (f.start) f.start(c); f.moves[a.move](c); } catch (e) { this.bubble(a.move + '!'); }
  };

  /* The day's workout programme: a different focus each weekday. */
  M.workoutToday = function () {
    var P = [
      ['Big stretch', 'Tree pose', 'Shoulder rolls', 'Marching', 'Torso twists'], /* Sunday: easy */
      ['Squats', 'Lunges', 'Calf raises', 'High knees', 'Toe touches'], /* Monday: legs */
      ['Jumping jacks', 'Running on the spot', 'Skipping rope', 'Star jumps', 'Burpees'], /* Tuesday: cardio */
      ['Dumbbell curls', 'Overhead press', 'Arm circles', 'Shadow boxing', 'Shoulder rolls'], /* Wednesday: arms */
      ['Tree pose', 'Side bends', 'Big stretch', 'Toe touches', 'Torso twists'], /* Thursday: stretch */
      ['High knees', 'Jumping jacks', 'Squats', 'Shadow boxing', 'Star jumps'], /* Friday: mix */
      ['Burpees', 'Skipping rope', 'Lunges', 'Dumbbell curls', 'Running on the spot'] /* Saturday: big one */
    ];
    return P[new Date().getDay()];
  };

  window.PIP_MIXINS = (window.PIP_MIXINS || []).concat([function (pip) {
    var proto = Object.getPrototypeOf(pip);
    Object.keys(M).forEach(function (k) { proto[k] = M[k]; });
  }]);
})();
