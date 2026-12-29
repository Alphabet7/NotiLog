#!/usr/bin/env bash
# Does logging work, and what does it cost? usage: logtest.sh <apk> <name>
set -u
P=com.prabhjot.notilog; L=$P/$P.service.NotificationLoggerService
adb root >/dev/null; sleep 4; adb wait-for-device
adb uninstall $P >/dev/null 2>&1; adb install -g "$1" >/dev/null
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 3
adb shell cmd notification allow_listener $L; sleep 6
echo "bound: $(adb shell dumpsys notification | tr -d '\r' | sed -n '/notification listeners/,/^$/p' | grep -c "$P")"
adb shell cmd notification allow_listener $L; echo "allowed: $(adb shell settings get secure enabled_notification_listeners)"
adb shell dumpsys notification | tr -d '\r' | grep -n -i "listeners" -A6 | head -60
adb logcat -d | grep -iE "ManagedServices|NotificationListeners|notilog" | tail -40
count() { adb shell "sqlite3 /data/data/$P/databases/notilog.db \"SELECT COUNT(*) FROM notifications WHERE body LIKE '%$1%'\"" | tr -d '\r'; }
cpu() { adb shell "cat /proc/\$(pidof $P)/stat" | awk '{print ($14+$15)*10}'; }
echo "one: $(adb shell cmd notification post -t Hello one "'single test'")"; sleep 2; echo "logged: $(count single)"
# one tag, new text each time: like a busy chat (Android caps how many separate ones an app may show)
post() { adb shell "for i in \$(seq 1 100); do cmd notification post -t Chat $1 \"$1 message \$i\" >/dev/null; sleep 0.25; done"; sleep 4; }
c=$(cpu); post open; echo "RESULT $2 app open: $(count open) logged, $(( $(cpu) - c )) ms of processor"
adb shell input keyevent KEYCODE_HOME; sleep 8
c=$(cpu); post background; echo "RESULT $2 in background: $(count background) logged, $(( $(cpu) - c )) ms of processor"
# order must be kept
echo "RESULT $2 newest is: $(adb shell "sqlite3 /data/data/$P/databases/notilog.db \"SELECT body FROM notifications WHERE body LIKE 'background%' ORDER BY id DESC LIMIT 1\"")"
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 3; adb shell am force-stop $P; sleep 1; adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 4
python3 scripts/ui.py has "background message 100" && echo "RESULT $2 the log shows the newest after a restart" || echo "RESULT $2 PROBLEM: newest not on screen"
adb logcat -d -b crash | grep -A15 "$P" | head -30
