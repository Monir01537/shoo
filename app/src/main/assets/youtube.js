// Takes the ads out of YouTube's own data, before its player reads it.
(function () {
  'use strict';
  if (window.__shooVideo) return;
  Object.defineProperty(window, '__shooVideo', { value: { cut: 0, skipped: 0 } });
  var stats = window.__shooVideo;

  // Fields that tell the player which ads to play, and list entries that are ads.
  var FIELDS = { adPlacements: 1, adSlots: 1, playerAds: 1, adBreakHeartbeatParams: 1 };
  var ENTRY = /^(adSlotRenderer|promotedSparklesWebRenderer|promotedSparklesTextSearchRenderer|promotedVideoRenderer|compactPromotedVideoRenderer|searchPyvRenderer|companionAdRenderer|mastheadAdRenderer|bannerPromoRenderer|statementBannerRenderer|adsEngagementPanelContentRenderer)$/;
  var WRAP = { richItemRenderer: 'content', richSectionRenderer: 'content', itemSectionRenderer: 'contents' };
  var HINT = /"(?:adPlacements|adSlots|playerAds|adBreakHeartbeatParams|adSlotRenderer|adClientParams|promoted[A-Z]|searchPyvRenderer|companionAdRenderer|mastheadAdRenderer|bannerPromoRenderer|statementBannerRenderer|adsEngagementPanelContentRenderer)/;

  function isAd(entry) {
    if (!entry || typeof entry !== 'object') return false;
    for (var key in entry) {
      if (ENTRY.test(key)) return true;
      if (WRAP[key] && entry[key]) {
        var inner = entry[key][WRAP[key]];
        if (Array.isArray(inner)) return inner.length > 0 && inner.every(isAd);
        return isAd(inner);
      }
    }
    var reel = entry.command && entry.command.reelWatchEndpoint;
    return !!(reel && reel.adClientParams && reel.adClientParams.isAd);
  }

  function clean(root) {
    if (!root || typeof root !== 'object') return root;
    var stack = [root];
    while (stack.length) {
      var o = stack.pop();
      if (Array.isArray(o)) {
        for (var i = o.length - 1; i >= 0; i--) {
          if (isAd(o[i])) { o.splice(i, 1); stats.cut++; }
          else if (o[i] && typeof o[i] === 'object') stack.push(o[i]);
        }
      } else {
        for (var key in o) {
          if (FIELDS[key]) { delete o[key]; stats.cut++; }
          else if (o[key] && typeof o[key] === 'object') stack.push(o[key]);
        }
      }
    }
    return root;
  }

  function tidy(value) { try { return clean(value); } catch (e) { return value; } }

  JSON.parse = new Proxy(JSON.parse, {
    apply: function (parse, self, args) {
      var value = Reflect.apply(parse, self, args);
      return typeof args[0] === 'string' && value && typeof value === 'object' && HINT.test(args[0]) ? tidy(value) : value;
    }
  });

  Response.prototype.json = new Proxy(Response.prototype.json, {
    apply: function (json, self, args) { return Reflect.apply(json, self, args).then(tidy); }
  });

  var response = Object.getOwnPropertyDescriptor(XMLHttpRequest.prototype, 'response');
  if (response && response.get) {
    Object.defineProperty(XMLHttpRequest.prototype, 'response', {
      configurable: true, enumerable: true,
      get: function () {
        var value = response.get.call(this);
        return this.responseType === 'json' ? tidy(value) : value;
      }
    });
  }

  // The first video's data is written into the page itself.
  ['ytInitialPlayerResponse', 'ytInitialData', 'ytInitialReelWatchSequenceResponse'].forEach(function (name) {
    var value = tidy(window[name]);
    try {
      Object.defineProperty(window, name, {
        configurable: true, enumerable: true,
        get: function () { return value; },
        set: function (v) { value = tidy(v); }
      });
    } catch (e) {}
  });

  // If an ad still starts, jump to its end.
  var quiet = null;
  function skip() {
    var player = document.querySelector('.html5-video-player.ad-showing, .html5-video-player.ad-interrupting');
    var video = player && player.querySelector('video');
    if (!video) {
      if (quiet) { quiet.video.muted = quiet.muted; quiet = null; }
      return setTimeout(skip, 400);
    }
    if (!quiet) { quiet = { video: video, muted: video.muted }; stats.skipped++; }
    video.muted = true;
    if (isFinite(video.duration) && video.duration > 0 && video.duration < 1200 && video.currentTime < video.duration - 0.2) video.currentTime = video.duration;
    var button = player.querySelector('.ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button, .ytp-ad-skip-button-container button');
    if (button) button.click();
    setTimeout(skip, 80);
  }
  setTimeout(skip, 400);
})();
