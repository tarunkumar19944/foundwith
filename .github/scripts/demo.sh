#!/usr/bin/env bash
# Records the video for Google Play's call log review (23 Dec 2026) on one emulator: a fresh install with
# nothing allowed, the two Allow cards, Android's own questions, what the call log is for, and the card
# while the phone rings. In parts, because a screen recording stops at 3 minutes. Also takes the real
# screens the store pictures are made of. AllowTest z1 and z2 do the tapping and log where and when.
set -u
PKG=com.foundinn.paladres
RUN=com.foundinn.paladres.test/androidx.test.runner.AndroidJUnitRunner
OUT=demo-out; mkdir -p "$OUT"
APK=android/app/build/outputs/apk/full/debug/app-full-debug.apk
TEST=android/app/build/outputs/apk/androidTest/full/debug/app-full-debug-androidTest.apk

adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell cmd uimode night no >/dev/null
# India's time, as the call times in WhoHas: without auto_time_zone off, Android put UTC back in one run.
adb shell settings put global auto_time_zone 0
adb shell cmd alarm set-timezone Asia/Kolkata >/dev/null 2>&1
# A tidy status bar: no icons of the emulator's own notifications.
adb shell settings put global sysui_demo_allowed 1
bar() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
bar enter; bar notifications -e visible false; bar battery -e level 90 -e plugged false
clock() { bar clock -e hhmm "$(TZ=Asia/Kolkata date +%H%M)"; }

contact() {   # name, number
  adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
  local raw; raw=$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id | tail -1 | sed 's/.*_id=\([0-9]*\).*/\1/' | tr -d '\r')
  adb shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw --bind mimetype:s:vnd.android.cursor.item/name --bind 'data1:s:$1'"
  adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw \
    --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:"$2"
}
call() {   # number, type (1 received, 2 dialled, 3 missed), minutes ago, seconds long
  adb shell content insert --uri content://call_log/calls --bind number:s:"$1" --bind type:i:"$2" \
    --bind date:l:$(( $(date +%s) * 1000 - $3 * 60000 )) --bind duration:i:"$4" --bind new:i:0
}
python3 .github/scripts/demo.py "$LIVE_JSON" prep || exit 1
contact "Kiran Sir" +919000000003
contact "Meena" +919000000004
contact "Raju Plumber" +919000000067
call +919000000067 2 190 42
call +919000000072 1 96 65
call +919000000066 3 18 0

# Without -g: nothing is allowed, like a phone that just got WhoHas from the Play Store.
adb install "$APK" >/dev/null && adb install "$TEST" >/dev/null || exit 1
adb logcat -c

record() { adb shell screenrecord --time-limit 175 --bit-rate 8000000 "/sdcard/$1.mp4" & REC=$!; sleep 1.5; echo "$1 started $(adb shell date +%s.%N | tr -d '\r')" >> "$OUT/marks.txt"; }
stop() { adb shell pkill -INT screenrecord; wait $REC 2>/dev/null; sleep 2; adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" >/dev/null || echo "::warning::no $1"; }
step() {
  adb shell am instrument -w -e class "app.foundwith.AllowTest#$1" -e fwAllow 1 -e fwDemo 1 -e fwCode "$FW_CODE" -e fwNumber 9000000009 "$RUN" | tee -a "$OUT/steps.log"
}
failed() { grep -q "FAILURES" "$OUT/steps.log"; }
clock; record part-1; step z1_demoSignIn; stop part-1
failed || { clock; record part-2; step z2_demoAllow; stop part-2; }
adb pull /sdcard/Android/data/$PKG/files/screens "$OUT/screens" >/dev/null 2>&1
if failed; then
  python3 .github/scripts/demo.py "$LIVE_JSON" clean; echo "::error::a demo step failed"; exit 1
fi

# The card while the phone rings: WhoHas is the caller ID app and may show over other apps.
adb shell cmd role add-role-holder android.app.role.CALL_SCREENING $PKG
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell pm grant $PKG android.permission.READ_PHONE_STATE
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
adb shell input keyevent KEYCODE_HOME; sleep 2
snap() { adb exec-out screencap -p > "$OUT/$1.png"; }
clock; record part-3
adb emu gsm call 9000000068; sleep 9; snap ring-1-unknown; adb emu gsm cancel 9000000068; sleep 5; snap ring-2-after; sleep 5
adb emu gsm call 9000000005; sleep 9; snap ring-3-named; adb emu gsm cancel 9000000005; sleep 5; snap ring-4-after; sleep 5
adb shell cmd statusbar expand-notifications; sleep 4; snap ring-5-panel; adb shell cmd statusbar collapse; sleep 2
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7; snap ring-6-calls
stop part-3

adb logcat -d -v epoch -s FoundWithDemo FoundWithRing FoundWithAfterCall | tr -d '\r' >> "$OUT/marks.txt"
python3 .github/scripts/demo.py "$LIVE_JSON" clean
ls -l "$OUT"
