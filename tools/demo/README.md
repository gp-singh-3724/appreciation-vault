# Demo recording

Reproduces `appreciation-vault-tour.mp4` from a clean install on a running emulator.

    adb uninstall com.example.vault
    JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :androidApp:installDebug
    adb shell screenrecord --time-limit 179 /sdcard/av1.mp4 &
    bash tools/demo/drive.sh            # first run → keeps a note → 3am screen
    # then, with the vault now holding something:
    adb shell screenrecord --time-limit 90 /sdcard/av2.mp4 &
    bash tools/demo/drive2.sh           # reader, crisis, light/dark, 200% text

Then trim the dead ends, join, and speed up 2.6x (a straight setpts — do NOT use
mpdecimate, it collapses the static screens the copy needs to be readable on).

Two things that cost five takes, both about driving rather than the app:
  - `ui.py text` returns the SMALLEST matching node, which is a LABEL. Tapping a label does
    not focus a Compose text field. Use `ui.py field N` to hit the Nth EditText.
  - With both fields filled, "Keep this" sits BELOW THE FOLD, and uiautomator only reports
    visible nodes — so a tap lands on nothing, silently. drive.sh swipes up first.
