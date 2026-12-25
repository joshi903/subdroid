#!/bin/sh
# Usage: smoke.sh <test method>. Installs the built APKs on the running device and keeps the screenshots.
APP=io.github.joshi903.subdroid
SHOTS=/sdcard/Android/media/$APP.smoke/shots
adb install -r "$(find apks/app -name '*.apk')" && adb install -r "$(find apks/smoke -name '*.apk')" || exit 1
adb logcat -G 8M
# The emulator renders in software and is still busy after booting. Give it fewer pixels and time to
# settle, and keep Android's own "System UI isn't responding" dialog from covering the app.
adb shell settings put global hide_error_dialogs 1
adb shell wm size 720x1600
adb shell wm density 280
sleep 45
adb logcat -c
adb shell am instrument -w -e class "$APP.smoke.SmokeTest#$1" -e additionalTestOutputDir "$SHOTS" \
  "$APP.smoke/androidx.test.runner.AndroidJUnitRunner" | tee result.txt
adb pull "$SHOTS" shots
adb logcat -d -b main,system,events,crash | grep -iE "AndroidRuntime|subdroid|ExoPlayer|TestRunner" | grep -v "Searching for node" | tail -3000 > logcat.txt
# With dialogs hidden, look for our own crashes and freezes in the log.
if adb logcat -d -b main,system,crash | grep -E "ANR in $APP( |$)|Process: $APP(,|$)" | tee -a result.txt | grep -q .; then exit 1; fi
grep -q "^OK (" result.txt
