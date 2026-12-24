#!/bin/bash
# Proves on a booted emulator that timers ring, whatever happens to the phone. Started by ui-test.yml.
#
# Expects ui-test-apks/{first-app.apk,app.apk,app-test.apk,core-test.apk}. Leaves everything worth looking at in ui-test-output/: the output of
# the tests, what the system itself said about every alarm, the diary of the app, screenshots, and the log of the phone.
# With TRIALS=no only the tests inside the app run: some of the trials need commands that old versions of Android do not have.
set -u

PKG=com.lioravrahami.souschef
RUNNER="$PKG.test/androidx.test.runner.AndroidJUnitRunner"
VAULT="/data/user_de/0/$PKG/shared_prefs/souschef_timers.xml"
APK=ui-test-apks/app.apk
OUT=ui-test-output
mkdir -p "$OUT/screenshots"
PROBLEMS=()
NOTES=()

problem() { echo "!!! $*"; PROBLEMS+=("$*"); }
note() { echo "$*"; NOTES+=("$*"); }
phone() { adb shell "$@" | tr -d '\r'; }
app_pid() { phone pidof "$PKG"; }

# ---------------------------------------------------------------- the clocks of the phone, in milliseconds

since_boot() { phone cat /proc/uptime | awk '{ printf "%d\n", $1 * 1000 }'; }
time_of_day() { echo "$(phone date +%s)000"; }

# ---------------------------------------------------------------- what the app has stored

# stored timers NAME FIELD: a field of a timer. stored diary NAME [FIELD]: (a field of) the diary entry of its alarm.
# Prints nothing if there is none. Read from outside, so it also works while the phone is still locked.
stored() {
  phone cat "$VAULT" | python3 -c '
import json, sys, xml.etree.ElementTree as ET
where, name, *field = sys.argv[1:]
lists = {e.get("name"): e.text for e in ET.fromstring(sys.stdin.read()).iter("string")}
entry = next((e for e in json.loads(lists.get(where) or "[]") if e["label"] == name), None)
if entry: print(entry.get(field[0], "") if field else json.dumps(entry))
' "$@"
}

# ---------------------------------------------------------------- what the system says

# Succeeds if a player for alarms is started and not muted. Up to Android 13 the phone does not say whether it is muted.
alarm_sounds() { players | grep "state:started" | grep "usage=USAGE_ALARM" | grep -v "mutedState:[^n]"; }

players() { phone dumpsys audio | grep "AudioPlaybackConfiguration"; }

screen_is_on() { phone dumpsys power | grep -q "mWakefulness=Awake"; }

deep_sleep_state() { phone dumpsys deviceidle get deep; }

# ---------------------------------------------------------------- steps of a trial

# Runs tests inside the app. $1 = name of the output, the rest goes to "am instrument".
run_tests() {
  local name=$1; shift
  echo "=== $name"
  timeout 900 adb shell am instrument -w "$@" "$RUNNER" 2>&1 | tee "$OUT/instrument-$name.txt"
  grep -q "^OK (" "$OUT/instrument-$name.txt" || problem "$name: failed, see instrument-$name.txt"
}

# Starts timers ("name:seconds,...") and opens the app.
start_timers() {
  run_tests "$1" -e class "$PKG.StartTimersForScript" -e timers "$2"
  timeout 60 adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
  sleep 3
  phone dumpsys activity services "$PKG" | grep -q "isForeground=true" || problem "$1: the timer service does not run"
}

# Waits for the alarm of timer $1, due at $2 on the clock $3, and measures from outside when it comes. The diary is not asked
# for this on purpose: it was written by the app under test.
expect_alarm() {
  local name=$1 due=$2 clock=$3 before after
  while :; do
    before=$($clock)
    if alarm_sounds > "$OUT/alarm-$name.txt"; then after=$($clock); break; fi
    if (( before > due + 60000 )); then
      problem "$name: no alarm a minute after its time"
      players | tail -n 5
      return
    fi
    sleep 0.5
  done
  echo "$name: the system reports a sounding alarm $((after - due)) ms after its time (looking takes a second or two)"
  (( after >= due - 1000 )) || problem "$name: rang $((due - after)) ms too early"
  (( before <= due + 8000 )) || problem "$name: was heard $((before - due)) ms too late"
}

# The diary entry of timer $1: at most $2 ms late, and woken up by one of the paths $3 (any if empty).
expect_diary() {
  local name=$1 allowed=$2 paths=$3 entry late path
  entry=$(stored diary "$name")
  if [[ -z $entry ]]; then problem "$name: not in the diary"; return; fi
  late=$(stored diary "$name" lateMs)
  path=$(stored diary "$name" path)
  echo "$name: $entry" | tee -a "$OUT/diary.txt"
  printf '| %s | %s ms | %s |\n' "$name" "$late" "$path" >> "$OUT/summary.md"
  (( late <= allowed )) || problem "$name: $late ms late according to the diary"
  [[ -z $paths || " $paths " == *" $path "* ]] || problem "$name: was woken up by \"$path\" instead of: $paths"
}

# trial NAME SECONDS TROUBLE PATHS: a timer runs, TROUBLE (one of the functions below) happens, the alarm must come in spite of it.
trial() {
  local name=$1 seconds=$2 trouble=$3 paths=$4 due
  start_timers "$name" "$name:$seconds"
  due=$(stored timers "$name" endElapsed)
  if [[ -z $due ]]; then problem "$name: the timer is not stored"; return; fi
  $trouble "$name" "$due"
  expect_alarm "$name" "$due" since_boot
  sleep 2
  screen_is_on || problem "$name: the screen stayed dark"
  adb exec-out screencap -p > "$OUT/screenshots/alarm-$name.png"
  expect_diary "$name" 5000 "$paths"
  if [[ $name == *asleep && $(stored diary "$name" batterySaver) != True ]]; then
    problem "$name: battery saver was off, so this proves less than it should"
  fi
  phone am force-stop "$PKG"
  end_of_trouble
}

# ---------------------------------------------------------------- trouble

screen_off() {
  phone input keyevent KEYCODE_HOME
  sleep 1
  phone input keyevent KEYCODE_SLEEP
  sleep 1
}

# Unplugged, battery saver, deep Doze, and it stays that way until shortly before the end.
sleeps_deeply() {
  local name=$1 due=$2
  screen_off
  phone dumpsys battery unplug
  phone settings put global low_power 1
  phone cmd power set-mode 1
  phone dumpsys deviceidle enable all
  phone dumpsys deviceidle force-idle deep
  while (( $(since_boot) < due - 10000 )); do
    if [[ $(deep_sleep_state) != IDLE ]]; then problem "$name: the phone does not sleep deeply, so this proves nothing"; break; fi
    sleep 3
  done
}

# Out of memory. An app with a running timer survives the polite way; after the rude one Android starts it again.
is_killed() {
  local name=$1 before
  screen_off
  before=$(app_pid)
  phone am kill "$PKG"
  sleep 1
  [[ $(app_pid) == "$before" ]] || problem "$name: \"am kill\" could kill an app whose timer runs"
  phone kill -9 "$before"
  for _ in $(seq 15); do sleep 1; [[ -n $(app_pid) ]] && break; done
  [[ $(app_pid) != "$before" ]] || problem "$name: the app was not killed, so this proves nothing"
}

# The same, but Android is told to leave the app dead. Now only an alarm can bring it back.
is_dead() {
  local name=$1
  screen_off
  phone settings put global activity_manager_constants service_restart_duration=600000
  sleep 1
  phone kill -9 "$(app_pid)"
  sleep 3
  [[ -z $(app_pid) ]] || problem "$name: the app came back by itself, so this proves nothing"
}

is_dead_while_the_phone_sleeps_deeply() {
  is_dead "$1"
  sleeps_deeply "$1" "$2"
}

# "Restricted" in the battery settings of the phone: nothing in the background any more. The standby bucket of the same name,
# meant for apps that nobody needs, is asked for as well, but Android spares apps with exact alarms (it says 20 instead of 45).
is_dead_and_restricted() {
  is_dead "$1"
  phone cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND ignore
  phone cmd appops get "$PKG" RUN_ANY_IN_BACKGROUND | grep -q "ignore" || problem "$1: the app is not restricted, so this proves nothing"
  phone am set-standby-bucket "$PKG" restricted
  note "$1: standby bucket $(phone am get-standby-bucket "$PKG")"
}

# The timer service cannot be started at all. The notification has to ring by itself.
is_dead_and_has_no_service() {
  is_dead "$1"
  phone pm disable "$PKG/.timer.TimerService"
}

# Swiped away in the list of recent apps: that is what the launcher does then.
is_swiped_away() {
  local task
  task=$(phone am stack list | sed -n "s|.*taskId=\([0-9]*\): $PKG/.*|\1|p" | head -1)
  phone am stack remove "$task"
  for _ in $(seq 10); do sleep 1; phone am stack list | grep -q "$PKG/" || break; done
  phone am stack list | grep -q "$PKG/" && problem "$1: the app is still among the recent ones, so this proves nothing"
  screen_off
}

# One hour forward, then two hours back.
is_confused_about_the_time() {
  phone settings put global auto_time 0
  phone cmd alarm set-time $(( $(time_of_day) + 3600000 ))
  sleep 5
  phone cmd alarm set-time $(( $(time_of_day) - 7200000 ))
}

is_updated() { adb install -r -g "$APK"; }

end_of_trouble() {
  phone dumpsys deviceidle unforce > /dev/null
  phone cmd power set-mode 0
  phone settings put global low_power 0
  phone dumpsys battery reset
  phone settings delete global activity_manager_constants > /dev/null
  phone cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND allow
  phone pm enable "$PKG/.timer.TimerService" > /dev/null
  phone am set-standby-bucket "$PKG" active
  phone cmd alarm set-time "$(date +%s)000"
  phone input keyevent KEYCODE_WAKEUP
  phone wm dismiss-keyguard
}

# A restart of a phone with a PIN. One timer ends while it is off, one afterwards, and nobody unlocks it.
reboot_trial() {
  local boot due_on state
  start_timers reboot "ends-while-off:18,ends-after-reboot:240"
  phone locksettings set-pin 1234
  due_on=$(stored timers ends-after-reboot endWall)
  boot=$(phone cat /proc/sys/kernel/random/boot_id)
  adb logcat -d > "$OUT/logcat.txt"
  adb reboot
  for _ in $(seq 120); do
    sleep 2
    state=$(timeout 10 adb shell 'getprop sys.boot_completed; cat /proc/sys/kernel/random/boot_id' 2> /dev/null | tr -d '\r' | tr '\n' ' ')
    [[ $state == "1 "* && $state != *"$boot"* ]] && break
  done
  if [[ $state != "1 "* || $state == *"$boot"* ]]; then problem "reboot: the emulator did not come back"; return; fi
  adb root; adb wait-for-device; sleep 2
  phone dumpsys user | grep -q "RUNNING_LOCKED" || note "reboot: this phone is not encrypted, so nothing is proved about the time before the first unlock"

  for _ in $(seq 120); do alarm_sounds > "$OUT/alarm-ends-while-off.txt" && break; sleep 1; done
  [[ -s "$OUT/alarm-ends-while-off.txt" ]] || problem "ends-while-off: no alarm after the restart"
  expect_diary ends-while-off 240000 ""
  phone input keyevent KEYCODE_WAKEUP
  sleep 1
  adb exec-out screencap -p > "$OUT/screenshots/alarm-after-reboot.png"

  # The first alarm is still ringing, so only the diary can tell when the second one joins in. The clock is that of the phone.
  while [[ -z $(stored diary ends-after-reboot) ]] && (( $(time_of_day) < due_on + 60000 )); do sleep 1; done
  echo "ends-after-reboot: noted at most $(( $(time_of_day) - due_on )) ms after its time"
  (( $(time_of_day) <= due_on + 8000 )) || problem "ends-after-reboot: rang too late"
  expect_diary ends-after-reboot 5000 ""
  alarm_sounds > "$OUT/alarm-ends-after-reboot.txt" || problem "ends-after-reboot: is silent"
}

# ---------------------------------------------------------------- the update

DB="/data/data/$PKG/databases/souschef.db"
sql() { adb shell sqlite3 "$DB" <<< "$1" | tr -d '\r'; }

# The first Sous Chef, as released, with a recipe and a rated run in it. This version is installed over it.
update_trial() {
  echo "=== update"
  adb install -g ui-test-apks/first-app.apk
  timeout 60 adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
  sleep 8
  phone am force-stop "$PKG"
  sql "INSERT INTO recipes (id, name, createdAt, updatedAt, deletedAt, customAxes, notes) VALUES ('r', 'Rice of the first app', 1, 2, NULL, '[]', 'family classic');
    INSERT INTO versions (id, recipeId, name, steps, parentVersionId, createdAt, archived, origin, note) VALUES ('v', 'r', 'v1',
      '[{\"type\":\"text\",\"text\":\"Add 1.75[cups] water and 3[shakes] of salt\",\"locked\":[1]},{\"type\":\"wait\",\"label\":\"Microwave\",\"seconds\":900,\"locked\":false}]', NULL, 1, 0, 'MANUAL', '');
    INSERT INTO trials (id, recipeId, versionId, \"values\", status, mode, createdAt, finishedAt, overallScore, axes, notes, rationale, currentStep, timerStepIndex, timerEndAt, timerStartedAt)
      VALUES ('t', 'r', 'v', '[2.0,3.0,840.0]', 'DONE', 'EXPLORE', 3, 4, 8.5, '{\"moisture\":1.0}', 'a bit wet', '', 0, NULL, NULL, NULL);
    PRAGMA wal_checkpoint(TRUNCATE);"
  # Written by root, but the files belong to the app.
  phone "chown \$(stat -c %u:%g /data/data/$PKG) /data/data/$PKG/databases/*"
  if [[ $(sql "PRAGMA user_version; SELECT count(*) FROM trials;") != "1"$'\n'"1" ]]; then note "update: could not put a recipe into the first app"; adb uninstall "$PKG"; return; fi

  adb install -r -g "$APK" || problem "update: refused by the phone"
  timeout 60 adb shell am start -W -n "$PKG/.MainActivity" > /dev/null
  sleep 12
  adb exec-out screencap -p > "$OUT/screenshots/updated.png"
  [[ -n $(app_pid) ]] || problem "update: the app does not run"
  phone am force-stop "$PKG"
  sql "PRAGMA user_version; SELECT name, notes FROM recipes; SELECT steps FROM versions; SELECT \"values\", overallScore, notes FROM trials;" | tee "$OUT/updated.txt"
  local kept
  for kept in "Rice of the first app|family classic" "Add 1.75[cups] water and 3[shakes] of salt" "[2.0,3.0,840.0]|8.5|a bit wet"; do
    grep -qF "$kept" "$OUT/updated.txt" || problem "update: lost \"$kept\""
  done
  adb uninstall "$PKG"
}

# ---------------------------------------------------------------- here it starts

adb root; adb wait-for-device; sleep 2
adb logcat -G 16M; adb logcat -c
update_trial
adb install -r -g "$APK"
adb install -r -g ui-test-apks/app-test.apk
APP_UID=$(phone pm list packages -U "$PKG" | sed -n "s/^package:$PKG uid:\([0-9]*\).*/\1/p")
phone settings put global hide_error_dialogs 1
printf '| Timer | Late | Woken up by |\n| --- | --- | --- |\n' > "$OUT/summary.md"

# Android does not fall into deep sleep at all when an alarm clock is near. For a timer of eight hours that is no help, and
# nobody wants to wait that long here, so let the phone sleep until two seconds before.
phone device_config set_sync_disabled_for_tests until_reboot
phone device_config put device_idle min_time_to_alarm 1000
phone device_config put alarm_manager min_device_idle_fuzz 1000
phone device_config put alarm_manager max_device_idle_fuzz 2000

run_tests tests -e notClass "$PKG.StartTimersForScript"
adb pull "/data/user/0/$PKG/files/screenshots/." "$OUT/screenshots/"

adb install -r ui-test-apks/core-test.apk
RUNNER="$PKG.coreonphone.test/androidx.test.runner.AndroidJUnitRunner" run_tests core

if [[ ${TRIALS:-yes} == yes ]]; then
  trial asleep 75 sleeps_deeply ""
  trial killed 60 is_killed ""
  trial dead 60 is_dead "alarm"
  trial dead-asleep 90 is_dead_while_the_phone_sleeps_deeply "alarm"
  trial dead-restricted 60 is_dead_and_restricted "alarm"
  trial no-service 60 is_dead_and_has_no_service "alarm"
  grep -q "u/pid:$APP_UID/" "$OUT/alarm-no-service.txt" && problem "no-service: the app itself rang, so this proves nothing about its notification"
  trial swiped-away 45 is_swiped_away ""
  trial wrong-clock 45 is_confused_about_the_time ""
  trial updated 60 is_updated ""
  reboot_trial
fi

adb logcat -d > "$OUT/logcat-after-reboot.txt"
phone cat "$VAULT" > "$OUT/souschef_timers.xml"
grep -hE "SousChef|AndroidRuntime|FATAL|$PKG" "$OUT"/logcat*.txt > "$OUT/logcat-app.txt"

{
  echo
  if (( ${#PROBLEMS[@]} == 0 )); then echo "All timers rang."; else printf -- '- **%s**\n' "${PROBLEMS[@]}"; fi
  if (( ${#NOTES[@]} > 0 )); then printf -- '- %s\n' "${NOTES[@]}"; fi
} >> "$OUT/summary.md"
cat "$OUT/summary.md"
[[ -n ${GITHUB_STEP_SUMMARY:-} ]] && cat "$OUT/summary.md" >> "$GITHUB_STEP_SUMMARY"
exit $(( ${#PROBLEMS[@]} > 0 ))
