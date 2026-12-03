#!/usr/bin/env bash
# Today's seven features on an emulator (Y, 30 Nov 2026: "Check all 7 features"). Signs in with
# PhoneJourneyTest, runs FeaturesTest one step at a time, and makes the server-side changes in
# between (features.py). Results: features-out/features.txt ("check ...: ok|FAIL") and pictures.
set -u
PKG=app.whohas
RUN=app.whohas.test/androidx.test.runner.AndroidJUnitRunner
OUT=features-out; mkdir -p "$OUT"
APK=android/app/build/outputs/apk/full/debug/app-full-debug.apk
TEST=android/app/build/outputs/apk/androidTest/full/debug/app-full-debug-androidTest.apk
PY="python3 .github/scripts/features.py $LIVE_JSON"

adb install -r -g "$APK" && adb install -r -g "$TEST" || exit 1
adb logcat -c
# The slow emulator's "Pixel Launcher isn't responding" box covered the sign-in (30 Nov 2026): hide such boxes.
adb shell settings put global hide_error_dialogs 1
adb shell settings put global anr_show_background 0

contact() {   # name, number
  adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
  local raw; raw=$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id | tail -1 | sed 's/.*_id=\([0-9]*\).*/\1/' | tr -d '\r')
  adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw \
    --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:"$1"
  adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$raw \
    --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:"$2"
}

# Bala joins first (he must have joined minutes before the join-time check), with 75 saved.
BALA_AT=$($PY prep | tail -1); echo "Bala joined at $BALA_AT"
# A brand-new account for this phone.
echo "delete 09: $($PY delete09)"
contact FWTest75 +919000000075
contact FWBadge67 +919000000067
adb shell content insert --uri content://call_log/calls --bind number:s:+919000000066 --bind type:i:1 \
  --bind date:l:$(( $(date +%s) * 1000 - 600000 )) --bind duration:i:30 --bind new:i:0
# For the everything-else steps (3 Dec 2026): a contact nobody has yet (Bala saves it later, for a
# notification), and three missed calls in a row from one number (one row in Call log).
contact FWNote63 +919000000063
for ago in 1800 1740 1680; do
  adb shell content insert --uri content://call_log/calls --bind number:s:+919000000064 --bind type:i:3 \
    --bind date:l:$(( $(date +%s) * 1000 - ago * 1000 )) --bind duration:i:0 --bind new:i:0
done

journey() {
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1
  adb shell am instrument -w -e class "app.foundwith.PhoneJourneyTest#$1" \
    -e fwCode "$FW_CODE" -e fwNumber 9000000009 "$RUN" >> "$OUT/journey.log" 2>&1
  grep -q "FAILURES" "$OUT/journey.log" && { echo "::warning::journey $1 failed"; tail -20 "$OUT/journey.log"; }
}
feat() {
  echo "== $1"
  adb shell am instrument -w -e class "app.foundwith.FeaturesTest#$1" -e fwFeatures 1 "$RUN" >> "$OUT/features.log" 2>&1
}
real() {   # RealTapsTest: real taps only, no Compose test rule (3 Dec 2026)
  echo "== $1"
  adb shell am instrument -w -e class "app.foundwith.RealTapsTest#$1" -e fwFeatures 1 "$RUN" >> "$OUT/features.log" 2>&1
}
has() { adb shell run-as $PKG ls "files/$1" >/dev/null 2>&1; }
serve() {   # step, then the commands to run; writes the last line of their output as the answer
  local step=$1; shift
  for _ in $(seq 1 300); do has "feat-$step.ready" && break; sleep 1; done
  local answer; answer=$("$@" | tail -1)
  adb shell run-as $PKG sh -c "'echo ${answer:-1} > files/feat-$step.done'"
  echo "   served $step: ${answer:-1}"
}

if [ -n "${ONLY:-}" ]; then
  # Quick mode (3 Dec 2026): sign in, then only the steps named, e.g. ONLY="g4_settingsPages g7_notificationOpensCard".
  journey step01_signsInWithTheTestNumber
  journey step02_allowsContactsAndCalls
  for t in $ONLY; do
    case "$t" in
      r2_*) real "$t" & P=$!; serve n $PY add63; wait $P ;;
      r*) real "$t" ;;
      *) feat "$t" ;;
    esac
  done
else
journey step01_signsInWithTheTestNumber
feat f4a_beforeAllow
journey step02_allowsContactsAndCalls
feat f6_newAccountRedTotal

feat f1_badgesClearAndNoCallLogFlood & P=$!
serve c $PY change
wait $P

add_bala() { contact BalaTest +919000000003 >/dev/null; echo "$BALA_AT"; }
feat f3_joinTime & P=$!
serve e add_bala
wait $P

feat f5_signedOut & P=$!
serve f $PY delete09
wait $P

journey step01_signsInWithTheTestNumber
journey step02_allowsContactsAndCalls
feat f6b_newAgainAfterDelete
feat f7a_signOut
sleep 70
journey step01_signsInWithTheTestNumber
journey step02_allowsContactsAndCalls
feat f7b_returningNoRedTotal

# Everything else, on the same signed-in phone (3 Dec 2026).
offline() { adb shell svc wifi disable; adb shell svc data disable; sleep 3; echo 1; }
online() { adb shell svc wifi enable; adb shell svc data enable; sleep 8; echo 1; }
feat g1_contactCard
feat g2_callLogAndPressAndHold
feat g3_blockAndUnblock
feat g4_settingsPages
real r1_nameSaveThenBackArrow
feat g5_yourData
feat g6_search
real r2_notificationOpensCard & P=$!
serve n $PY add63
wait $P
feat g8_offline & P=$!
serve o offline
serve p online
wait $P
online >/dev/null
feat g10_updateAndSuspendedScreens
feat g9_deleteAccount
fi

adb pull /sdcard/Android/data/$PKG/files/screens "$OUT/screens" >/dev/null 2>&1
adb pull /sdcard/Android/data/$PKG/files/features.txt "$OUT/features.txt" >/dev/null 2>&1
adb logcat -d -s FoundWithFeatures FoundWith FoundWithOpen FoundWithNav FoundWithPush AndroidRuntime > "$OUT/logcat.txt"
$PY clean >/dev/null 2>&1
echo "---- results"; cat "$OUT/features.txt"
grep -E "Tests run|OK \(|FAILURES|AssertionError" "$OUT/features.log" | head -20
if [ ! -s "$OUT/features.txt" ] || grep -q ": FAIL" "$OUT/features.txt" || grep -q "FAILURES" "$OUT/features.log"; then
  echo "::error::some feature checks failed"; exit 1
fi
