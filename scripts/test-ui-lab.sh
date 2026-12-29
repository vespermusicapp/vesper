#!/bin/sh
# Run after assembling the opt-in debug APK. Never install over the daily app.
set -eu
app=in.nishantapps.vesper.uilab
apk=app/build/outputs/apk/debug/app-debug.apk
grep -Eq '"applicationId"[[:space:]]*:[[:space:]]*"in\.nishantapps\.vesper\.uilab"' app/build/outputs/apk/debug/output-metadata.json || {
    echo "Build first with ./gradlew -PvesperUiLab=true :app:assembleDebug" >&2
    exit 1
}
adb install -r "$apk"
adb shell am start -W -n "$app/in.nishantapps.vesper.sandbox.UiLab"
for attempt in $(seq 1 20); do
    pid=$(adb shell pidof "$app:ui_worker" | tr -d '\r' || true)
    if [ -n "$pid" ] && adb logcat -d --pid="$pid" UiWorker:I '*:S' | grep -F 'First Compose draw in isolated worker'; then
        adb shell ps -A | grep -F "$app"
        exit 0
    fi
    sleep 1
done
echo "Isolated worker did not report a verified Compose draw" >&2
adb logcat -d -t 1000 UiWorker:E AndroidRuntime:E '*:S' | tail -40
exit 1
