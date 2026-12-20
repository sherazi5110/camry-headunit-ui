/* dc-lite: a small offline runtime for the head unit design pages.
 * Supports {{path}} holes in text and attributes, <sc-if>, <sc-for>,
 * <dc-import>, on* handlers, and DCLogic components (props, state,
 * setState, lifecycle). Static parts of the page are never rebuilt, so
 * CSS animations keep running when state changes. */
(function () {
  'use strict';
  var HOLE = /\{\{\s*([^}]*?)\s*\}\}/g;
  var ONE_HOLE = /^\{\{\s*([^}]*?)\s*\}\}$/;

  function lookup(scope, path) {
    if (path === 'true') return true;
    if (path === 'false') return false;
    var parts = path.split('.');
    var v = scope;
    for (var i = 0; i < parts.length; i++) {
      if (v == null) return undefined;
      v = v[parts[i]];
    }
    return v;
  }
  function str(v) { return v == null || v === false ? '' : String(v); }

  function DCLogic(props) {
    this.props = props || {};
    this.state = {};
  }
  DCLogic.prototype.setState = function (patch) {
    var p = typeof patch === 'function' ? patch(this.state, this.props) : patch;
    var next = {};
    for (var k in this.state) next[k] = this.state[k];
    for (var j in p) next[j] = p[j];
    this.state = next;
    if (this.__dcSchedule) this.__dcSchedule();
  };
  DCLogic.prototype.renderVals = function () { return {}; };
  window.DCLogic = DCLogic;

  // Component registry: name -> {tpl: <template>, cls, defaults}
  var registry = {};
  function defaultsOf(json) {
    var out = {};
    if (!json) return out;
    try {
      var spec = JSON.parse(json);
      for (var k in spec) if (k.charAt(0) !== '$' && spec[k] && 'default' in spec[k]) out[k] = spec[k]['default'];
    } catch (e) { console.error('dc-lite: bad data-props', e); }
    return out;
  }
  function register(name, tpl, scriptEl) {
    var cls = DCLogic;
    if (scriptEl) {
      try {
        cls = new Function('DCLogic', scriptEl.textContent + '\n;return Component;')(DCLogic);
      } catch (e) { console.error('dc-lite: script error in ' + name, e); }
    }
    registry[name] = { tpl: tpl, cls: cls, defaults: defaultsOf(scriptEl && scriptEl.getAttribute('data-props')) };
  }

  /* ---------- binding compiler ---------- */
  // compile(fragment) walks a freshly cloned fragment, sets up bindings and
  // returns an updater: function(scope).
  function compile(root) {
    var binds = [];
    walk(root, binds);
    return function (scope) {
      for (var i = 0; i < binds.length; i++) binds[i](scope);
    };
  }

  // Block templates live in an inert document so <img src="{{x}}"> inside
  // them never loads before the hole is filled.
  var inertDoc = document.implementation.createHTMLDocument('');
  function takeChildren(el) {
    var frag = inertDoc.createDocumentFragment();
    while (el.firstChild) frag.appendChild(el.firstChild);
    return frag;
  }

  function walk(node, binds) {
    var child = node.firstChild;
    while (child) {
      var next = child.nextSibling;
      if (child.nodeType === 1) {
        var tag = child.localName;
        if (tag === 'sc-if') binds.push(makeIf(child));
        else if (tag === 'sc-for') binds.push(makeFor(child));
        else if (tag === 'dc-import') binds.push(makeImport(child));
        else {
          bindAttrs(child, binds);
          if (tag !== 'template') walk(child, binds);
        }
      } else if (child.nodeType === 3 && child.data.indexOf('{{') >= 0) {
        bindText(child, binds);
      }
      child = next;
    }
  }

  function bindText(node, binds) {
    var text = node.data, last = 0, m, parent = node.parentNode;
    HOLE.lastIndex = 0;
    var frag = document.createDocumentFragment();
    while ((m = HOLE.exec(text))) {
      if (m.index > last) frag.appendChild(document.createTextNode(text.slice(last, m.index)));
      var t = document.createTextNode('');
      frag.appendChild(t);
      (function (t, path) {
        var prev;
        binds.push(function (scope) {
          var v = str(lookup(scope, path));
          if (v !== prev) { t.data = v; prev = v; }
        });
      })(t, m[1]);
      last = HOLE.lastIndex;
    }
    if (last < text.length) frag.appendChild(document.createTextNode(text.slice(last)));
    parent.replaceChild(frag, node);
  }

  function bindAttrs(el, binds) {
    var attrs = Array.prototype.slice.call(el.attributes);
    for (var i = 0; i < attrs.length; i++) {
      var a = attrs[i], name = a.name, val = a.value;
      if (name.indexOf('hint-') === 0) { el.removeAttribute(name); continue; }
      if (val.indexOf('{{') < 0) continue;
      el.removeAttribute(name);
      if (/^on[a-z]+$/i.test(name)) {
        var one = ONE_HOLE.exec(val);
        if (!one) continue;
        (function (type, path) {
          binds.push(function (scope) {
            el.__dcOn = el.__dcOn || {};
            el.__dcOn[type] = lookup(scope, path);
          });
        })(name.slice(2).toLowerCase(), one[1]);
        continue;
      }
      (function (name, val) {
        var single = ONE_HOLE.exec(val), prev = {};
        binds.push(function (scope) {
          var v;
          if (single) {
            v = lookup(scope, single[1]);
            if (v === false || v == null) v = null; else v = String(v);
          } else {
            v = val.replace(HOLE, function (_, p) { return str(lookup(scope, p)); });
          }
          if (v === prev) return;
          prev = v;
          if (v === null) el.removeAttribute(name);
          else el.setAttribute(name, v);
          if (name === 'value' && 'value' in el && el.value !== v) el.value = v == null ? '' : v;
          if (name === 'checked' && 'checked' in el) el.checked = v !== null;
        });
      })(name, val);
    }
  }

  function makeIf(el) {
    var path = (ONE_HOLE.exec(el.getAttribute('value') || '') || [])[1];
    var anchor = document.createComment('if');
    var tpl = takeChildren(el);
    el.parentNode.replaceChild(anchor, el);
    var nodes = null, upd = null;
    return function (scope) {
      var on = !!lookup(scope, path);
      if (on && !nodes) {
        var frag = tpl.cloneNode(true);
        upd = compile(frag);
        upd(scope);
        nodes = Array.prototype.slice.call(frag.childNodes);
        anchor.parentNode.insertBefore(frag, anchor.nextSibling);
      } else if (!on && nodes) {
        destroyNodes(nodes);
        nodes = null; upd = null;
      } else if (on) {
        upd(scope);
      }
    };
  }

  function makeFor(el) {
    var path = (ONE_HOLE.exec(el.getAttribute('list') || '') || [])[1];
    var as = el.getAttribute('as') || 'item';
    var anchor = document.createComment('for');
    var tpl = takeChildren(el);
    el.parentNode.replaceChild(anchor, el);
    var rows = []; // {nodes, upd, end}
    return function (scope) {
      var list = lookup(scope, path) || [];
      // remove extra rows
      while (rows.length > list.length) destroyNodes(rows.pop().nodes);
      for (var i = 0; i < list.length; i++) {
        var s = Object.create(scope);
        s[as] = list[i];
        s.index = i;
        if (!rows[i]) {
          var frag = tpl.cloneNode(true);
          var upd = compile(frag);
          upd(s);
          var nodes = Array.prototype.slice.call(frag.childNodes);
          var after = i === 0 ? anchor : rows[i - 1].nodes[rows[i - 1].nodes.length - 1] || anchor;
          after.parentNode.insertBefore(frag, after.nextSibling);
          if (!nodes.length) { var c = document.createComment('row'); after.parentNode.insertBefore(c, after.nextSibling); nodes = [c]; }
          rows[i] = { nodes: nodes, upd: upd };
        } else {
          rows[i].upd(s);
        }
      }
    };
  }

  function makeImport(el) {
    var name = el.getAttribute('name');
    var host = document.createElement('div');
    host.style.display = 'contents';
    host.setAttribute('data-dc-import', name);
    var propBinds = [];
    var attrs = Array.prototype.slice.call(el.attributes);
    attrs.forEach(function (a) {
      if (a.name === 'name' || a.name.indexOf('hint-') === 0) return;
      var one = ONE_HOLE.exec(a.value);
      propBinds.push({ key: a.name, path: one ? one[1] : null, raw: a.value });
    });
    el.parentNode.replaceChild(host, el);
    var inst = null;
    return function (scope) {
      var props = {};
      propBinds.forEach(function (b) { props[b.key] = b.path ? lookup(scope, b.path) : b.raw; });
      if (!inst) inst = mount(name, host, props);
      else inst.setProps(props);
    };
  }

  function destroyNodes(nodes) {
    nodes.forEach(function (n) {
      unmountWithin(n);
      if (n.parentNode) n.parentNode.removeChild(n);
    });
  }
  function unmountWithin(n) {
    if (n.nodeType !== 1) return;
    var hosts = n.matches && n.matches('[data-dc-import]') ? [n] : [];
    hosts = hosts.concat(Array.prototype.slice.call(n.querySelectorAll('[data-dc-import]')));
    hosts.forEach(function (h) { if (h.__dcInst) h.__dcInst.unmount(); });
  }

  /* ---------- component instances ---------- */
  function mount(name, host, props) {
    var def = registry[name];
    if (!def) { console.error('dc-lite: unknown component ' + name); return { setProps: function () {}, unmount: function () {} }; }
    var merged = {};
    for (var k in def.defaults) merged[k] = def.defaults[k];
    for (var p in props) if (props[p] !== undefined) merged[p] = props[p];
    var comp = new def.cls(merged);
    if (!comp.state) comp.state = {};
    var frag = def.tpl.content.cloneNode(true);
    var upd = compile(frag);
    var pending = false, alive = true;
    function render() {
      pending = false;
      if (!alive) return;
      var vals;
      try { vals = comp.renderVals() || {}; } catch (e) { console.error('dc-lite: renderVals in ' + name, e); vals = {}; }
      var scope = Object.create(vals);
      scope.props = comp.props;
      scope.state = comp.state;
      upd(scope);
    }
    comp.__dcSchedule = function () {
      if (!pending) { pending = true; requestAnimationFrame(render); }
    };
    render();
    host.appendChild(frag);
    if (comp.componentDidMount) {
      try { comp.componentDidMount(); } catch (e) { console.error(e); }
    }
    var inst = {
      setProps: function (np) {
        var changed = false, next = {};
        for (var k in comp.props) next[k] = comp.props[k];
        for (var q in np) if (np[q] !== undefined && next[q] !== np[q]) { next[q] = np[q]; changed = true; }
        if (changed) { comp.props = next; render(); }
      },
      unmount: function () {
        alive = false;
        if (comp.componentWillUnmount) { try { comp.componentWillUnmount(); } catch (e) { console.error(e); } }
      },
      component: comp
    };
    host.__dcInst = inst;
    return inst;
  }

  /* ---------- events ---------- */
  ['click', 'input', 'change', 'keydown', 'pointerdown', 'pointerup'].forEach(function (type) {
    document.addEventListener(type, function (ev) {
      var n = ev.target;
      while (n && n !== document) {
        if (n.__dcOn && typeof n.__dcOn[type] === 'function') {
          n.__dcOn[type](ev);
          return;
        }
        n = n.parentNode;
      }
    });
  });

  // Dock links with href="#" open Android apps through the bridge.
  document.addEventListener('click', function (ev) {
    var a = ev.target.closest && ev.target.closest('a');
    if (!a) return;
    var href = a.getAttribute('href');
    if (href === '#' || !href) {
      ev.preventDefault();
      var label = a.getAttribute('aria-label') || a.textContent.trim();
      if (window.HU && HU.openApp) HU.openApp(label);
      else console.log('openApp', label);
    }
  });

  /* ---------- fit 1920x720 to the screen ---------- */
  function fit() {
    var stage = document.getElementById('dc-stage');
    if (!stage) return;
    var w = window.innerWidth, h = window.innerHeight;
    var s = Math.min(w / 1920, h / 720);
    stage.style.transform = 'translate(' + ((w - 1920 * s) / 2) + 'px,' + ((h - 720 * s) / 2) + 'px) scale(' + s + ')';
  }
  window.addEventListener('resize', fit);

  /* ---------- boot ---------- */
  function boot() {
    var tpls = document.querySelectorAll('template[data-dc-component]');
    for (var i = 0; i < tpls.length; i++) {
      var n = tpls[i].getAttribute('data-dc-component');
      register(n, tpls[i], document.querySelector('script[data-dc-script="' + n + '"]'));
    }
    var stage = document.getElementById('dc-stage');
    mount('__main', stage, window.DC_PROPS || {});
    fit();
  }
  window.DC = { mount: mount, registry: registry };
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', boot);
  else boot();
})();
