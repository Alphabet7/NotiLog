#!/usr/bin/env bash
# Back-gesture test (basic Android logic): from any sub-screen, back must return inside the app.
# Fails the run if an app exits when it should have gone back.
set -u
fail=0
rm -rf failshots && mkdir -p failshots
snap() { adb exec-out screencap -p > "failshots/$(echo "$1" | tr -c 'a-zA-Z0-9' '-').png"; adb shell uiautomator dump /sdcard/f.xml >/dev/null 2>&1; adb shell cat /sdcard/f.xml > "failshots/$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; }
ui() { python3 scripts/ui.py "$@"; }
front() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|mResumedActivity" ; }
in_app() { front | grep -q "$1"; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 2; }
check() { # pkg description expected_text
  if in_app "$1" && ui has "$3" >/dev/null; then echo "PASS back: $2"
  else echo "::error::FAIL back: $2 (app exited or wrong screen; expected \"$3\")"; front; snap "$2"; fail=1; fi
}
need() { ui tap "$1" || { snap "missing $1"; echo "::error::FAIL back test: couldn't reach \"$1\" ($2)"; fail=1; return 1; }; }
# Like a user: if the keyboard is up, back closes it (and must NOT leave the screen).
kb_shown() { adb shell dumpsys input_method | grep -qiE "mInputShown=true|inputShown=true|isInputViewShown=true|mIsInputViewShown=true"; }
hide_kb() { if kb_shown; then adb shell input keyevent KEYCODE_BACK; sleep 1.5; fi; }
start() { adb shell am force-stop "$1"; adb shell monkey -p "$1" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7; }

# --- NotiLog: Ask AI tab -> back -> Log tab
P=com.prabhjot.notilog; start $P
if need "Ask AI" notilog; then sleep 3; hide_kb; back; check $P "NotiLog Ask AI -> Log" "Notification log"; fi

# --- Gallery: viewer (back + swipe-down), search, albums, album, selection
P=com.prabhjot.shots
# A real system screenshot (lands in Pictures/Screenshots and MediaStore like on the phone).
adb shell input keyevent KEYCODE_SYSRQ; sleep 4
start $P; sleep 6
read -r W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
if need "Open photo" gallery; then sleep 3; back; check $P "Gallery viewer -> grid (back)" "Gallery"; fi
if need "Open photo" gallery; then
  sleep 3
  adb shell input swipe $((W/2)) $((H*40/100)) $((W/2)) $((H*85/100)) 250; sleep 3
  check $P "Gallery viewer -> grid (swipe down)" "Gallery"
fi
if need "Search photos" gallery; then
  adb shell input text "grease"; sleep 2; hide_kb; back; check $P "Gallery search -> cleared" "Search photos"
fi
if need "Albums" gallery; then
  sleep 2
  if need "Album Screenshots" gallery; then sleep 2; back; check $P "Gallery album -> albums" "albums"; fi
  back; check $P "Gallery albums tab -> photos" "Search photos"
fi
if ui long "Open photo"; then
  sleep 1; check $P "Gallery long-press starts selection" "Cancel selection"
  back; check $P "Gallery selection -> cleared" "Photos"
else echo "::error::FAIL back test: couldn't long-press a photo"; fail=1; fi

# --- Print Monitor: set up -> open settings -> back -> dashboard
P=com.prabhjot.bambu
adb shell pm clear $P >/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
start $P
sleep 3 # let the update banner settle so taps don't land on a shifting layout
# Fill the form the way a person would: tap the first field, then the keyboard's Next / Done.
enter() { adb shell input keyevent KEYCODE_ENTER; sleep 1.5; }
if need "Printer IP address" bambu; then
  adb shell input text "192.168.1.250"; enter
  adb shell input text "TESTSERIAL01"; enter
  adb shell input text "12345678"; enter   # Done closes the keyboard by itself
fi
echo "IME state after Done:"; adb shell dumpsys input_method | grep -iE "inputshown|InputViewShown|mImeWindowVis|showRequested" | head -5
check $P "Bambu: form filled, still in setup" "Save and connect"
if need "Save and connect" bambu; then
  sleep 4
  if need "Printer settings" bambu; then sleep 2; back; check $P "Bambu settings -> dashboard" "Print Monitor"; fi
fi

# --- Ride Dash: settings dialog -> back closes dialog, app stays
P=com.prabhjot.vesc; start $P
if need "Settings" vesc; then sleep 2; back; check $P "VESC settings dialog -> closed" "Ride Dash"; fi

exit $fail
