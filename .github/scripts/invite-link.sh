#!/usr/bin/env bash
# One tap on an invite link in another app: does the Play Store open by itself? Chrome gets the link as an
# intent, like from WhatsApp; our server answers with Google Play's address; Chrome hands it to the Play Store.
set -uo pipefail
mkdir -p invite-link-out
adb wait-for-device
adb shell pm list packages | grep -E "com.android.(chrome|vending)$"
# Without Chrome's welcome pages, which a phone in use has long behind it.
adb shell 'echo "_ --disable-fre --no-default-browser-check --no-first-run" > /data/local/tmp/chrome-command-line'
adb shell am set-debug-app --persistent com.android.chrome
adb logcat -c
adb shell am start -a android.intent.action.VIEW -d "$LINK" com.android.chrome
opened=no
for i in $(seq 1 45); do
  top=$(adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" | tr -d '\r')
  echo "$i: $top"
  case "$top" in *com.android.vending*|*com.google.android.finsky*) opened=yes; break ;; esac
  [ "$i" = 5 ] && adb exec-out screencap -p > invite-link-out/after-10s.png
  sleep 2
done
sleep 4
adb exec-out screencap -p > invite-link-out/end.png
adb logcat -d | grep -E "START u0" | grep -E "play.google.com|vending" | tee invite-link-out/start.txt | tail -5
echo "Play Store opened by itself: $opened"
[ "$opened" = yes ] || { echo "::error::the link did not open the Play Store"; exit 1; }
