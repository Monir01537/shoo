#!/usr/bin/env bash
# Runs inside the emulator job. See .github/workflows/build.yml
set -uo pipefail
adb logcat -G 8M
command -v convert >/dev/null || sudo apt-get install -y -qq imagemagick >/dev/null
adb shell rm -rf /data/local/tmp/shots
# The emulator's own apps are slow at first, and their messages would cover Shoo.
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
sleep 20
echo "Android $(adb shell getprop ro.build.version.release)"
adb shell dumpsys package com.google.android.webview com.android.webview | grep -m2 -E 'versionName'

pictures() {
  rm -rf screenshots && mkdir -p screenshots
  adb pull /data/local/tmp/shots screenshots >/dev/null 2>&1 || true
  find screenshots -name '*.png' | while read -r f; do convert "$f" -resize 440x -quality 74 "${f%.png}.jpg" && rm "$f"; done
  find screenshots -name '*.jpg' | sort | while read -r f; do
    echo "PICTURE-START $(basename "$f")"; base64 -w 2000 "$f"; echo "PICTURE-END"
  done
}

bad=0
./gradlew connectedDebugAndroidTest --stacktrace || bad=1
adb logcat -d -v time | grep -E ' (I|W|E)/(Shoo|ShooTest)' | cut -c1-500 | tail -120
[ $bad = 0 ] || adb logcat -d -t 5000 | grep -E 'AndroidRuntime|TestRunner' | cut -c1-300 | tail -100
pictures

echo "== Names in the real YouTube app on this emulator (only a report)"
yt=$(adb shell pm path com.google.android.youtube 2>/dev/null | head -1 | tr -d '\r' | sed 's/package://')
if [ -n "$yt" ]; then
  adb shell dumpsys package com.google.android.youtube | grep -m1 versionName
  adb pull "$yt" yt.apk >/dev/null 2>&1 && "$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1)/aapt2" dump resources yt.apk 2>/dev/null | grep -oE 'id/(modern_)?(skip_ad|ad_progress|ad_countdown)[a-z_]*' | sort -u | tr '\n' ' '; echo
  rm -f yt.apk
else echo "not installed"; fi

echo "== The real APK: whole-phone shield"
adb uninstall app.shoo >/dev/null 2>&1; adb uninstall app.shoo.test >/dev/null 2>&1
adb install apk/Shoo.apk || exit 1
adb shell appops set app.shoo ACTIVATE_VPN allow
adb logcat -c
adb shell am start -W -n app.shoo/.HomeActivity
sleep 6
name() { adb shell "ping -c 1 -W 3 $1" 2>&1 | head -1 | tr -d '\r'; }
echo "before: $(name googleads.g.doubleclick.net)"
adb shell input swipe 500 1500 500 500 300; sleep 2 # The shield can be below the edge of the screen.
spot=''
for try in 1 2 3; do
  adb shell uiautomator dump /sdcard/u.xml >/dev/null
  spot=$(adb shell cat /sdcard/u.xml | grep -o 'content-desc="Phone shield"[^>]*bounds="[^"]*"' | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr '][,' '   ')
  [ -n "$spot" ] && break; sleep 4
done
[ -n "$spot" ] || { echo 'SOMETHING FAILED: no shield switch on the screen'; exit 1; }
set -- $spot
adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
sleep 5
adb shell dumpsys connectivity | grep -m1 -oE 'VPN.*app.shoo|type: VPN[^,]*' || true
check() { # name, expected
  r=$(name "$1"); echo "$1: $r"
  if [ "$2" = blocked ]; then echo "$r" | grep -qE '\((0\.0\.0\.0|127\.0\.0\.1)\)|unknown host|Network is unreachable|Invalid' || bad=1
  else echo "$r" | grep -qE '\([1-9][0-9.]+\)' && ! echo "$r" | grep -q '(0.0.0.0)' || bad=1; fi
}
check googleads.g.doubleclick.net blocked
check an.facebook.com blocked
check unityads.unity3d.com blocked
check example.com works
check www.youtube.com works
check www.wikipedia.org works
for i in $(seq 1 25); do adb shell "ping -c 1 -W 1 host$i.example.org >/dev/null 2>&1" & done; wait
check github.com works
adb shell dumpsys meminfo app.shoo | grep -m1 -E 'TOTAL( PSS)?:?'
adb shell am start -W -n app.shoo/.HomeActivity >/dev/null; sleep 2
echo "== Shield again after turning it off"
adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); sleep 3
r=$(name googleads.g.doubleclick.net); echo "off: $r"; echo "$r" | grep -q '(0.0.0.0)' && bad=1
adb shell am start -W -a android.intent.action.VIEW -d "https://example.com/" -n app.shoo/.BrowserActivity; sleep 8
adb logcat -d | grep -E ' (Shoo) *:|FATAL|E AndroidRuntime' | cut -c1-400 | tail -60
adb logcat -d | grep -q 'FATAL EXCEPTION' && bad=1
adb logcat -d | grep -q 'lists ready' || bad=1
echo "== The real APK: skipper starts"
adb shell settings put secure enabled_accessibility_services app.shoo/app.shoo.SkipService
adb shell settings put secure accessibility_enabled 1; sleep 5
adb logcat -d | grep -E ' Shoo *: skipper on' || bad=1
adb shell dumpsys accessibility | grep -oE 'packageNames: \[[^]]*\]' | head -2
adb shell am start -n com.google.android.youtube/.HomeActivity >/dev/null 2>&1; sleep 12
adb logcat -d | grep -E ' Shoo *:' | tail -3 | cut -c1-200
adb logcat -d | grep -q 'FATAL EXCEPTION' && { adb logcat -d | grep -A6 'FATAL EXCEPTION' | cut -c1-200 | head -20; adb logcat -d | grep -A2 'FATAL EXCEPTION' | grep -q 'app.shoo' && bad=1; }
[ $bad = 0 ] && echo "ALL GOOD" || echo "SOMETHING FAILED"
exit $bad
