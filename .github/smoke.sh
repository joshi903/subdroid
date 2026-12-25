#!/bin/sh
# Usage: smoke.sh <test method>. Installs the built APKs on the running device and keeps the screenshots.
APP=io.github.joshi903.subdroid
SHOTS=/sdcard/Android/media/$APP.smoke/shots
adb install -r "$(find apks/app -name '*.apk')" && adb install -r "$(find apks/smoke -name '*.apk')" || exit 1
adb logcat -G 8M
adb shell am instrument -w -e class "$APP.smoke.SmokeTest#$1" -e additionalTestOutputDir "$SHOTS" \
  "$APP.smoke/androidx.test.runner.AndroidJUnitRunner" | tee result.txt
adb pull "$SHOTS" shots
adb logcat -d -b main,crash | grep -iE "AndroidRuntime|subdroid|ExoPlayer|TestRunner" | tail -400 > logcat.txt
grep -q "^OK (" result.txt
