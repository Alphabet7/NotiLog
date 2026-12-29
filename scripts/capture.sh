#!/usr/bin/env bash
# Visual check: screenshots of every app + frame-by-frame sheets of NotiLog's swipe/keyboard behaviour.
# Results are pushed to the `ci-screens` branch so they can be inspected without a phone.
set -u
out=screens
rm -rf "$out" && mkdir -p "$out"
cp failshots/* "$out/" 2>/dev/null || true
adb shell settings put secure show_ime_with_hard_keyboard 1 || true
read -r W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
echo "screen ${W}x${H}"

sheet() { # mp4 -> contact sheet png
  ffmpeg -loglevel error -y -i "$1" -vf "fps=6,scale=240:-1,tile=6x3" -frames:v 1 "$2" || true
}
record() { # name seconds -- command...
  local name=$1 secs=$2; shift 2
  adb shell screenrecord --time-limit "$secs" --bit-rate 6000000 "/sdcard/$name.mp4" &
  local rec=$!
  sleep 0.8
  "$@"
  wait $rec
  adb pull "/sdcard/$name.mp4" "$out/$name.mp4" >/dev/null 2>&1 && sheet "$out/$name.mp4" "$out/$name-frames.png"
  rm -f "$out/$name.mp4"
}
swipe_left()  { adb shell input swipe $((W*85/100)) $((H*55/100)) $((W*15/100)) $((H*55/100)) 220; sleep "${1:-4}"; }
swipe_right() { adb shell input swipe $((W*15/100)) $((H*55/100)) $((W*85/100)) $((H*55/100)) 220; sleep "${1:-4}"; }
back()        { adb shell input keyevent KEYCODE_BACK; sleep "${1:-2}"; }
shot()        { adb exec-out screencap -p > "$out/$1.png"; }

for app in notilog bambu vesc shots quota; do
  apk="apps/$app/build/outputs/apk/release/$app-release.apk"
  [ -f "$apk" ] || continue
  adb install -r -g "$apk" >/dev/null
done

# Seed a few notifications so the log isn't empty (posted by the shell; logged once access is granted).
adb shell cmd notification allow_listener com.prabhjot.notilog/com.prabhjot.notilog.service.NotificationLoggerService || true
for i in 1 2 3 4 5; do
  adb shell cmd notification post -S bigtext -t "Test sender $i" "tag$i" "Message number $i about the e-bike grease and the print" >/dev/null 2>&1 || true
done

adb shell am start -n com.prabhjot.notilog/.MainActivity >/dev/null; sleep 6
shot notilog-1-log
record notilog-2-swipe-to-ask 6 swipe_left 5
shot notilog-3-ask-keyboard
record notilog-4-swipe-back-with-keyboard 5 swipe_right 4
shot notilog-5-back-on-log
swipe_left 3
back 1; shot notilog-6-back-closes-keyboard
back 2; shot notilog-7-back-returns-to-log
# Expand the first notification row and show its actions, then swipe it right (save).
adb shell input tap $((W/2)) $((H*72/100)); sleep 2; shot notilog-8-expanded-row
adb shell input swipe $((W*20/100)) $((H*72/100)) $((W*85/100)) $((H*72/100)) 300; sleep 2; shot notilog-9-after-swipe-save
back 2; shot notilog-10-back-collapses
back 2; shot notilog-11-back-again
adb shell am force-stop com.prabhjot.notilog

for app in bambu vesc shots; do
  adb shell monkey -p "com.prabhjot.$app" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7
  shot "$app-1-launch"
  back 2; shot "$app-2-after-back"
  adb shell am force-stop "com.prabhjot.$app"
done

# Quota: empty state, add sheet, then sample data (emulator-only demo seed), expanded card, settings, dark mode.
Q=com.prabhjot.quota
ui() { python3 scripts/ui.py "$@"; }
adb shell pm clear $Q >/dev/null; adb shell pm grant $Q android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell am start -n $Q/.MainActivity >/dev/null; sleep 6
shot quota-1-empty
ui tap "Add account" && sleep 2 && shot quota-2-add-sheet
ui tap "Antigravity" && sleep 2 && shot quota-2b-antigravity-guide
back 2
adb shell am force-stop $Q
adb shell am start -n $Q/.MainActivity --ez demo true >/dev/null; sleep 7
shot quota-3-home
ui tap "Widget style" && sleep 4 && shot quota-3b-widget-style
back 2; shot quota-3c-back-from-style
ui tap "Claude" && sleep 2 && shot quota-4-expanded
adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*25/100)) 400; sleep 2; shot quota-5-scrolled
back 2; back 2  # collapse the card, then scroll to top
ui tap "Settings" && sleep 2 && shot quota-6-settings
adb shell am force-stop $Q
adb shell cmd uimode night yes; sleep 2
adb shell am start -n $Q/.MainActivity >/dev/null; sleep 6
shot quota-7-home-dark
adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*25/100)) 400; sleep 2; shot quota-8-dark-scrolled
adb shell am force-stop $Q
# Widgets page: every widget at every size, rendered from the real widget code (dark, then light).
for mode in yes no; do
  adb shell cmd uimode night $mode; sleep 2
  tag=$([ $mode = yes ] && echo dark || echo light)
  adb shell am start -n $Q/.MainActivity --es screen widgets >/dev/null; sleep 6
  for i in 1 2 3 4 5 6 7 8 9; do
    shot quota-w-$tag-$i
    adb shell input swipe $((W/2)) $((H*85/100)) $((W/2)) $((H*20/100)) 500; sleep 2
  done
  adb shell am force-stop $Q
done
# The owner's phone uses larger text and English (Canada), whose "a.m." is wider: home, card, widgets at 1.3x.
adb shell settings put system font_scale 1.3; sleep 3
adb shell cmd locale set-app-locales $Q --user 0 --locales en-CA; sleep 1
adb shell am start -n $Q/.MainActivity >/dev/null; sleep 7; shot quota-big-home
ui tap "Claude" && sleep 3 && shot quota-big-expanded
adb shell am force-stop $Q
adb shell am start -n $Q/.MainActivity --es screen widgets >/dev/null; sleep 6
for i in 1 2 3 4 5 6 7 8 9; do
  shot quota-w-big-$i
  adb shell input swipe $((W/2)) $((H*85/100)) $((W/2)) $((H*20/100)) 500; sleep 2
done
adb shell am force-stop $Q
# A real widget on the real home screen: add it, then switch styles in the app and check it follows.
adb shell cmd uimode night yes; sleep 2
adb shell am start -n $Q/.widget.WidgetConfigActivity --es kind OVERVIEW >/dev/null; sleep 5
shot quota-w-config-overview
ui tap "Add to home screen"; sleep 4; shot quota-h-0-pin-dialog
ui tap "Add to home screen" || ui tap "Add automatically" || ui tap "Add"
sleep 6; adb shell input keyevent KEYCODE_HOME; sleep 4; shot quota-h-1-placed
# (No force-stop here: Android blanks the widgets of a force-stopped app.)
for s in "Big numbers" "Rings" "Just percentages" "Big bars"; do
  adb shell am start -n $Q/.MainActivity --es screen widgets >/dev/null; sleep 5
  adb shell input swipe $((W/2)) $((H*30/100)) $((W/2)) $((H*90/100)) 200; adb shell input swipe $((W/2)) $((H*30/100)) $((W/2)) $((H*90/100)) 200; sleep 2
  for _ in 1 2 3 4 5; do ui tap "Use $s" && break; adb shell input swipe $((W/2)) $((H*75/100)) $((W/2)) $((H*45/100)) 500; sleep 1; done
  sleep 2; [ "$s" = Rings ] && shot quota-h-picker
  adb shell input keyevent KEYCODE_HOME; sleep 4; shot "quota-h-$(echo "$s" | tr ' ' '-')"
done
ui tap "Refresh"; sleep 3; shot quota-h-after-refresh-tap
adb shell cmd uimode night no
adb shell cmd locale set-app-locales $Q --user 0 --locales ""
adb shell settings put system font_scale 1.0; sleep 2
adb shell am start -n $Q/.widget.WidgetConfigActivity --es kind ACCOUNT >/dev/null; sleep 5
shot quota-w-config
ui tap "Glass" && sleep 3 && shot quota-w-config-glass
adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*30/100)) 400; sleep 2; shot quota-w-config-2
adb shell am force-stop $Q

# LiPo Watch: sample history (emulator-only seed) on top of the photos the live check fetched.
P=com.prabhjot.lipo
adb install -r -g apps/lipo/build/outputs/apk/release/lipo-release.apk >/dev/null
adb shell am force-stop $P; adb shell am start -n $P/.MainActivity --ez demo true >/dev/null; sleep 7; shot lipo-1-home
ui tap "6S 9500mAh 90C" && sleep 3 && shot lipo-2-sale
adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*25/100)) 400; sleep 2; shot lipo-3-sale-scrolled
adb shell cmd statusbar expand-notifications; sleep 2; shot lipo-4-alert; adb shell cmd statusbar collapse
adb shell am force-stop $P; adb shell cmd uimode night yes; adb shell settings put system font_scale 1.3; sleep 3
adb shell am start -n $P/.MainActivity --ez demo true >/dev/null; sleep 7; shot lipo-5-dark-big-home
ui tap "4S 8000mAh 120C" && sleep 3 && shot lipo-6-dark-big-detail
adb shell am force-stop $P; adb shell cmd uimode night no; adb shell settings put system font_scale 1.0; sleep 2

# CobraLink + HUD Studio: every tab, light and dark (layout/design review without a phone).
for mode in no yes; do
  adb shell cmd uimode night $mode; sleep 2
  tag=$([ $mode = yes ] && echo dark || echo light)
  for P in com.prabhjot.cobralink com.prabhjot.hudstudio; do
    apk="apps/${P#com.prabhjot.}/build/outputs/apk/release/${P#com.prabhjot.}-release.apk"
    [ -f "$apk" ] || continue
    adb install -r -g "$apk" >/dev/null
  done
  P=com.prabhjot.cobralink
  adb shell am force-stop $P; adb shell am start -n $P/com.cobralink.app.MainActivity >/dev/null 2>&1; sleep 7
  shot "cobralink-$tag-1-connect"
  for t in Settings Curves Logs Console; do ui tap "$t" && sleep 3 && shot "cobralink-$tag-tab-$t"; done
  ui tap "Settings" && sleep 2 && ui tap "Current Limiting" && sleep 2 && shot "cobralink-$tag-editor" && back 2
  P=com.prabhjot.hudstudio
  adb shell am force-stop $P; adb shell am start -n $P/com.veschud.studio.MainActivity >/dev/null 2>&1; sleep 8
  shot "hudstudio-$tag-1-style"
  adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*30/100)) 400; sleep 2; shot "hudstudio-$tag-1b-style-scrolled"
  for t in Tune Export Settings; do ui tap "$t" && sleep 3 && shot "hudstudio-$tag-tab-$t"; done
done
adb shell cmd uimode night no

ls -la "$out"
if [ -n "${GH_TOKEN:-}" ]; then
  cd "$out" && git init -q && git checkout -q -b ci-screens && git add -A \
    && git -c user.name=ci -c user.email=ci@localhost commit -qm "screens for ${GITHUB_SHA:-local}" \
    && git push -q -f "https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git" ci-screens \
    && echo "screens pushed to ci-screens"
fi
