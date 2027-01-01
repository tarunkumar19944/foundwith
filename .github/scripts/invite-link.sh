#!/usr/bin/env bash
# One tap on an invite link in another app: does the Play Store open by itself? Chrome gets the link as an
# intent, like from WhatsApp; our server answers with Google Play's address; Chrome hands it to the Play Store.
set -uo pipefail
mkdir -p invite-link-out
adb wait-for-device

words() {  # what the screen says
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb exec-out cat /sdcard/u.xml 2>/dev/null | grep -oE '(text|content-desc)="[^"]+"' | sort -u | head -25 | sed 's/^/    /'
}
opens() {  # name, link: yes when the Play Store comes up
  adb shell am force-stop com.android.vending; adb shell am force-stop com.android.chrome; adb shell input keyevent HOME; sleep 2
  adb logcat -c
  adb shell am start -a android.intent.action.VIEW -d "'$2'" com.android.chrome >/dev/null
  for i in $(seq 1 25); do
    top=$(adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | tr -d '\r')
    case "$top" in *com.android.vending*) sleep 3; adb exec-out screencap -p > "invite-link-out/$1.png"; echo "$1: yes, after about $((i * 2)) s"; return 0 ;; esac
    sleep 2
  done
  adb exec-out screencap -p > "invite-link-out/$1.png"
  echo "$1: no. $top"; words
  return 1
}

adb shell dumpsys package com.android.chrome | grep -m1 versionName
adb shell dumpsys package com.android.vending | grep -m1 versionName
echo "May the Play Store open its own links? (Android 12 and later ask play.google.com first)"
adb shell pm get-app-links com.android.vending 2>/dev/null | grep -E "play.google|market" | head -5
# Without Chrome's welcome pages, which a phone in use has long behind it.
adb shell 'echo "_ --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line'
adb shell am set-debug-app --persistent com.android.chrome

opens warm-up "https://whohas-app.web.app/privacy"   # Chrome's first start is slow
opens google-play-link "https://play.google.com/store/apps/details?id=com.foundinn.paladres"   # to compare
if opens invite-link "$LINK"; then ok=yes; else ok=no; fi
echo "Play Store opened by itself: $ok"
[ "$ok" = yes ] || { echo "::error::the link did not open the Play Store"; exit 1; }
