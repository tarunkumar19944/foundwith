#!/usr/bin/env bash
# Today's seven features on an emulator (Y, 30 Nov 2026: "Check all 7 features"). Signs in with
# PhoneJourneyTest, runs FeaturesTest one step at a time, and makes the server-side changes in
# between (features.py). Results: features-out/features.txt ("check ...: ok|FAIL") and pictures.
set -u
PKG=com.foundinn.paladres
RUN=com.foundinn.paladres.test/androidx.test.runner.AndroidJUnitRunner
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
# For the speed and sleep steps (3 Dec 2026): two contacts Bala saves one after the other (Updates
# order), and two he saves while the phone sleeps or WhoHas is held back by Android.
contact FWOrder81 +919000000081
contact FWOrder82 +919000000082
contact FWSleep85 +919000000085
contact FWLimit86 +919000000086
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

now_ms() { python3 -c 'import time; print(int(time.time() * 1000))'; }
note() { echo "$1" >> "$OUT/script-checks.txt"; echo "   $1"; }
verdict() { if [ "$1" -ge 0 ] && [ "$1" -le "$2" ]; then echo ok; else echo FAIL; fi; }
# h2 and h3 (3 Dec 2026): a contact saved with WhoHas open, then closed, reaches the server. For h3,
# what Android's job list says before and after, and the log, go to closed-diag.txt.
jobs_now() {
  { echo "== $1 ($(date -u +%T))"
    adb shell dumpsys jobscheduler $PKG | tr -d '\r' | grep -iE "JOB #|service|constraints|trigger|changed|ready|pending|active|earliest|backoff|last run|executing|enqueue|uid" | head -80
  } >> "$OUT/closed-diag.txt" 2>&1
}
wake() { adb shell input keyevent 224; sleep 1; adb shell wm dismiss-keyguard; adb shell input keyevent 82; sleep 1; }
# How long until the phone fetched after a push (its FoundWithPush log line), ms after $1; -1 if not in $2 s.
pushed() {
  for _ in $(seq 1 $(( $2 * 2 ))); do
    line=$(adb logcat -d -v epoch -s FoundWithPush:I | tr -d '\r' | grep "refreshed in" | head -1)
    if [ -n "$line" ]; then python3 -c "print(int(float('$(echo "$line" | awk '{print $1}')') * 1000) - $1)"; return; fi
    sleep 0.5
  done
  echo -1
}
# The dot on the app icon (Y, 4 Dec 2026): WhoHas notifications in the panel from channels that make
# it (updates; calls don't), and the launcher's all-apps page as a picture.
dots() {
  # Not Android's own bundle summary (tag ranker_group): launchers don't count it.
  adb shell dumpsys notification --noredact | tr -d '\r' | grep "NotificationRecord" | grep "pkg=$PKG " \
    | grep -v "tag=ranker_group" | grep -cE "channel=(number_changes|friends_joined|level) "
}
drawer() {
  adb shell input keyevent 3; sleep 2
  adb shell input swipe 540 2150 540 600 300; sleep 3
  adb exec-out screencap -p > "$OUT/launcher-$1.png"
  adb shell input keyevent 3; sleep 1
}
dot_steps() {
  wake
  local home; home=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME \
    | tr -d '\r' | tail -1 | cut -d/ -f1)
  adb shell cmd notification allow_listener "$home/com.android.launcher3.notification.NotificationListener" >/dev/null 2>&1
  if [ "$(dots)" -eq 0 ]; then
    # Nothing in the panel yet (quick mode): one real update with WhoHas closed.
    contact FWDot88 +919000000088 >/dev/null; sleep 15
    adb shell input keyevent 3; gone
    adb logcat -c; t0=$($PY add +919000000088 Dot88 | tail -1); pushed "$t0" 60 >/dev/null; sleep 3
  fi
  local before after
  before=$(dots)
  drawer dot-1-updates-waiting
  adb shell am start -a app.foundwith.OPEN_UPDATES -n $PKG/app.foundwith.MainActivity >/dev/null 2>&1; sleep 6
  after=$(dots)
  drawer dot-2-after-opening-updates
  note "check h8 updates that came while WhoHas was closed make the dot on its icon (launcher: ${home}; ${before} in the panel): $([ "${before:-0}" -ge 1 ] && echo ok || echo FAIL)"
  note "check h8 opening Updates takes them and the dot away (${after} left): $([ "${after:-1}" -eq 0 ] && echo ok || echo FAIL)"
}

# WhoHas's process ended as Android ends a background app it needs the memory from: "am kill" leaves
# a recently used app running, which hid the closed case (3 Dec 2026), so end it outright if needed.
gone() {
  adb shell am kill $PKG; sleep 2
  local pid; pid=$(adb shell pidof $PKG | tr -d '\r')
  [ -n "$pid" ] && adb shell run-as $PKG kill -9 $pid; sleep 1
}
closed_steps() {
  adb shell am start -n $PKG/app.foundwith.MainActivity >/dev/null 2>&1; sleep 8
  t0=$(now_ms); contact FWQuick83 +919000000083 >/dev/null
  ms=$($PY holders +919000000083 "$t0" 40 | tail -1)
  note "check h2 a contact saved with WhoHas open reaches others within 10 s (${ms} ms): $(verdict "$ms" 10000)"
  # Closed as Android closes an app in the background (not Force stop, which holds all its jobs).
  adb shell input keyevent 3; sleep 2
  jobs_now "h3 before closing"
  gone
  running=$(adb shell pidof $PKG | tr -d '\r')
  adb logcat -c
  jobs_now "h3 closed (process: ${running:-none})"
  t0=$(now_ms); contact FWClosed84 +919000000084 >/dev/null
  sleep 4; jobs_now "h3 4 s after saving"
  ms=$($PY holders +919000000084 "$t0" 60 | tail -1)
  jobs_now "h3 after waiting (${ms} ms)"
  { echo "== h3 log"
    adb logcat -d -v time -s JobScheduler JobScheduler.Content ActivityManager:I WM-SystemJobService WM-WorkerWrapper \
      WM-Processor WM-SystemJobScheduler WM-ForceStopRunnable WM-Schedulers FoundWith FoundWithSync FoundWithQuickSync \
      FoundWithPush AndroidRuntime | tr -d '\r' | grep -E "whohas|WM-|FoundWith|AndroidRuntime" | head -200
  } >> "$OUT/closed-diag.txt"
  note "check h3 a contact saved with WhoHas closed reaches others within 20 s (${ms} ms; app process: ${running:-none}): $(verdict "$ms" 20000)"
}

add_bala() { contact BalaTest +919000000003 >/dev/null; echo "$BALA_AT"; }
if [ -n "${ONLY:-}" ]; then
  # Quick mode (3 Dec 2026): sign in, then only the steps named, e.g. ONLY="g4_settingsPages g7_notificationOpensCard".
  journey step01_signsInWithTheTestNumber
  journey step02_allowsContactsAndCalls
  for t in $ONLY; do
    case "$t" in
      r2_*) real "$t" & P=$!; serve n $PY add63; wait $P ;;
      j1_*|j2_*) add_bala >/dev/null; $PY change >/dev/null; feat "$t" ;;     # Bala, known, with 66 and 67 saved
      closed) closed_steps ;;
      dot) dot_steps ;;
      allow) ;;                                                           # at the end: it installs WhoHas afresh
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
feat j1_photosForOnePerson
feat j2_reportAPerson
real r1_nameSaveThenBackArrow
feat g5_yourData
feat g6_search

# ---- Updates order, and speed when it matters (3 Dec 2026, Y: "check everything from start to end").
feat h1_updatesNewestFirst & P=$!
serve q1 $PY add +919000000081 Order81
serve q2 $PY add +919000000082 Order82
wait $P

notified() { adb shell dumpsys notification --noredact | tr -d '\r' | grep -c "$1"; }

closed_steps

# h3b, measured only: closed, and Android treating WhoHas as rarely used (its jobs can wait hours).
adb shell am set-standby-bucket $PKG rare; gone
t0=$(now_ms); contact FWRare87 +919000000087 >/dev/null
ms=$($PY holders +919000000087 "$t0" 90 | tail -1)
note "measure h3b saved with WhoHas closed and rarely used: on the server after ${ms} ms (-1: not in 90 s)"
adb shell am set-standby-bucket $PKG active

# h4: the phone asleep (deep Doze, screen off, unplugged), WhoHas closed and rarely used: Bala saves
# one of its contacts; the push still wakes WhoHas, which fetches and shows a notification.
adb shell dumpsys deviceidle enable >/dev/null 2>&1
adb shell dumpsys battery unplug
adb shell am set-standby-bucket $PKG rare
adb shell input keyevent 3; adb shell am kill $PKG
adb shell input keyevent 223; sleep 2
adb shell dumpsys deviceidle force-idle >/dev/null
deep=$(adb shell dumpsys deviceidle get deep | tr -d '\r')
adb logcat -c
t0=$($PY add +919000000085 Sleep85 | tail -1)
ms=$(pushed "$t0" 60)
sleep 2
shown=$(notified FWSleep85)
note "check h4 asleep (Doze: ${deep}), closed, rarely used: the change reaches the phone within 15 s (${ms} ms): $(verdict "$ms" 15000)"
note "check h4 and its notification shows (${shown}): $([ "${shown:-0}" -ge 1 ] && echo ok || echo FAIL)"
adb shell dumpsys deviceidle unforce >/dev/null; adb shell dumpsys battery reset; wake

# h5: WhoHas in Android's "restricted" group (the strictest battery saving): a push still gets through.
adb shell am set-standby-bucket $PKG restricted
adb shell input keyevent 3; adb shell am kill $PKG; sleep 2
adb logcat -c
t0=$($PY add +919000000086 Limit86 | tail -1)
ms=$(pushed "$t0" 60)
sleep 2
shown=$(notified FWLimit86)
note "check h5 restricted by Android's battery saving: the change reaches the phone within 15 s (${ms} ms): $(verdict "$ms" 15000)"
note "check h5 and its notification shows (${shown}): $([ "${shown:-0}" -ge 1 ] && echo ok || echo FAIL)"
adb shell am set-standby-bucket $PKG active

dot_steps
feat h6_catchUpSet
watching=$(adb shell dumpsys jobscheduler $PKG | tr -d '\r' | grep -c "work.PhoneChangeJob")
note "check h6b the job that sends a saved contact with WhoHas closed is set (${watching}): $([ "${watching:-0}" -ge 1 ] && echo ok || echo FAIL)"
feat i1_iconDotFollowsUpdates

# h7: a big address book opens without an empty page (Y, 3 Dec 2026: "clicked the icon, empty page").
feat h7_bigAddressBook
adb shell am force-stop $PKG; sleep 2; adb logcat -c
feat h7b_bigBookOpensWithoutEmptyPage
# Reads of the whole phone in the 5 s after opening (a contact change later may rightly read it again).
reads=$(adb logcat -d -v epoch -s FoundWith:I | tr -d '\r' | grep -E "opened saved data and phone|read the phone again" | python3 -c "
import sys
times = [float(l.split()[0]) for l in sys.stdin if l.strip()]
print(len([t for t in times if times and t - times[0] <= 5]))")
opened=$(adb logcat -d -s FoundWith:I | tr -d '\r' | grep "opened saved data and phone" | head -1 | sed 's/.*phone in //')
note "check h7 opening reads the phone once (${reads} reads; ${opened:-no log}): $([ "${reads:-0}" -eq 1 ] && echo ok || echo FAIL)"
# h7c: WhoHas opened from its icon with no test running inside it, twice, as a person opens it.
# "Fully drawn" is Android's own time from the tap to Home with its data on screen.
for n in 1 2; do
  adb shell am force-stop $PKG; sleep 2; adb logcat -c
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $PKG/app.foundwith.MainActivity >/dev/null 2>&1
  sleep 10
  atm=$(adb logcat -d -s ActivityTaskManager:I ActivityManager:I | tr -d '\r')
  shown=$(echo "$atm" | grep -m1 "Displayed $PKG" | sed 's/.*: +//; s/ .*//')
  full=$(echo "$atm" | grep -m1 "Fully drawn $PKG" | sed 's/.*: +//; s/ .*//')
  fullms=$(echo "$full" | python3 -c "
import re, sys
t = sys.stdin.read().strip()
m = re.fullmatch(r'(?:(\d+)s)?(?:(\d+)ms)?', t)
print(int(m.group(1) or 0) * 1000 + int(m.group(2) or 0) if t and m else -1)")
  adb logcat -d -s FoundWith:I FoundWithQuickSync:I | tr -d '\r' | sed "s/^/h7c-$n /" >> "$OUT/features.log"
  note "check h7c open $n from the icon: first screen +${shown:-?}, Home with its data +${full:-never} (within 6 s): $([ "$fullms" -ge 0 ] && [ "$fullms" -le 6000 ] && echo ok || echo FAIL)"
done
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

# Nothing allowed beforehand (23 Dec 2026): Android's real questions, refused and allowed like a person.
# Last, because each run installs WhoHas afresh, with a new account and only one contact and one call.
allow_run() {
  echo "== $1"
  $PY delete09 >/dev/null
  adb shell content delete --uri content://call_log/calls >/dev/null
  adb shell "content delete --uri 'content://com.android.contacts/raw_contacts?caller_is_syncadapter=true'" >/dev/null
  contact FWTest75 +919000000075 >/dev/null
  adb shell content insert --uri content://call_log/calls --bind number:s:+919000000066 --bind type:i:3 \
    --bind date:l:$(( $(date +%s) * 1000 - 600000 )) --bind duration:i:0 --bind new:i:0
  adb uninstall $PKG.test >/dev/null 2>&1; adb uninstall $PKG >/dev/null 2>&1
  if ! adb install "$APK" >/dev/null || ! adb install "$TEST" >/dev/null; then note "check $1 installs without permissions: FAIL"; return; fi
  asked=$(adb shell dumpsys package $PKG | tr -d '\r' | grep -cE "READ_(CONTACTS|CALL_LOG): granted=true")
  note "check $1 starts with nothing allowed (${asked} allowed): $([ "$asked" -eq 0 ] && echo ok || echo FAIL)"
  adb shell am instrument -w -e class "app.foundwith.AllowTest#$1" -e fwAllow 1 -e fwCode "$FW_CODE" -e fwNumber 9000000009 \
    "$RUN" > "$OUT/allow-one.log" 2>&1
  cat "$OUT/allow-one.log" >> "$OUT/features.log"
  # One that stops halfway writes no FAIL of its own (28 Dec 2026).
  note "check $1 ran to its end: $(grep -q "OK (1 test)" "$OUT/allow-one.log" && echo ok || echo FAIL)"
  adb pull /sdcard/Android/data/$PKG/files/screens "$OUT/screens-allow-${1%%_*}" >/dev/null 2>&1
  adb shell cat /sdcard/Android/data/$PKG/files/features.txt 2>/dev/null | tr -d '\r' >> "$OUT/script-checks.txt"
}
case " ${ONLY:-allow} " in *" allow "*)
  allow_run a_refuseContactsThenAllowCallLog
  allow_run b_settingsThenTurnedOnInAndroid
  allow_run c_notNow
  allow_run d_notNowThoughAndroidAllowsContacts ;;
esac
[ -f "$OUT/script-checks.txt" ] && cat "$OUT/script-checks.txt" >> "$OUT/features.txt"
adb logcat -d -s FoundWithFeatures FoundWith FoundWithOpen FoundWithNav FoundWithPush FoundWithSlow FoundWithQuickSync ActivityTaskManager:I AndroidRuntime > "$OUT/logcat.txt"
$PY clean >/dev/null 2>&1
echo "---- results"; cat "$OUT/features.txt"
grep -E "Tests run|OK \(|FAILURES|AssertionError" "$OUT/features.log" | head -20
if [ ! -s "$OUT/features.txt" ] || grep -q ": FAIL" "$OUT/features.txt" || grep -q "FAILURES" "$OUT/features.log"; then
  echo "::error::some feature checks failed"; exit 1
fi
