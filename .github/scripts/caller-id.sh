#!/usr/bin/env bash
# Caller ID test on an emulator (29 Nov 2026): signs in, makes WhoHas the caller ID app, then rings
# the phone for real with `adb emu gsm call` while CallerIdTest checks the card. The two take turns
# through files in the app's files folder (see CallerIdTest).
set -u
PKG=com.foundinn.paladres
RUN=com.foundinn.paladres.test/androidx.test.runner.AndroidJUnitRunner
OUT=caller-id-out; mkdir -p "$OUT"
F=${FLAVOUR:-full}          # "callerId": the version for Google Play, without the call log permission
APK=android/app/build/outputs/apk/$F/debug/app-$F-debug.apk
TEST=android/app/build/outputs/apk/androidTest/$F/debug/app-$F-debug-androidTest.apk

adb install -r -g "$APK" && adb install -r -g "$TEST" || exit 1
adb logcat -c
# The slow emulator's "Pixel Launcher isn't responding" box covered the app after sign-in (2 Dec 2026).
adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0
# Android's "Viewing full screen" hint covered the ringing screen of a locked phone (22 Dec 2026).
adb shell settings put secure immersive_mode_confirmations confirmed

# The emulator signs in as the Test Caller (+91 90000 00009), not the phones' account: the real
# phones on Test Lab use that one and would overwrite this phone's contacts mid-test (30 Nov 2026).
# The Test Caller keeps +91 90000 00077 saved, which the phone tests count on.
adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
RAW=$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id | tail -1 | sed 's/.*_id=\([0-9]*\).*/\1/' | tr -d '\r')
adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$RAW \
  --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:"FW Test 77"
adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$RAW \
  --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:+919000000077

journey() {
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
  adb shell am instrument -w -e class "app.foundwith.PhoneJourneyTest#$1" \
    -e fwCode "$FW_CODE" -e fwNumber 9000000009 "$RUN" | tee -a "$OUT/sign-in.log"
}
journey step01_signsInWithTheTestNumber
journey step02_allowsContactsAndCalls
adb pull /sdcard/Android/data/$PKG/files/screens "$OUT/journey" >/dev/null 2>&1
if grep -q "FAILURES" "$OUT/sign-in.log"; then
  echo "::error::sign-in failed"; adb exec-out screencap -p > "$OUT/sign-in-failed.png"
  adb logcat -d -b crash > "$OUT/crash.txt"; adb logcat -d -t 400 > "$OUT/logcat-tail.txt"
  head -40 "$OUT/crash.txt"; grep -iE "FATAL|AndroidRuntime|FirebaseAuth|GooglePlayServices|play services" "$OUT/logcat-tail.txt" | head -20
  exit 1
fi

adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
has() { adb shell run-as $PKG ls "files/$1" >/dev/null 2>&1; }
wait_for() { local f=$1 secs=$2; for _ in $(seq 1 "$secs"); do has "$f" && return 0; sleep 1; done; return 1; }
if [ "${ONLY_TIMING:-0}" = 1 ]; then CALLER_OK=1; else
adb shell cmd role add-role-holder android.app.role.CALL_SCREENING $PKG
echo "Caller ID app: $(adb shell cmd role get-role-holders android.app.role.CALL_SCREENING)"

# Demo video for Play's call log review (16 Dec 2026): the app's Call log tab, then the ringing
# cards and after-call notes as the test rings the phone. Screen recordings stop at 3 minutes.
if [ "${DEMO_VIDEO:-0}" = 1 ]; then
  adb shell screenrecord --time-limit 180 --bit-rate 6000000 /sdcard/demo.mp4 &
  REC_PID=$!
  sleep 1
  adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  sleep 10
  adb shell input keyevent KEYCODE_HOME
  sleep 2
fi
# Someone on WhoHas with a name, not in this phone's contacts, rings in steps d and f (22 Dec 2026).
echo "On WhoHas: $(python3 .github/scripts/timing.py "$LIVE_JSON" caller)"
adb shell am instrument -w -e class app.foundwith.CallerIdTest "$RUN" > "$OUT/caller-id.log" 2>&1 &
TEST_PID=$!


ring() {   # step, number, how it ends (cancel or answer)
  local step=$1 number=$2 end=$3
  if ! wait_for "ring-$step.ready" 240; then echo "::warning::step $step never got ready"; return; fi
  sleep 2
  echo "== $step: ringing from $number"
  adb emu gsm call "$number"
  if ! wait_for "ring-$step.seen" 120; then echo "::warning::step $step: the test didn't see the card"; fi
  if [ "$end" = answer ]; then adb emu gsm accept "$number"; sleep 6; fi
  adb emu gsm cancel "$number"
  sleep 5
}
ring a 9000000078 cancel
ring b 9000000010 cancel
ring c 9000000078 answer
ring d 9000000003 cancel
ring e 9000000078 cancel
ring f 9000000003 cancel
ring g 9000000003 cancel

wait $TEST_PID
if [ "${DEMO_VIDEO:-0}" = 1 ]; then wait $REC_PID 2>/dev/null; sleep 3; adb pull /sdcard/demo.mp4 "$OUT/demo.mp4" || echo "::warning::no demo video"; fi
cat "$OUT/caller-id.log"
for f in $(adb shell run-as $PKG ls files/ring-screens 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as $PKG cat "files/ring-screens/$f" > "$OUT/$f"
done
adb logcat -d -s FoundWithRing FoundWithCallerIdTest FoundWithAfterCall > "$OUT/logcat.txt"
grep -E "FoundWithCallerIdTest|FoundWithRing" "$OUT/logcat.txt" | tail -30
CALLER_OK=1; grep -q "^OK (7 tests)" "$OUT/caller-id.log" || CALLER_OK=0
fi

# ---- Timing (30 Nov 2026): how fast real changes on the server reach the phone. One emulator
# only: they share the phones' account, so two at once would see each other's changes.
if [ "${RUN_TIMING:-0}" != 1 ]; then
  [ "$CALLER_OK" = 1 ] || { echo "::error::caller ID test failed"; exit 1; }
  exit 0
fi
python3 .github/scripts/timing.py "$LIVE_JSON" prep >/dev/null || echo "::warning::timing prep failed"
adb shell am instrument -w -e class app.foundwith.TimingTest "$RUN" > "$OUT/timing.log" 2>&1 &
TIMING_PID=$!
change() {   # step, what Bala does
  if ! wait_for "time-$1.ready" 300; then echo "::warning::timing step $1 never got ready"; return; fi
  t0=$(python3 .github/scripts/timing.py "$LIVE_JSON" "$2")
  echo "== timing $1: $2 at $t0"
  adb shell run-as $PKG sh -c "'echo $t0 > files/time-$1.t0'"
}
change a join
change a2 second
change b remove
change c save
wait $TIMING_PID
python3 .github/scripts/timing.py "$LIVE_JSON" clean >/dev/null
cat "$OUT/timing.log" | grep -E "OK|FAIL|Assertion" | head
echo "---- timings"
adb shell run-as $PKG cat files/timing.txt | tee "$OUT/timing.txt"
# Each push: how long Google took to deliver it, and how long the phone took to fetch (2 Dec 2026).
adb logcat -d -v time -s FoundWithPush FoundWithQuickSync > "$OUT/push-log.txt"
echo "---- pushes"; cat "$OUT/push-log.txt" | tail -20
[ "$CALLER_OK" = 1 ] || { echo "::error::caller ID test failed"; exit 1; }
grep -q "^OK (3 tests)" "$OUT/timing.log" || { echo "::error::timing test failed"; exit 1; }
