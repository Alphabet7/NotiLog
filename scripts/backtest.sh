#!/usr/bin/env bash
# Back-gesture test (basic Android logic): from any sub-screen, back must return inside the app.
# Fails the run if an app exits when it should have gone back.
set -u
fail=0
ui() { python3 scripts/ui.py "$@"; }
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" ; }
in_app() { front | grep -q "$1"; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 2; }
check() { # pkg description expected_text
  if in_app "$1" && ui has "$3" >/dev/null; then echo "PASS back: $2"
  else echo "::error::FAIL back: $2 (app exited or wrong screen; expected \"$3\")"; front; fail=1; fi
}
start() { adb shell am force-stop "$1"; adb shell monkey -p "$1" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7; }

# --- NotiLog: Ask AI tab -> back -> Log tab
P=com.prabhjot.notilog; start $P
if ui tap "Ask AI"; then sleep 3; back; back; check $P "NotiLog Ask AI -> Log" "Notification log"; fi

# --- Screenshot Brain: open a screenshot -> back -> grid; search -> back clears search
P=com.prabhjot.shots
adb shell screencap -p /sdcard/Pictures/Screenshots/Screenshot_ci_test.png
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/Screenshots/Screenshot_ci_test.png >/dev/null 2>&1
start $P; sleep 5
if ui tap "Open screenshot"; then sleep 3; back; check $P "Shots screenshot -> grid" "Screenshot Brain"
else echo "::warning::no screenshot tile found to open"; fi
if ui tap "Search anything you screenshotted"; then
  adb shell input text "grease"; sleep 2; back; back; check $P "Shots search -> cleared" "Search anything you screenshotted"
fi

# --- Print Monitor: set up -> open settings -> back -> dashboard
P=com.prabhjot.bambu
adb shell pm clear $P >/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
start $P
ui tap "Printer IP address" && adb shell input text "192.168.1.250" && back
ui tap "Serial number" && adb shell input text "TESTSERIAL01" && back
ui tap "Access code" && adb shell input text "12345678" && back
if ui tap "Save and connect"; then
  sleep 4
  if ui tap "Printer settings"; then sleep 2; back; check $P "Bambu settings -> dashboard" "Print Monitor"; fi
fi

# --- Ride Dash: settings dialog -> back closes dialog, app stays
P=com.prabhjot.vesc; start $P
if ui tap "Settings"; then sleep 2; back; check $P "VESC settings dialog -> closed" "Ride Dash"; fi

exit $fail
