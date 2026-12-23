// Tests the page scripts in Chromium against pages built like the real ones. No internet needed.
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const A = path.join(__dirname, '../app/src/main/assets/');
const read = f => fs.readFileSync(A + f, 'utf8');
let bad = 0;
const check = (name, ok, more) => { if (!ok) bad++; console.log((ok ? 'pass ' : 'FAIL ') + name + (ok ? '' : '  ' + JSON.stringify(more))); };

(async () => {
  const browser = await chromium.launch();
  const open = async (url, html, scripts, extra = {}) => {
    const ctx = await browser.newContext({ viewport: { width: 400, height: 800 } });
    const page = await ctx.newPage();
    page.errors = [];
    page.on('pageerror', e => page.errors.push(String(e)));
    for (const s of scripts) await page.addInitScript(s);
    await page.route('**/*', r => {
      const u = r.request().url();
      for (const k in extra) if (u.includes(k)) return r.fulfill(extra[k]);
      return u === url ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: html, headers: extra.headers || {} }) : r.fulfill({ status: 404, body: '' });
    });
    await page.goto(url);
    return page;
  };

  // --- YouTube
  const ads = { adPlacements: [{ adPlacementRenderer: {} }], playerAds: [{}], adSlots: [{ adSlotRenderer: {} }], adBreakHeartbeatParams: 'x' };
  const player = { videoDetails: { videoId: 'v1', title: 'Real' }, streamingData: { formats: [{ url: 'u' }] }, ...ads };
  const json = o => ({ contentType: 'application/json', body: JSON.stringify(o) });
  const feed = { contents: { richGridRenderer: { contents: [
    { richItemRenderer: { content: { videoRenderer: { videoId: 'a' } } } },
    { richItemRenderer: { content: { adSlotRenderer: { x: 1 } } } },
    { itemSectionRenderer: { contents: [{ adSlotRenderer: {} }] } },
    { itemSectionRenderer: { contents: [{ videoRenderer: { videoId: 'b' } }, { promotedSparklesWebRenderer: {} }] } }] } } };
  let p = await open('https://m.youtube.com/watch?v=v1', `<!doctype html><div class="html5-video-player" id="movie_player"><video id="v"></video><button class="ytp-skip-ad-button" onclick="window.clicked=(window.clicked||0)+1"></button></div>
    <script>var ytInitialPlayerResponse = ${JSON.stringify(player)};var ytInitialData = JSON.parse(${JSON.stringify(JSON.stringify(feed))});</script>`,
    [read('youtube.js')], { '/youtubei/v1/player': json({ playerResponse: player }), '/youtubei/v1/reel': json({ entries: [{ command: { reelWatchEndpoint: { videoId: 'r1' } } }, { command: { reelWatchEndpoint: { videoId: 'ad', adClientParams: { isAd: true } } } }] }) });
  let r = await p.evaluate(() => ({ p: ytInitialPlayerResponse, d: ytInitialData }));
  check('YouTube: first video has no ads', !Object.keys(r.p).some(k => /^ad|playerAds/.test(k)) && r.p.streamingData.formats.length === 1 && r.p.videoDetails.videoId === 'v1', r.p);
  const left = r.d.contents.richGridRenderer.contents;
  check('YouTube: home feed keeps videos and drops ads', left.length === 2 && left[1].itemSectionRenderer.contents.length === 1, left);
  r = await p.evaluate(async () => {
    const a = await (await fetch('/youtubei/v1/player')).json();
    const b = JSON.parse(await (await fetch('/youtubei/v1/player')).text());
    const xhr = type => new Promise(ok => { const x = new XMLHttpRequest(); x.open('GET', '/youtubei/v1/player'); x.responseType = type; x.onload = () => ok(type ? x.response : JSON.parse(x.responseText)); x.send(); });
    return { a, b, c: await xhr('json'), d: await xhr(''), reel: await (await fetch('/youtubei/v1/reel')).json(), native: Function.prototype.toString.call(JSON.parse) };
  });
  check('YouTube: next videos have no ads (4 ways of loading)', ['a', 'b', 'c', 'd'].every(k => r[k].playerResponse.videoDetails.videoId === 'v1' && !('adPlacements' in r[k].playerResponse) && !('adSlots' in r[k].playerResponse) && !('playerAds' in r[k].playerResponse)), r);
  check('YouTube: ad Shorts are dropped', r.reel.entries.length === 1, r.reel);
  r = await p.evaluate(() => { const o = JSON.parse('{"title":"my \\"adSlots\\" song","list":[1,null,"x"],"ok":true}'); return o; });
  check('YouTube: ordinary data is untouched', r.list.length === 3 && r.list[1] === null && r.ok === true, r);
  r = await p.evaluate(async () => {
    const v = document.getElementById('v'), pl = document.getElementById('movie_player');
    let now = 0; v.muted = false;
    Object.defineProperty(v, 'duration', { get: () => 15 });
    Object.defineProperty(v, 'currentTime', { get: () => now, set: x => { now = x; } });
    pl.classList.add('ad-showing');
    await new Promise(k => setTimeout(k, 700));
    const during = { now, muted: v.muted, clicked: window.clicked };
    pl.classList.remove('ad-showing'); now = 3;
    await new Promise(k => setTimeout(k, 700));
    return { during, after: { now, muted: v.muted } };
  });
  check('YouTube: an ad that still starts is muted and skipped', r.during.now === 15 && r.during.muted && r.during.clicked > 0, r);
  check('YouTube: sound comes back and the real video is not skipped', r.after.now === 3 && !r.after.muted, r);
  check('YouTube: no script errors', p.errors.length === 0, p.errors);

  // --- Facebook
  const post = (id, sub, body) => `<div data-tracking-duration-id="${id}" id="p${id}"><div data-focusable="true"><div data-mcomponent="TextArea"><div class="native-text"><span>Shop ${id}</span></div></div><div data-mcomponent="TextArea"><div class="native-text"><span>${sub}</span></div></div></div><div>${body}</div></div>`;
  p = await open('https://m.facebook.com/', `<!doctype html><div data-type="vscroller" id="feed">${post(1, '2h · 󰞋', 'hello')}${post(2, 'Sponsored · 󰞋', '<video autoplay></video>')}${post(3, '\u200eস্পনসর্ড\u200e', 'buy')}${post(4, 'Yesterday', 'This talk was sponsored by a friend')}${post(5, '5m', 'Sponsored content is a type of advertising')}</div>
    <div data-status-bar-color="1"><div data-mcomponent="MContainer"><div data-mcomponent="MContainer" id="w1"><div data-mcomponent="TextArea"><div class="native-text"><span>Sponsored</span></div></div></div><div data-mcomponent="MContainer" id="w2"><span>3 days ago</span></div></div></div>
    <div class="vertically-snappable" id="r1"><video></video><span>Sponsored</span></div><div class="vertically-snappable" id="r2"><video></video><span>Friend</span></div>`, [read('facebook.js')]);
  const shown = ids => p.evaluate(ids => Object.fromEntries(ids.map(i => { const e = document.getElementById(i), s = getComputedStyle(e); return [i, s.display !== 'none' && s.visibility !== 'hidden']; })), ids);
  await p.waitForTimeout(200);
  r = await shown(['p1', 'p2', 'p3', 'p4', 'p5', 'w1', 'w2', 'r1', 'r2']);
  check('Facebook: sponsored posts, videos and reels are hidden', !r.p2 && !r.p3 && !r.w1 && !r.r1, r);
  check('Facebook: normal posts stay', r.p1 && r.p4 && r.p5 && r.w2 && r.r2, r);
  await p.evaluate(h => document.getElementById('feed').insertAdjacentHTML('beforeend', h), post(6, 'Sponsored', 'late ad') + post(7, '1m', 'late post'));
  await p.waitForTimeout(150);
  r = await shown(['p6', 'p7']);
  check('Facebook: ads that load while scrolling are hidden', !r.p6 && r.p7, r);
  await p.evaluate(() => { document.querySelectorAll('#p2 span')[1].textContent = '3h'; document.querySelectorAll('#p1 span')[1].firstChild.data = 'Sponsored'; });
  await p.waitForTimeout(150);
  r = await shown(['p1', 'p2']);
  check('Facebook: reused boxes are judged again', r.p2 && !r.p1, r);
  r = await p.evaluate(() => JSON.parse('{"data":{"edges":[{"node":{"id":1,"sponsored_data":null}},{"node":{"id":2,"sponsored_data":{"ad_id":"9"}}}]}}'));
  check('Facebook: desktop data loses its ads', r.data.edges.length === 1 && r.data.edges[0].node.id === 1, r);
  check('Facebook: no script errors', p.errors.length === 0, p.errors);

  // --- Hiding on any page, with a strict security policy
  const bridge = `window.testName={css:u=>'.site-ad{display:none!important}\\n:not-a-real(x){display:none!important}\\n',general:u=>true,names:(u,l)=>{window.__asked=(window.__asked||0)+1;return l.split('\\n').filter(n=>['.ad-box','#top_ad','.late-ad'].includes(n)).map(n=>n+'{display:none!important}\\n').join('')}};`;
  p = await open('https://news.site/', `<!doctype html><body><div class="site-ad" id="a">x</div><div class="ad-box big" id="b">x</div><div id="top_ad">x</div><p id="t">text</p></body>`,
    [bridge, read('guard.js').replace(/BRIDGE/g, 'testName')], { headers: { 'content-security-policy': "style-src 'none'; script-src 'none'" } });
  await p.waitForTimeout(250);
  const vis = ids => p.evaluate(ids => ids.map(i => document.getElementById(i).offsetHeight > 0), ids);
  r = await vis(['a', 'b', 'top_ad', 't']);
  check('Any page: ad boxes hidden, text stays, even under a strict policy', r.join() === 'false,false,false,true', r);
  await p.evaluate(() => { const d = document.createElement('div'); d.innerHTML = '<div class="late-ad" id="l">x</div>'; document.body.append(d); document.adoptedStyleSheets = []; });
  await p.waitForTimeout(250);
  r = await vis(['l', 'a', 't']);
  check('Any page: late ads hidden, and hiding survives a page reset', r.join() === 'false,false,true', r);
  check('Any page: the bridge is not visible to the page', await p.evaluate(() => typeof window.testName) === 'undefined');

  // --- Stand-ins
  p = await open('https://video.site/', `<!doctype html><script>window.googletag={cmd:[function(){window.ran=googletag.defineSlot('/1/a',[1,1],'x').addService(googletag.pubads()).setTargeting('a','b')&&true;googletag.pubads().enableSingleRequest();googletag.enableServices()}]}</script><script src="/gpt.js"></script><script src="/ima.js"></script><script src="/ads.js"></script>
    <script>(adsbygoogle=window.adsbygoogle||[]).push({});var c=new google.ima.AdDisplayContainer(document.body);c.initialize();var l=new google.ima.AdsLoader(c);l.addEventListener(google.ima.AdErrorEvent.Type.AD_ERROR,function(e){window.content='started '+e.getError().getErrorCode()});l.getSettings().setLocale('en');var q=new google.ima.AdsRequest();q.adTagUrl='x';l.requestAds(q)</script>`, [],
    { '/gpt.js': { contentType: 'text/javascript', body: read('stand/gpt.js') }, '/ima.js': { contentType: 'text/javascript', body: read('stand/ima.js') }, '/ads.js': { contentType: 'text/javascript', body: read('stand/ads.js') } });
  await p.waitForTimeout(100);
  r = await p.evaluate(() => ({ ran: window.ran, content: window.content }));
  check('Video sites: the real video starts when the ad player is blocked', r.ran === true && r.content === 'started 303', r);
  check('Video sites: no script errors', p.errors.length === 0, p.errors);

  await browser.close();
  console.log(bad ? bad + ' failed' : 'all passed');
  process.exit(bad ? 1 : 0);
})();
