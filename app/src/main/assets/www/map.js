/* Live map on the Home screen: follows the car's GPS position with a
 * heading arrow. Tiles come from CARTO (OpenStreetMap data) and need an
 * internet connection; without one a short message shows instead. */
(function () {
  'use strict';
  if (!window.Live || !Live.isApp || !window.L) return;

  var map = null, marker = null, tiles = null, tileTheme = null, follow = true, followTimer = null;
  var note = null;

  function el() { return document.getElementById('hu-map'); }

  function isNight() {
    var root = document.querySelector('.th-night');
    return !!root;
  }

  function setNote(text) {
    var host = el();
    if (!host) return;
    if (!note) {
      note = document.createElement('div');
      note.style.cssText = 'position:absolute;left:0;right:0;top:46%;z-index:500;text-align:center;pointer-events:none;font:500 15px Rubik,sans-serif;color:var(--mute)';
      host.appendChild(note);
    }
    note.textContent = text || '';
    note.style.display = text ? 'block' : 'none';
  }

  function arrowIcon(deg) {
    return L.divIcon({
      className: 'hu-car',
      iconSize: [56, 56],
      iconAnchor: [28, 28],
      html: '<div style="width:56px;height:56px;border-radius:28px;background:#fff;box-shadow:0 0 0 10px rgba(61,123,255,.25),0 0 30px rgba(61,123,255,.6);display:flex;align-items:center;justify-content:center">' +
        '<svg width="26" height="26" viewBox="0 0 24 24" style="transform:rotate(' + (deg || 0) + 'deg)"><path d="M12 3l7 17-7-4-7 4z" fill="var(--accent,#2A6BFF)"/></svg></div>'
    });
  }

  // Map sources, tried in order when one keeps failing.
  var SOURCES = [
    // Fetched and stored on the head unit by the app (TileCache.java).
    // CARTO's free tiles now need an API key, so OpenStreetMap's own tiles are used, darkened at night.
    { url: '/tile/osm/std/{z}/{x}/{y}.png', attr: '&copy; OpenStreetMap', themed: false }
  ];
  var srcIndex = 0, loadedOnce = false;

  function setTiles(force) {
    var theme = isNight() ? 'dark_all' : 'voyager';
    var key = srcIndex + ':' + theme;
    if (key === tileTheme && !force) return;
    tileTheme = key;
    if (tiles) map.removeLayer(tiles);
    var src = SOURCES[srcIndex];
    tiles = L.tileLayer(src.url.replace('{theme}', theme), {
      maxZoom: 19, maxNativeZoom: 19, attribution: src.attr
    });

    var failed = 0;
    tiles.on('tileerror', function () {
      failed++;
      if (failed > 6 && !loadedOnce && srcIndex < SOURCES.length - 1) { srcIndex++; setTiles(true); return; }
      if (failed > 3) setNote(Live.s.mapError || 'Map tiles could not load (check internet)');
    });
    tiles.on('tileload', function () {
      failed = 0; loadedOnce = true;
      if (note && !/GPS/.test(note.textContent)) setNote('');
    });
    tiles.addTo(map);
    // Night look for a map source that has no dark style (tiles only, not the box).
    var pane = tiles.getContainer && tiles.getContainer();
    if (pane) pane.style.filter = (!src.themed && isNight()) ? 'invert(.92) hue-rotate(180deg) brightness(.85) contrast(.9) saturate(.6)' : '';
  }

  function host() { return el() || document.body; }

  function init() {
    var host = el();
    // The page can rebuild the map box; start again on the new one.
    if (map && host && map.getContainer() !== host) {
      try { map.remove(); } catch (e) {}
      map = null; marker = null; tiles = null; tileTheme = null; note = null;
    }
    if (!host || map) return !!map;
    map = L.map(host, { zoomControl: false, attributionControl: true, zoomSnap: 0.5 });
    map.attributionControl.setPrefix(false);
    map.setView([-33.87, 151.21], 15); // until the first GPS fix
    setTiles();
    map.on('dragstart zoomstart', function (e) {
      if (!e.hard) {
        follow = false;
        clearTimeout(followTimer);
        followTimer = setTimeout(function () { follow = true; update(Live.s); }, 15000);
      }
    });
    setNote('Waiting for GPS');
    return true;
  }

  function update(s) {
    if (!init()) return;
    setTiles();
    var g = s.gps;
    if (!g || g.lat == null) {
      if (s.gpsStatus) setNote(s.gpsStatus);
      return;
    }
    if (note && note.textContent.indexOf('GPS') >= 0) setNote('');
    var ll = [g.lat, g.lon];
    if (!marker) marker = L.marker(ll, { icon: arrowIcon(g.bearing), keyboard: false, interactive: false }).addTo(map);
    else { marker.setLatLng(ll); marker.setIcon(arrowIcon(g.bearing)); }
    if (follow) {
      var v = g.speed || 0;
      var zoom = v > 90 ? 14 : v > 50 ? 15 : 16;
      map.setView(ll, zoom, { animate: true });
    }
  }

  Live.on(update);
  // The page template is built after this script runs; start once it exists.
  var tries = 0;
  var t = setInterval(function () {
    if (el() || ++tries > 50) { clearInterval(t); update(Live.s); }
  }, 100);
  // Theme can change with the clock.
  setInterval(function () { if (map) setTiles(); }, 30000);
  // The map box can change size (page fit, panels); keep the map filling it.
  setInterval(function () {
    if (!map) return;
    if (el() && map.getContainer() !== el()) { update(Live.s); return; }
    map.invalidateSize(false);
  }, 2000);
})();
