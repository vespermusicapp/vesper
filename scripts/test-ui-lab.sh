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
for pack in Orbit Paper; do
    adb shell am start -S -W -n "$app/in.nishantapps.vesper.sandbox.UiLab" --es pack "$pack"
    passed=false
    for attempt in $(seq 1 25); do
        pid=$(adb shell pidof "$app" | tr -d '\r' || true)
        if [ -n "$pid" ] && adb logcat -d --pid="$pid" UiLab:I '*:S' | grep -F "INTERNET denied pack=$pack"; then
            adb shell ps -A | grep -F "$app"
            passed=true
            break
        fi
        sleep 1
    done
    if [ "$passed" != true ]; then
        echo "No verified frame for $pack" >&2
        adb logcat -d UiLab:W UiWorker:E AndroidRuntime:E '*:S' | tail -35
        exit 1
    fi
done
