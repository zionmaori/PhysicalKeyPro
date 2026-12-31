#!/bin/bash
# Runs on an emulator (see workflows/build.yml): pictures of every settings page, and a check of the tabs.
P=com.zion.physicalkeypro
adb logcat -c
adb install -r app/build/outputs/apk/release/app-release.apk || exit 1
step() { echo "== $*"; }
alive() { sleep 4; adb logcat -d -b crash | grep -q . && echo "   CRASH after this step" && adb logcat -d -b crash && adb logcat -b crash -c; adb shell dumpsys activity activities | grep -m1 -i ResumedActivity; }
FAIL=0; check() { out=$(alive); echo "$out"; case "$out" in *"CRASH after"*) FAIL=1;; esac; }
step "pictures of the settings, on a screen the size of the Titan 2 Elite's"
mkdir -p screens; adb shell wm size 1080x1200; adb shell wm density 420; sleep 3
screentext() { local x i; for i in 1 2 3 4 5; do x=$(adb exec-out uiautomator dump /dev/tty 2>/dev/null); case "$x" in *"<node"*) break;; esac; sleep 1; done; echo "$x" | tr '>' '\n'; }
shot() { sleep 2; adb exec-out screencap -p > "screens/$1.png"; }
setup="$P/.SettingsActivity"
adb shell am start -W -n $setup >/dev/null; shot setup-1-off
for i in $(seq 20); do adb shell ime list -a -s | grep -q $P && break; sleep 1; done
adb shell ime enable $P/.KeyboardService; adb shell am force-stop $P; adb shell am start -W -n $setup >/dev/null; shot setup-2-not-chosen
adb shell ime set $P/.KeyboardService; adb shell input keyevent HOME; sleep 1; adb shell am start -W -n $setup >/dev/null; shot setup-3-no-restore
adb shell pm grant $P android.permission.WRITE_SECURE_SETTINGS
for mode in yes no; do
  adb shell cmd uimode night $mode; adb shell am force-stop $P
  adb shell am start -W -n $P/.SettingsActivity >/dev/null; sleep 2; shot "$mode-home"
  for i in 1 2 3; do adb shell input swipe 540 850 540 250 300; shot "$mode-home-$i"; done
  for page in look typing voice notes stay words; do
    adb shell am start -W -n $P/.SettingsActivity --es page $page >/dev/null; shot "$mode-$page"
    adb shell input swipe 540 850 540 250 300; shot "$mode-$page-1"
  done
done; check
step "typing on the home page"; adb shell am force-stop $P; adb shell am start -W -n $setup >/dev/null; sleep 2
for i in 1 2 3; do adb shell input swipe 540 850 540 250 300; done; sleep 1
b=$(screentext | grep EditText | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9' ' '); set -- $b
adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 2; adb shell input keyevent 36 33 40; shot typing-home; check
step "tabs at the bottom"; adb shell am force-stop $P; adb shell am start -W -n $P/.SettingsActivity >/dev/null; sleep 3
tab() { # tap a tab by its label, then look for words that are only on its page
  local b; b=$(screentext | grep "text=\"$1\"" | tail -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9' ' ')
  set -- "$1" "$2" $b; [ -z "$6" ] && { echo "   WRONG: no $1 tab"; FAIL=1; return; }
  adb shell input tap $((($3 + $5) / 2)) $((($4 + $6) / 2)); sleep 2
  if screentext | grep -q "$2"; then echo "   ok: $1 opens"; else echo "   WRONG: $1 did not open"; FAIL=1; fi; }
tab Typing "Set the rhythm"; tab Appearance 'content-desc="Back"'; tab Home "YOUR KEYBOARD"; check
adb shell wm size reset; adb shell wm density reset
adb logcat -d | grep -A15 "E PhysicalKeyPro" | head -60
adb logcat -d | grep -q "E PhysicalKeyPro: error" && FAIL=1
exit $FAIL
