#!/usr/bin/env bash
# Caller ID test on an emulator (29 Nov 2026): signs in, makes WhoHas the caller ID app, then rings
# the phone for real with `adb emu gsm call` while CallerIdTest checks the card. The two take turns
# through files in the app's files folder (see CallerIdTest).
set -u
PKG=app.whohas
RUN=app.whohas.test/androidx.test.runner.AndroidJUnitRunner
OUT=caller-id-out; mkdir -p "$OUT"
APK=android/app/build/outputs/apk/full/debug/app-full-debug.apk
TEST=android/app/build/outputs/apk/androidTest/full/debug/app-full-debug-androidTest.apk

adb install -r -g "$APK" && adb install -r -g "$TEST" || exit 1
adb logcat -c

journey() {
  adb shell am instrument -w -e class "app.foundwith.PhoneJourneyTest#$1" \
    -e fwCode "$FW_CODE" -e fwNumber 9000000010 "$RUN" | tee -a "$OUT/sign-in.log"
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
adb shell cmd role add-role-holder android.app.role.CALL_SCREENING $PKG
echo "Caller ID app: $(adb shell cmd role get-role-holders android.app.role.CALL_SCREENING)"

adb shell am instrument -w -e class app.foundwith.CallerIdTest "$RUN" > "$OUT/caller-id.log" 2>&1 &
TEST_PID=$!

has() { adb shell run-as $PKG ls "files/$1" >/dev/null 2>&1; }
wait_for() { local f=$1 secs=$2; for _ in $(seq 1 "$secs"); do has "$f" && return 0; sleep 1; done; return 1; }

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
ring a 9000000077 cancel
ring b 9000000009 cancel
ring c 9000000077 answer
ring d 9000000077 cancel
ring e 9000000077 cancel

wait $TEST_PID
cat "$OUT/caller-id.log"
for f in $(adb shell run-as $PKG ls files/ring-screens 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as $PKG cat "files/ring-screens/$f" > "$OUT/$f"
done
adb logcat -d -s FoundWithRing FoundWithCallerIdTest FoundWithAfterCall > "$OUT/logcat.txt"
grep -E "FoundWithCallerIdTest|FoundWithRing" "$OUT/logcat.txt" | tail -20
grep -q "^OK (5 tests)" "$OUT/caller-id.log" || { echo "::error::caller ID test failed"; exit 1; }
