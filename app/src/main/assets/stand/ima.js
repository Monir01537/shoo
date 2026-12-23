// Stand-in for Google's video ad player. It answers "no ad available", and the site's player starts the real video.
(function () {
  'use strict';
  if (window.google && window.google.ima && window.google.ima.VERSION) return;
  var AD_ERROR = { AD_ERROR: 'adError' };
  function Target() { this.on = {}; }
  Target.prototype.addEventListener = function (types, fn, x, scope) {
    var me = this;
    [].concat(types).forEach(function (t) { (me.on[t] = me.on[t] || []).push(scope ? fn.bind(scope) : fn); });
  };
  Target.prototype.removeEventListener = function (t) { delete this.on[t]; };
  Target.prototype.fire = function (t, e) { (this.on[t] || []).slice().forEach(function (fn) { try { fn(e); } catch (x) { console.error(x); } }); };
  function plain(methods) {
    function C() {}
    methods.split(' ').forEach(function (m) { C.prototype[m] = function () {}; });
    return C;
  }
  function AdError(text) { this.text = text; }
  AdError.prototype = {
    getErrorCode: function () { return 303; }, getVastErrorCode: function () { return 303; }, getInnerError: function () { return null; },
    getMessage: function () { return this.text; }, getType: function () { return 'adLoadError'; }, toString: function () { return 'AdError 303: ' + this.text; }
  };
  AdError.ErrorCode = {}; AdError.Type = {};
  function AdErrorEvent(error, context) { this.error = error; this.context = context; this.type = 'adError'; }
  AdErrorEvent.prototype = { getError: function () { return this.error; }, getUserRequestContext: function () { return this.context || {}; } };
  AdErrorEvent.Type = AD_ERROR;
  function AdsLoader() { Target.call(this); this.settings = new Settings(); }
  AdsLoader.prototype = Object.create(Target.prototype);
  AdsLoader.prototype.requestAds = function (request, context) {
    var me = this;
    setTimeout(function () { me.fire('adError', new AdErrorEvent(new AdError('No ads'), context)); }, 0);
  };
  AdsLoader.prototype.contentComplete = AdsLoader.prototype.destroy = function () {};
  AdsLoader.prototype.getSettings = function () { return this.settings; };
  var Settings = plain('setAutoPlayAdBreaks setCompanionBackfill setCookiesEnabled setDisableCustomPlaybackForIOS10Plus setFeatureFlags setIosWebviewAdSupport setLocale setNumRedirects setPlayerType setPlayerVersion setPpid setSessionId setVpaidMode setVpaidAllowed setUniqueAds setDisableFlashAds');
  Settings.CompanionBackfillMode = { ALWAYS: 'always', ON_MASTER_AD: 'on_master_ad' };
  Settings.VpaidMode = { DISABLED: 0, ENABLED: 1, INSECURE: 2 };
  function events(names) { var o = {}; names.split(' ').forEach(function (n) { o[n] = n.toLowerCase().replace(/_(.)/g, function (_, c) { return c.toUpperCase(); }); }); return o; }
  function AdEvent() {}
  AdEvent.Type = events('AD_BREAK_READY AD_BUFFERING AD_CAN_PLAY AD_METADATA AD_PROGRESS ALL_ADS_COMPLETED CLICK COMPLETE CONTENT_PAUSE_REQUESTED CONTENT_RESUME_REQUESTED DURATION_CHANGE EXPANDED_CHANGED FIRST_QUARTILE IMPRESSION INTERACTION LINEAR_CHANGED LOADED LOG MIDPOINT PAUSED RESUMED SKIPPABLE_STATE_CHANGED SKIPPED STARTED THIRD_QUARTILE USER_CLOSE VIDEO_CLICKED VIDEO_ICON_CLICKED VIEWABLE_IMPRESSION VOLUME_CHANGED VOLUME_MUTED');
  function LoadedEvent() {}
  LoadedEvent.Type = { ADS_MANAGER_LOADED: 'adsManagerLoaded' };
  function CustomLoaded() {}
  CustomLoaded.Type = { CUSTOM_CONTENT_LOADED: 'deprecated-event' };
  var google = window.google = window.google || {};
  google.ima = {
    VERSION: '3.0.0', settings: new Settings(), ImaSdkSettings: Settings,
    AdDisplayContainer: plain('initialize destroy'), AdsLoader: AdsLoader, AdsRequest: plain('setAdWillAutoPlay setAdWillPlayMuted setContinuousPlayback'),
    AdsRenderingSettings: plain('x'), AdError: AdError, AdErrorEvent: AdErrorEvent, AdEvent: AdEvent, AdsManagerLoadedEvent: LoadedEvent, CustomContentLoadedEvent: CustomLoaded,
    CompanionAdSelectionSettings: (function () { var C = plain('x'); C.CreativeType = {}; C.ResourceType = {}; C.SizeCriteria = {}; return C; })(),
    UiElements: { AD_ATTRIBUTION: 'adAttribution', COUNTDOWN: 'countdown' }, UniversalAdIdInfo: plain('getAdIdRegistry getAdIdValue'),
    ViewMode: { FULLSCREEN: 'fullscreen', NORMAL: 'normal' }, OmidAccessMode: {}, OmidVerificationVendor: {}, secureSignals: { push: function () {}, clearAllCache: function () {} }
  };
})();
