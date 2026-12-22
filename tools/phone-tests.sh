#!/usr/bin/env bash
# Runs the phone tours (app/src/androidTest) on the connected phone or emulator and collects their
# pictures, exported files and log in phone-test/. Fails when a tour found something.
set -uo pipefail
out=phone-test
mkdir -p "$out"
app=com.insula.gramtools
adb install -r -g app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
for s in window_animation_scale transition_animation_scale; do adb shell settings put global "$s" 0; done
adb logcat -c
# What the tours write down, as they go (so it's here even if the phone stops).
adb logcat -v time -s PhoneTest GramTools AndroidRuntime:E &
live=$!
adb shell am instrument -w -r "$@" "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/instrument.txt"
kill "$live"
adb logcat -d -v time > "$out/log.txt"
adb root > /dev/null 2>&1 && sleep 3 && adb wait-for-device
adb pull "/sdcard/Android/data/$app/files/phone-test/." "$out/" || true
grep -E "^(OK|FAILURES|Tests run)|crashed|INSTRUMENTATION_FAILED" "$out/instrument.txt"
cat "$out"/*-problems.txt 2>/dev/null
grep -q "^OK (" "$out/instrument.txt"
