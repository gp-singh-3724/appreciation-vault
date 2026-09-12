#!/bin/bash
set -u
P=com.example.vault
say() { printf '  → %s\n' "$1"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/av-video/ui.xml >/dev/null 2>&1; }
find_xy() { python3 /tmp/av-video/ui.py text "$1"; }
tap_text() { for _ in $(seq 1 8); do dump; xy=$(find_xy "$1") && { adb shell input tap $xy; return 0; }; sleep 1; done; return 1; }

say "the vault, holding what was kept"; sleep 4
say "the moment of need — one affordance, and it serves ONE card"
tap_text "read one" && sleep 6
say "the reader: one message at a time, never a scrolling wall"; sleep 6
adb shell input keyevent 4; sleep 3
say "crisis resources — one tap, quiet, never a banner"
tap_text "who to call" && sleep 7
adb shell input keyevent 4; sleep 3
say "light mode — the alternate, authored not inverted"
adb shell cmd uimode night no >/dev/null 2>&1; sleep 6
say "warm dark — the primary mode, because 2-4am is this app's hour"
adb shell cmd uimode night yes >/dev/null 2>&1; sleep 5
say "200% text — contributors skew old, so large type is a core case"
adb shell settings put system font_scale 2.0; sleep 7
tap_text "read one" && sleep 5
adb shell settings put system font_scale 1.0; sleep 3
