/* Car data from the head unit (filled by the Android app through
 * CarInfoService). Pages can call Car.on(function(id, value){...}).
 * Step 1 only records values; the designs do not use them yet. */
window.Car = {
  values: {},
  listeners: [],
  on: function (fn) { this.listeners.push(fn); },
  _push: function (id, value) {
    this.values[id] = value;
    for (var i = 0; i < this.listeners.length; i++) {
      try { this.listeners[i](id, value); } catch (e) { console.error(e); }
    }
  }
};
