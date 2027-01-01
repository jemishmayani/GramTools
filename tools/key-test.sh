#!/usr/bin/env bash
# What a phone makes of the change of keys (tools/sign-release.sh), tried on the connected one:
# key-test.sh DIR, with old.apk (signed with the old key), new.apk, newer.apk (both with a new one) and
# fake.apk (someone else's key, which the old, public one vouches for).
set -uo pipefail
dir=$1
app=com.insula.gramtools
sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
failed=0
say() { echo "KEY TEST (Android API $sdk): $*"; }
bad() { say "PROBLEM: $*"; failed=1; }
adb root > /dev/null 2>&1; sleep 3; adb wait-for-device
install() { adb install -r "$dir/$1.apk" 2>&1 | tr -d '\r' | tail -3; }
goes() { local r; r=$(install "$1"); if grep -q Success <<< "$r"; then say "$2: installed"; else bad "$2 was refused: $r"; fi; }
refused() { local r; r=$(install "$1"); if grep -q Success <<< "$r"; then bad "$2 was installed"; else say "$2: refused ($(grep -oE 'INSTALL_[A-Z_]+' <<< "$r" | head -1))"; fi; }
kept() {
  [ "$(adb shell cat /data/data/$app/files/kept.txt 2> /dev/null | tr -d '\r')" = designs ] && say "$1: the app's files are still there" || bad "$1: the app's files are gone"
}
opens() {
  adb shell am force-stop $app; adb logcat -c
  adb shell monkey -p $app -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 12
  if [ -n "$(adb shell pidof $app | tr -d '\r')" ] && ! adb logcat -d | grep -q "FATAL EXCEPTION"; then say "$1: the app opens"; else bad "$1: the app doesn't open"; adb logcat -d | grep -A12 "FATAL EXCEPTION" | head -30; fi
}

adb uninstall $app > /dev/null 2>&1
goes old "1.0.0's key, on an empty phone"
opens "1.0.0's key"
owner=$(adb shell stat -c %U /data/data/$app/files | tr -d '\r')
adb shell "echo designs > /data/data/$app/files/kept.txt; chown $owner:$owner /data/data/$app/files/kept.txt; restorecon /data/data/$app/files/kept.txt"
goes new "the new key over 1.0.0"
kept "after the change of keys"
opens "the new key"
goes newer "a later version with the new key"
kept "after a later version"
if [ "$sdk" -ge 28 ]; then
  refused old "the old, public key over the new one"
  refused fake "someone else's key that the old one vouches for"
  kept "after the fakes"
else
  say "Android 8 can't change keys: the old one still counts there"
fi
adb uninstall $app > /dev/null 2>&1
goes new "the new key, on an empty phone"
opens "the new key on an empty phone"
exit $failed
