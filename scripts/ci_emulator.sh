#!/usr/bin/env bash
set -uo pipefail
mkdir -p fastlane/test_output
result=0
bundle exec fastlane android device_test || result=1
if [ "$SCREENSHOT_API" = "35" ]; then
  bundle exec fastlane android screenshots locales:en-US,hi-IN,mr-IN,es-ES || result=1
fi
if [ "$result" -ne 0 ]; then
  # Only the disposable, uncredentialed emulator is present here.
  adb exec-out screencap -p > fastlane/test_output/failure-screen.png || true
  adb logcat -d -s AndroidRuntime:E VesperCar:D VesperDiscord:W > fastlane/test_output/emulator-errors.txt || true
fi
exit "$result"
