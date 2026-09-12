#!/bin/bash
set -u
P=com.example.vault
say() { printf '  → %s\n' "$1"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/av-video/ui.xml >/dev/null 2>&1; }

# centre of the smallest node containing $1
find_xy() { python3 /tmp/av-video/ui.py text "$1"; }
field_xy() { python3 /tmp/av-video/ui.py field "$1"; }
tap_text() { for _ in $(seq 1 "${2:-10}"); do dump; xy=$(find_xy "$1") && { adb shell input tap $xy; return 0; }; sleep 1; done; return 1; }
sees()    { dump; grep -qi -- "$1" /tmp/av-video/ui.xml; }
type_field() {
  local idx="$1" words="$2" shown="$3"
  for _ in $(seq 1 3); do
    dump; xy=$(field_xy "$idx") || { sleep 1; continue; }
    adb shell input tap $xy; sleep 1
    adb shell input text "$words"; sleep 2
    if sees "$shown"; then adb shell input keyevent 111; sleep 1; return 0; fi
  done
  adb shell input keyevent 111; return 1
}

adb shell am force-stop $P; sleep 1
adb shell am start -n $P/$P.MainActivity >/dev/null 2>&1; sleep 5

say "sign in is dismissible — the vault works with no account"; sleep 4
tap_text "not now" && sleep 3
say "the empty state is a seeding flow, not a shrug"; sleep 5
say "add your own: photo, a message someone sent you, a note, something you did"
tap_text "note something you did" && sleep 4
# the empty-state row opens the SHEET; the sheet needs its own tap to open a composer
say "four types, one flow"
tap_text "a day worth keeping hold of" && sleep 4
if ! sees "keep this"; then
  say "NOTE: composer did not open"; fi

say "the two-field scaffold — what happened, then why it mattered"
type_field 0 "Ran%sthe%shalf%smarathon%swithout%swalking%sany%sof%sit" "half marathon" && sleep 2
type_field 1 "Two%syears%sago%sI%scould%snot%srun%sto%sthe%send%sof%sthe%sroad" "could not run" && sleep 2
adb shell input keyevent 111; sleep 1

# With both fields filled, "Keep this" sits BELOW THE FOLD — uiautomator only reports
# visible nodes, so without this scroll every tap lands on nothing, silently.
say "keep this"
adb shell input swipe 540 1400 540 600 300; sleep 2
if tap_text "keep this"; then sleep 5; fi

if sees "read one"; then
  say "the vault has something in it now"; sleep 3
  say "the moment of need: one affordance, one card"
  tap_text "read one" && sleep 6
  say "the reader — one message at a time, never a wall"; sleep 4
  adb shell input keyevent 4; sleep 3
  say "crisis resources, one tap away and never a banner"
  tap_text "who to call" || tap_text "talk to someone" || tap_text "call"; sleep 6
  adb shell input keyevent 4; sleep 2
else
  say "NOTE: keep did not land — vault still empty"
fi

say "warm dark is the primary mode; light is the alternate"
adb shell cmd uimode night no >/dev/null 2>&1; sleep 5
adb shell cmd uimode night yes >/dev/null 2>&1; sleep 4
say "200% text — contributors skew old, so large type is a core case"
adb shell settings put system font_scale 2.0; sleep 6
adb shell settings put system font_scale 1.0; sleep 2
