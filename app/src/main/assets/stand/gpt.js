// Harmless stand-in for Google's ad tag, so pages that wait for it carry on.
(function () {
  'use strict';
  function self() { return this; }
  function none() {}
  function list() { return []; }
  function nil() { return null; }
  function any(extra) {
    return new Proxy(extra || {}, { get: function (t, k) {
      if (k in t) return t[k];
      if (k === 'then' || typeof k !== 'string') return undefined;
      if (/^get.*(s|Keys|Slots)$/.test(k)) return list;
      return /^get/.test(k) ? nil : self;
    } });
  }
  var g = window.googletag || {};
  var waiting = Array.isArray(g.cmd) ? g.cmd : [];
  var ads = any({ getSlots: list, refresh: none, enableSingleRequest: none, addEventListener: self });
  g.apiReady = g.pubadsReady = true;
  g.pubads = function () { return ads; };
  g.companionAds = g.content = g.pubads;
  g.defineSlot = g.defineOutOfPageSlot = function (path, size, id) { return any({ getSlotElementId: function () { return id || ''; }, getAdUnitPath: function () { return path || ''; } }); };
  g.sizeMapping = function () { return any({ build: nil }); };
  g.display = g.enableServices = g.disablePublisherConsole = none;
  g.destroySlots = function () { return true; };
  g.setAdIframeTitle = none;
  g.getVersion = function () { return ''; };
  g.cmd = { push: function () { for (var i = 0; i < arguments.length; i++) try { arguments[i].call(window); } catch (e) {} return 1; } };
  window.googletag = g;
  while (waiting.length) g.cmd.push(waiting.shift());
})();
