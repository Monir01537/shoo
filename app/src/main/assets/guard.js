// Hides ads on every page. Runs before the page's own code. BRIDGE is replaced by a random name.
(function () {
  'use strict';
  var bridge = window['BRIDGE'];
  try { delete window['BRIDGE']; } catch (e) {}
  if (!bridge || document.__shoo) return;
  Object.defineProperty(document, '__shoo', { value: 1 });

  var css = '';
  var sheet = null;
  var style = null;

  // A constructed sheet works even where a site's security policy forbids added <style> tags.
  function show() {
    if (!css) return;
    try {
      if (!sheet) sheet = new CSSStyleSheet();
      sheet.replaceSync(css);
      keep();
    } catch (e) {
      sheet = null;
      if (!style) style = document.createElement('style');
      style.textContent = css;
      keep();
    }
  }

  function keep() {
    if (sheet) {
      if (document.adoptedStyleSheets.indexOf(sheet) < 0) {
        document.adoptedStyleSheets = Array.prototype.concat.call([], Array.from(document.adoptedStyleSheets), sheet);
      }
    } else if (style && !style.isConnected && document.documentElement) {
      (document.head || document.documentElement).appendChild(style);
    }
  }

  css = bridge.css(location.href) || '';
  var general = bridge.general(location.href);
  show();

  var seen = new Set();
  var fresh = [];

  function note(el) {
    var id = el.id;
    if (typeof id === 'string' && id && id.length < 120 && !/\s/.test(id) && !seen.has('#' + id)) { seen.add('#' + id); fresh.push('#' + id); }
    var list = el.classList;
    if (!list) return;
    for (var i = 0; i < list.length; i++) {
      var c = '.' + list[i];
      if (c.length < 120 && !seen.has(c)) { seen.add(c); fresh.push(c); }
    }
  }

  function walk(root) {
    if (root.nodeType !== 1) return;
    note(root);
    var all = root.getElementsByTagName('*');
    for (var i = 0; i < all.length; i++) note(all[i]);
  }

  var waiting = [];
  var timer = 0;

  function flush() {
    timer = 0;
    var nodes = waiting;
    waiting = [];
    for (var i = 0; i < nodes.length; i++) if (nodes[i].isConnected) walk(nodes[i]);
    if (fresh.length) {
      var more = bridge.names(location.href, fresh.join('\n'));
      fresh = [];
      if (more) { css += more; show(); }
    }
    keep();
  }

  if (general) {
    new MutationObserver(function (changes) {
      for (var i = 0; i < changes.length; i++) {
        var c = changes[i];
        if (c.type === 'attributes') waiting.push(c.target);
        else for (var k = 0; k < c.addedNodes.length; k++) if (c.addedNodes[k].nodeType === 1) waiting.push(c.addedNodes[k]);
      }
      if (waiting.length && !timer) timer = setTimeout(flush, 60);
    }).observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'id'] });
    if (document.documentElement) { waiting.push(document.documentElement); timer = setTimeout(flush, 0); }
  } else {
    addEventListener('load', keep);
  }
})();
