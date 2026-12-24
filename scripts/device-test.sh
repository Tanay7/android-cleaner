#!/usr/bin/env bash
# On-device test, run by CI inside an Android emulator:   device-test.sh APK
#   1. install the APK and give it all files access and usage access, as a person would in Settings
#   2. put junk on the phone next to things that must stay: a person's photos and documents, the
#      leftover of a removed app, an old download and another app's recycle bin (offered, but never
#      ticked for you), and a pair of identical documents
#   3. Home: wait for the scan, clean the safe junk through the real button and dialog, and check
#      that the junk is gone and everything else is still there
#   4. Duplicates: find the identical pair, delete the ticked copy, check exactly one is left and the
#      other waits in the bin, then Undo and check both are back
#   5. every tab, Settings and the dark theme
#   6. install the app over itself, as an update is, and check that the look chosen is still there
#   7. GUI exploration with monkey, with rotation
# Fails if a check fails, or the app crashes or stops responding (ANR) at any point.
# shellcheck disable=SC2015  # "check && ok ... || fail ...": ok only prints, so it never fails
set -u
APK=$1
PKG=io.github.tanay7.cleaner
HERE=$(cd "$(dirname "$0")" && pwd)
FAILS=0
fail() { echo "FAIL: $*"; FAILS=$((FAILS + 1)); }
ok() { echo "ok: $*"; }

adb wait-for-device
echo "SDK $(adb shell getprop ro.build.version.sdk | tr -d '\r')"
# right after boot the package manager can report "not enough space" until storage settles: retry
for i in $(seq 1 30); do
  out=$(adb install -r "$APK" 2>&1) && { echo "installed: $(echo "$out" | tail -1)"; break; }
  echo "install attempt $i: $(echo "$out" | tail -1)"
  [ "$i" = 30 ] && { echo "FAIL: APK did not install"; exit 1; }
  sleep 5
done
adb shell appops set $PKG MANAGE_EXTERNAL_STORAGE allow
adb shell appops set $PKG GET_USAGE_STATS allow
adb logcat -c

# -- the phone's storage ------------------------------------------------------------------------
mk() {  # mk PATH KB [YYYYMMDDhhmm]: a file of random bytes, last changed then
  adb shell "mkdir -p \"\$(dirname '/sdcard/$1')\" && dd if=/dev/urandom of='/sdcard/$1' bs=1024 count=$2 2>/dev/null" </dev/null
  [ -n "${3:-}" ] && adb shell "touch -t $3 '/sdcard/$1'" </dev/null
  return 0
}
gone() { ! adb shell "[ -e '/sdcard/$1' ]" </dev/null; }
# Whether Android's media index lists a file (galleries and players read it).
indexed() { adb shell "content query --uri content://media/external/file --projection _data --where \"_data='/storage/emulated/0/$1'\"" </dev/null 2>/dev/null | grep -q '_data='; }
here() { adb shell "[ -e '/sdcard/$1' ]" </dev/null; }

SAFE=('DCIM/.thumbnails/t1.jpg' 'Music/.DS_Store' 'Music/Thumbs.db' 'Download/movie.mp4.crdownload' '.tlocalcookieid')
KEEP=('DCIM/Camera/IMG_20260101_120000.jpg' 'Documents/Lease.pdf' 'Documents/notes/app.log' 'com.removed.game/saves/slot1.dat'
  'Download/Map of Lisbon.pdf' 'Pictures/Screenshots/Screenshot_1.png' 'Download/in-progress.zip.crdownload'
  '.FilesByGoogleTrash/old.jpg' 'Notes/Vault/.trash/idea.md')
mk "${SAFE[0]}" 200
mk "${SAFE[1]}" 6
mk "${SAFE[2]}" 18
mk "${SAFE[3]}" 900 202601010000
mk "${SAFE[4]}" 1
mk "${KEEP[0]}" 2400
mk "${KEEP[1]}" 300
mk "${KEEP[2]}" 4
mk "${KEEP[3]}" 4000
mk "${KEEP[4]}" 1200 202401010000
mk "${KEEP[5]}" 700
mk "${KEEP[6]}" 300  # a download still being written: changed just now
mk "${KEEP[7]}" 90   # another app's recycle bin: waits for a look
mk "${KEEP[8]}" 2    # a notes app's own trash
mk 'Documents/Tax return.pdf' 500
adb shell "mkdir -p /sdcard/Download && cp '/sdcard/Documents/Tax return.pdf' '/sdcard/Download/Tax return.pdf'"
adb shell "mkdir -p '/sdcard/Old phone backup/2019'"

shot() { adb exec-out screencap -p > "screen-$1.png" 2>/dev/null || true; }
# Another app that stops responding on a slow emulator puts its dialog over the screen: it is closed.
unblock() {
  local d xy
  d=$(python3 "$HERE/ui.py" --dump 2>/dev/null | grep -m1 "isn't responding") || return 0
  echo "$d" | grep -q "Lean Cleaner" && return 0
  echo "(closed a system dialog: ${d#* })"
  xy=$(python3 "$HERE/ui.py" '^Close app$') && adb shell input tap "$xy"
  sleep 2
}
seek() {  # swipe up until a view whose text or description matches $1 is on screen, then tap it
  local xy="" size w h
  size=$(adb shell wm size </dev/null | grep -o '[0-9]*x[0-9]*' | tail -1)
  w=${size%x*} h=${size#*x}
  for _ in $(seq 1 12); do
    unblock
    xy=$(python3 "$HERE/ui.py" "$1") && break
    adb shell input swipe $((w / 2)) $((h * 3 / 4)) $((w / 2)) $((h / 3)) 400 </dev/null
    sleep 1
  done
  if [ -z "$xy" ]; then echo "nothing on screen matches '$1' after scrolling"; return 1; fi
  adb shell input tap "$xy"
}
tap() {  # tap the first view whose text or description matches $1
  local xy=""
  for _ in 1 2 3 4 5; do unblock; xy=$(python3 "$HERE/ui.py" "$1") && break; sleep 2; done
  if [ -z "$xy" ]; then echo "nothing on screen matches '$1'; on screen:"; python3 "$HERE/ui.py" --dump | head -40; return 1; fi
  adb shell input tap "$xy"
}
waitfor() {  # waitfor REGEX SECONDS
  for _ in $(seq 1 "$2"); do python3 "$HERE/ui.py" "$1" >/dev/null && return 0; sleep 1; done
  echo "waited $2 s for '$1'; on screen:"; python3 "$HERE/ui.py" --dump | head -40
  return 1
}

# -- Home: scan, then clean the safe junk ---------------------------------------------------------
adb shell am start -W -n $PKG/.ui.MainActivity </dev/null | grep TotalTime # how long until the first screen, in ms
waitfor 'of junk can go$' 90 && ok "the scan found junk" || fail "no junk found on Home"
shot 1-home
indexed "${SAFE[2]}" && was_indexed=1 || was_indexed=0
tap '^Clean [0-9]' && sleep 1 && tap '^Delete$' && sleep 4
for f in "${SAFE[@]}"; do gone "$f" && ok "junk gone: $f" || fail "junk still there: $f"; done
if [ "$was_indexed" = 1 ]; then
  indexed "${SAFE[2]}" && fail "the media index still lists deleted junk" || ok "the media index forgot the deleted junk"
else
  echo "(the media index didn't list ${SAFE[2]}: nothing to check)"
fi
for f in "${KEEP[@]}"; do here "$f" && ok "kept: $f" || fail "deleted what must stay: $f"; done
here 'Old phone backup/2019' && ok "empty folders wait for a look" || fail "an empty folder went without being ticked"
waitfor 'No junk to clean|of junk can go' 10 || true
shot 2-home-after

# -- Junk -----------------------------------------------------------------------------------------
tap '^Junk$' && sleep 2
python3 "$HERE/ui.py" 'Leftovers of removed apps' >/dev/null && ok "the removed app's leftover is listed" || fail "no leftovers listed"
shot 3-junk

# -- Duplicates: one of the two identical documents goes -------------------------------------------
tap '^Duplicates$' && sleep 1
tap '^Find duplicates$'
waitfor '^in copies$' 120 && ok "duplicates found" || fail "no duplicates found"
shot 4-duplicates
tap '^Delete$' && sleep 1 && tap '^Delete$'
waitfor '^Undo$' 10 && ok "the report offers Undo" || fail "no Undo after deleting a copy"
copies() {
  n=0
  here 'Documents/Tax return.pdf' && n=$((n + 1))
  here 'Download/Tax return.pdf' && n=$((n + 1))
}
copies
[ $n = 1 ] && ok "one copy of the document left" || fail "$n copies of the document left (1 expected)"
adb shell "ls -R /sdcard/.LeanCleaner/bin" </dev/null | grep -q '^Tax return.pdf' && ok "the copy waits in the bin" || fail "the copy isn't in the bin"
here "${KEEP[0]}" && ok "the photo stayed" || fail "the photo went with the duplicates"
tap '^Undo$' && sleep 3
copies
[ $n = 2 ] && ok "Undo put the copy back" || fail "$n copies after Undo (2 expected)"
shot 4-duplicates-undone

# -- the other screens, the dark theme -----------------------------------------------------------
tap '^Files$' && sleep 2 && shot 5-files
tap '^Largest files$' && sleep 1
tap '^Apps$' && sleep 3 && shot 6-apps
tap '^Settings$' && sleep 1
python3 "$HERE/ui.py" '^Kraft paper · Teal$' >/dev/null && ok "Kraft paper and Teal by default" || fail "the default look isn't Kraft paper and Teal"
tap '^Theme and colours$' && sleep 2 && shot 7-theme-and-colours
# The Walnut background's tile (the Walnut accent's swatch is labelled "Walnut accent"): further down.
seek '^Walnut$' && sleep 2 && shot 7-walnut-picked
adb shell input keyevent KEYCODE_BACK && sleep 2
python3 "$HERE/ui.py" '^Walnut · Teal$' >/dev/null && ok "Walnut picked, Teal kept" || fail "picking Walnut didn't keep the Teal accent"
# Another accent, far down the 52: its swatch has to be there to be tapped.
tap '^Theme and colours$' && sleep 2
seek '^Cerulean accent$' && sleep 2 && shot 7-cerulean-picked
adb shell input keyevent KEYCODE_BACK && sleep 2
python3 "$HERE/ui.py" '^Walnut · Cerulean$' >/dev/null && ok "an accent picked from the 52" || fail "tapping the Cerulean accent didn't pick it"
shot 7-settings-walnut
adb shell input keyevent KEYCODE_BACK && sleep 1
tap '^Home$' && sleep 1 && shot 8-home-walnut

# -- installed over itself, as an update is -------------------------------------------------------
adb install -r "$APK" >/dev/null 2>&1 && ok "installed over itself" || fail "couldn't install the app over itself"
adb shell am start -W -n $PKG/.ui.MainActivity </dev/null | grep TotalTime
waitfor '^Settings$' 60 && tap '^Settings$' && sleep 1
python3 "$HERE/ui.py" '^Walnut · Cerulean$' >/dev/null && ok "the look chosen before the update is still there" || fail "the update lost the look"
adb shell input keyevent KEYCODE_BACK && sleep 1

# -- GUI exploration ------------------------------------------------------------------------------
# No system keys: Home would send the app away while monkey refuses to let the launcher in.
for seed in 7 42; do
  adb shell monkey -p $PKG -s $seed --throttle 50 --pct-syskeys 0 --pct-rotation 3 -v 2500 > "monkey-$seed.txt" 2>&1
  grep -h "Events injected" "monkey-$seed.txt" || true
done

adb logcat -d > logcat.txt
crash=$(grep -A3 "FATAL EXCEPTION" logcat.txt | grep -c "Process: $PKG")
anr=$(grep -c "ANR in $PKG" logcat.txt)
mon=$(grep -l "CRASH: $PKG\|NOT RESPONDING: $PKG" monkey-*.txt | wc -l)
echo "crashes=$crash anrs=$anr monkey-reports=$mon checks-failed=$FAILS"
if [ "$crash" -gt 0 ] || [ "$anr" -gt 0 ] || [ "$mon" -gt 0 ]; then
  grep -B2 -A40 "FATAL EXCEPTION" logcat.txt | grep -A40 "Process: $PKG" | head -120
  grep -h -A30 "CRASH: $PKG\|NOT RESPONDING: $PKG" monkey-*.txt | head -80
  grep -A25 "ANR in $PKG" logcat.txt | head -80
  exit 1
fi
[ "$FAILS" = 0 ] || exit 1
echo "all device checks passed"
