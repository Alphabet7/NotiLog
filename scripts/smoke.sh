#!/usr/bin/env bash
# Launches every app on the emulator twice (fresh, then with all permissions granted)
# and fails if any of them crashes. Prints the crash so it can be fixed.
set -u
fail=0
adb shell settings put global package_verifier_user_consent -1 >/dev/null 2>&1 || true
for dir in apps/*/; do
  app=$(basename "$dir")
  apk="$dir/build/outputs/apk/release/$app-release.apk"
  pkg="com.prabhjot.$app"
  [ -f "$apk" ] || continue
  for pass in fresh granted; do
    adb uninstall "$pkg" >/dev/null 2>&1 || true
    if [ "$pass" = granted ]; then adb install -r -g "$apk" >/dev/null; else adb install -r "$apk" >/dev/null; fi
    adb logcat -c
    adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
    sleep 12
    crash=$(adb logcat -d -b crash 2>/dev/null)
    fatal=$(adb logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|AndroidRuntime|$pkg.*(crash|died)|Fatal signal" | head -80)
    if ! adb shell pidof "$pkg" >/dev/null 2>&1 || [ -n "$crash" ]; then
      echo "::error::$app crashed on launch ($pass)"
      echo "----- $app ($pass) crash log -----"
      echo "$crash"
      echo "$fatal"
      echo "----------------------------------"
      fail=1
    else
      echo "$app ($pass): launched OK"
    fi
    adb shell am force-stop "$pkg"
  done
done
exit $fail
