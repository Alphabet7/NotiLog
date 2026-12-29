#!/usr/bin/env bash
# Does logging work, and what does it cost? usage: logtest.sh <apk> <name>
set -u; mkdir -p perfshots; NAME=$2   # in every message: a leftover from an earlier run would rightly be skipped as a repeat
P=com.prabhjot.notilog; L=$P/$P.service.NotificationLoggerService
adb root >/dev/null; sleep 4; adb wait-for-device
adb uninstall $P >/dev/null 2>&1; adb install -g "$1" >/dev/null
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 3
adb shell cmd notification allow_listener $L; sleep 6
echo "bound: $(adb shell dumpsys notification | grep -c "ComponentInfo{$P/.*Stub")"
count() { adb shell "sqlite3 /data/data/$P/databases/notilog.db \"SELECT COUNT(*) FROM notifications WHERE body LIKE '%$1%$NAME%'\"" | tr -d '\r'; }
ui_ms() { adb shell "p=\$(pidof $P); cat /proc/\$p/task/\$p/stat" | awk '{print ($14+$15)*10}'; }
frames() { adb shell dumpsys gfxinfo $P | tr -d '\r' | grep -m1 "Total frames rendered" | grep -oE "[0-9]+"; }
cpu() { adb shell "cat /proc/\$(pidof $P)/stat" | awk '{print ($14+$15)*10}'; }
# Posted as the shell user: Android drops notifications posted by root.
echo 'for i in $(seq 1 100); do cmd notification post -t Chat $1 "$1 message $i $2" >/dev/null; sleep 0.25; done' > /tmp/post.sh
adb push /tmp/post.sh /data/local/tmp/post.sh >/dev/null; adb shell chmod 755 /data/local/tmp/post.sh
adb shell su shell cmd notification post -t Hello one single-$2 >/dev/null; sleep 3; echo "logged: $(count single)"
post() { adb shell su shell sh /data/local/tmp/post.sh $1 $NAME; sleep 4; }
c=$(cpu); u=$(ui_ms); f=$(frames); post open; echo "RESULT $2 app open: $(count "open message") logged, $(( $(cpu) - c )) ms of processor, $(( $(ui_ms) - u )) on the app's own thread, $(( $(frames) - f )) frames"
adb shell input keyevent KEYCODE_HOME; sleep 8
c=$(cpu); post background; echo "RESULT $2 in background: $(count "background message") logged, $(( $(cpu) - c )) ms of processor"
# order must be kept
rows() { adb shell "sqlite3 -separator ' | ' /data/data/$P/databases/notilog.db \"$1\"" | tr -d '\r'; }
echo "distinct: $(rows "SELECT COUNT(DISTINCT body) FROM notifications WHERE body LIKE 'background message%'"), out of order: $(rows "SELECT COUNT(*) FROM notifications a JOIN notifications b ON b.id>a.id AND b.post_time<a.post_time AND a.title='Chat' AND b.title='Chat'")"
echo "last rows ($2):"; rows "SELECT id, post_time, pkg, title, substr(body,1,60) FROM notifications ORDER BY id DESC LIMIT 6"
echo "other rows:"; rows "SELECT id, pkg, title, substr(body,1,80) FROM notifications WHERE title NOT IN ('Chat','Hello')"
echo "RESULT $2 newest is: $(adb shell "sqlite3 /data/data/$P/databases/notilog.db \"SELECT body FROM notifications WHERE body LIKE 'background%' ORDER BY id DESC LIMIT 1\"")"
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 3; adb shell am force-stop $P; sleep 1; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 4
adb exec-out screencap -p > "perfshots/log-$2.png"
python3 scripts/ui.py has "background message 100 $2" && echo "RESULT $2 the log shows the newest after a restart" || echo "RESULT $2 PROBLEM: newest not on screen"
adb logcat -d -b crash | grep -A15 "$P" | head -30
