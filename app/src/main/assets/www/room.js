/* Pip's room: a wall with two windows, a bed in the corner and a floor. Outside the windows: the time
   of day, the weather and the season (southern hemisphere: the city or Melbourne). The room's light
   follows the time of day: blue at first light, orange in the morning and evening, bright in the day,
   blue at dusk and dark at night.

   var room = PipRoom(host);           builds the room inside host (1920 x 720 stage units)
   room.set({ hour, weather, place, month });   weather: sunny, cloudy, rain, storm, windy, fog or null (season picks)
   room.light()                         -> { filter } for things standing in the room (Pip)
   room.stop()                          removes it
   Written for older Android WebViews: no optional chaining, no ResizeObserver. */
(function () {
  var NS = 'http://www.w3.org/2000/svg';
  var S = Math.sin;
  function cl(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function rnd(a, b) { return a + Math.random() * (b - a); }
  function hex(h) { return [1, 3, 5].map(function (i) { return parseInt(h.slice(i, i + 2), 16); }); }
  function mix(a, b, k) { return a.map(function (v, i) { return v + (b[i] - v) * k; }); }
  function css(c) { return 'rgb(' + c.map(function (v) { return Math.round(cl(v, 0, 255)); }).join(',') + ')'; }
  var NIGHT = hex('#0a0f26');

  var PLACES = {
    hometown: { name: 'the city', noon: 12.75, dayAmp: .6,
      season: function (m) { return m === 3 ? 'knockdown' : (m >= 4 && m <= 8) ? 'dry' : (m === 9 || m === 10) ? 'buildup' : 'wet'; } },
    melbourne: { name: 'Melbourne', noon: 12.9, dayAmp: 2.7,
      season: function (m) { return (m === 11 || m <= 1) ? 'summer' : m <= 4 ? 'autumn' : m <= 7 ? 'winter' : 'spring'; } }
  };
  var SEASONS = {
    wet: { far: '#6f9a7a', mid: '#3f8f45', near: '#2f7f36', front: '#22652a', road: '#8a6a48', tree: ['#1f6b2a', '#2f8a38'], trees: 'round', w: { storm: 3, rain: 3, cloudy: 2.5, sunny: 1.5 } },
    knockdown: { far: '#98a882', mid: '#a7ad52', near: '#97a046', front: '#7f8a3a', road: '#957049', tree: ['#3f7a33', '#5f9a3f'], trees: 'round', w: { windy: 4, storm: 2, sunny: 4 } },
    dry: { far: '#b9a77a', mid: '#c9a55a', near: '#b8924a', front: '#9a773a', road: '#a8744a', tree: ['#5f7a3a', '#7a8f45'], trees: 'round', w: { sunny: 7, windy: 2, cloudy: 1 } },
    buildup: { far: '#9aa080', mid: '#8f9150', near: '#80823f', front: '#6a6c35', road: '#9a6c45', tree: ['#4f7a35', '#6b8f3f'], trees: 'round', w: { storm: 3, cloudy: 4, sunny: 3 } },
    summer: { far: '#a9b58a', mid: '#b5ae62', near: '#9aa04f', front: '#7f8a40', road: '#9a7b55', tree: ['#3f6b35', '#5a8a40'], trees: 'mixed', w: { sunny: 6, cloudy: 2, windy: 1, storm: 1 } },
    autumn: { far: '#9fa58a', mid: '#8f9a50', near: '#7f8a45', front: '#6a7438', road: '#8f6f4f', tree: ['#c8692a', '#e09a3a'], trees: 'mixed', w: { cloudy: 3.5, rain: 2.5, sunny: 2.5, windy: 1.5 } },
    winter: { far: '#7f8c8c', mid: '#5f7f5a', near: '#4f7550', front: '#3f6545', road: '#7a6a5a', tree: ['#2f4f3a', '#3f5f45'], trees: 'bare', w: { rain: 3.5, cloudy: 3.5, fog: 2, windy: 2, sunny: 1 } },
    spring: { far: '#8fb58a', mid: '#6fbf4f', near: '#5aaf45', front: '#47953a', road: '#8f6f4f', tree: ['#4f9f3f', '#6fbf4f'], trees: 'blossom', w: { sunny: 3.5, cloudy: 2.5, rain: 2.5, windy: 1.5 } }
  };
  var WEATHER = {
    sunny: { clouds: 5, grey: 0, dim: 0, rain: 0, wind: .25 },
    cloudy: { clouds: 14, grey: .45, dim: .18, rain: 0, wind: .4 },
    rain: { clouds: 18, grey: .65, dim: .35, rain: 120, wind: .5 },
    storm: { clouds: 20, grey: .82, dim: .52, rain: 220, wind: 1, bolts: true },
    windy: { clouds: 10, grey: .2, dim: .08, rain: 0, wind: 2.4, leaves: true },
    fog: { clouds: 8, grey: .55, dim: .22, rain: 0, wind: .15, fog: .7 }
  };

  /* Room light through the day: [hour key, wall colour, floor colour, light colour (red, green, blue multipliers)]. */
  function roomAt(h, sr, ss) {
    var N = [.4, .44, .6], DAWN = [.5, .6, .95], ORANGE = [1.06, .84, .62], DAY = [1.04, 1.04, 1.04], DUSKR = [.86, .62, .66], DUSK = [.5, .58, .92];
    var K = [[0, '#07080d', '#040508', N], [sr - 1.4, '#07080d', '#040508', N], [sr - .6, '#1b2747', '#0d1427', DAWN],
      [sr + .1, '#3a3650', '#1d1a29', [.78, .7, .82]], [sr + .9, '#77543f', '#3a281e', ORANGE], [sr + 2.6, '#8e9199', '#4f525a', DAY],
      [ss - 2.4, '#8e9199', '#4f525a', DAY], [ss - .9, '#7a5440', '#3b2820', ORANGE], [ss + .1, '#5a3a3c', '#2c1c1e', DUSKR],
      [ss + .7, '#1c2648', '#0e1428', DUSK], [ss + 1.6, '#07080d', '#040508', N], [24, '#07080d', '#040508', N]];
    var i = 0; while (i < K.length - 2 && h >= K[i + 1][0]) i++;
    var a = K[i], b = K[i + 1], k = cl((h - a[0]) / (b[0] - a[0] || 1), 0, 1), e = k * k * (3 - 2 * k);
    return { wall: mix(hex(a[1]), hex(b[1]), e), floor: mix(hex(a[2]), hex(b[2]), e), rgb: mix(a[3], b[3], e) };
  }
  function skyAt(h, sr, ss) {
    var noon = (sr + ss) / 2;
    var K = [[0, '#05070f', '#0d1630', .04, 0], [sr - 1.3, '#05070f', '#111a3a', .05, 0], [sr - .45, '#1d1f4a', '#6b4a7a', .2, .3],
      [sr + .15, '#4a6fa8', '#f3b07a', .5, .9], [sr + 1.4, '#78b2e6', '#f4e4b6', .82, .3], [noon - 2, '#3f9be6', '#bfe4f7', 1, 0],
      [noon + 2, '#3f9be6', '#c9e8f6', 1, 0], [ss - 1.2, '#6b8fd0', '#f7c27a', .85, .5], [ss - .05, '#c0567a', '#f79a5a', .58, 1],
      [ss + .55, '#4a3a8a', '#c76a8a', .32, .7], [ss + 1.3, '#141a40', '#2a2a5a', .1, .1], [24, '#05070f', '#0d1630', .04, 0]];
    var i = 0; while (i < K.length - 2 && h >= K[i + 1][0]) i++;
    var a = K[i], b = K[i + 1], k = cl((h - a[0]) / (b[0] - a[0] || 1), 0, 1), e = k * k * (3 - 2 * k);
    return { top: mix(hex(a[1]), hex(b[1]), e), bot: mix(hex(a[2]), hex(b[2]), e), light: a[3] + (b[3] - a[3]) * e, warm: a[4] + (b[4] - a[4]) * e };
  }

  /* Layout in stage units (1920 x 720). The scene strip holds both windows. */
  var STRIP = { top: 96, h: 330 };  /* drawn 330 high, shown 300 high */
  var WINS = [[96, 656], [1264, 1824]];
  var W = 1920, H = STRIP.h;

  window.PipRoom = function (host) {
    var st = { place: 'hometown', month: null, weather: null, hour: null, cur: 'sunny', nextChange: 0, flash: 0, nextBolt: 0, bolt: null, bolts: 0 };
    var box = document.createElement('div');
    box.className = 'pr-room';
    box.innerHTML = '<div class="pr-wall"></div><div class="pr-glow"></div>'
      + '<svg class="pr-out" width="1920" height="300" viewBox="0 0 ' + W + ' ' + H + '" preserveAspectRatio="none"></svg><canvas class="pr-wx" width="1920" height="' + H + '"></canvas>'
      + WINS.map(function (w) { return '<div class="pr-frame" style="left:' + w[0] + 'px;width:' + (w[1] - w[0]) + 'px"></div><div class="pr-sill" style="left:' + (w[0] - 26) + 'px;width:' + (w[1] - w[0] + 52) + 'px"></div>'; }).join('')
      + '<div class="pr-floor"></div><div class="pr-spill"></div>'
      + '<div class="pr-bed"><img src="img/pip/bed.webp" alt=""></div><div class="pr-flash"></div>';
    host.appendChild(box);
    var q = function (c) { return box.querySelector(c); };
    var svg = q('.pr-out'), cv = q('.pr-wx'), cx = cv.getContext('2d'), wallEl = q('.pr-wall'), floorEl = q('.pr-floor'), glowEl = q('.pr-glow'), spillEl = q('.pr-spill'), flashEl = q('.pr-flash');

    function el(tag, at, par) { var e = document.createElementNS(NS, tag); for (var k in at) e.setAttribute(k, at[k]); (par || svg).appendChild(e); return e; }
    var defs = el('defs', {});
    /* One light filter for everything standing in the room (Pip's parts, the bed): it multiplies red, green and blue. */
    var litF = el('filter', { id: 'prLit', 'color-interpolation-filters': 'sRGB' }, defs);
    var litM = el('feColorMatrix', { type: 'matrix', values: '1 0 0 0 0 0 1 0 0 0 0 0 1 0 0 0 0 0 1 0' }, litF);
    var clip = el('clipPath', { id: 'prWins' }, defs);
    WINS.forEach(function (w) { el('rect', { x: w[0], y: 0, width: w[1] - w[0], height: H }, clip); });
    var sky = el('linearGradient', { id: 'prSky', x1: 0, y1: 0, x2: 0, y2: 1 }, defs);
    var sk0 = el('stop', { offset: 0 }, sky), sk1 = el('stop', { offset: 1 }, sky);
    var sunG = el('radialGradient', { id: 'prSun' }, defs);
    var sg0 = el('stop', { offset: 0 }, sunG); el('stop', { offset: 1, 'stop-opacity': 0, 'stop-color': '#fff3b0' }, sunG);
    var mm = el('mask', { id: 'prMoon' }, defs);
    el('circle', { cx: 0, cy: 0, r: 19, fill: '#fff' }, mm); el('circle', { cx: 9, cy: -6, r: 17, fill: '#000' }, mm);
    var scene = el('g', { 'clip-path': 'url(#prWins)' });
    el('rect', { x: 0, y: 0, width: W, height: H, fill: 'url(#prSky)' }, scene);
    var stars = el('g', {}, scene);
    for (var i = 0; i < 120; i++) el('circle', { cx: rnd(0, W), cy: rnd(0, 190), r: rnd(.6, 1.8), fill: '#fff', opacity: rnd(.4, 1) }, stars);
    var sunGrp = el('g', {}, scene);
    el('circle', { r: 120, fill: 'url(#prSun)' }, sunGrp); var sunDisc = el('circle', { r: 24, fill: '#fff6d0' }, sunGrp);
    var moonGrp = el('g', {}, scene);
    el('circle', { r: 56, fill: '#cfd8ff', opacity: .12 }, moonGrp); el('circle', { r: 19, fill: '#f3f0d8', mask: 'url(#prMoon)' }, moonGrp);
    var cloudLayer = el('g', {}, scene);
    function hillY(x, base, amp, s) { return base + amp * (Math.sin(x * .0044 + s) * .6 + Math.sin(x * .0115 + s * 2.3) * .4); }
    function hill(base, amp, s) { var d = 'M0 ' + H; for (var x = 0; x <= W; x += 20) d += 'L' + x + ' ' + hillY(x, base, amp, s).toFixed(1); return d + 'L' + W + ' ' + H + 'Z'; }
    var farH = el('path', { d: hill(196, 22, 1) }, scene);
    var treeBack = el('g', {}, scene);
    var midH = el('path', { d: hill(232, 17, 4) }, scene);
    var lake = el('path', { d: 'M1290 262Q1540 244 1830 254V292H1290Z' }, scene);
    var nearH = el('path', { d: hill(284, 13, 2.2) }, scene);
    var road = el('path', { d: 'M330 330C380 300 430 286 410 270C396 257 430 246 470 236L478 238C444 248 416 258 430 270C456 290 420 312 442 330Z' }, scene);
    var treeFront = el('g', {}, scene);
    var frontH = el('path', { d: hill(318, 7, 5) }, scene);
    var grass = el('g', { fill: 'none', 'stroke-width': 2.2, 'stroke-linecap': 'round' }, scene);
    for (i = 0; i < 70; i++) { var gx = rnd(0, W), gy = rnd(312, 330), gh = rnd(8, 18); el('path', { d: 'M' + gx + ' ' + gy + 'q' + rnd(-3, 3) + ' ' + (-gh / 2) + ' ' + rnd(-5, 5) + ' ' + (-gh) }, grass); }
    var fogR = el('rect', { x: 0, y: 110, width: W, height: H - 110, fill: '#c9d0d6', opacity: 0 }, scene);

    var TREES = [];
    WINS.forEach(function (w) {
      for (var j = 0; j < 4; j++) TREES.push([w[0] + 40 + Math.random() * (w[1] - w[0] - 80), 'b', rnd(16, 24)]);
      for (j = 0; j < 4; j++) TREES.push([w[0] + 30 + Math.random() * (w[1] - w[0] - 60), 'f', rnd(26, 40)]);
    });
    var trees = [];
    function buildTrees(kind) {
      treeFront.innerHTML = ''; treeBack.innerHTML = ''; trees = [];
      TREES.forEach(function (T, n) {
        var x = T[0], l = T[1], s = T[2];
        var y = l === 'b' ? hillY(x, 232, 17, 4) + 4 : hillY(x, 284, 13, 2.2) + 5;
        var g = el('g', { transform: 'translate(' + x.toFixed(0) + ' ' + y.toFixed(0) + ')' }, l === 'b' ? treeBack : treeFront);
        var sway = el('g', {}, g);
        var pine = kind === 'mixed' ? n % 2 === 0 : kind === 'bare' ? n % 3 === 0 : false;
        var t = { g: sway, parts: [], trunk: null };
        t.trunk = el('rect', { x: -s * .07, y: -s * .5, width: s * .14, height: s * .5, rx: 2 }, sway);
        if (pine) { for (var k = 0; k < 3; k++) t.parts.push(el('path', { d: 'M' + (-s * (.5 - k * .1)) + ' ' + (-s * (.35 + k * .4)) + 'L0 ' + (-s * (1 + k * .4)) + 'L' + (s * (.5 - k * .1)) + ' ' + (-s * (.35 + k * .4)) + 'Z' }, sway)); }
        else if (kind === 'bare') { [[-.35, -1.1], [.3, -1.15], [0, -1.3], [-.2, -.85], [.25, -.8]].forEach(function (p) { var b = el('path', { d: 'M0 ' + (-s * .45) + 'L' + (p[0] * s) + ' ' + (p[1] * s), 'stroke-width': s * .07, 'stroke-linecap': 'round', fill: 'none' }, sway); b.isBranch = 1; t.parts.push(b); }); }
        else {
          [[0, -.95, .5], [-.3, -.7, .36], [.3, -.72, .38], [0, -.62, .4]].forEach(function (p) { t.parts.push(el('circle', { cx: p[0] * s, cy: p[1] * s, r: p[2] * s }, sway)); });
          if (kind === 'blossom') for (k = 0; k < 7; k++) el('circle', { cx: rnd(-.45, .45) * s, cy: rnd(-1.25, -.5) * s, r: s * .06, fill: '#f6a7c8' }, sway);
        }
        trees.push(t);
      });
    }

    var clouds = [];
    function makeCloud() {
      var g = el('g', {}, cloudLayer), shade = el('g', {}, g), top = el('g', {}, g);
      [[0, 0, 28], [30, -13, 33], [64, -4, 28], [92, 4, 20], [-26, 8, 18]].forEach(function (p) { el('circle', { cx: p[0], cy: p[1] + 7, r: p[2] }, shade); el('circle', { cx: p[0], cy: p[1], r: p[2] * .92 }, top); });
      el('rect', { x: -36, y: 4, width: 146, height: 24, rx: 12 }, shade);
      return { g: g, shade: shade, top: top, x: rnd(-150, W), y: rnd(24, 150), s: rnd(.55, 1.2), v: rnd(.6, 1.4) };
    }
    function setClouds(n) { while (clouds.length < n) clouds.push(makeCloud()); while (clouds.length > n) clouds.pop().g.remove(); }

    function month() { return st.month == null ? new Date().getMonth() : st.month; }
    function hourNow() { if (st.hour != null) return st.hour; var d = new Date(); return d.getHours() + d.getMinutes() / 60 + d.getSeconds() / 3600; }
    function sunTimes() { var P = PLACES[st.place] || PLACES.hometown, len = 12 + P.dayAmp * Math.cos((month() + .7) / 12 * 2 * Math.PI); return [P.noon - len / 2, P.noon + len / 2]; }
    function pickWeather() {
      var w = SEASONS[(PLACES[st.place] || PLACES.hometown).season(month())].w, tot = 0, k;
      for (k in w) tot += w[k];
      var r = Math.random() * tot; for (k in w) { r -= w[k]; if (r <= 0) return k; } return 'sunny';
    }

    var drops = [], glassDrops = [], leaves = [];
    var season = '', lastT = 0, lastSlow = 0, raf = 0, alive = true, lit = { filter: 'brightness(1)' };
    var wx = { grey: 0, dim: 0, rain: 0, wind: .3, fog: 0 };
    var sk = skyAt(12, 6, 18), light = 1, top = sk.top, bot = sk.bot;

    /* Slow part (twice a second): colours of sky, land, room. */
    function slow(t, dt) {
      var P = PLACES[st.place] || PLACES.hometown, sname = P.season(month());
      if (sname !== season) { season = sname; buildTrees(SEASONS[sname].trees); }
      var SE = SEASONS[sname];
      if (!st.weather) { if (t > st.nextChange) { st.cur = pickWeather(); st.nextChange = t + 600000; } } else st.cur = st.weather;
      var WX = WEATHER[st.cur] || WEATHER.sunny;
      ['grey', 'dim', 'rain', 'wind', 'fog'].forEach(function (k) { wx[k] += ((WX[k] || 0) - wx[k]) * Math.min(1, dt * .8); });
      setClouds(WX.clouds);
      var h = hourNow(), sr_ss = sunTimes(), sr = sr_ss[0], ss = sr_ss[1];
      sk = skyAt(h, sr, ss);
      var greyC = mix(hex('#9aa3ad'), hex('#3c4350'), cl((wx.grey - .45) / .4, 0, 1)).map(function (v) { return v * (.25 + .75 * sk.light); });
      top = mix(sk.top, greyC, wx.grey); bot = mix(sk.bot, greyC, wx.grey * .9);
      light = sk.light * (1 - wx.dim);
      sk0.setAttribute('stop-color', css(top)); sk1.setAttribute('stop-color', css(bot));
      stars.setAttribute('opacity', cl(1 - sk.light * 3, 0, 1) * (1 - wx.grey));
      var day = (h - sr) / (ss - sr), sunUp = day > -.05 && day < 1.05;
      sunGrp.setAttribute('transform', 'translate(' + (140 + day * 1640) + ' ' + (250 - S(cl(day, 0, 1) * Math.PI) * 200) + ')');
      sunGrp.setAttribute('opacity', sunUp ? (1 - wx.grey * .85) : 0);
      sg0.setAttribute('stop-color', css(mix(hex('#fff3b0'), hex('#ffb070'), sk.warm)));
      sunDisc.setAttribute('fill', css(mix(hex('#fff8dc'), hex('#ffd29a'), sk.warm)));
      var nightLen = 24 - (ss - sr), nk = (((h - ss) % 24) + 24) % 24 / nightLen;
      moonGrp.setAttribute('transform', 'translate(' + (140 + nk * 1640) + ' ' + (250 - S(cl(nk, 0, 1) * Math.PI) * 190) + ')');
      moonGrp.setAttribute('opacity', nk < 1 ? cl((.35 - sk.light) * 4, 0, 1) * (1 - wx.grey * .8) : 0);
      var cBase = mix(mix(hex('#ffffff'), bot, .35 + sk.warm * .3), greyC, wx.grey).map(function (v) { return v * (.35 + .65 * Math.max(sk.light, .15)); });
      var cTop = css(cBase), cSh = css(cBase.map(function (v) { return v * .8; }));
      clouds.forEach(function (c) { c.top.setAttribute('fill', cTop); c.shade.setAttribute('fill', cSh); });
      function litC(col, haze) { var c = hex(col).map(function (v) { return v * (.12 + .88 * light); }); c = mix(c, NIGHT, (1 - sk.light) * .55); c = mix(c, bot, (haze || 0) + sk.warm * .12); return css(c); }
      farH.setAttribute('fill', litC(SE.far, .35)); midH.setAttribute('fill', litC(SE.mid, .12)); nearH.setAttribute('fill', litC(SE.near));
      frontH.setAttribute('fill', litC(SE.front)); road.setAttribute('fill', litC(SE.road)); lake.setAttribute('fill', css(mix(top, bot, .6).map(function (v) { return v * .85; })));
      grass.setAttribute('stroke', litC(SE.mid));
      var tDark = litC(SE.tree[0]), tLight = litC(SE.tree[1]), trunk = litC('#5b4433');
      trees.forEach(function (tr) { tr.trunk.setAttribute('fill', trunk); tr.parts.forEach(function (p, k) { if (p.isBranch) p.setAttribute('stroke', trunk); else p.setAttribute('fill', k % 2 ? tLight : tDark); }); });
      fogR.setAttribute('opacity', wx.fog * (.6 + .4 * (1 - sk.light)));
      fogR.setAttribute('fill', css(mix(hex('#c9d0d6'), bot, .3).map(function (v) { return v * (.3 + .7 * light); })));
      /* the room: walls and floor follow the time of day, a little greyer when it's overcast */
      var R = roomAt(h, sr, ss), grey = wx.grey * .35;
      var wall = mix(R.wall, mix(R.wall, hex('#3a3f4a'), .5), grey), floor = mix(R.floor, mix(R.floor, hex('#1e2128'), .5), grey);
      wallEl.style.background = 'radial-gradient(80% 95% at 50% 40%,' + css(wall) + ' 0%,' + css(wall.map(function (v) { return v * .72; })) + ' 70%,' + css(wall.map(function (v) { return v * .5; })) + ' 100%)';
      floorEl.style.background = 'linear-gradient(' + css(floor) + ',' + css(floor.map(function (v) { return v * .6; })) + ')';
      var g = css(bot);
      glowEl.style.background = 'radial-gradient(22% 62% at 19.5% 36%,' + g + ',transparent 78%),radial-gradient(22% 62% at 80.5% 36%,' + g + ',transparent 78%)';
      glowEl.style.opacity = (.12 + .22 * light).toFixed(2);
      spillEl.style.background = 'radial-gradient(20% 100% at 19.5% 0%,' + g + ',transparent 80%),radial-gradient(20% 100% at 80.5% 0%,' + g + ',transparent 80%)';
      spillEl.style.opacity = (.08 + .2 * light).toFixed(2);
      var dimK = 1 - wx.dim * .25, c3 = R.rgb.map(function (v) { return (v * dimK).toFixed(3); });
      litM.setAttribute('values', c3[0] + ' 0 0 0 0 0 ' + c3[1] + ' 0 0 0 0 0 ' + c3[2] + ' 0 0 0 0 0 1 0');
      lit = { filter: 'url(#prLit)', rgb: c3, hour: h, season: sname, weather: st.cur };
    }

    function winRects() { return WINS; }
    function boltPts() { var r = winRects()[Math.random() < .5 ? 0 : 1], x = rnd(r[0] + 30, r[1] - 30), y = 0, p = [[x, y]]; while (y < H * .62) { y += rnd(12, 28); x += rnd(-20, 20); p.push([x, y]); } return p; }

    function frame(t) {
      if (!alive) return;
      raf = requestAnimationFrame(frame);
      if (document.hidden) return;
      if (t - lastT < 40) return;   /* about 25 frames a second is plenty for weather */
      var dt = Math.min(.08, (t - (lastT || t)) / 1000); lastT = t;
      if (t - lastSlow > 500) { slow(t, Math.min(1, (t - (lastSlow || t)) / 1000 || .5)); lastSlow = t; }
      var WX = WEATHER[st.cur] || WEATHER.sunny, SE = SEASONS[season] || SEASONS.wet;
      clouds.forEach(function (c) { c.x += (8 + wx.wind * 40) * c.v * dt; if (c.x > W + 160) { c.x = -180; c.y = rnd(24, 140); } c.g.setAttribute('transform', 'translate(' + c.x.toFixed(1) + ' ' + c.y.toFixed(1) + ') scale(' + c.s + ')'); });
      trees.forEach(function (tr, n) { tr.g.setAttribute('transform', 'rotate(' + (S(t / 1000 * (1.3 + wx.wind) + n) * (1 + wx.wind * 3.2) + wx.wind * 2.5).toFixed(2) + ')'); });
      var cw = cv.width, ch = cv.height; cx.clearRect(0, 0, cw, ch);
      cx.save(); cx.beginPath(); WINS.forEach(function (r) { cx.rect(r[0], 0, r[1] - r[0], ch); }); cx.clip();
      var want = Math.round(wx.rain), slant = .25 + wx.wind * .25;
      while (drops.length < want) drops.push({ x: rnd(-ch * slant, cw), y: rnd(-ch, ch), v: rnd(.9, 1.3) });
      if (drops.length > want) drops.length = want;
      if (drops.length) {
        cx.strokeStyle = 'rgba(200,215,235,' + (.25 + .3 * light) + ')'; cx.lineWidth = 1.4; cx.beginPath();
        drops.forEach(function (d) { d.y += ch * 1.8 * d.v * dt; d.x += ch * 1.8 * d.v * dt * slant; if (d.y > ch) { d.y = rnd(-40, 0); d.x = rnd(-ch * slant, cw); } cx.moveTo(d.x, d.y); cx.lineTo(d.x - 14 * slant, d.y - 14); });
        cx.stroke();
      }
      var wantG = wx.rain > 40 ? 24 : 0;
      while (glassDrops.length < wantG) glassDrops.push({ x: rnd(0, cw), y: rnd(0, ch), r: rnd(1.5, 3.5), v: 0 });
      if (glassDrops.length > wantG) glassDrops.length = wantG;
      glassDrops.forEach(function (g) {
        if (Math.random() < .01) g.v = rnd(20, 70); g.y += g.v * dt; g.v *= .985; if (g.y > ch + 5) { g.y = -5; g.x = rnd(0, cw); }
        cx.fillStyle = 'rgba(220,230,245,' + (.25 + .25 * light) + ')'; cx.beginPath(); cx.ellipse(g.x, g.y, g.r * .8, g.r, 0, 0, 7); cx.fill();
        if (g.v > 8) { cx.fillStyle = 'rgba(220,230,245,.12)'; cx.fillRect(g.x - .7, g.y - 18, 1.4, 16); }
      });
      var wantL = WX.leaves ? 14 : 0;
      while (leaves.length < wantL) leaves.push({ x: rnd(-cw, 0), y: rnd(0, ch), s: rnd(3, 6), a: rnd(0, 6), v: rnd(.7, 1.3) });
      if (leaves.length > wantL) leaves.length = wantL;
      leaves.forEach(function (l) {
        l.x += cw * .3 * l.v * dt; l.y += S(l.a + t / 300) * 1.2; l.a += dt * 4; if (l.x > cw + 10) { l.x = rnd(-80, -10); l.y = rnd(0, ch * .9); }
        cx.save(); cx.translate(l.x, l.y); cx.rotate(l.a); cx.fillStyle = css(hex(SE.tree[1]).map(function (v) { return v * (.4 + .6 * light); })); cx.beginPath(); cx.ellipse(0, 0, l.s, l.s * .45, 0, 0, 7); cx.fill(); cx.restore();
      });
      if (WX.bolts && t > st.nextBolt) { st.nextBolt = t + rnd(4000, 10000); st.flash = 1; st.bolt = { t: t, pts: boltPts() }; st.bolts++; }
      if (st.bolt && t - st.bolt.t < 180) {
        cx.strokeStyle = 'rgba(235,240,255,.95)'; cx.lineWidth = 2.5; cx.shadowColor = '#cfe0ff'; cx.shadowBlur = 12;
        cx.beginPath(); st.bolt.pts.forEach(function (p, n) { if (n) cx.lineTo(p[0], p[1]); else cx.moveTo(p[0], p[1]); }); cx.stroke(); cx.shadowBlur = 0;
      }
      cx.restore();
      st.flash *= Math.pow(.02, dt * 2.2);
      flashEl.style.opacity = st.flash > .02 ? (st.flash * (.35 + .25 * Math.abs(S(t / 40)))).toFixed(3) : '0';
    }
    raf = requestAnimationFrame(frame);

    return {
      set: function (o) { for (var k in o) st[k] = o[k]; if (o.weather === null) st.nextChange = 0; if ('hour' in o || 'weather' in o || 'place' in o || 'month' in o) lastSlow = 0; },
      light: function () { return lit; },
      bolts: function () { return st.bolts; },
      stop: function () { alive = false; cancelAnimationFrame(raf); if (box.parentNode) box.parentNode.removeChild(box); }
    };
  };
})();
