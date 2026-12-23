// Hides sponsored posts, videos and reels on Facebook's mobile site by the label that Facebook must show.
(function () {
  'use strict';
  if (window.__shooFeed) return;
  Object.defineProperty(window, '__shooFeed', { value: { hidden: 0 } });
  var stats = window.__shooFeed;

  var LABELS = ['sponsored', 'স্পনসর্ড', 'স্পনসরড', 'স্পন্সর্ড', 'স্পন্সরড', 'স্পনসর করা', 'স্পন্সর করা', 'स्पॉन्सर्ड', 'प्रायोजित', 'سپانسرڈ', 'اسپانسرڈ', 'تعاون کردہ',
    'مُموَّل', 'ممول', 'إعلان مموَّل', 'patrocinado', 'publicidad', 'sponsorisé', 'sponsorisée', 'gesponsert', 'anzeige', 'sponsorizzato', 'bersponsor', 'disponsori',
    'ditaja', 'sponsorlu', 'được tài trợ', 'ได้รับการสนับสนุน', 'реклама', 'спонсорирано', 'sponsorowane', 'gesponsord', 'sponsrad', 'sponsoreret', 'sponset',
    '赞助内容', '贊助', '広告', '광고', 'விளம்பரம்', 'స్పాన్సర్ చేయబడింది', 'പ്രായോജകർ', 'ස්පොන්සර්ඩ්'];
  var known = new Set(LABELS.map(function (l) { return l.normalize('NFC'); }));
  // Facebook puts icon characters and invisible characters around the label.
  var NOISE = /[\u00ad\u200b-\u200f\u202a-\u202e\u2060-\u2064\u2066-\u2069\ufeff\ue000-\uf8ff]|[\udb80-\udbff][\udc00-\udfff]/g;

  function isLabel(text) {
    if (!text || text.length > 60) return false;
    var first = text.replace(NOISE, '').split(/[·•∙|]/)[0].trim().toLowerCase().normalize('NFC');
    return known.has(first);
  }

  // Walk up from the label to the whole post.
  function unitOf(el) {
    for (var n = el; n && n !== document.body; n = n.parentElement) {
      if (n.classList.contains('vertically-snappable')) return { el: n, reel: true };
      if (n.hasAttribute('data-tracking-duration-id') || n.hasAttribute('aria-posinset') || n.tagName === 'ARTICLE' || n.getAttribute('role') === 'article') return { el: n };
      var up = n.parentElement;
      if (up && (up.getAttribute('data-type') === 'vscroller' || up.getAttribute('role') === 'feed')) return { el: n };
      if (up && up.getAttribute('data-mcomponent') === 'MContainer' && up.parentElement && up.parentElement.hasAttribute('data-status-bar-color')) return { el: n };
    }
    return null;
  }

  var MARK = 'data-shoo';

  function quiet(el) {
    var videos = el.querySelectorAll('video');
    for (var i = 0; i < videos.length; i++) { videos[i].muted = true; videos[i].pause(); videos[i].autoplay = false; }
  }

  function hide(unit) {
    if (unit.el.hasAttribute(MARK)) return;
    unit.el.setAttribute(MARK, unit.reel ? 'reel' : 'post');
    stats.hidden++;
    quiet(unit.el);
    if (unit.reel) {
      // A reel fills one swipe. Removing it would break the swiping, so it is only emptied.
      unit.el.style.setProperty('visibility', 'hidden', 'important');
      unit.el.addEventListener('play', function () { if (unit.el.hasAttribute(MARK)) quiet(unit.el); }, true);
    } else {
      unit.el.style.setProperty('display', 'none', 'important');
    }
  }

  function labelsIn(root) {
    var found = [];
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    for (var t = walker.nextNode(); t; t = walker.nextNode()) {
      var tag = t.parentElement.tagName;
      if (tag !== 'SCRIPT' && tag !== 'STYLE' && isLabel(t.nodeValue)) found.push(t.parentElement);
    }
    return found;
  }

  function look(root) {
    if (root.nodeType === 3) root = root.parentElement;
    if (!root || root.nodeType !== 1 || !root.isConnected) return;
    // Facebook reuses boxes for new posts. A hidden box that no longer holds an ad comes back.
    var box = root.closest('[' + MARK + ']');
    if (box && !labelsIn(box).length) {
      box.style.removeProperty(box.getAttribute(MARK) === 'reel' ? 'visibility' : 'display');
      box.removeAttribute(MARK);
    }
    labelsIn(root).forEach(function (el) {
      var unit = unitOf(el);
      if (unit) hide(unit);
    });
  }

  var waiting = [], timer = 0;
  function flush() {
    timer = 0;
    var nodes = waiting;
    waiting = [];
    for (var i = 0; i < nodes.length; i++) look(nodes[i]);
  }

  new MutationObserver(function (changes) {
    for (var i = 0; i < changes.length; i++) {
      var c = changes[i];
      if (c.type === 'characterData' || c.removedNodes.length) waiting.push(c.target);
      if (c.addedNodes) for (var k = 0; k < c.addedNodes.length; k++) waiting.push(c.addedNodes[k]);
    }
    if (waiting.length && !timer) timer = setTimeout(flush, 30);
  }).observe(document, { childList: true, subtree: true, characterData: true });
  if (document.documentElement) look(document.documentElement);

  // The desktop layout carries the mark in its data.
  JSON.parse = new Proxy(JSON.parse, {
    apply: function (parse, self, args) {
      var value = Reflect.apply(parse, self, args);
      if (typeof args[0] !== 'string' || args[0].indexOf('"sponsored_data":{') < 0) return value;
      try { drop(value); } catch (e) {}
      return value;
    }
  });

  function sponsored(o, depth) {
    if (!o || typeof o !== 'object' || depth > 6) return false;
    if (o.sponsored_data && o.sponsored_data.ad_id) return true;
    return sponsored(o.node, depth + 1) || sponsored(o.story, depth + 1) || sponsored(o.relay_rendering_strategy, depth + 1) || sponsored(o.view_model, depth + 1);
  }

  function drop(root) {
    var stack = [root];
    while (stack.length) {
      var o = stack.pop();
      if (Array.isArray(o)) {
        for (var i = o.length - 1; i >= 0; i--) {
          if (sponsored(o[i], 0)) { o.splice(i, 1); stats.hidden++; }
          else if (o[i] && typeof o[i] === 'object') stack.push(o[i]);
        }
      } else {
        for (var key in o) if (o[key] && typeof o[key] === 'object') stack.push(o[key]);
      }
    }
  }
})();
