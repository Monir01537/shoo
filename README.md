# Shoo

An ad blocker for Android 8 and newer. No account, no tracking, no root.

- **YouTube and Facebook** open inside Shoo. It removes ads from the data and pages those sites send.
- **Browser** with network blocking, element hiding and pop-up blocking, using the same lists as uBlock Origin.
- **Skipper**: an accessibility service that taps Skip and mutes the sound while an ad plays in the official YouTube app. It works on that app only.
- **Phone shield**: a local VPN that only sees name requests and answers "not found" for ad servers. Other traffic does not pass through it.

## What it cannot do

Ads inside the official YouTube and Facebook apps come from the same servers as the videos. Without changing those apps, nothing on the phone can remove them. The skipper shortens and mutes the ones in YouTube. To see none, open the link in Shoo.

YouTube and Facebook change their sites often. The scripts to adjust are `youtube.js` and `facebook.js` in `app/src/main/assets`.

## Where things are

| Part | Files |
| --- | --- |
| Filter engine and name requests, plain Java | `app/src/main/java/app/shoo/engine` |
| Browser | `BrowserActivity`, `PageGuard`, `assets/*.js` |
| Phone shield | `ShieldService`, `ShieldTile`, `StartReceiver` |
| Skipper | `SkipService`, and the names and words it looks for in `engine/AdSigns` |
| Lists | `scripts/get-lists.sh` in the build, `UpdateJob` on the phone |

`node scripts/test-pages.js` tests the page scripts in Chromium (needs Playwright). GitHub Actions builds the APK and tests it on Android 10 and 14.

## Lists

EasyList (GPL 3 or CC BY-SA 3), uBlock Origin uAssets (GPL 3), HaGeZi DNS Blocklists (GPL 3). They are downloaded during the build and are not stored here.
