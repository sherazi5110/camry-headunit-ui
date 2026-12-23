/* Blanket cloth physics for Pip in bed.
   The blanket's top edge is a chain of points (Verlet integration with distance constraints) that falls under
   gravity and drapes over Pip's body, which rises and falls as Pip breathes. Now and then Pip twitches in its sleep
   and the cloth ripples. The rest of the blanket hangs from that edge down to the mattress, with folds and stars
   that follow the cloth. Mixed into Pip by Buddy.html (window.PIP_MIXINS). */
(function () {
  'use strict';
  var N = 26, ITER = 10, G = 900, DAMP = .985;

  var M = {};
  /* x0..x1, y0 (neck) .. y1 (mattress) in body (rig) units; rects: the body parts it lies over; alive(): still in bed? */
  M.clothBlanket = function (x0, y0, x1, y1, rects, alive) {
    var self = this, w = x1 - x0, pad = 60;
    var el = this.prop('<svg width="100%" height="100%" viewBox="' + (x0 - pad) + ' ' + (y0 - pad) + ' ' + (w + pad * 2) + ' ' + (y1 - y0 + pad * 2) + '" style="overflow:visible">' +
      '<defs><linearGradient id="bdBlk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#5B7BEA"/><stop offset="1" stop-color="#3D5BC9"/></linearGradient></defs>' +
      '<path class="c-body" fill="url(#bdBlk)"/><g class="c-folds" stroke="#3352BE" stroke-width="5" fill="none" opacity=".55"></g><g class="c-stars" fill="#FFD23E"></g>' +
      '<path class="c-hem" fill="none" stroke="#8FA8FF" stroke-width="7" stroke-linecap="round"/><path class="c-cuff" fill="none" stroke="#E4ECFF" stroke-width="30" stroke-linecap="round" opacity=".95"/></svg>',
      x0 - pad, y0 - pad, w + pad * 2, y1 - y0 + pad * 2, { css: 'z-index:3' });
    if (!el) return null;
    var body = el.querySelector('.c-body'), hem = el.querySelector('.c-hem'), cuff = el.querySelector('.c-cuff'), folds = el.querySelector('.c-folds'), stars = el.querySelector('.c-stars');

    /* the body surface under the blanket: rounded tops of each part, plus the mattress */
    var surf = function (x, breath) {
      var y = y1;
      for (var i = 0; i < rects.length; i++) {
        var r = rects[i], hw = (r.x1 - r.x0) / 2, cx = r.x0 + hw; if (x < r.x0 || x > r.x1) continue;
        var u = (x - cx) / hw, top = r.y0 + (1 - Math.sqrt(Math.max(0, 1 - u * u))) * (r.y1 - r.y0) * .45 - (r.torso ? breath : 0);
        if (top < y) y = top;
      }
      return y - 8;
    };
    /* points start flat at neck height, then fall onto Pip */
    var P = [], seg = w / (N - 1) * 1.06;
    for (var i = 0; i < N; i++) { var x = x0 + w * i / (N - 1), y = y0 + 4; P.push({ x: x, y: y, px: x, py: y - 6, rx: x }); }
    var starAt = [[.2, .45], [.36, .3], [.5, .55], [.64, .35], [.78, .6], [.3, .72], [.6, .78], [.88, .45]];
    var foldAt = [.3, .52, .71, .9];
    var t0 = performance.now(), last = t0, nextTwitch = t0 + 6000 + Math.random() * 6000, raf = 0;

    var step = function (now) {
      if (!el.isConnected || (alive && !alive())) { cancelAnimationFrame(raf); return; }
      var dt = Math.min(.033, (now - last) / 1000); last = now;
      var breath = Math.sin((now - t0) / 3600 * Math.PI * 2) * 9;
      /* a sleepy twitch: push a few points up */
      if (now > nextTwitch) {
        nextTwitch = now + 7000 + Math.random() * 9000;
        var c = 4 + Math.floor(Math.random() * (N - 8));
        for (var k = -3; k <= 3; k++) { var q = P[c + k]; if (q) q.py += 10 + 26 * (1 - Math.abs(k) / 4); }
      }
      for (var i = 1; i < N; i++) {
        var p = P[i], vx = (p.x - p.px) * DAMP, vy = (p.y - p.py) * DAMP;
        p.px = p.x; p.py = p.y; p.x += vx; p.y += vy + G * dt * dt;
      }
      /* the left end is tucked under Pip's chin and rises with the breath */
      P[0].x = x0; P[0].y = surf(x0, breath) - 4; P[0].px = P[0].x; P[0].py = P[0].y;
      for (var it = 0; it < ITER; it++) {
        for (var j = 0; j < N - 1; j++) {
          var a = P[j], b = P[j + 1], dx = b.x - a.x, dy = b.y - a.y, d = Math.sqrt(dx * dx + dy * dy) || 1, diff = (d - seg) / d;
          if (j === 0) { b.x -= dx * diff; b.y -= dy * diff; }
          else { a.x += dx * diff * .5; a.y += dy * diff * .5; b.x -= dx * diff * .5; b.y -= dy * diff * .5; }
        }
        for (var m = 1; m < N; m++) {
          var pm = P[m];
          /* the woven sheet keeps each part of the edge roughly over the same spot (no sliding off) */
          pm.x += (pm.rx - pm.x) * .25;
          var s = surf(pm.x, breath);
          /* resting on Pip: friction stops it sliding sideways */
          if (pm.y > s) { pm.y = s; pm.px = pm.px + (pm.x - pm.px) * .6; }
        }
        /* the foot end is tucked in at the end of the bed */
        var E = P[N - 1]; E.x = x1; if (E.y > surf(x1, breath)) E.y = surf(x1, breath);
      }
      /* draw: smooth top edge, sides down to the mattress */
      var top = 'M' + P[0].x.toFixed(1) + ' ' + P[0].y.toFixed(1);
      for (var e = 1; e < N - 1; e++) { var mx = (P[e].x + P[e + 1].x) / 2, my = (P[e].y + P[e + 1].y) / 2; top += 'Q' + P[e].x.toFixed(1) + ' ' + P[e].y.toFixed(1) + ' ' + mx.toFixed(1) + ' ' + my.toFixed(1); }
      var L = P[N - 1]; top += 'L' + L.x.toFixed(1) + ' ' + L.y.toFixed(1);
      body.setAttribute('d', top + 'L' + (L.x + 10).toFixed(1) + ' ' + (y1 + 14) + 'L' + (x0 - 6) + ' ' + (y1 + 14) + 'Z');
      hem.setAttribute('d', top);
      var c0 = P[0];
      /* the sheet turned down over the top of the blanket */
      var cd = 'M' + c0.x.toFixed(1) + ' ' + (c0.y + 16).toFixed(1); for (var f = 1; f <= 9; f++) cd += 'L' + P[f].x.toFixed(1) + ' ' + (P[f].y + 16).toFixed(1); cuff.setAttribute('d', cd);
      var at = function (u) { var f = u * (N - 1), i0 = Math.min(N - 2, Math.floor(f)), r = f - i0; return [P[i0].x + (P[i0 + 1].x - P[i0].x) * r, P[i0].y + (P[i0 + 1].y - P[i0].y) * r]; };
      var fd = ''; foldAt.forEach(function (u) { var p = at(u); fd += 'M' + p[0].toFixed(1) + ' ' + (p[1] + 10).toFixed(1) + 'Q' + (p[0] + 14).toFixed(1) + ' ' + ((p[1] + y1) / 2).toFixed(1) + ' ' + (p[0] + 6).toFixed(1) + ' ' + y1; });
      folds.innerHTML = '<path d="' + fd + '"/>';
      var sd = ''; starAt.forEach(function (sv) { var p = at(sv[0]), sx = p[0], sy = p[1] + (y1 - p[1]) * sv[1]; sd += '<path transform="translate(' + sx.toFixed(1) + ' ' + sy.toFixed(1) + ') scale(2.2)" d="M0-7 2-2 7-2 3 1 5 7 0 3-5 7-3 1-7-2-2-2z"/>'; });
      stars.innerHTML = sd;
      raf = requestAnimationFrame(step);
    };
    raf = requestAnimationFrame(step);
    this.clothRaf = function () { cancelAnimationFrame(raf); };
    return el;
  };

  window.PIP_MIXINS = (window.PIP_MIXINS || []).concat([function (pip) {
    var proto = Object.getPrototypeOf(pip);
    Object.keys(M).forEach(function (k) { proto[k] = M[k]; });
  }]);
})();
