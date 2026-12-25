#!/usr/bin/env bash
# Runs the phone tours (app/src/androidTest) on the connected phone or emulator and collects their
# pictures, exported files and log in phone-test/. Fails when a tour found something.
set -uo pipefail
out=phone-test
mkdir -p "$out"
app=com.insula.gramtools
adb install -r -g app/build/outputs/apk/release/app-release.apk || exit 1
adb install -r -g app/build/outputs/apk/androidTest/release/app-release-androidTest.apk || exit 1
# -g allows everything; the phone's songs are left for the tour to be asked about.
for p in READ_MEDIA_AUDIO READ_EXTERNAL_STORAGE; do adb shell pm revoke $app android.permission.$p 2> /dev/null; done
for s in window_animation_scale transition_animation_scale; do adb shell settings put global "$s" 0; done
adb shell svc power stayon true
# As the phone has it a while after installing: the code the app lists is made ready ahead of time.
adb shell monkey -p $app -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 8
adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE "$app/androidx.profileinstaller.ProfileInstallReceiver" | tail -1
sleep 2; adb shell am force-stop $app
adb shell cmd package compile -m speed-profile -f $app
adb shell dumpsys package dexopt | grep -A4 "\[$app\]" | head -6
adb logcat -c
# What the tours write down, as they go (so it's here even if the phone stops).
adb logcat -v time -s PhoneTest GramTools AndroidRuntime:E &
live=$!
# A commit that says "[only c_editor h_voice]" runs just those tours.
only=$(printf '%s' "${COMMIT_MESSAGE:-}" | sed -n 's/.*\[only \([A-Za-z_ ]*\)\].*/\1/p' | head -1)
if [ -n "$only" ]; then
  list=""
  for t in $only; do list="$list,$app.ToursTest#$t"; done
  set -- -e class "${list#,}"
fi
# A commit that says "[pictures]" gets a small copy of every picture in the log.
case "${COMMIT_MESSAGE:-}" in *"[pictures]"*) set -- "$@" -e pictures log ;; esac
adb shell am instrument -w -r "$@" "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee "$out/instrument.txt"
kill "$live"
adb logcat -d -v time > "$out/log.txt"
adb root > /dev/null 2>&1 && sleep 3 && adb wait-for-device
adb pull "/sdcard/Android/data/$app/files/phone-test/." "$out/" || true
grep -E "^(OK|FAILURES|Tests run)|crashed|INSTRUMENTATION_FAILED" "$out/instrument.txt"
cat "$out"/*-problems.txt 2>/dev/null
grep -q "^OK (" "$out/instrument.txt"
