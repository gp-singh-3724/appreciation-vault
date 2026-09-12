# Demo recordings

Two tours: the Android vault (what the recipient sees) and the contributor
flow on the web (how the messages get there). They are separate recordings
because they are separate surfaces — the contributor never installs anything.

---

## 1. The Android vault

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


---

## 2. The contributor flow (web)

Reproduces `contributor-flow.mp4`:

    bash tools/demo/run-web-demo.sh [output.mp4] [speed]

It brings up Supabase, resets the database, starts `vite dev`, launches Chrome
with a debugging port, drives the flow, and builds the video. About 75 seconds
of recording becomes ~33 seconds at 2.3x.

What it records: two people open one link with no account and write, each
picking a different prompt and getting different questions back; the organizer
signs in with a real magic link pulled from the local mail catcher; he reads all
three messages and approves them; it closes on the reveal date in the
recipient's own timezone.

**Nothing is mocked.** The messages are submitted through the form and end up in
Postgres — `supabase db reset` before each run is what keeps the tour honest,
because the captions claim three messages are waiting and none are approved.

### Pieces

| File | What |
|---|---|
| `cdp.mjs` | A dependency-free Chrome DevTools Protocol client. Node 22+ has a global `WebSocket`, which is all a CDP client needs. |
| `web-demo.mjs` | The flow, and the caption marks. |
| `build-video.py` | Frames + marks → mp4. |
| `run-web-demo.sh` | Brings up everything and runs both. |

### Four things that cost takes here

  - **CDP mouse events are dropped in this setup.** `Input.dispatchMouseEvent`
    aimed at a 14px radio whose centre `elementFromPoint` confirms, with and
    without `buttons`, leaves it unchecked. `click()` dispatches a DOM click
    instead. It still scrolls the target into view first, because a demo that
    interacts with something off screen is a demo of nothing.
  - **The page is server-rendered and then hydrates.** The radios exist in the
    HTML before Svelte attaches, so an early click silently does nothing. Use
    `clickUntil`, which verifies the outcome and tries again.
  - **An assertion that cannot fail is worse than none.** Waiting for
    `/thank|sent|with/` in the page text matched the anchor label "Something
    Ananya said that stuck WITH you" and passed instantly, every time, while the
    form sat there unsubmitted — a clean-looking recording of nothing happening.
    Wait for `section.sent`, which renders only once the server has the message.
  - **`Page.captureScreenshot` can hang.** On the client's default 15s timeout
    that became a single frame held for 15.1 seconds, freezing the recording
    over an empty form and missing a contributor typing his whole message. The
    call gets 2.5s, and the builder caps how long any frame may be held.

### The captions

Burnt into the frames they belong to, not overlaid on a time window. A window
has to be converted from the recording clock to the output clock, and that
conversion drifted: eight seconds in, "Rohan's message is in" sat under a
screenshot of an empty form. Deciding the caption per frame removes the
conversion. `build-video.py` also warns about any caption the speed-up has
squeezed below 1.2s, because a caption nobody can read is worse than none.

This ffmpeg has no libfreetype, so there is no `drawtext` and no libass —
Pillow renders the captions in the product's own Instrument Sans.
