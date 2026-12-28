#!/usr/bin/env bash
# Drives Infall through every screen on the CI emulator, takes pictures and fails on any crash or lost back press.
set -u
ADB=$(command -v adb)
# Which edition: "own" is the one from the repository, "shop" the one for Google Play with a pretend till, "store" the same with Google's.
EDITION=${EDITION:-own}
PKG=com.prabhjot.infall; [ "$EDITION" = own ] || PKG=app.infall.blackhole
APK=apks/$EDITION.apk
OUT=${OUT:-/tmp/shots}; mkdir -p "$OUT"
fail=0
UI="python3 scripts/ui.py"
say() { echo "== $(date +%T) $*"; }
# If the emulator itself dies there is nothing left to test: say so and show the last log lines.
adb() { timeout 40 "$ADB" "$@"; }
emu() { [ "$(timeout 10 "$ADB" get-state 2>/dev/null)" = device ] && return; echo "::error::the emulator itself died ($1)"; tail -40 "$OUT"/log-*.txt; sudo dmesg | tail -15; pgrep -af qemu | cut -c1-120; exit 3; }
bad() { echo "::error::$*"; fail=1; adb logcat -d -b crash | head -60; }
shot() { emu "$1"; adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null; echo "$(date +%T) shot $1"; }
front() { adb shell dumpsys activity activities 2>/dev/null | grep -m1 -E "topResumedActivity|mResumedActivity" | grep -q "$PKG"; }
alive() { adb shell pidof $PKG >/dev/null 2>&1 || { bad "$1: the app died"; return 1; }; }
stays() { front || bad "$1: the app left the screen"; }
back() { adb shell input keyevent BACK; sleep 2; }
open() { adb shell am start -n $PKG/com.prabhjot.infall.MainActivity --ez awake true --ez chatty true "$@" >/dev/null; }
quit() { adb shell am force-stop $PKG; }
# scrolls the open panel until the words are in sight, then taps them
seek() { for _ in 1 2 3 4 5 6 7 8 9; do $UI tap "$1" >/dev/null 2>&1 && return 0; adb shell input swipe 270 1090 270 800 900; sleep 2; done; echo "(could not find '$1' in the panel)"; return 1; }
tap() { $UI tap "$1" || { echo "(could not find '$1')"; return 1; }; }

adb shell settings put global package_verifier_user_consent -1 >/dev/null 2>&1
adb shell wm size "${SIZE:-540x1200}"; adb shell wm density "${DENSITY:-193}"
adb shell settings put system font_scale 1.3
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 0
adb uninstall $PKG >/dev/null 2>&1
adb install -r "$APK" || exit 1
adb logcat -c
(timeout 1500 "$ADB" logcat -v time Infall:V AndroidRuntime:E libc:F DEBUG:F ActivityManager:W *:S > "$OUT/log-${PART:-all}.txt" 2>/dev/null &)

part_space() {
say "open space"
open --ef step 0.4
sleep 6; shot 01-start-early; sleep 14; shot 02-start; alive start || exit 1
adb logcat -d -s Infall:* | head -60
sleep 20; shot 03-space

say "labels and back"
tap "What am I seeing?"; sleep 6; shot 04-labels
back; alive labels; stays labels; sleep 2; shot 05-after-labels-back

say "shape it"
tap "Shape the hole"; sleep 5; shot 06-tune
tap "Quasar"; sleep 10; shot 07-tune-quasar
adb shell input swipe 270 1050 270 700 400; sleep 3; shot 08-tune-scrolled
back; stays tune; sleep 12; shot 09-quasar
tap "Shape the hole"; sleep 2; tap "Ember"; back; stays "tune again"
}

part_feed() {
say "feeding"
open --ef step 0.4; sleep 14; quit; open --ef step 0.07; sleep 14
tap "Feed it"; sleep 4; shot 10-tray
tap "Star"; back; for i in 1 2 3 4 5 6 7 8; do sleep 6; shot "11-star-$i"; done
tap "Feed it"; sleep 3; adb shell input swipe 361 850 420 380 300; for i in 1 2 3; do sleep 7; shot "12-thrown-$i"; done
adb shell input swipe 480 850 60 850 300; sleep 3; shot 13-tray-end; tap "RC truck"; for i in 1 2 3 4 5 6 7; do sleep 1; shot "14-truck-$i"; done; back
tap "Feed it"; sleep 2; shot 14-ledger; stays tray; alive feeding
adb logcat -d -s Infall:* | grep stats | tail -3
}

part_refused() {
say "window, camera refused"
open --ef step 0.4; sleep 12
tap "Window"; sleep 4; shot 13-window-ask
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -oE 'text="[^"]+"' | head -12
tap "Don’t allow" || tap "Don't allow"; sleep 8; shot 14-window-tilt; alive window
back; stays window

say "room, camera refused"
tap "Room"; sleep 4; shot 15-room-ask
tap "Don’t allow" || tap "Don't allow"; sleep 5; shot 16-room-refused; alive room
back; stays "room refused"; sleep 2; shot 17-back-in-space

say "back leaves from open space"
back; sleep 2; if front; then bad "back did not leave the app from its main screen"; fi
}

# The controls of a ride sit in one row at the bottom; the screen reader's dump can't be used there because the picture never rests.
LOOKBACK="${LOOKBACK:-135 1055}"; MID="${MID:-270 1045}"; LEAVE="${LEAVE:-405 1055}"
hold() { adb shell input swipe $1 $1 "$2"; }
stats() { adb logcat -d -s Infall:* | grep stats | tail -"${1:-3}" | cut -c1-260; }

part_fall() {
say "fall in, nobody steering"
quit; open --ef step 0.3; sleep 14
tap "Fall in"
for i in $(seq -w 1 26); do sleep 3; shot "20-fall-$i"; done
stats 20
alive fall; back; stays fall; sleep 6; shot 21-home-again
}

part_steer() {
say "fall in and steer"
quit; open --ef step 0.2; sleep 14
tap "Fall in"; sleep 5; shot 22-steer-1
adb shell input swipe 270 600 60 500 500; sleep 2; shot 22-steer-2-looked
adb shell input tap $LOOKBACK; sleep 6; shot 22-steer-3-back
hold "$MID" 5000; shot 22-steer-4-burnt
adb shell input tap $LOOKBACK; sleep 6; (hold "$MID" 9000 &); for i in 5 6 7; do sleep 3; shot "22-steer-$i-burning"; done; alive steer; stats
for i in 1 2 3 4 5 6; do sleep 5; shot "23-steer-on-$i"; done
adb shell input tap $LEAVE; sleep 6; shot 24-steer-home; alive "steer home"; stays "steer home"
tap "Fall in"; sleep 6; back; stays "back from a fall"; tap "Fall in"; sleep 3; back; stays "again"; alive "again"
}

part_ring() {
say "through the ring, then on into the next hole"
quit; open --ef step 0.3 --es act ring
for i in $(seq -w 1 27); do sleep 4; shot "25-ring-$i"; done; stats 6
alive ring; back; stays ring
}

part_other() {
say "the other way out, then fall again"
quit; open --ef step 0.3 --es act other
for i in $(seq -w 1 27); do sleep 4; shot "26-other-$i"; done; stats 6; alive other
tap "Fall into this one" || adb shell input tap 270 940; for i in 1 2 3 4 5 6 7 8; do sleep 5; shot "27-again-$i"; done; alive again; stats
back; stays again
}

part_hover() {
say "bend time"
quit; open --ef step 0.25; sleep 14
tap "Bend time"; for i in 1 2 3 4 5 6; do sleep 3; shot "28-hover-$i"; done
(timeout 200 "$ADB" shell input swipe $MID $MID 95000 &)
for i in $(seq -w 1 22); do sleep 3; shot "29-sink-$i"; done; stats 12; alive hover
sleep 30; shot 29-sink-end; stats 2
back; sleep 7; shot 29-up; alive "came up"
quit; open --ef step 0.25; sleep 14; tap "Bend time"; sleep 14; hold "$MID" 14000; adb shell input tap $LEAVE; sleep 9; shot 29-later; stays "hover up"
back; sleep 3; shot 29-today; stays "back to today"; alive today
}

part_crash() {
say "two holes"
quit; open --ef step 0.2; sleep 14
tap "Collide"; for i in $(seq -w 1 18); do sleep 3; shot "38-crash-$i"; done; stats 10; alive crash
tap "Collide"; sleep 6; back; stays "crash back"; sleep 4; shot 38-crash-stopped; alive "crash stopped"
tap "Window"; sleep 8; tap "Collide"; sleep 9; shot 38-crash-window; alive "crash window"
}

part_door() {
say "a doorway in the room"
adb shell pm grant $PKG android.permission.CAMERA; quit; open --es place ROOM --ef step 0.12; sleep 26
tap "Doorway"; for i in 1 2 3 4 5; do sleep 4; shot "36-door-$i"; done; stats 2; alive door
back; sleep 4; shot 36-door-closed; stays "door closed"
tap "Doorway"; sleep 12; tap "Step through" || adb shell input tap 340 1120; for i in $(seq -w 1 12); do sleep 3; shot "37-far-$i"; done; stats 3; alive "far side"
back; for i in 1 2 3 4 5; do sleep 4; shot "37-home-$i"; done; stays "home through the door"; stats 3
back; sleep 3; stays "door shut"; shot 37-shut
for w in 3 4; do tap "Doorway"; sleep 12; tap "Step through"; sleep 14; shot "37-world-$w"; adb shell input keyevent HOME; sleep 3; open --es place ROOM; sleep 8; shot "37-world-$w-again"; alive "world $w"; back; sleep 16; back; sleep 3; done
}

# The one meant to frighten: from the card that asks, through every part, to the way home; and the one in the room.
part_deep() {
say "the real one"
quit; open --ef step 0.25; sleep 14
tap "Face the real one"; sleep 3; shot 72-deep-ask; back; stays "asking"; tap "Face the real one"; sleep 2; tap "Go"
for i in $(seq -w 1 44); do sleep 3; shot "72-deep-$i"; done; stats 40; alive deep
back; stays "back from the real one"; sleep 6; shot 72-deep-home
say "turn back and get away"
tap "Face the real one"; sleep 2; tap "Go"; sleep 22; adb shell input swipe 270 1080 270 1080 14000; sleep 2; shot 72-deep-away; stats 4; sleep 14; shot 72-deep-away-2; alive away
}
part_deep2() {
say "the end of it"
quit; open --ef step 0.2 --es act deep --ef at 196; sleep 10
for i in 1 2 3; do hold "$MID" 1500; shot "73-push-$i"; done; stats 3
for i in $(seq -w 1 34); do sleep 3; shot "73-end-$i"; done; stats 14; alive "deep end"
tap "Go home"; sleep 7; shot 73-home; stays "went home"; alive "went home"
}
part_stalk() {
say "the one in the room"
adb shell pm grant $PKG android.permission.CAMERA; quit; open --es place ROOM --ef step 0.12; sleep 26
tap "Don’t look away"; sleep 3; shot 74-stalk-ask; tap "Go"; for i in $(seq -w 1 36); do sleep 3; shot "74-stalk-$i"; done; stats 30; alive stalk
back; sleep 5; shot 74-stalk-back; stays "stalk back"; stats 2
say "true sizes"
tap "Shape the hole"; sleep 3; seek "Earth"; sleep 7; shot 75-earth
tap "Shape the hole"; sleep 3; seek "Neptune"; sleep 7; shot 75-neptune; alive sizes; back; stays "sizes"
}
part_wall() {
say "wallpaper"
quit; open --ef step 0.3; sleep 14; tap "Shape the hole"; sleep 3; for _ in 1 2 3 4 5; do adb shell input swipe 270 1090 270 800 900; sleep 2; done; shot 76-wall-row; seek "Use it as your wallpaper"; sleep 9; shot 76-wall-preview
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -oE '(text|content-desc)="[^"]+"' | head -20
tap "Set wallpaper" || tap "Set"; sleep 4; shot 76-wall-where; tap "Home screen" || tap "Home and lock screens" || tap "Home and lock screen"; sleep 6; adb shell input keyevent HOME; sleep 10; shot 76-wall-home; adb shell dumpsys wallpaper | grep -i -m3 infall
adb logcat -d -b crash | head -20
}

# The old way of following light against the new one, on the same frames, at the Pixel's real picture size.
part_race() {
say "old way against new way"
adb shell wm size 1080x2404; adb shell wm density 386; sleep 5
adb shell pm grant $PKG android.permission.CAMERA
r() { name=$1; wait=$2; shift 2; quit; open --ez race true --ez panel true --ef detail 1.0 "$@"; sleep "$wait"; shot "71-race-$name"; adb logcat -d -s Infall:* | grep "race " | tail -8; alive "race $name"; }
r space 110 --ef step 0.05
r fall 170 --ef step 0.1 --es act ring --ef skip 20
r crash 120 --ef step 0.1 --es act crash --ef skip 14
r room 130 --ef step 0.1 --es place ROOM
adb logcat -d -s Infall:* | grep -c "race " | grep -q "^0" && bad "nothing was timed"
}

part_film() {
say "film it"
quit; adb shell rm -rf /sdcard/Movies/Infall; open --ef step 0.1; sleep 14
tap "Film this" || bad "no film button"; sleep 2; shot 46-film-on
tap "Collide"; for i in 1 2 3 4 5; do sleep 5; shot "46-film-$i"; done
adb shell input tap ${FILMSTOP:-494 106}; sleep 5; shot 46-film-saved; tap "Watch" ; sleep 5; shot 46-film-watch; adb shell input keyevent BACK; sleep 2
adb logcat -d -s Infall:* | grep -i film; adb shell ls -la /sdcard/Movies/Infall
f=$(adb shell ls /sdcard/Movies/Infall | head -1 | tr -d '\r'); [ -n "$f" ] && adb pull "/sdcard/Movies/Infall/$f" "$OUT/film.mp4" >/dev/null || bad "no film was saved"
python3 - "$OUT/film.mp4" <<'P' || bad "the film is broken"
import sys
b=open(sys.argv[1],'rb').read(); print(len(b),'bytes; moov',b.find(b'moov')>0,'video',b.count(b'vide'),'sound',b.count(b'soun')); sys.exit(0 if b.find(b'moov')>0 and len(b)>200000 else 1)
P
alive film
}

part_crashroom() {
say "two holes in the room"
adb shell pm grant $PKG android.permission.CAMERA; quit; open --es place ROOM --ef step 0.2; sleep 24; shot 39-room-0
tap "Collide"; for i in $(seq -w 1 18); do sleep 3; shot "39-roomcrash-$i"; done; stats 10; alive "room crash"; back; stays "room crash"
}

part_room() {
say "room, camera allowed"
quit; adb shell pm grant $PKG android.permission.CAMERA; open --ef step 0.4; sleep 10
tap "Room"; for i in 1 2 3 4; do sleep 8; shot "30-room-$i"; done; alive "room open"
quit; open --es place ROOM --ef step 0.07; sleep 20; shot 31-room-before
tap "Feed it"; sleep 2; adb shell input swipe 480 850 60 850 300; sleep 3; tap "RC truck"; for i in 1 2 3 4 5 6; do sleep 2; shot "31-room-fed-$i"; done; back; adb logcat -d -s Infall:* | grep stats | cut -c1-24,120-330 | tail -30
quit; open --es place ROOM --ef step 0.4; sleep 20
tap "Let it eat the room"; for i in 1 2 3 4 5; do sleep 9; shot "32-eaten-$i"; done; alive eaten
back; stays "eaten"; sleep 8; shot 33-room-back
}

part_room2() {
say "falling in from the room"
adb shell pm grant $PKG android.permission.CAMERA; open --es place ROOM --ef step 0.4; sleep 22; shot 33-room-before
tap "Fall in"; for i in 01 02 03 04 05 06 07 08 09 10 11 12; do sleep 6; shot "34-room-fall-$i"; done; alive "room fall"
back; stays "room fall"; back; stays "room"; sleep 5; shot 35-space-after-room
}

part_turn() {
say "window, camera allowed"
adb shell pm grant $PKG android.permission.CAMERA; open --ef step 0.4; sleep 12
tap "Window"; sleep 14; shot 40-window; alive "window open"

say "rotation"
for r in 1 3 0; do adb shell settings put system user_rotation $r; sleep 9; shot "50-rotate-$r"; alive "rotate $r"; done
back; adb shell settings put system user_rotation 1; sleep 9; shot 51-space-wide
tap "What am I seeing?"; sleep 4; shot 52-labels-wide; back
tap "Shape the hole"; sleep 4; shot 53-tune-wide; back
adb shell settings put system user_rotation 0; sleep 4

}

part_away() {
say "background and back"
adb shell pm grant $PKG android.permission.CAMERA
for p in SPACE ROOM GLASS; do
  quit; open --es place $p --ef step 0.4; sleep 12; adb shell input keyevent HOME; sleep 5; open; sleep 10; shot "60-return-$p"; alive "return $p"; stays "return $p"
done
}

mash() {
say "random taps, seed $1"
quit; open --ef step 0.4; sleep 25
adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS|Graphics|Native Heap|Java Heap" | head -5
timeout 200 "$ADB" shell monkey -p $PKG --throttle 250 --pct-touch 40 --pct-motion 35 --pct-pinchzoom 25 --ignore-timeouts -s "$1" "${MONKEY:-700}" 2>&1 | grep -vE "Allowing|Sending|^ *//" | tail -8
sleep 6; adb shell dumpsys meminfo $PKG | grep -E "TOTAL PSS|Graphics|Native Heap|Java Heap" | head -5
adb shell dumpsys activity lastanr-traces 2>/dev/null | grep -m1 -A26 '"main"'
shot "70-after-monkey-$1"; adb shell pidof $PKG >/dev/null || echo "(app not running after monkey: it may have been backed out)"
}
part_long() { mash 42; }
part_long2() { mash 7; }
part_long3() { mash 1234; }

# Hand-over pictures at the phone's real size. Slow here, so every frame advances by a fixed 1/30 s and the picture is sharp.
part_beauty() {
say "real size"
adb shell wm size 1344x2992; adb shell wm density 480; adb shell settings put system font_scale 1.0
adb shell pm grant $PKG android.permission.CAMERA
open --ef detail 0.74 --ef step 0.5; sleep 75; shot 80-space
adb logcat -d -s Infall:* | grep stats | tail -2
}

# A big tablet held sideways, and a small phone with large text.
part_tablet() {
adb shell pm grant $PKG android.permission.CAMERA
adb shell wm size 1480x924; adb shell wm density 140; adb shell settings put system font_scale 1.3; sleep 6
open --ef step 0.3; sleep 14; shot 86-tab-space
tap "Feed it"; sleep 3; shot 86-tab-tray; back; sleep 2
tap "Shape the hole"; sleep 6; shot 86-tab-tune; back; sleep 2
tap "Window"; sleep 10; shot 86-tab-window
tap "Room"; sleep 14; shot 86-tab-room
tap "Fall in"; sleep 14; shot 86-tab-fall; back; sleep 3; back; sleep 4
tap "Bend time"; sleep 22; shot 86-tab-hover; back; sleep 8; tap "Collide"; sleep 9; shot 86-tab-crash; back; alive "tablet"
}
part_small() {
adb shell wm size 720x1280; adb shell wm density 360; adb shell settings put system font_scale 1.3; sleep 6
open --ef step 0.3; sleep 14; shot 87-small-space
tap "Feed it"; sleep 3; shot 87-small-tray; back; sleep 2
tap "Shape the hole"; sleep 6; shot 87-small-tune; back; sleep 2
tap "Fall in"; sleep 6; shot 87-small-fall; sleep 30; shot 87-small-fall-2; back; sleep 4
tap "Bend time"; sleep 22; shot 87-small-hover; back; sleep 8; tap "Collide"; sleep 9; shot 87-small-crash; back; alive "small phone"
quit; open --ef step 0.3 --es act other; sleep 100; shot 87-small-arrived; alive "small arrived"
adb shell pm grant $PKG android.permission.CAMERA; quit; open --es place ROOM --ef step 0.2; sleep 30; shot 87-small-room; tap "Doorway"; sleep 14; shot 87-small-door; alive "small door"
}

# A real recording. The runner draws only a few frames a second, so every frame advances the scene by exactly 1/30 s
# and the recorded frames are then played back at 30 per second.
# Pictures at the Pixel 10 Pro XL's real size, one scene each, for people to look at.
big() { name=$1; wait=$2; n=$3; gap=$4; shift 4
  adb shell settings put global hide_error_dialogs 1; adb shell wm size 1344x2992; adb shell wm density 480; sleep 6
  quit; open --ez bare true --ef frame 0.0333 --ef detail 0.5 "$@"; sleep "$wait"
  for i in $(seq 1 "$n"); do adb exec-out screencap -p > "$OUT/$name-$i.png"; sleep "$gap"; done
  }
part_big_ring() { big 81-ring 60 9 30 --es act ring --ef skip 24; }
part_big_out() { big 82-out 60 9 30 --es act other --ef skip 50; }
part_big_crash() { big 83-crash 60 9 25 --es act crash --ef skip 16; }
part_big_crashroom() { adb shell pm grant $PKG android.permission.CAMERA; big 84-roomcrash 70 9 25 --es place ROOM --es act crash --ef skip 14; }
part_big_door() { adb shell pm grant $PKG android.permission.CAMERA; big 85-door 80 3 15 --es place ROOM --es act door --ef skip 4; big 86-far 100 4 15 --es place ROOM --es act far --ef skip 8; }
part_big_hover() { big 87-hover 60 10 25 --es act hover --ef skip 14; }

# The words belong in these, so they are recorded with them.
part_big_deep() { big 88-deep-a 50 10 7 --es act deep --ef at 27; big 88-deep-b 45 8 7 --es act deep --ef at 62; }
part_big_deep2() { big 88-deep-c 50 6 12 --es act deep --ef at 128; big 88-deep-d 50 10 7 --es act deep --ef at 196; big 88-deep-e 50 8 7 --es act deep --ef at 226; }
part_big_stalk() { adb shell pm grant $PKG android.permission.CAMERA; big 89-stalk 60 14 9 --es place ROOM --es act stalk; }
clip() { name=$1; secs=$2; shift 2
  adb shell settings put global hide_error_dialogs 1; adb shell wm size 720x1600; adb shell wm density 257; sleep 4
  quit; adb shell rm -f /sdcard/c.mp4; open --ez bare true --ez stamp true --ef frame 0.0333 --ef detail 0.64 "$@"; sleep 1
  timeout $((secs + 30)) "$ADB" shell screenrecord --bit-rate 16000000 --time-limit "$secs" /sdcard/c.mp4; sleep 2
  adb pull /sdcard/c.mp4 "$OUT/$name.mp4" >/dev/null; ls -la "$OUT/$name.mp4"; }
part_clip_in() { clip clip-1-in 175 --es act ring --ef skip 9.5; }
part_clip_eye() { clip clip-2-eye 175 --es act ring --ef skip 27; }
part_clip_ember() { clip clip-3-ember 175 --es act ring --ef skip 38; }
part_clip_out() { clip clip-4-out 175 --es act other --ef skip 63; }
part_clip_hover() { clip clip-5-hover 175 --es act hover --ef skip 19; }
part_clip_crash() { clip clip-6-crash 178 --es act crash --ef skip 20; }
part_clip_crashroom() { adb shell pm grant $PKG android.permission.CAMERA; clip clip-7-roomcrash 178 --es place ROOM --es act crash --ef skip 21; }
part_clip_door() { adb shell pm grant $PKG android.permission.CAMERA; clip clip-8-door 178 --es place ROOM --es act far; }

part_clip_d1() { clip deep-1-far 178 --es act deep --ef at 20; }
part_clip_d2() { clip deep-2-half 178 --es act deep --ef at 59; }
part_clip_d3() { clip deep-3-home 178 --es act deep --ef at 128; }
part_clip_d4() { clip deep-4-stop 178 --es act deep --ef at 159; }
part_clip_d5() { clip deep-5-clock 178 --es act deep --ef at 184; }
part_clip_d6() { clip deep-6-line 178 --es act deep --ef at 207; }
part_clip_d7() { clip deep-7-last 178 --es act deep --ef at 228; }
part_clip_stalk() { adb shell pm grant $PKG android.permission.CAMERA; clip stalk 178 --es place ROOM --es act stalk --ef skip 33; }

# --- the edition for Google Play
unlock() { open --ef step 0.4; sleep 16; tap "Face the real one"; sleep 3; tap 'Unlock for $4.99' || tap "Unlock"; sleep 4; quit; }
part_shop() {
say "locked: the offer, the free start, and back"
open --ef step 0.4; sleep 16; shot 95-shop-main
tap "Face the real one"; sleep 3; shot 95-shop-offer; back; stays offer; sleep 2; shot 95-shop-closed
tap "Face the real one"; sleep 2; tap "Already bought it? Restore it"; sleep 3; shot 95-shop-restore
tap "See how it starts"; for i in 1 2 3; do sleep 9; shot "95-shop-start-$i"; done
for _ in 1 2 3 4 5 6 7 8 9 10 11 12; do sleep 6; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "That was the start" && break; done
adb shell cat /sdcard/ui.xml | grep -q "That was the start" || bad "the free start never ended"
shot 95-shop-ended; back; stays ended; sleep 2; shot 95-shop-after
say "locked: the one in the room"
adb shell pm grant $PKG android.permission.CAMERA; quit; open --ef step 0.4 --es place ROOM --es act stalk; sleep 25; shot 95-shop-room
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "Unlock" || bad "the one in the room wasn't locked"
say "paying"
tap 'Unlock for $4.99' || tap "Unlock"; sleep 1; shot 95-shop-paying; sleep 3; shot 95-shop-paid
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "Unlock" && bad "still locked after paying"
tap "Go"; sleep 15; shot 95-shop-going; alive paid; quit
say "still open after a restart, past the free start"
open --ef step 0.4 --es act deep --ef at 46; sleep 25; shot 95-shop-past
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "That was the start" && bad "it stopped although it was paid for"
alive shop
}
part_store() {
say "Google's own till on a phone without Google Play: says so, stays usable"
open --ef step 0.4; sleep 16; tap "Face the real one"; sleep 3; shot 96-store-offer
tap "Unlock"; sleep 8; shot 96-store-silent; alive store; stays store
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "answering" || bad "no word about Google Play not answering"
back; stays "store back"; tap "Shape the hole"; sleep 4; for _ in 1 2 3 4 5 6; do adb shell input swipe 270 1090 270 700 300; sleep 1; done; sleep 2; shot 96-store-credits
adb shell dumpsys package $PKG | grep -E "permission\.|versionName|versionCode" | sort -u | head -30
}
# Pictures for the store page: 9 to 16, nothing on them but what the app shows
page() { n=$1; first=$2; count=$3; gap=$4; shift 4; adb shell settings put global hide_error_dialogs 1; adb shell wm size 1080x1920; adb shell wm density 400; adb shell settings put system font_scale 1.15; sleep 3
  adb shell settings put global sysui_demo_allowed 1; adb shell am broadcast -a com.android.systemui.demo -e command enter >/dev/null; adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0900 >/dev/null; adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e fully true -e wifi show -e level 4 -e mobile hide >/dev/null; adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false >/dev/null
  quit; open --ef detail 1.0 --ef frame 0.0333 "$@"; sleep "$first"; for i in $(seq 1 "$count"); do shot "97-page-$n-$i"; sleep "$gap"; done; alive "page $n"; }
part_page1() { unlock; page space 60 3 12 --ez bare true; page deepa 45 5 8 --es act deep --ef at 30; page deepb 40 5 7 --es act deep --ef at 62; }
part_page2() { unlock; page deepc 45 4 12 --es act deep --ef at 131; page deepd 45 6 7 --es act deep --ef at 228; page crash 60 6 14 --es act crash --ef skip 13 --ez bare true; }
part_page3() { unlock; page eye 55 8 14 --es act ring --ef skip 22 --ez bare true; page out 50 4 14 --es act other --ef skip 60 --ez bare true; page main 60 2 10; }

# The repo's shared launch test uses the emulator's software GPU. Infall must not take that emulator down.
part_soft() {
adb shell wm size reset; adb shell wm density reset
for i in 1 2; do quit; adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 12; alive "software GPU $i"; shot "90-soft-$i"; done
sleep 20; shot 91-soft-later; alive "software GPU later"
}

for p in ${PART:-space feed refused fall room room2 turn away long}; do quit; "part_$p"; done
adb logcat -d -s Infall:* | grep "quick way isn't" && bad "the quick way of following light didn't work"
[ -n "$(adb logcat -d -b crash)" ] && bad "a crash was logged"
adb logcat -d -s Infall:* | grep -v stats | tail -60
exit $fail
