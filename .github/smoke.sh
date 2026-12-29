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
expect() { if [ "$2" = "$3" ]; then echo "   ok: $1"; else echo "   WRONG: $1: got '$2', expected '$3'"; FAIL=1; fi; }
current() { adb shell settings get secure default_input_method | tr -d '\r'; }
expect "PhysicalKeyPro selected" "$(current)" "$P/.KeyboardService"

step "typing in a text box"; adb shell am start -W -a android.settings.APP_SEARCH_SETTINGS; sleep 4
adb shell input keyevent 36 33 40 40 43 62; check
adb shell dumpsys input_method | grep -m3 -E "mCurMethodId|inputType="
step "voice key in the text box"; adb shell am start -W -n $P/.VoiceKeyActivity; check
adb shell dumpsys activity activities | grep -m1 ResumedActivity | grep -q VoiceKeyActivity && { echo "   WRONG: opened the note card over a text box"; FAIL=1; }
adb shell dumpsys activity services | grep -i -m3 "recogni"
adb shell input keyevent HOME

step "settings again, keyboard active"; adb shell am start -W -n $P/.SettingsActivity; check
step "stay page, keyboard active"; adb shell am start -W -n $P/.SettingsActivity --es page stay; check

step "auto-restore after another keyboard takes over"
adb shell pm grant $P android.permission.WRITE_SECURE_SETTINGS
adb shell input keyevent HOME
other=$(adb shell ime list -s | tr -d '\r' | grep -v $P | grep -vi voice | head -1); echo "   other keyboard: $other"
before=$(adb shell ime list -s | tr -d '\r' | sort)
adb shell ime set "$other"; adb shell ime disable $P/.KeyboardService
adb shell am start -W -n $P/.SettingsActivity; check
expect "switched back" "$(current)" "$P/.KeyboardService"
expect "all keyboards still on" "$(adb shell ime list -s | tr -d '\r' | sort)" "$before"

echo "== errors the app recovered from"; adb logcat -d | grep -A15 "E PhysicalKeyPro" | head -120
exit $FAIL
