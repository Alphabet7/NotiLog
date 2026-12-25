#!/usr/bin/env bash
# End to end on an emulator: the shrunk release build + the real model + the real nightly job.
# usage: learntest.sh <model file>
set -u
MODEL=$1; P=com.prabhjot.notilog; fail=0; mkdir -p learnshots
ui() { python3 scripts/ui.py "$@"; }
pass() { echo "PASS learn: $1"; }
bad() { echo "::error::FAIL learn: $1"; adb exec-out screencap -p > "learnshots/fail-$(echo "$1" | tr -c 'a-zA-Z0-9' '-').png"; fail=1; }
shot() { adb exec-out screencap -p > "learnshots/$1.png"; }
sql() { adb shell "sqlite3 /data/data/$P/databases/learn.db \"$1\"" | tr -d '\r'; }
model_up() { adb shell pidof "$P:model" >/dev/null 2>&1; }

adb root >/dev/null; sleep 5; adb wait-for-device
adb install -r -g apps/notilog/build/outputs/apk/release/notilog-release.apk >/dev/null
adb shell svc wifi disable; adb shell svc data disable   # the model is pushed, not downloaded
adb shell am start -n $P/.MainActivity --ez demo true >/dev/null; sleep 8
ui tap "About me"; sleep 3; ui tap "Turn on"; sleep 3
echo "queue at start: $(sql 'SELECT COUNT(*) FROM queue')"
[ "$(sql "SELECT COUNT(*) FROM queue WHERE body LIKE '%golf%'")" = 0 ] && pass "chat text never even reaches the queue" || bad "chat text was queued"

# Save the file through Android's own picker (Downloads here, Google Drive on the phone).
ui tap "Choose where to save it"; sleep 5; shot picker
ui tap "SAVE" || ui tap "Save"; sleep 5
F=$(adb shell "ls /sdcard/Download/*NotiLog* /sdcard/Documents/*NotiLog* 2>/dev/null" | head -1 | tr -d '\r'); echo "file: $F"
[ -n "$F" ] && adb shell "cat '$F'" | grep -q "ABOUT ME" && pass "file created and written" || bad "file not written"

# Put the real model in place with the app's own ownership.
D=/data/data/$P/no_backup; U=$(adb shell stat -c %U /data/data/$P | tr -d '\r')
adb push "$MODEL" /data/local/tmp/m >/dev/null
adb shell "mkdir -p $D && mv /data/local/tmp/m $D/gemma-4-E2B-it.litertlm && chown -R $U:$U $D && restorecon -RF $D && ls -l $D"

# Nightly job, screen on: must refuse. Then screen off: must run.
# The WorkManager job that needs both charging and idle.
job() { adb shell dumpsys jobscheduler | tr -d '\r' | python3 -c '
import re,sys
cur=None
for l in sys.stdin:
    m=re.search(r"JOB .*?#u0a\d+/(\d+)", l)
    if m: cur=m.group(1) if "androidx.work" in l and "notilog" in l else None
    if cur and "Required constraints" in l and "CHARGING" in l and re.search(r"\bIDLE\b", l): print(cur); break
'; }
nightly() { adb shell cmd jobscheduler run -f -n androidx.work.systemjobscheduler $P "$1"; }
adb shell am start -n $P/.MainActivity >/dev/null; sleep 4
echo "jobs:"; adb shell dumpsys jobscheduler | grep -E "JOB .*$P" ; adb shell dumpsys jobscheduler $P | grep -E "Required constraints" | sort | uniq -c
adb shell dumpsys jobscheduler $P | grep "Required constraints" | grep -q "CHARGING.*IDLE\|IDLE.*CHARGING" && pass "nightly job asks Android for charging + idle" || bad "nightly job constraints"
J=$(job); echo "job id $J"
adb logcat -c; adb shell input keyevent KEYCODE_SLEEP; sleep 3
nightly "$J"; ok=0
for i in $(seq 1 60); do sleep 2; if model_up; then ok=1; break; fi; done
[ $ok = 1 ] && pass "nightly job starts the model with the screen off" || bad "nightly job did not start the model"

# Pull the plug mid-run: the model must be gone within seconds.
if [ $ok = 1 ]; then
  sleep 6; adb shell dumpsys battery unplug; t=$(date +%s); gone=0
  for i in $(seq 1 15); do model_up || { gone=1; break; }; sleep 1; done
  [ $gone = 1 ] && pass "unplugged: the model stopped in $(( $(date +%s) - t )) s" || bad "model still running after unplugging"
  echo "left in queue after the interruption: $(sql 'SELECT COUNT(*) FROM queue')"
  adb shell dumpsys battery reset; sleep 3
fi

# Learn now (owner asked, screen on): reads everything.
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 2
adb shell am start -n $P/.MainActivity >/dev/null; sleep 5
ui has "About me" >/dev/null; ui has "What it knows" >/dev/null || { ui tap "About me"; sleep 3; }
[ "$(sql 'SELECT COUNT(*) FROM queue')" = 0 ] || ui tap "Learn now" || bad "no Learn now button"
sleep 5; shot learning
for i in $(seq 1 200); do [ "$(sql 'SELECT COUNT(*) FROM queue')" = 0 ] && break; sleep 3; done
sleep 8; shot learned
adb shell dumpsys meminfo "$P" 2>/dev/null | grep -m1 "TOTAL PSS" || true
[ "$(sql 'SELECT COUNT(*) FROM queue')" = 0 ] && pass "everything waiting was read" || bad "queue not emptied"
model_up && bad "model still in memory after finishing" || pass "model fully gone from memory after finishing"
echo "----- learned -----"; sql "SELECT f.kind, f.label, COUNT(DISTINCT s.day) FROM facts f JOIN seen s ON s.fkey=f.fkey GROUP BY f.fkey ORDER BY 1,2"
adb shell "cat '$F'" | tee learnshots/about-me.txt
grep -qi "Canadian Tire" learnshots/about-me.txt && pass "new facts reached the file" || bad "file not updated"
grep -qi "golf" learnshots/about-me.txt && bad "chat text leaked into the file" || pass "nothing from chats in the file"
echo "----- log -----"; adb logcat -d -s NotiLogLearn:* AndroidRuntime:E DEBUG:* | tail -40
exit $fail
