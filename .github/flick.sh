#!/bin/bash
# Runs on an emulator (see workflows/smoke.yml).
P=com.zion.physicalkeypro
adb logcat -c
adb install -r app/build/outputs/apk/release/app-release.apk || exit 1
step() { echo "== $*"; }
alive() { sleep 4; adb logcat -d -b crash | grep -q . && echo "   CRASH after this step" && adb logcat -d -b crash && adb logcat -b crash -c; adb shell dumpsys activity activities | grep -m1 -i ResumedActivity; }
FAIL=0; check() { out=$(alive); echo "$out"; case "$out" in *"CRASH after"*) FAIL=1;; esac; }

step "keyboard on"; for i in $(seq 20); do adb shell ime list -a -s | grep -q $P && break; sleep 1; done; adb shell ime enable $P/.KeyboardService; adb shell ime set $P/.KeyboardService; check
expect() { if [ "$2" = "$3" ]; then echo "   ok: $1"; else echo "   WRONG: $1: got '$2', expected '$3'"; FAIL=1; fi; }
current() { adb shell settings get secure default_input_method | tr -d '\r'; }
expect "PhysicalKeyPro selected" "$(current)" "$P/.KeyboardService"

step "typing in a text box"; adb shell am start -W -a android.settings.APP_SEARCH_SETTINGS; sleep 4
adb shell input keyevent 36 33 40 40 43 62; check
adb shell dumpsys input_method | grep -m3 -E "mCurMethodId|inputType="
# Flicks up on the keys, in both languages. The box is opened empty, then half a word is typed.
boxtext() { local x i; for i in 1 2 3 4 5; do # the dump fails while the screen is still changing
    x=$(adb exec-out uiautomator dump /dev/tty 2>/dev/null); case "$x" in *android.widget.EditText*) break;; esac; echo "   (screen not readable yet: $(echo "$x" | head -c 150))" >&2; sleep 1; done
  echo "$x" | tr '>' '\n' | grep 'class="android.widget.EditText"' | head -1 | sed 's/.* text="\([^"]*\)".*/\1/'; }
language() { case "$1" in *[A-Za-z]*) echo English;; ?*) echo Hebrew;; esac; }
halfword() { # language, first key, other keys
  adb shell input keyevent HOME; adb shell am force-stop com.android.settings; adb shell am force-stop com.google.android.settings.intelligence
  adb shell am start -W -a android.settings.APP_SEARCH_SETTINGS >/dev/null; sleep 3; adb shell input keyevent $2; sleep 1
  if [ "$(language "$(boxtext)")" != "$1" ]; then # hold Space to switch
    adb shell input keyevent 67; adb shell input keyevent --duration 800 62; sleep 1; adb shell input keyevent $2; sleep 1
  fi
  adb shell input keyevent $3; sleep 1; before=$(boxtext); expect "typing in $1" "$(language "$before")" "$1"; }
flicktest() { # name, flick command, then as halfword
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
  python3 - "$w" "$h" "$((top + 20))" <<'PY' | adb shell uinput - > /tmp/uinput.log 2>&1
import json, sys
w, h, y = map(int, sys.argv[1:])
def out(**k): print(json.dumps(dict(id=1, **k)), flush=True)
def axis(c, m): return {"code": c, "info": {"value": 0, "minimum": 0, "maximum": m, "fuzz": 0, "flat": 0, "resolution": 0}}
out(command="register", name="touchPad", vid=1, pid=1, bus="usb",
    configuration=[{"type": 100, "data": [1, 3]}, {"type": 101, "data": [330]}, {"type": 103, "data": [47, 53, 54, 57]}, {"type": 110, "data": [1]}],
    abs_info=[axis(47, 1), axis(53, w - 1), axis(54, h - 1), axis(57, 65535)])
# uinput plays the first event before this wait, so send an empty one first.
out(command="inject", events=[0, 0, 0]); out(command="delay", duration=1500); out(command="inject", events=[0, 0, 0]); out(command="delay", duration=12)
steps = 8
for i in range(steps + 1):
    e = [3, 47, 0] + ([3, 57, 1] if i == 0 else []) + [3, 53, w // 2, 3, 54, y - 240 * i // steps] + ([1, 330, 1] if i == 0 else []) + [0, 0, 0]
    out(command="inject", events=e); out(command="delay", duration=12)
out(command="inject", events=[3, 57, -1, 1, 330, 0, 0, 0, 0]); out(command="delay", duration=300)
PY
}
why() { echo "   window: $region, screen: $size"; cat /tmp/uinput.log | head; adb shell dumpsys input > /tmp/input.txt; adb logcat -d -s PKPDEBUG | tail -14; grep -n -A6 'touchPad' /tmp/input.txt | head -20
  grep 'MotionEvent(' /tmp/input.txt | tail -4 | cut -c1-600; grep -m2 "InputMethod" /tmp/input.txt | cut -c1-600; }
for f in padflick screenflick; do
  step "flick up in English ($f)"; flicktest $f $f English 36 "33 40" # hel
  step "flick up in Hebrew ($f)"; flicktest $f $f Hebrew 29 "39 49" # שלו
done
before=$(boxtext); adb shell input touchpad swipe 600 600 600 300 900; sleep 1; expect "slow swipe up does nothing" "$(boxtext)" "$before"; check

exit $FAIL
