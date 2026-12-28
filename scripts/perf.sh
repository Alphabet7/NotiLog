#!/usr/bin/env bash
# Before/after speed test on an emulator with a full log (1500 notifications).
# usage: perf.sh before.apk after.apk
set -u
P=com.prabhjot.notilog; L=$P/$P.service.NotificationLoggerService
ui() { python3 scripts/ui.py "$@"; }
adb root >/dev/null; sleep 5; adb wait-for-device
cpu() { adb shell "cat /proc/\$(pidof $P)/stat" | awk '{print ($14+$15)*10}'; }   # ms of processor time used so far
ui_ms() { adb shell "p=\$(pidof $P); cat /proc/\$p/task/\$p/stat" | awk '{print ($14+$15)*10}'; }   # the app's own drawing thread only
rebind() { adb shell cmd notification disallow_listener $L; sleep 1; adb shell cmd notification allow_listener $L; sleep 5; }
frames() { adb shell dumpsys gfxinfo $P | tr -d '\r' | grep -m1 "Total frames rendered" | grep -oE "[0-9]+"; }
log() { adb shell "sqlite3 /data/data/$P/databases/notilog.db \"$1\"" | tr -d '\r'; }

setup() {
  adb uninstall $P >/dev/null 2>&1; adb install -g "$1" >/dev/null
  adb shell cmd notification allow_listener $L; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 6
  adb shell am force-stop $P; sleep 1
  adb shell cmd notification disallow_listener $L; sleep 1; adb shell am force-stop $P
  python3 - <<'PY' > /tmp/seed.sql
import time,random
random.seed(1); now=int(time.time()*1000)
apps=[("com.android.settings","Settings"),("com.android.chrome","Chrome"),("com.google.android.gm","Gmail"),("com.whatsapp","WhatsApp"),("com.google.android.youtube","YouTube"),("com.google.android.dialer","Phone")]
w="order battery ride photo message meeting video parcel update print kayak filament motor wheel dinner tomorrow".split()
print("BEGIN; DELETE FROM notifications;")
for i in range(1500):
    p,a=random.choice(apps); t=now-int(i*47*3600*1000/1500)
    body=" ".join(random.choice(w) for _ in range(random.randint(6,120)))
    print(f"INSERT INTO notifications(nkey,pkg,app,title,body,sub,category,post_time,pinned) VALUES('k{i}','{p}','{a}','{random.choice(w)} {i}','{body}',NULL,'msg',{t},0);")
print("COMMIT;")
PY
  adb push /tmp/seed.sql /data/local/tmp/seed.sql >/dev/null
  adb shell "sqlite3 /data/data/$P/databases/notilog.db < /data/local/tmp/seed.sql; chown -R \$(stat -c %U:%G /data/data/$P) /data/data/$P/databases; restorecon -R /data/data/$P/databases"
  echo "rows: $(log 'SELECT COUNT(*) FROM notifications')"
  # What Android does overnight: compile using the profile shipped in the APK.
  adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE $P/androidx.profileinstaller.ProfileInstallReceiver | grep -o "result=.*"
  adb shell cmd package compile -f -m speed-profile $P >/dev/null
  adb shell dumpsys package dexopt | grep -A3 "\[$P\]" | grep -o "status=[a-z-]*" | head -1
  adb shell cmd notification allow_listener $L; sleep 4
}

measure() {
  echo "=== $1"; setup "$2"
  for i in 1 2 3; do adb shell am force-stop $P; sleep 1; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 3; done
  t=(); for i in $(seq 1 12); do adb shell am force-stop $P; sleep 2; t+=($(adb shell am start -W -n $P/.MainActivity | tr -d '\r' | grep TotalTime | grep -oE "[0-9]+")); sleep 2; done
  echo "RESULT $1 cold start ms (median of 12): $(printf '%s\n' "${t[@]}" | sort -n | sed -n 6p)   all: ${t[*]}"
  # Log on screen, nobody touching it, 20 s
  sleep 12; f0=$(frames); c0=$(cpu); sleep 20; echo "RESULT $1 idle 20 s: $(( $(frames) - f0 )) frames drawn, $(( $(cpu) - c0 )) ms of processor"
  adb shell am force-stop $P; sleep 1; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 9; echo "RESULT $1 app's own thread, first 9 s: $(ui_ms) ms"
  adb exec-out screencap -p > perfshots/$1.png
  # Scrolling
  adb shell dumpsys gfxinfo $P reset >/dev/null; c0=$(cpu); u0=$(ui_ms)
  for i in 1 2 3 4 5 6; do adb shell input swipe 540 1700 540 500 120; sleep 0.7; done
  for i in 1 2 3 4 5 6; do adb shell input swipe 540 600 540 1800 120; sleep 0.7; done
  echo "RESULT $1 scrolling: $(( $(cpu) - c0 )) ms of processor, $(( $(ui_ms) - u0 )) on the app's own thread; $(adb shell dumpsys gfxinfo $P | tr -d '\r' | grep -E "Janky frames:|50th percentile|90th percentile|95th percentile" | sort -u | tr '\n' ';')"
  # Typing in the filter
  for i in 1 2 3; do adb shell input swipe 540 600 540 1900 80; done; sleep 2
  ui tap "Filter by app, person or words"; sleep 9; c0=$(cpu); u0=$(ui_ms)
  for l in k a y a k; do adb shell input text $l; sleep 0.5; done; sleep 1
  echo "RESULT $1 typing 5 letters: $(( $(cpu) - c0 )) ms of processor, $(( $(ui_ms) - u0 )) on the app's own thread"
  # 100 new notifications while the log is open, then 100 in the background
  adb shell am force-stop $P; adb shell am start -W -n $P/.MainActivity >/dev/null; rebind; sleep 6
  post() { adb shell "for i in \$(seq 1 100); do cmd notification post -t Title\$i $1\$i 'perf body '\$i >/dev/null 2>&1; done"; sleep 4; }
  n0=$(log 'SELECT COUNT(*) FROM notifications'); s0=$(date +%s%N); c0=$(cpu); post a; c1=$(cpu)
  echo "RESULT $1 100 notifications, app open: $(( c1 - c0 )) ms of processor over $(( ($(date +%s%N) - s0)/1000000000 )) s, $(( $(log 'SELECT COUNT(*) FROM notifications') - n0 )) logged"
  adb shell input keyevent KEYCODE_HOME; sleep 8
  n0=$(log 'SELECT COUNT(*) FROM notifications'); c0=$(cpu); post b; c1=$(cpu)
  echo "RESULT $1 100 notifications, in background: $(( c1 - c0 )) ms of processor, $(( $(log 'SELECT COUNT(*) FROM notifications') - n0 )) logged"
  echo "RESULT $1 memory: $(adb shell dumpsys meminfo $P | tr -d '\r' | grep -m1 "TOTAL PSS" | grep -oE "[0-9]+" | head -1) KB"
}
mkdir -p perfshots
measure before "$1"; measure after "$2"; measure before2 "$1"; measure after2 "$2"
adb logcat -d -b crash | grep -A15 "$P" | head -40
echo "secure_delete default: $(adb shell "sqlite3 :memory: 'PRAGMA secure_delete'")"
