#!/usr/bin/env bash
# Back-gesture test (basic Android logic): from any sub-screen, back must return inside the app.
# Fails the run if an app exits when it should have gone back.
set -u
fail=0
rm -rf failshots && mkdir -p failshots
crashlog() { echo "----- crash log -----"; adb logcat -d -b crash | tail -80; echo "---------------------"; }
snap() { crashlog; adb exec-out screencap -p > "failshots/$(echo "$1" | tr -c 'a-zA-Z0-9' '-').png"; adb shell uiautomator dump /sdcard/f.xml >/dev/null 2>&1; adb shell cat /sdcard/f.xml > "failshots/$(echo "$1" | tr -c 'a-zA-Z0-9' '-').xml"; }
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

# --- NotiLog: About me (off by default) -> turn on -> dialogs/lists fold on back -> Log
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity --ez demo true >/dev/null; sleep 7
if need "About me" notilog; then
  sleep 3; check $P "NotiLog About me opens, off by default" "Turn on"
  adb exec-out screencap -p > failshots/about-1-off.png
  back; check $P "NotiLog About me -> Log" "Notification log"
  if need "About me" notilog && sleep 2 && need "Turn on" notilog; then
    sleep 4; check $P "NotiLog About me turned on" "Choose where to save it"
    adb exec-out screencap -p > failshots/about-2-on.png
    if need "Electric bikes" notilog; then
      sleep 2; check $P "NotiLog fact opens" "Wrong, remove"
      adb exec-out screencap -p > failshots/about-3-fact.png
      if need "Wrong, remove" notilog; then sleep 2; if ui has "Undo"; then echo "PASS: removing a fact offers Undo"; else echo "::error::FAIL: no Undo after removing a fact"; fail=1; fi; fi
    fi
    adb shell input swipe 540 1900 540 300 300; sleep 1; adb shell input swipe 540 1900 540 300 300; sleep 2
    adb exec-out screencap -p > failshots/about-4-bottom.png
    sleep 8  # let the Undo bar leave
    if need "Erase everything it learned" notilog; then sleep 2; back; check $P "NotiLog erase dialog -> About me" "Erase everything it learned"; fi
    back; check $P "NotiLog About me scrolled -> top" "Getting ready"
    back; check $P "NotiLog About me -> Log after scroll" "Notification log"
  fi
fi

# --- NotiLog: app lock (off by default). Turn on with the PIN -> locked on a fresh start -> PIN opens it -> off again
pin() { sleep 3; adb shell input text 1234; adb shell input keyevent 66; sleep 4; }
adb shell locksettings set-pin 1234 >/dev/null
adb shell am force-stop $P; start $P; sleep 5
if need "More" notilog && need "Turn on app lock" notilog; then
  pin; check $P "NotiLog lock on, log still showing" "Notification log"
  adb shell am force-stop $P; adb shell am start -n $P/.MainActivity >/dev/null; sleep 4
  adb shell input keyevent 4; sleep 3   # back out of the PIN screen
  check $P "NotiLog stays locked when you back out" "NotiLog is locked"
  if ui has "Notification log"; then echo "::error::FAIL lock: the log is visible while locked"; fail=1; else echo "PASS lock: nothing from the log on the lock screen"; fi
  adb exec-out screencap -p > failshots/lock.png
  if need "Unlock" notilog; then pin; check $P "NotiLog PIN opens the log" "Notification log"; fi
  adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am start -n $P/.MainActivity >/dev/null; sleep 4
  check $P "NotiLog quick app switch doesn't ask again" "Notification log"
  if need "More" notilog && need "Turn off app lock" notilog; then pin; fi
  adb shell am force-stop $P; start $P; sleep 5
  check $P "NotiLog lock off again" "Notification log"
fi
adb shell locksettings clear --old 1234 >/dev/null

# --- Gallery: viewer (back + swipe-down), search, albums, album, selection
P=com.prabhjot.shots
# A real system screenshot (lands in Pictures/Screenshots and MediaStore like on the phone).
adb shell input keyevent KEYCODE_SYSRQ; sleep 4
start $P; sleep 6
read -r W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
if need "Open photo" gallery; then sleep 3; back; check $P "Gallery viewer -> grid (back)" "Gallery"; fi
if need "Open photo" gallery; then
  sleep 3
  # A slower swipe: under load the emulator can deliver a 250 ms swipe as just down+up (no drag at all).
  adb shell input swipe $((W/2)) $((H*40/100)) $((W/2)) $((H*85/100)) 450; sleep 3
  if ui has "Info"; then echo "::warning::swipe-down didn't register on the first try (emulator lag); retrying"
    adb shell input swipe $((W/2)) $((H*35/100)) $((W/2)) $((H*85/100)) 600; sleep 3; fi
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

# --- Print Monitor: set up against the fake printer -> live notification -> swipe away -> reopen -> show again
P=com.prabhjot.bambu
adb shell pm clear $P >/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell cmd notification allow_assistant 2>/dev/null || true
start $P
sleep 3 # let the update banner settle so taps don't land on a shifting layout
enter() { adb shell input keyevent KEYCODE_ENTER; sleep 1.5; }
if need "Printer IP address" bambu; then
  adb shell input text "10.0.2.2"; enter
  adb shell input text "TESTSERIAL01"; enter
  adb shell input text "12345678"; enter   # Done closes the keyboard by itself
fi
check $P "Bambu: form filled, still in setup" "Save and connect"
notifs() { adb shell dumpsys notification --noredact | sed -n '/Notification List:/,/mSnoozedNotifications\|Snoozed/p'; }
has_notif() { notifs | grep -q "$1"; }
expect_notif() { if has_notif "$2"; then echo "PASS notif: $1"; else echo "::error::FAIL notif: $1 (no \"$2\")"; notifs | grep -E "android.title|android.text" | grep -i -A1 -B1 "printer\|benchy\|watching" | head -10; snap "notif $1"; fail=1; fi; }
expect_no_notif() { if has_notif "$2"; then echo "::error::FAIL notif: $1 (still shows \"$2\")"; notifs | grep -E "android.title|android.text" | head -10; snap "notif $1"; fail=1; else echo "PASS notif: $1"; fi; }
if need "Save and connect" bambu; then
  sleep 8
  check $P "Bambu connects and shows the print" "Benchy"
  expect_notif "Live Update shows the running print" "Benchy"
  expect_no_notif "no stale 'Connecting' placeholder while connected" "Connecting to printer"
  if need "Printer settings" bambu; then sleep 2; back; check $P "Bambu settings -> dashboard" "Print Monitor"; fi

  # Notification buttons: Hide -> minimal line; Live Update comes back from the app.
  adb shell cmd statusbar expand-notifications; sleep 2
  if ui tap "Hide"; then sleep 3; adb shell cmd statusbar collapse; sleep 1
    expect_notif "Hide button shrinks it to the minimal line" "Watching your printer"
  else echo "::warning::Hide button not visible in the shade"; adb shell cmd statusbar collapse; fi
  start $P; sleep 3
  if ui tap "Show again"; then sleep 3; expect_notif "Show again brings the Live Update back" "Benchy"; fi

  # Swipe it away, reopen the app: must not come back, and must never be a stale placeholder.
  adb shell cmd statusbar expand-notifications; sleep 2
  if ui swipe "Benchy"; then sleep 3; fi
  adb shell cmd statusbar collapse; sleep 2
  if has_notif "Benchy"; then
    echo "::warning::Android kept the Live Update after a swipe (not dismissible on this version); use Hide instead"
  else
    echo "PASS notif: swiping the Live Update away removes it"
    start $P; sleep 6
    expect_no_notif "reopening the app doesn't bring a dismissed print back" "Benchy"
  fi
  expect_no_notif "never a stale 'Connecting' placeholder after reopening" "Connecting to printer"

  # Printer goes idle. Default "Hide it": no notification at all, app open or closed.
  echo "FINISH 4242 Benchy" > /tmp/fake_printer_state
  start $P; sleep 5
  check $P "dashboard shows the finished print" "Finished"
  expect_no_notif "idle printer, app open: no notification" "Watching your printer"
  expect_no_notif "idle printer, app open: no stale print notification" "Tap to follow"
  adb shell input keyevent KEYCODE_HOME; sleep 5
  expect_no_notif "idle printer, app closed: no notification" "Watching your printer"

  # "Quiet line": shows the idle line; swiping it away keeps it gone after reopening.
  start $P; sleep 4
  adb shell input swipe 540 1900 540 500 300; sleep 1; adb shell input swipe 540 1900 540 500 300; sleep 1
  if ui tap "Quiet line"; then
    sleep 4
    expect_notif "Quiet line option shows the idle line" "Watching your printer"
    adb shell cmd statusbar expand-notifications; sleep 2
    ui swipe "Watching your printer" && sleep 3
    adb shell cmd statusbar collapse; sleep 2
    if has_notif "Watching your printer"; then echo "::warning::couldn't swipe the idle line away on this emulator"
    else
      echo "PASS notif: swiping the idle line removes it"
      start $P; sleep 6
      expect_no_notif "swiped idle line stays gone after reopening" "Watching your printer"
    fi
    adb shell input swipe 540 1900 540 500 300; sleep 1; adb shell input swipe 540 1900 540 500 300; sleep 1
    ui tap "Hide it"; sleep 4
    expect_no_notif "back to 'Hide it' removes the idle line" "Watching your printer"
  else echo "::error::FAIL: 'Quiet line' setting not found"; snap "quiet line setting"; fail=1; fi

  # A new print starts: the Live Update comes back by itself.
  echo "RUNNING 4243 Cube" > /tmp/fake_printer_state; sleep 10
  expect_notif "a new print brings the notification back" "Cube"
  if adb logcat -d -b crash | grep -q "com.prabhjot.bambu"; then echo "::error::FAIL: Print Monitor crashed"; crashlog; fail=1; else echo "PASS: no Print Monitor crash"; fi
  rm -f /tmp/fake_printer_state
fi

# --- Ride Dash: settings dialog -> back closes dialog, app stays
P=com.prabhjot.vesc; start $P
if need "Settings" vesc; then sleep 2; back; check $P "VESC settings dialog -> closed" "Ride Dash"; fi

# --- Quota: add-account sheet, Gemini sign-in page, settings -> back each time returns to "Usage"
P=com.prabhjot.quota; start $P
sleep 3
if need "Add account" quota; then sleep 2; check $P "Quota add-account sheet opens" "Connect an account"; back; check $P "Quota add sheet -> home" "Usage"; fi
if need "Add account" quota; then sleep 2
  if need "Gemini app" quota; then sleep 6; check $P "Quota Gemini sign-in opens" "Sign in to Gemini"
    # Keyboard (Google's email field) and page history may each take a back first; the app must never exit.
    for _ in 1 2 3 4; do back; in_app $P || break; ui has "Sign in to Gemini" >/dev/null || break; done
    check $P "Quota Gemini sign-in -> home" "Usage"; fi
fi
if need "Add account" quota; then sleep 2
  if need "Antigravity" quota; then sleep 2; check $P "Quota Antigravity guide opens" "Connect Antigravity"; back; check $P "Quota Antigravity guide -> home" "Usage"; fi
fi
if need "Settings" quota; then sleep 2
  if need "Home-screen widgets" quota; then sleep 3; check $P "Quota widgets page opens" "Widget style"; back; check $P "Quota widgets -> settings" "Look"; fi
  back; check $P "Quota settings -> home" "Usage"; fi
if adb logcat -d -b crash | grep -q "com.prabhjot.quota"; then echo "::error::FAIL: Quota crashed"; crashlog; fail=1; else echo "PASS: no Quota crash"; fi

# --- LiPo Watch: live prices from the real store, then detail / dialogs / add -> back returns home
P=com.prabhjot.lipo
adb shell pm clear $P >/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
adb logcat -c; start $P; sleep 15
adb logcat -d -s LipoWatch:*
checks=$(adb logcat -d -s LipoWatch:* | grep -c "checked .* CA ")
if [ "$checks" -ge 5 ]; then echo "PASS LiPo Watch: 5 live Canadian prices"; else echo "::warning::LiPo Watch: only $checks of 5 live prices (store blocking CI, or its format changed)"; fi
adb exec-out screencap -p > failshots/lipo-live.png
if need "6S 9500mAh 90C" lipo; then
  sleep 2; check $P "LiPo Watch battery opens" "Open store"
  back; check $P "LiPo Watch battery -> home" "Add battery"
fi
if need "6S 9500mAh 90C" lipo-remove; then
  sleep 2; for _ in 1 2 3; do adb shell input swipe 540 1800 540 500 300; sleep 1; done
  if need "Stop watching" lipo; then sleep 1; check $P "LiPo Watch delete asks first" "Keep it"; back; check $P "LiPo Watch delete dialog -> battery" "Stop watching"; fi
  back; check $P "LiPo Watch battery scrolled -> top" "Open store"
  back; check $P "LiPo Watch battery -> home after scroll" "Add battery"
fi
if need "Add battery" lipo; then sleep 2; check $P "LiPo Watch add dialog opens" "Paste one or more"; back; check $P "LiPo Watch add dialog -> home" "LiPo Watch"; fi
# Sharing a page from Chrome that's already watched says so instead of adding it twice.
adb shell "am start -n $P/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://chinahobbyline.com/products/cnhl-racing-series-9500mah-14-8v-4s-90c-lipo-battery-with-ec5-plug?variant=42646870130902'" >/dev/null; sleep 6
if ui has "already watching"; then echo "PASS LiPo Watch: shared duplicate link is caught"; else echo "::warning::LiPo Watch: shared link not confirmed"; snap "lipo share"; fi
back
if adb logcat -d -b crash | grep -q "$P"; then echo "::error::FAIL: LiPo Watch crashed"; crashlog; fail=1; else echo "PASS: no LiPo Watch crash"; fi

# --- Voltwatch: live feed from the owner's server, sale alert, card -> back closes it -> scrolled -> top
P=com.prabhjot.voltwatch
adb shell pm clear $P >/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
adb logcat -c; start $P; sleep 10
adb logcat -d -s Voltwatch:*
if adb logcat -d -s Voltwatch:* | grep -q "synced 4 packs"; then echo "PASS Voltwatch: 4 live packs"; else echo "::warning::Voltwatch: live feed not read (server down or unreachable from CI)"; fi
echo "Voltwatch alerts posted: $(adb shell dumpsys notification --noredact | grep -c "pkg=$P")"
adb exec-out screencap -p > failshots/volt-live.png
if need "9,500 mAh" volt; then
  sleep 2; check $P "Voltwatch card opens" "View at CNHL Canada"; adb exec-out screencap -p > failshots/volt-card.png
  back
  if ui has "View at CNHL Canada"; then echo "::error::FAIL back: Voltwatch card still open"; fail=1; else check $P "Voltwatch card closes, app stays" "VOLTWATCH"; fi
fi
for _ in 1 2 3; do adb shell input swipe 540 1800 540 500 300; sleep 1; done
adb exec-out screencap -p > failshots/volt-bottom.png
back; check $P "Voltwatch scrolled -> top" "VOLTWATCH"
if adb logcat -d -b crash | grep -q "$P"; then echo "::error::FAIL: Voltwatch crashed"; crashlog; fail=1; else echo "PASS: no Voltwatch crash"; fi

# --- CobraLink: other tabs go back to Connect (the main screen) instead of exiting
P=com.prabhjot.cobralink
for perm in BLUETOOTH_SCAN BLUETOOTH_CONNECT POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$perm 2>/dev/null; done
start $P; sleep 3
if need "Settings" cobralink; then sleep 2; check $P "CobraLink Settings tab opens" "Read settings again"; back; check $P "CobraLink Settings -> Connect" "PIN"; fi
if need "Curves" cobralink; then sleep 2; back; check $P "CobraLink Curves -> Connect" "PIN"; fi
if need "Console" cobralink; then sleep 2; back; check $P "CobraLink Console -> Connect" "PIN"; fi
# Pack log (pit tools sheet, Packs tab): add form -> back closes it; Speed tab -> back returns to Packs; back closes sheet
adb shell input swipe 540 1900 540 500 300; sleep 1; adb shell input swipe 540 1900 540 500 300; sleep 1
if need "Battery pack log" cobralink-packs; then
  sleep 2; check $P "CobraLink pack log opens" "Add pack"
  if need "Add pack" cobralink-add; then sleep 1; check $P "CobraLink add-pack form opens" "New pack"; back; check $P "CobraLink add-pack form -> pack log" "Add pack"; fi
  if need "Speed" cobralink-speed; then sleep 1; back; check $P "CobraLink pit tools Speed tab -> Packs" "Add pack"; fi
  back; check $P "CobraLink pack log sheet -> Connect" "Pit tools"
  adb exec-out screencap -p > failshots/cobralink-packs-closed.png
fi
if adb logcat -d -b crash | grep -q "com.prabhjot.cobralink"; then echo "::error::FAIL: CobraLink crashed"; crashlog; fail=1; else echo "PASS: no CobraLink crash"; fi

# --- VESC HUD Studio: Tune / Export tabs go back to Style
P=com.prabhjot.hudstudio
adb shell pm grant $P android.permission.POST_NOTIFICATIONS 2>/dev/null
start $P; sleep 4
if need "Tune" hudstudio; then sleep 2; check $P "HUD Studio Tune tab opens" "Battery Pack"; back; check $P "HUD Studio Tune -> Style" "Ride Highlights"; fi
if need "Export" hudstudio; then sleep 2; check $P "HUD Studio Export tab opens" "Export Presets"; back; check $P "HUD Studio Export -> Style" "Ride Highlights"; fi
if adb logcat -d -b crash | grep -q "com.prabhjot.hudstudio"; then echo "::error::FAIL: HUD Studio crashed"; crashlog; fail=1; else echo "PASS: no HUD Studio crash"; fi

# --- CobraLink self-update from GitHub (diagnostic: the owner reported a crash on Install)
P=com.prabhjot.cobralink
adb logcat -c
adb shell appops set $P REQUEST_INSTALL_PACKAGES allow
start $P; sleep 4
echo "CobraLink installed before: $(adb shell dumpsys package $P | grep -m1 versionName)"
if ui tap "Update 1." ; then
  sleep 3
  if ui tap "Download &amp; Install"; then
    sleep 8; snap "cobralink-update-8s"
    sleep 37
    snap "cobralink-update-after-install"
    echo "CobraLink installed after: $(adb shell dumpsys package $P | grep -m1 versionName)"
    echo "----- update log -----"
    adb logcat -d | grep -E "AndroidRuntime|FATAL|PackageInstaller|InstallResult|OTA|Install error|cobralink|ActivityManager: (Killing|Process).*cobralink|ANR" | tail -120
    echo "----------------------"
    if adb logcat -d -b crash | grep -q "$P"; then echo "::error::FAIL: CobraLink crashed during self-update"; crashlog; fail=1; else echo "PASS: no CobraLink crash during self-update"; fi
  fi
else
  echo "No CobraLink update chip on the emulator build (skipping self-update check)"
fi

exit $fail
