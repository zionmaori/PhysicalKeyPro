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
adb shell settings put global hide_error_dialogs 1 # messages about the emulator's own slow apps
step "keyboard on"; for i in $(seq 20); do adb shell ime list -a -s | grep -q $P && break; sleep 1; done; adb shell ime enable $P/.KeyboardService; adb shell ime set $P/.KeyboardService; check
expect() { if [ "$2" = "$3" ]; then echo "   ok: $1"; else echo "   WRONG: $1: got '$2', expected '$3'"; FAIL=1; fi; }
current() { adb shell settings get secure default_input_method | tr -d '\r'; }
expect "PhysicalKeyPro selected" "$(current)" "$P/.KeyboardService"

step "typing in a text box"; adb shell am start -W -a android.settings.APP_SEARCH_SETTINGS; sleep 4
adb shell input keyevent 36 33 40 40 43 62; check
adb shell dumpsys input_method | grep -m3 -E "mCurMethodId|inputType="
# Flicks up on the keys, in both languages. The box is opened empty, then half a word is typed.
boxtext() { local x i; for i in 1 2 3 4 5; do # the dump fails while the screen is still changing
    x=$(adb exec-out uiautomator dump /dev/tty 2>/dev/null); case "$x" in *android.widget.EditText*) break;; esac; echo "   (no text box on screen: $(echo "$x" | grep -o 'text="[^"][^"]*"' | head -5 | tr '\n' ' '))" >&2; sleep 1; done
  echo "$x" | tr '>' '\n' | grep 'class="android.widget.EditText"' | head -1 | sed 's/.* text="\([^"]*\)".*/\1/'; }
language() { case "$1" in *[A-Za-z]*) echo English;; ?*) echo Hebrew;; esac; }
halfword() { # language, first key, other keys
  adb shell input keyevent HOME; adb shell am force-stop com.android.settings; adb shell am force-stop com.google.android.settings.intelligence
  adb shell am start -W -a android.settings.APP_SEARCH_SETTINGS >/dev/null; sleep 3; adb shell input keyevent $2; sleep 1
  if [ "$(language "$(boxtext)")" != "$1" ]; then # hold Space to switch
    adb shell input keyevent 67; adb shell input keyevent --duration 800 62; sleep 1; adb shell input keyevent $2; sleep 1
  fi
  adb shell input keyevent $3; sleep 1; before=$(boxtext); expect "typing in $1" "$(language "$before")" "$1"; }
# A slow emulator sometimes covers the text box with its own message; then that round is done once more. App crashes still fail.
flicktest() {
  local failed=$FAIL; : > /tmp/novisible; flickround "$@" 2> >(tee /tmp/novisible); sleep 1
  if [ -s /tmp/novisible ] && [ "$FAIL" != "$failed" ]; then echo "   once more, the text box was covered"; FAIL=$failed; flickround "$@"; fi; }
flickround() { # name, flick command, then as halfword
  halfword "$3" "$4" "$5"
  $2; sleep 1; after=$(boxtext); [ "$after" = "$before" ] && [ $1 = screenflick ] && why; echo "   $3, $1: '$before' -> '$after'"
  if [ -n "$before" ] && [ "${#after}" -gt "${#before}" ] && [ "$(language "$after")" = "$3" ]; then echo "   ok: finished the word"; else echo "   WRONG: did not finish the word"; FAIL=1; fi
  adb shell input keyevent 67; sleep 1; expect "Delete puts it back" "$(boxtext)" "$before"
  $2; sleep 1; first=$(boxtext); $2; sleep 1; second=$(boxtext); echo "   second flick: '$first' -> '$second'"
  if [ "${#second}" -gt "${#first}" ] && [ "$(language "$second")" = "$3" ]; then echo "   ok: added the next word"; else echo "   WRONG: no next word"; FAIL=1; fi; }
padflick() { adb shell input touchpad swipe 600 600 600 300 100; }
# The Titan's way: a touch screen called touchPad, whose touches land on the keyboard's window.
screenflick() {
  size=$(adb shell wm size | tail -1 | tr -d '\r' | sed 's/.* //'); w=${size%x*}; h=${size#*x}
  region=$(adb shell dumpsys input | grep "InputMethod" | grep -o 'touchableRegion=[^ ,]*[0-9,<>\[]*[^ ]*' | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -1)
  top=$(echo "$region" | sed 's/^\[[0-9]*,\([0-9]*\)\].*/\1/')
  [ -z "$top" ] && { echo "   (no keyboard window found)"; adb shell dumpsys input | grep -m2 InputMethod | cut -c1-900; return; }
  python3 - "$w" "$h" "$((top + 20))" "${1:-3}" <<'PY' | adb shell uinput - > /tmp/uinput.log 2>&1
import json, sys
w, h, y, place = map(int, sys.argv[1:]) # place: sixths of the width
def out(**k): print(json.dumps(dict(id=1, **k)), flush=True)
def axis(c, m): return {"code": c, "info": {"value": 0, "minimum": 0, "maximum": m, "fuzz": 0, "flat": 0, "resolution": 0}}
out(command="register", name="touchPad", vid=1, pid=1, bus="usb",
    configuration=[{"type": 100, "data": [1, 3]}, {"type": 101, "data": [330]}, {"type": 103, "data": [47, 53, 54, 57]}, {"type": 110, "data": [1]}],
    abs_info=[axis(47, 1), axis(53, w - 1), axis(54, h - 1), axis(57, 65535)])
# uinput plays the first event before this wait, so send an empty one first.
out(command="inject", events=[0, 0, 0]); out(command="delay", duration=1500); out(command="inject", events=[0, 0, 0]); out(command="delay", duration=12)
steps = 8
for i in range(steps + 1):
    e = [3, 47, 0] + ([3, 57, 1] if i == 0 else []) + [3, 53, w * place // 6, 3, 54, y - 240 * i // steps] + ([1, 330, 1] if i == 0 else []) + [0, 0, 0]
    out(command="inject", events=e); out(command="delay", duration=12)
out(command="inject", events=[3, 57, -1, 1, 330, 0, 0, 0, 0]); out(command="delay", duration=300)
PY
}
why() { echo "   window: $region, screen: $size"; cat /tmp/uinput.log | head; adb shell dumpsys input > /tmp/input.txt; grep -n -A6 'touchPad' /tmp/input.txt | head -20
  grep 'MotionEvent(' /tmp/input.txt | tail -4 | cut -c1-600; grep -m2 "InputMethod" /tmp/input.txt | cut -c1-600; }
for f in padflick screenflick; do
  step "flick up in English ($f)"; flicktest $f $f English 36 "33 40" # hel
  step "flick up in Hebrew ($f)"; flicktest $f $f Hebrew 29 "39 49" # שלו
done
placeround() { # language, first key, other keys: left, middle and right must each give another word
  halfword "$1" "$2" "$3"; local got=""
  for place in 1 3 5; do
    screenflick $place; sleep 1; w=$(boxtext); echo "   $1, place $place of 6: '$before' -> '$w'"; got="$got$w
"; adb shell input keyevent 67; sleep 1
  done
  expect "$1: three places, three words" "$(printf '%s' "$got" | grep -vxF "$before" | grep . | sort -u | wc -l)" 3; }
placetest() { local failed=$FAIL; : > /tmp/novisible; placeround "$@" 2> >(tee /tmp/novisible); sleep 1
  if [ -s /tmp/novisible ] && [ "$FAIL" != "$failed" ]; then echo "   once more, the text box was gone"; FAIL=$failed; placeround "$@"; fi; }
step "flick on the left, middle and right"; placetest English 36 "33 40"; placetest Hebrew 29 "39 49"
before=$(boxtext); adb shell input touchpad swipe 600 600 600 300 900; sleep 1; expect "slow swipe up does nothing" "$(boxtext)" "$before"; check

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

step "existing user: settings, log and an old error already saved"
adb root >/dev/null; sleep 3; adb wait-for-device
D=/data/user_de/0/$P/shared_prefs/physicalkeypro.xml
own=$(adb shell stat -c %u:%g /data/user_de/0/$P/shared_prefs | tr -d '\r')
for seed in "6 4 2 -2809557" "3 5 0 -16743169" "0 6 1 0"; do
  set -- $seed
  adb shell am force-stop $P
  cat > /tmp/p.xml <<X
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
<int name="style_theme" value="$1" /><int name="style_font" value="$2" /><int name="style_size" value="$3" /><int name="style_accent" value="$4" />
<int name="style_version" value="9" /><int name="bar_mode" value="2" /><int name="swipe_action" value="3" /><int name="voice_lang" value="0" />
<boolean name="hebrew" value="true" /><string name="last_error">java.lang.Exception: old&#10;at x&#10;at y</string>
<string name="takeover_log">1766000000000|Kika Keyboard|1|After restart&#10;1766000000001|No keyboard|0|While in use</string>
<string name="app_lang:com.whatsapp">20.0,3.0</string>
</map>
X
  adb push /tmp/p.xml $D >/dev/null; adb shell chown $own $D; adb shell chmod 660 $D; adb shell restorecon $D
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $P/.SettingsActivity; check
  adb shell am start -W -n $P/.SettingsActivity --es page stay; check
done
adb exec-out uiautomator dump /dev/tty 2>/dev/null | grep -q "couldn't open" && { echo "   WRONG: error page shown"; FAIL=1; }
step "pictures of the settings, on a screen the size of the Titan 2 Elite's"
mkdir -p screens; adb shell wm size 1080x1200; adb shell wm density 420; sleep 3
shot() { sleep 2; adb exec-out screencap -p > "screens/$1.png"; }
for mode in yes no; do
  adb shell cmd uimode night $mode; adb shell am force-stop $P
  adb shell am start -W -n $P/.SettingsActivity >/dev/null; sleep 2; shot "$mode-home"
  for i in 1 2 3; do adb shell input swipe 540 850 540 250 300; shot "$mode-home-$i"; done
  for page in look typing voice notes stay words; do
    adb shell am start -W -n $P/.SettingsActivity --es page $page >/dev/null; shot "$mode-$page"
    adb shell input swipe 540 850 540 250 300; shot "$mode-$page-1"
  done
done; check
step "tabs at the bottom"; adb shell am force-stop $P; adb shell am start -W -n $P/.SettingsActivity >/dev/null; sleep 3
screentext() { local x i; for i in 1 2 3 4 5; do x=$(adb exec-out uiautomator dump /dev/tty 2>/dev/null); case "$x" in *"<node"*) break;; esac; sleep 1; done; echo "$x" | tr '>' '\n'; }
tab() { # tap a tab by its label, then look for words that are only on its page
  local b; b=$(screentext | grep "text=\"$1\"" | tail -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9' ' ')
  set -- "$1" "$2" $b; [ -z "$6" ] && { echo "   WRONG: no $1 tab"; FAIL=1; return; }
  adb shell input tap $((($3 + $5) / 2)) $((($4 + $6) / 2)); sleep 2
  if screentext | grep -q "$2"; then echo "   ok: $1 opens"; else echo "   WRONG: $1 did not open"; FAIL=1; fi; }
tab Typing "Set the rhythm"; tab Appearance 'content-desc="Back"'; tab Home "YOUR KEYBOARD"; check
adb shell wm size reset; adb shell wm density reset
echo "== errors the app recovered from"; adb logcat -d | grep -A15 "E PhysicalKeyPro" | head -120
adb logcat -d | grep -q "E PhysicalKeyPro: error" && FAIL=1
exit $FAIL
