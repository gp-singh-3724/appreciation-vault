#!/usr/bin/env python3
"""
Turn a recording from web-demo.mjs into an mp4.

Two things here are not obvious:

1. FRAME TIMING COMES FROM THE STAMPS, NOT FROM A NOMINAL FPS.
   A screenshot over CDP takes 60-400ms depending on what the page is doing, so
   a recording is never at a constant rate. Stitching it at an average makes the
   typing race and the pauses crawl. Every frame gets its measured duration via
   the concat demuxer, and the speed-up is a division applied to those.

2. CAPTIONS ARE BURNT INTO THE FRAMES THEY BELONG TO.
   Not drawtext: this ffmpeg is built without libfreetype, so neither `drawtext`
   nor libass exists. Pillow renders each caption in the product's own typeface.

   And not an ffmpeg `overlay` on a time window either, which is what this did
   first. A time window has to be converted from the recording clock to the
   output clock, and the conversion drifted — by eight seconds in, the caption
   reading "Rohan's message is in" sat under a screenshot of an empty form.
   Deciding the caption per FRAME removes the conversion, and with it the whole
   class of bug: a caption cannot slide off a frame it is part of.

Usage:  build-video.py <recording dir> <output.mp4> [speed]
"""

import json
import shutil
import subprocess
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

REPO = Path(__file__).resolve().parents[2]
FONT_BOLD = REPO / "androidApp/src/main/res/font/instrument_sans_variable.ttf"

# Warm off-white on near-black, from the product's own palette rather than
# pure #fff on #000 — a caption that is brighter than the UI it describes pulls
# the eye off the thing it is pointing at.
INK = (240, 235, 226, 255)
BAND = (18, 16, 14, 214)

def render_caption(text: str, width: int) -> Image.Image:
    """One caption as a transparent strip, sized to its own wrapped text."""
    font = ImageFont.truetype(str(FONT_BOLD), 27)
    try:
        font.set_variation_by_axes([600])  # semibold; it is a variable face
    except Exception:
        pass

    pad_x, pad_y = 34, 20
    max_text = width - 2 * pad_x

    # Wrap by measured width, not by character count.
    words, lines, line = text.split(), [], ""
    probe = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
    for word in words:
        trial = f"{line} {word}".strip()
        if probe.textlength(trial, font=font) <= max_text:
            line = trial
        else:
            if line:
                lines.append(line)
            line = word
    if line:
        lines.append(line)

    line_h = 36
    height = pad_y * 2 + line_h * len(lines)
    img = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    draw.rectangle([0, 0, width, height], fill=BAND)
    for i, text_line in enumerate(lines):
        draw.text((pad_x, pad_y + i * line_h), text_line, font=font, fill=INK)
    return img


def main() -> int:
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    rec = Path(sys.argv[1])
    out = Path(sys.argv[2])
    speed = float(sys.argv[3]) if len(sys.argv) > 3 else 2.0

    timeline = json.loads((rec / "timeline.json").read_text())
    frames = timeline["frames"]
    marks = timeline["marks"]
    width, height = timeline["width"], timeline["height"]
    if not frames:
        print("no frames in the recording", file=sys.stderr)
        return 1

    work = rec / "build"
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir(parents=True)

    # ── 1. which caption is on screen for each frame ────────────────────
    # Decided on the RECORDING clock, where both the frames and the marks were
    # stamped, so no conversion is involved.
    labelled = [m for m in marks if m.get("label")]
    cache: dict[str, Image.Image] = {}
    for m in labelled:
        if m["label"] not in cache:
            cache[m["label"]] = render_caption(m["label"], width)

    # A caption nobody can read is worse than none: it flickers and pulls the
    # eye off the screen it is describing. Report any that the speed-up has
    # squeezed, rather than shipping them silently.
    for i, m in enumerate(labelled):
        nxt = labelled[i + 1]["t"] if i + 1 < len(labelled) else frames[-1]["t"]
        shown = (nxt - m["t"]) / speed
        if shown < 1.2:
            print(f"  note: caption {shown:.1f}s (too brief): {m['label'][:56]}",
                  file=sys.stderr)

    def caption_for(t: float):
        active = None
        for m in labelled:
            if m["t"] <= t + 1e-9:
                active = m["label"]
            else:
                break
        return cache[active] if active else None

    # ── 2. burn it in ───────────────────────────────────────────────────
    shot = work / "captioned"
    shot.mkdir()
    for f in frames:
        base_img = Image.open(rec / "frames" / f["file"]).convert("RGBA")
        cap = caption_for(f["t"])
        if cap is not None:
            base_img.alpha_composite(cap, (0, height - cap.height - 28))
        base_img.convert("RGB").save(shot / f["file"], quality=90)

    # ── 3. concat list with true, sped-up durations ──────────────────────
    end_t = frames[-1]["t"] + 0.4
    # A ceiling as well as a floor. If the capture loop ever stalls, the frame
    # before the stall would otherwise be held for the whole gap — a freeze in
    # the middle of the tour. Capped, a stall reads as a short pause instead,
    # and the log says how much was lost rather than hiding it.
    MAX_HOLD = 0.6
    lost = 0.0
    lines = []
    for i, f in enumerate(frames):
        nxt = frames[i + 1]["t"] if i + 1 < len(frames) else end_t
        raw = (nxt - f["t"]) / speed
        dur = min(max(0.02, raw), MAX_HOLD)
        lost += max(0.0, raw - dur)
        lines.append(f"file '{(shot / f['file']).as_posix()}'")
        lines.append(f"duration {dur:.4f}")
    lines.append(f"file '{(shot / frames[-1]['file']).as_posix()}'")
    (work / "concat.txt").write_text("\n".join(lines) + "\n")
    if lost > 0.3:
        print(f"  note: {lost:.1f}s of stalled capture clamped away", file=sys.stderr)

    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "concat", "-safe", "0",
         # -r 30 alone: the concat demuxer supplies each frame's true duration
         # and ffmpeg resamples that to a constant 30fps. Asking for -vsync vfr
         # as well is rejected as contradictory, and a variable-rate mp4 is the
         # wrong thing to hand someone anyway.
         "-i", str(work / "concat.txt"), "-pix_fmt", "yuv420p",
         "-c:v", "libx264", "-crf", "20", "-r", "30",
         "-movflags", "+faststart", str(out)],
        check=True,
    )

    dur = subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration",
         "-of", "default=nw=1:nk=1", str(out)],
        capture_output=True, text=True, check=True,
    ).stdout.strip()
    print(f"{out}  {out.stat().st_size:,} bytes  {float(dur):.1f}s  "
          f"({len(frames)} frames, {len(labelled)} captions, {speed}x)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
