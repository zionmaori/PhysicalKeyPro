#!/bin/bash
# Runs on an emulator (see workflows/smoke.yml).
P=com.zion.physicalkeypro
adb logcat -c
adb install -r app/build/outputs/apk/release/app-release.apk || exit 1
step() { echo "== $*"; }
alive() { sleep 4; adb logcat -d -b crash | grep -q . && echo "   CRASH after this step" && adb logcat -d -b crash && adb logcat -b crash -c; adb shell dumpsys activity activities | grep -m1 -i ResumedActivity; }
FAIL=0; check() { out=$(alive); echo "$out"; case "$out" in *"CRASH after"*) FAIL=1;; esac; }

step "settings, fresh install"; adb shell am start -W -n $P/.SettingsActivity; check
for page in look typing voice notes stay words; do step "page $page"; adb shell am start -W -n $P/.SettingsActivity --es page $page; check; done
adb shell input keyevent HOME
step "voice key, no mic permission"; adb shell am start -W -n $P/.VoiceKeyActivity; check
adb shell input keyevent BACK; adb shell input keyevent HOME
adb shell pm grant $P android.permission.RECORD_AUDIO
step "voice key, mic allowed"; adb shell am start -W -n $P/.VoiceKeyActivity; check
step "voice key pressed again"; adb shell am start -W -n $P/.VoiceKeyActivity; check
step "keyboard on"; adb shell ime enable $P/.KeyboardService; adb shell ime set $P/.KeyboardService; check
adb shell am start -W -n $P/.TouchTestActivity 2>/dev/null
step "typing in a text box"; adb shell am start -W -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact; sleep 3
adb shell input keyevent TAB; adb shell input keyevent 36 33 40 40 43 62; check
step "voice key in the text box"; adb shell am start -W -n $P/.VoiceKeyActivity; check
step "settings again, keyboard active"; adb shell am start -W -n $P/.SettingsActivity; check
echo "== errors the app recovered from"; adb logcat -d | grep -A15 "PhysicalKeyPro" | head -120
exit $FAIL
