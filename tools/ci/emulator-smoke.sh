#!/usr/bin/env bash
# Runs inside an Android emulator (see .github/workflows/build.yml).
# Usage: emulator-smoke.sh APK OUTPUT_DIR
# Installs the app, starts a real download from the lab server through the app's own screens,
# checks the finished file, restarts the app, resizes the display to a Fold's unfolded size and
# back. Every check prints PASS or FAIL; the script exits 1 if any FAILED.
set -u
APK=$1
OUT=$2
PKG=io.github.hald2020aa.mdm
SIZE=8388608
LINK=http://10.0.2.2:8090/gen/8M/a.bin
DEST=/sdcard/Download/MisterDownloadManager/a.bin
mkdir -p "$OUT"
FAILED=0

pass() { echo "PASS: $*"; }
fail() { echo "FAIL: $*"; FAILED=1; }
check() { if "$@" >/dev/null 2>&1; then return 0; else return 1; fi; }

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }

alive() { [ -n "$(adb shell pidof $PKG | tr -d '\r')" ]; }

# Writes the visible texts and where to tap them to $OUT/ui.txt.
dump() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml "$OUT/ui.xml" >/dev/null 2>&1
}

# tap_text LABEL...: taps the first element whose text or description is one of the labels.
tap_text() {
  dump
  local xy
  xy=$(python3 - "$OUT/ui.xml" "$@" <<'PY'
import re, sys
import xml.etree.ElementTree as ET
tree = ET.parse(sys.argv[1])
labels = sys.argv[2:]
for node in tree.iter("node"):
    for key in ("text", "content-desc"):
        if node.get(key) in labels:
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
            if m:
                a, b, c, d = map(int, m.groups())
                print((a + c) // 2, (b + d) // 2)
                sys.exit(0)
sys.exit(1)
PY
  ) || return 1
  adb shell input tap $xy
}

has_text() {
  dump
  grep -q "$1" "$OUT/ui.xml"
}

wait_for() { # wait_for SECONDS COMMAND...
  local n=$1; shift
  for _ in $(seq "$n"); do "$@" && return 0; sleep 1; done
  return 1
}

size_of() { adb shell stat -c %s "$DEST" 2>/dev/null | tr -d '\r'; }

echo "== install"
if adb install -r -g "$APK" >"$OUT/install.log" 2>&1; then pass "the APK installs"; else cat "$OUT/install.log"; fail "the APK installs"; exit 1; fi
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS >/dev/null 2>&1
adb logcat -c

echo "== start"
adb shell am start -W -n $PKG/.MainActivity >"$OUT/start.log" 2>&1
sleep 8
shot 01-phone-start
if alive; then pass "the app starts and stays alive"; else fail "the app starts and stays alive"; fi
if has_text "Mister Download Manager"; then pass "the home screen shows the app name"; else fail "the home screen shows the app name"; fi
for label in "Add link" "Batch" "Torrent" "Video" "Browser" "Scheduler"; do
  if grep -q "$label" "$OUT/ui.xml"; then pass "shortcut: $label"; else fail "shortcut: $label"; fi
done

echo "== settings, browser and scheduler open"
if tap_text "Settings"; then sleep 2; shot 02-settings; has_text "Download folder" && pass "settings open" || fail "settings open"; adb shell input keyevent KEYCODE_BACK; sleep 1; else fail "settings button found"; fi
if tap_text "Scheduler"; then sleep 2; shot 03-scheduler; has_text "Queue order" && pass "scheduler opens" || fail "scheduler opens"; fi
if tap_text "Browser"; then sleep 3; shot 04-browser; has_text "MDM Browser" && pass "browser opens" || fail "browser opens"; fi
if tap_text "Downloads"; then sleep 1; fi

echo "== a real download through the app's screens"
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "$LINK" -n $PKG/.MainActivity >/dev/null 2>&1
sleep 3
shot 05-add-dialog
if tap_text "Add"; then
  pass "the add-link dialog opened and Add was pressed"
else
  fail "the add-link dialog opened and Add was pressed"
fi
sleep 3
shot 06-downloading
if wait_for 120 sh -c "[ \"\$(adb shell stat -c %s $DEST 2>/dev/null | tr -d '\r')\" = $SIZE ]"; then
  pass "the 8 MiB file arrived complete at $DEST"
else
  fail "the 8 MiB file arrived complete (found: '$(size_of)')"
  adb shell ls -la /sdcard/Download/MisterDownloadManager 2>&1 | tee "$OUT/ls.txt"
fi
sleep 3
shot 07-completed
has_text "a.bin" && pass "the list shows the file" || fail "the list shows the file"
has_text "Completed" && pass "the list shows it as completed" || fail "the list shows it as completed"

echo "== restart: the list is restored"
adb shell am force-stop $PKG
sleep 1
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1
sleep 6
shot 08-after-restart
has_text "a.bin" && pass "the finished download is still listed after a restart" || fail "the finished download is still listed after a restart"

echo "== a Fold's unfolded size, then back"
adb shell wm size 1812x2176
adb shell wm density 360
sleep 5
shot 09-fold-unfolded
if alive; then pass "the app survives the resize to a two-pane window"; else fail "the app survives the resize to a two-pane window"; fi
if has_text "Download details"; then pass "the two-pane design shows the details pane"; else fail "the two-pane design shows the details pane"; fi
has_text "a.bin" && pass "the selected/listed file is still there in two panes" || fail "the selected/listed file is still there in two panes"
adb shell wm size 1080x2400
adb shell wm density 420
sleep 4
shot 10-phone-again
alive && pass "the app survives the resize back to the phone design" || fail "the app survives the resize back to the phone design"
has_text "a.bin" && pass "the file is still listed back on the phone" || fail "the file is still listed back on the phone"
adb shell wm size reset
adb shell wm density reset

echo "== log"
adb logcat -d > "$OUT/logcat.txt" 2>&1
if grep -q "FATAL EXCEPTION" "$OUT/logcat.txt"; then fail "no crash in the log"; grep -A12 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -40; else pass "no crash in the log"; fi
if grep -q "UnsatisfiedLinkError" "$OUT/logcat.txt"; then fail "the native engine loads"; else pass "the native engine loads"; fi

[ "$FAILED" = 0 ] && echo "ALL CHECKS PASSED" || echo "SOME CHECKS FAILED"
exit $FAILED
