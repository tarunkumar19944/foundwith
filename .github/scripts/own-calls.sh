#!/usr/bin/env bash
# The version for Google Play, without the call log permission (24 Dec 2026), on an emulator with real calls.
# OwnCallsTest sets it up like a person and says when to call; then this script goes on with WhoHas closed,
# without the Phone permission, and with caller ID given to nobody again.
set -u
PKG=com.foundinn.paladres
RUN=com.foundinn.paladres.test/androidx.test.runner.AndroidJUnitRunner
OUT=own-calls-out; mkdir -p "$OUT"
APK=android/app/build/outputs/apk/callerId/debug/app-callerId-debug.apk
TEST=android/app/build/outputs/apk/androidTest/callerId/debug/app-callerId-debug-androidTest.apk
note() { echo "$1" | tee -a "$OUT/checks.txt"; }
ok() { [ "${1:-0}" = 1 ] && echo ok || echo FAIL; }
snap() { adb exec-out screencap -p > "$OUT/$1.png"; }
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml 2>/dev/null; }
# Within so many seconds (reading the screen takes a few by itself).
shows() { local end=$((SECONDS+$2)); while [ $SECONDS -lt $end ]; do screen | grep -qi -- "$1" && return 0; sleep 1; done; return 1; }
# The small card over the ringing screen: a window of WhoHas's own, not its activity.
card_up() { adb shell dumpsys window windows 2>/dev/null | grep -qE "Window #.* $PKG\}"; }
card_gone() { local end=$((SECONDS+$1)); while [ $SECONDS -lt $end ]; do card_up || return 0; sleep 0.5; done; return 1; }
notes() { adb shell dumpsys notification --noredact 2>/dev/null | grep -oE "android.(title|text)=String \([^)]*\)"; }
told() { local end=$((SECONDS+$2)); while [ $SECONDS -lt $end ]; do notes | grep -q -- "$1" && return 0; sleep 0.5; done; return 1; }
logs() { adb logcat -d -s FoundWithCalls FoundWithRing FoundWithAfterCall FoundWith FoundWithQuickSync AndroidRuntime >> "$OUT/logcat.txt"; adb logcat -d -b crash >> "$OUT/crash.txt"; adb logcat -c; }
open_app() { adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; }

adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell cmd uimode night no >/dev/null
adb shell settings put global auto_time_zone 0
adb shell cmd alarm set-timezone Asia/Kolkata >/dev/null 2>&1

contact() {   # name, number
  adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
  local raw; raw=$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id | tail -1 | sed 's/.*_id=\([0-9]*\).*/\1/' | tr -d '\r')
  adb shell "content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw --bind mimetype:s:vnd.android.cursor.item/name --bind 'data1:s:$1'"
  adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw \
    --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:"$2"
}
# A phone that has just started: its contacts and call log answer only a little later (Android 11).
for i in $(seq 1 60); do
  adb shell content query --uri content://call_log/calls --projection _id 2>&1 | grep -q "Error" || break; sleep 2
done
python3 .github/scripts/demo.py "$LIVE_JSON" prep || exit 1
contact "Kiran Sir" +919000000003
contact "Meena" +919000000004
contact "Raju Plumber" +919000000067
# A call from before WhoHas was installed: this version must neither read nor show it.
adb shell content insert --uri content://call_log/calls --bind number:s:+919000000061 --bind type:i:3 \
  --bind date:l:$(( $(date +%s) * 1000 - 600000 )) --bind duration:i:0 --bind new:i:0

adb install "$APK" >/dev/null && adb install "$TEST" >/dev/null || { echo "::error::install failed"; exit 1; }
asks=$(adb shell dumpsys package $PKG | grep -c "READ_CALL_LOG")
note "check w0 the app doesn't ask for the call log at all: $(ok $([ "$asks" -eq 0 ] && echo 1))"
adb logcat -c

has() { adb shell run-as $PKG ls "files/$1" >/dev/null 2>&1; }
wait_for() { local i; for i in $(seq 1 "$2"); do has "$1" && return 0; sleep 1; done; return 1; }
done_with() { adb shell run-as $PKG sh -c "'echo 1 > files/call-$1.done'"; }
rings() { local i; for i in $(seq 1 20); do adb shell dumpsys telephony.registry | grep -q "mCallState=1" && return 0; sleep 0.5; done; return 1; }

adb shell am instrument -w -e class "app.foundwith.OwnCallsTest#a_setUpAndCalls" -e fwOwnCalls 1 -e fwCode "$FW_CODE" -e fwNumber 9000000009 \
  "$RUN" > "$OUT/test.log" 2>&1 &
TEST_PID=$!
# What is on the screen meanwhile: the test's own pictures can't be fetched on Android 11.
( for i in 20 40 60 80 100 120; do
    sleep 20; has call-missed.ready && break
    snap "setup-${i}s"; adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | head -3 >> "$OUT/setup-windows.txt"
  done ) &
if wait_for call-missed.ready 420; then
  adb emu gsm call 9000000066; rings; sleep 6; snap w-missed-ringing; adb emu gsm cancel 9000000066; sleep 3; done_with missed
  wait_for call-answered.ready 120 && { adb emu gsm call 9000000068; rings; sleep 3; adb emu gsm accept 9000000068; sleep 8; adb emu gsm cancel 9000000068; sleep 3; done_with answered; }
  wait_for call-dialled.ready 120 && { adb shell am start -a android.intent.action.CALL -d tel:9000000072 >/dev/null; sleep 9; adb shell input keyevent KEYCODE_ENDCALL; adb emu gsm cancel 9000000072 >/dev/null 2>&1; sleep 3; done_with dialled; }
  wait_for call-contact.ready 120 && { adb emu gsm call 9000000067; rings; sleep 5; adb emu gsm cancel 9000000067; sleep 3; done_with contact; }
  wait_for call-dialled-contact.ready 120 && { adb shell am start -a android.intent.action.CALL -d tel:9000000003 >/dev/null; sleep 9; adb shell input keyevent KEYCODE_ENDCALL; adb emu gsm cancel 9000000003 >/dev/null 2>&1; sleep 3; done_with dialled-contact; }
else SETUP=failed; fi
wait $TEST_PID
tail -12 "$OUT/test.log"
adb pull /sdcard/Android/data/$PKG/files/screens "$OUT/screens" 2>&1 | tail -1
# From the log: on Android 11 the test's own file can't be read from here.
adb logcat -d -s FoundWithFeatures:I | sed -n 's/.*FoundWithFeatures: //p' | tr -d '\r' | tee -a "$OUT/checks.txt"
if [ "${SETUP:-}" = failed ]; then
  logs; python3 .github/scripts/demo.py "$LIVE_JSON" clean; echo "::error::the set-up never got to the calls"; exit 1
fi

# ---- WhoHas closed: the usual case. Android wakes it for the call, nothing else runs.
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell am kill $PKG; sleep 2
note "check w1 WhoHas isn't running before the call: $(ok $([ -z "$(adb shell pidof $PKG | tr -d '\r')" ] && echo 1))"
adb emu gsm call 9000000068; rings; sleep 5; snap w1-ringing
note "check w1 while it rings, the card over the ringing screen or a note says who has the number: $(ok $( (card_up || told "Kiran Sir, Meena and 2 more" 10) && echo 1))"
adb emu gsm cancel 9000000068
note "check w1 the card goes when the call ends: $(ok $(card_gone 6 && echo 1))"
note "check w1 right after, the note says missed call: $(ok $(told "Missed call: +91 90000 00068" 20 && echo 1))"
adb shell cmd statusbar expand-notifications; sleep 2; snap w1-note; adb shell cmd statusbar collapse; sleep 1
adb shell am kill $PKG; sleep 1
open_app
note "check w1 the call is in the list: $(ok $(shows "90000 00068" 25 && echo 1))"
snap w1-list
note "check w1 the call from before WhoHas never shows: $(ok $(screen | grep -q "90000 00061" || echo 1))"

# ---- The numbers of the calls are on the server for this account only, and go when caller ID goes.
sent() { python3 - "$LIVE_JSON" <<'PY'
import json, sys
sys.path.insert(0, "tests/live"); import e2e
c = json.load(open(sys.argv[1])); p = "+919000000009"
t = e2e.firebase_sign_in(c["web_api_key"], p, c["test_numbers"][p])
print(e2e.Http(c["api_url"]).call("GET", "/v1/me/data", t)[1]["numbers"]["call_log"])
PY
}
n=$(sent); note "check w2 the server has the numbers of the calls (${n}): $(ok $([ "${n:-0}" -ge 3 ] && echo 1))"

# ---- Without Phone, WhoHas can't know how the call went: it still tells, a little later, and never says missed.
adb shell input keyevent KEYCODE_HOME; sleep 1
adb shell pm revoke $PKG android.permission.READ_PHONE_STATE; sleep 2
adb shell cmd notification cancel_all >/dev/null 2>&1; logs
open_app; sleep 6; adb shell input keyevent KEYCODE_HOME; sleep 1
adb emu gsm call 9000000066; rings; sleep 5; snap w3-ringing; adb emu gsm cancel 9000000066
note "check w3 without Phone the card still goes when the call ends: $(ok $(card_gone 6 && echo 1))"
snap w3-ended
# On silent the sound tells nothing: the card goes after the time a phone rings (45 s).
adb shell cmd notification set_dnd priority >/dev/null 2>&1; adb shell cmd audio set-ringer-mode SILENT >/dev/null 2>&1
adb emu gsm call 9000000066; rings; sleep 5; adb emu gsm cancel 9000000066
note "check w3 on silent too, at the latest after 45 seconds: $(ok $(card_gone 50 && echo 1))"
adb shell cmd audio set-ringer-mode NORMAL >/dev/null 2>&1; adb shell cmd notification set_dnd off >/dev/null 2>&1
open_app
# "Call · 9:15 pm", never "Missed call": exactly these words at the start.
exact() { local end=$((SECONDS+$2)); while [ $SECONDS -lt $end ]; do screen | grep -q -- "text=\"$1" && return 0; sleep 2; done; return 1; }
note "check w3 without Phone the call still shows, as a plain call: $(ok $(exact "Call · " 170 && echo 1))"
snap w3-plain-call
adb shell pm grant $PKG android.permission.READ_PHONE_STATE

# ---- Caller ID taken away in Android's settings: nothing is seen any more, and the card is back.
adb shell cmd role remove-role-holder android.app.role.CALL_SCREENING $PKG; sleep 2
adb shell am force-stop $PKG; sleep 1; open_app
note "check w4 without caller ID the card is back: $(ok $(shows "Turn on caller ID" 25 && echo 1))"
snap w4-card-back
sleep 15
n=$(sent); note "check w4 and the numbers of the calls are gone from the server (${n}): $(ok $([ "${n:-9}" -eq 0 ] && echo 1))"
adb shell input keyevent KEYCODE_HOME; sleep 1; logs
adb emu gsm call 9000000068; rings; sleep 5; adb emu gsm cancel 9000000068; sleep 5
note "check w5 a call now is nothing to WhoHas: $(ok $(adb logcat -d -s FoundWithCalls FoundWithRing | grep -qE "call started|card for a call" || echo 1))"

logs
python3 .github/scripts/demo.py "$LIVE_JSON" clean
echo "---- results"; cat "$OUT/checks.txt"
if grep -q ": FAIL" "$OUT/checks.txt" || ! grep -q "^OK (1 test)" "$OUT/test.log" || grep -q "$PKG" "$OUT/crash.txt"; then
  grep -E "FAILURES|AssertionError|Error" "$OUT/test.log" | head; echo "::error::some checks failed"; exit 1
fi
