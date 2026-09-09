package com.example.vault.android.export

import com.example.vault.shared.design.generated.AvColor
import com.example.vault.shared.design.generated.AvColours
import com.example.vault.shared.design.generated.AvElevation
import com.example.vault.shared.design.generated.AvElevationLevel
import com.example.vault.shared.design.generated.AvPalette
import com.example.vault.shared.design.generated.AvRadius
import com.example.vault.shared.design.generated.AvShadowKind
import com.example.vault.shared.design.generated.AvSpacing
import com.example.vault.shared.design.generated.AvTextStyle
import com.example.vault.shared.design.generated.AvType
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the archive.
 *
 * ### What this file is actually for
 *
 * `TECH.md` §7 names the worst support case in the product: *"Someone locked out of a vault
 * containing messages from a person who has died is not a normal ticket."* This is the mitigation
 * for it, and that fixes the requirements more sharply than a feature list would:
 *
 * · **It must open with no app.** So: `index.html`, which any browser on any machine will render,
 *   and plain `.txt` files, which will still open when browsers have changed twice over.
 * · **It must open with no internet.** So: no CDN, no web font, no analytics, no remote anything.
 *   Every byte the archive needs is in the archive.
 * · **It must not need this company to exist.** So: `vault.json` beside the readable copy, so the
 *   contents can be moved somewhere else by somebody who has never heard of us.
 * · **It must be honest.** A photo that was never downloaded to this phone is recorded as absent
 *   rather than silently dropped.
 *
 * ### The constitution applies inside the archive too
 *
 * `DESIGN.md` §13 does not stop at the app boundary. `index.html` therefore shows **one message
 * at a time**, advanced by the reader, exactly as the in-app reader does — a scrolling wall of
 * praise reads as noise and invites dismissal, and it would do so just as badly in a browser.
 * There is no count anywhere: not of messages, not of people, not as "3 of 47". Progress is the
 * stack you can see behind the card, which is what `DESIGN.md` §7 asks for.
 *
 * Every colour, size, radius, line height and shadow in the stylesheet is read from the generated
 * tokens and emitted — never transcribed. A value copied out of `Tokens.kt` by hand looks
 * identical on the day it is written and silently stops matching the app the first time the ramp
 * is regenerated, in the one artefact that is meant to outlive the app.
 *
 * The exceptions are the handful of quantities the token set does not carry, and they are all
 * relative rather than absolute: the hairline border, the `0.9em` gap between paragraphs, the
 * `60vh` ceiling on a photo, and the dimming of a disabled control.
 */
class VaultArchiveWriter {

    /**
     * Write [snapshot] into [output] as a zip.
     *
     * The stream is written once, forwards, and never held in memory: a mature vault is ~11MB
     * (`TECH.md` §7) but there is no reason for a phone to hold all of it at once.
     *
     * @param onStage called as the writer moves between stages, for the progress copy.
     * @return true when at least one blob was missing from this device.
     */
    fun write(
        snapshot: ExportSnapshot,
        output: OutputStream,
        onStage: (ExportStage) -> Unit = {},
    ): Boolean {
        var mediaMissing = false

        ZipOutputStream(output.buffered()).use { zip ->
            onStage(ExportStage.WRITING)

            zip.putTextEntry("README.txt", readme(snapshot))
            zip.putTextEntry("index.html", indexHtml(snapshot))
            zip.putTextEntry("vault.json", snapshot.machineReadable)

            val used = mutableSetOf<String>()
            snapshot.items.forEach { item ->
                if (!item.hasWords) return@forEach
                val name = "messages/" + uniqueName(item, used)
                zip.putTextEntry(name, plainText(item, snapshot))
            }

            onStage(ExportStage.COPYING_MEDIA)
            val absent = mutableListOf<ExportMedia>()
            snapshot.items.asSequence().flatMap { it.media }.distinctBy { it.id }.forEach { blob ->
                val path = blob.localPath
                val source = path?.let(::File)
                if (source == null || !source.isFile) {
                    absent += blob
                    mediaMissing = true
                    return@forEach
                }
                zip.putNextEntry(ZipEntry(mediaEntryName(blob)))
                source.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }

            if (absent.isNotEmpty()) {
                zip.putTextEntry("media/NOT-INCLUDED.txt", missingMediaNote(absent))
            }

            onStage(ExportStage.DONE)
        }

        return mediaMissing
    }

    // -----------------------------------------------------------------------------------------
    // README — the first thing anyone opens, and often the only thing they read
    // -----------------------------------------------------------------------------------------

    private fun readme(snapshot: ExportSnapshot): String = buildString {
        appendLine("YOUR VAULT")
        appendLine("==========")
        appendLine()
        appendLine("This is everything in your vault, as it was on ${snapshot.exportedAt}.")
        appendLine()
        appendLine("It is yours. It needs no app, no account and no internet to open, and it")
        appendLine("will keep working whether or not the app that made it still exists.")
        appendLine()
        appendLine("WHAT IS IN HERE")
        appendLine()
        appendLine("  index.html    Open this first. Any web browser will show it. The messages")
        appendLine("                come one at a time, with the photos, the way they do in the")
        appendLine("                app.")
        appendLine()
        appendLine("  messages/     The same words as plain text files, one file per message.")
        appendLine("                Plain text outlives every other format. If nothing else here")
        appendLine("                opens in twenty years, these still will.")
        appendLine()
        appendLine("  media/        The photos, exactly as they were. No re-compression.")
        appendLine()
        appendLine("  vault.json    The same contents in a form a program can read, if you ever")
        appendLine("                want to move all of this somewhere else.")
        appendLine()
        appendLine("WHERE THIS COPY CAME FROM")
        appendLine()
        when (snapshot.origin) {
            ExportOrigin.LOCAL -> {
                appendLine("  This was made from the copy stored on the phone, without asking a")
                appendLine("  server for anything. That means it holds everything the phone had")
                appendLine("  already downloaded. If some messages arrived while it was offline,")
                appendLine("  make another export once it has been online.")
            }

            ExportOrigin.SERVER -> {
                appendLine("  This was made from the full vault, not only what the phone had")
                appendLine("  downloaded. It is complete.")
            }
        }
        appendLine()
        appendLine("A NOTE ON KEEPING IT")
        appendLine()
        appendLine("  One copy is not a copy. Put this somewhere that is not the phone that made")
        appendLine("  it — a laptop, a drive in a drawer, a cloud folder. Anywhere but only here.")
        appendLine()
    }

    private fun missingMediaNote(absent: List<ExportMedia>): String = buildString {
        appendLine("SOME PHOTOS ARE NOT IN THIS ARCHIVE")
        appendLine()
        appendLine("The phone had not downloaded them yet, so there was nothing to copy in.")
        appendLine("They are not lost — they are still in the vault. Open the app while it has")
        appendLine("an internet connection, wait for the photos to appear, and export again.")
        appendLine()
        appendLine("These are the ones that are missing, by their internal reference:")
        appendLine()
        absent.forEach { appendLine("  ${it.id}   (${it.mime})") }
        appendLine()
    }

    // -----------------------------------------------------------------------------------------
    // One message, as plain text
    // -----------------------------------------------------------------------------------------

    private fun plainText(item: ExportItem, snapshot: ExportSnapshot): String = buildString {
        val from = item.author
        if (from != null && !item.authoredByOwner) {
            appendLine("From $from")
        } else if (item.authoredByOwner) {
            appendLine("Written by ${snapshot.ownerName ?: "you"}")
        }
        appendLine("Written on ${item.createdOn}")
        item.eventDate?.let { appendLine("About ${it}") }
        if (item.visibility != "normal") {
            // Recorded, not hidden. An archived item is still yours; the archive says which
            // shelf it was on rather than pretending the state never existed.
            appendLine("Filed as: ${item.visibility}")
        }
        appendLine()
        item.whatHappened?.takeIf { it.isNotBlank() }?.let {
            appendLine(it.trim())
            appendLine()
        }
        item.whyItMattered?.takeIf { it.isNotBlank() }?.let {
            appendLine(it.trim())
            appendLine()
        }
        if (item.media.isNotEmpty()) {
            appendLine("Photos with this message:")
            item.media.forEach { appendLine("  ${mediaEntryName(it)}") }
        }
    }

    // -----------------------------------------------------------------------------------------
    // index.html — one message at a time, offline, in both themes
    // -----------------------------------------------------------------------------------------

    private fun indexHtml(snapshot: ExportSnapshot): String {
        val others = snapshot.items.filter { !it.authoredByOwner && it.hasWords }
        val own = snapshot.items.filter { it.authoredByOwner && it.hasWords }

        // FEATURES.md §1.1: others' words come first, always. This is not a ranking widget — the
        // reader can walk into their own material freely — it is the same ordering rule the
        // surfacing engine applies, honoured in the one place it would be easy to forget.
        val ordered = others + own

        return buildString {
            append("<!doctype html>\n")
            append("<html lang=\"en\">\n<head>\n")
            append("<meta charset=\"utf-8\">\n")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
            append("<title>Your vault</title>\n")
            append("<style>\n").append(css()).append("\n</style>\n")
            append("</head>\n<body>\n")

            append("<main id=\"stage\">\n")
            if (ordered.isEmpty()) {
                append("<p class=\"empty\">There is nothing written in this vault yet.</p>\n")
            }
            ordered.forEachIndexed { index, item ->
                append(card(item, snapshot, first = index == 0))
            }
            append("</main>\n")

            if (ordered.size > 1) {
                // No counter, by construction: the controls say what they do and nothing more.
                append("<nav class=\"controls\">\n")
                append("<button type=\"button\" id=\"prev\">Back</button>\n")
                append("<button type=\"button\" id=\"next\">Next</button>\n")
                append("</nav>\n")
            }

            append("<p class=\"foot\">Everything in this vault, as it was on ")
            append(escape(snapshot.exportedAt))
            append(".</p>\n")

            append("<script>\n").append(script()).append("\n</script>\n")
            append("</body>\n</html>\n")
        }
    }

    private fun card(item: ExportItem, snapshot: ExportSnapshot, first: Boolean): String =
        buildString {
            append("<article class=\"card")
            if (!first) append(" hidden")
            append("\" lang=\"").append(escape(item.bodyLang)).append("\">\n")

            item.media.firstOrNull()?.let { blob ->
                if (blob.localPath != null && blob.mime.startsWith("image/")) {
                    append("<img class=\"photo\" src=\"")
                    append(escape(mediaEntryName(blob)))
                    // DESIGN.md §10: never crop a face. The image fits inside its box; it is
                    // never cover-cropped.
                    append("\" alt=\"A photo kept with this message\">\n")
                }
            }

            append("<div class=\"body\">\n")
            item.whatHappened?.takeIf { it.isNotBlank() }?.let {
                append("<p class=\"msg\">").append(escape(it)).append("</p>\n")
            }
            item.whyItMattered?.takeIf { it.isNotBlank() }?.let {
                append("<p class=\"msg\">").append(escape(it)).append("</p>\n")
            }

            append("<p class=\"attr\">")
            val name = if (item.authoredByOwner) snapshot.ownerName ?: "You" else item.author
            if (name != null) append("—— ").append(escape(name))
            append("<span class=\"date\">").append(escape(item.createdOn)).append("</span>")
            append("</p>\n")
            append("</div>\n</article>\n")
        }

    /**
     * The stylesheet, built from the generated tokens.
     *
     * Both palettes are emitted and `prefers-color-scheme` chooses. Dark is written as the base
     * because dark is the primary mode and is authored, not inverted (`DESIGN.md` §5.1) — writing
     * light as the base and overriding would invert the authoring order in the one artefact that
     * outlives the app.
     */
    private fun css(): String = buildString {
        append(":root{").append(vars(AvColours.dark)).append("}\n")
        append("@media (prefers-color-scheme: light){:root{")
            .append(vars(AvColours.light)).append("}}\n")

        val bodyStack = AvType.families.getValue(AvType.message.family).stack
            .joinToString(", ") { "'$it'" }
        val uiStack = AvType.families.getValue(AvType.uiBase.family).stack
            .joinToString(", ") { "'$it'" }

        append("*{box-sizing:border-box}\n")
        append("html{color-scheme:dark light}\n")
        append(
            "body{margin:0;background:var(--ground);color:var(--ink);" +
                "font-family:$uiStack;display:flex;flex-direction:column;align-items:center;" +
                "min-height:100vh;padding:${AvSpacing.Component.screenPaddingTop.px} " +
                "${AvSpacing.Component.screenPaddingX.px} " +
                "${AvSpacing.Component.screenPaddingBottom.px}}\n",
        )
        append("#stage{width:100%;max-width:${AvSpacing.Component.cardWidth.px};flex-grow:1}\n")
        append(
            ".card{background:var(--surface);border:1px solid var(--edge);" +
                "border-radius:${AvRadius.card.px};overflow:hidden;" +
                // The one material, and its shadow — every layer of the elevation token,
                // including the inner highlight along the top edge. Emitted from the token
                // rather than transcribed from it, so a regenerated ramp cannot leave the
                // archive rendering a card the app no longer draws.
                "box-shadow:${AvElevation.card.css()}}\n",
        )
        append(".card.hidden{display:none}\n")
        // DESIGN.md §10: aspect-preserving fit inside a maximum ratio, never a crop.
        append(".photo{display:block;width:100%;max-height:60vh;object-fit:contain;background:var(--photo)}\n")
        append(
            ".body{padding:${AvSpacing.Component.cardPaddingTop.px} " +
                "${AvSpacing.Component.cardPaddingX.px} " +
                "${AvSpacing.Component.cardPaddingBottom.px}}\n",
        )
        append(".msg{").append(type(AvType.message, bodyStack)).append("margin:0 0 0.9em;text-wrap:pretty}\n")
        append(
            ".attr{").append(type(AvType.uiBase, uiStack))
            .append("color:var(--ink-muted);margin:${AvSpacing.Component.attributionGapY.px} 0 0}\n",
        )
        append(".attr .date{display:block;color:var(--ink-dim);margin-top:${AvSpacing.Scale.xxs.px};")
            .append(type(AvType.uiSmall, uiStack)).append("}\n")
        append(
            ".controls{display:flex;gap:${AvSpacing.Scale.md.px};margin-top:${AvSpacing.Scale.xl.px}}\n",
        )
        append(
            ".controls button{min-height:${AvSpacing.Component.controlHeight.px};" +
                "padding:0 ${AvSpacing.Scale.xxl.px};background:transparent;color:var(--accent-em);" +
                "border:1px solid var(--accent-edge);border-radius:${AvRadius.pill.px};" +
                "font-family:$uiStack;font-size:${AvType.uiLarge.sizeSp}px;cursor:pointer}\n",
        )
        append(".controls button:disabled{opacity:.4;cursor:default}\n")
        append(
            ".foot,.empty{").append(type(AvType.uiSmall, uiStack))
            .append("color:var(--ink-dim);margin-top:${AvSpacing.Scale.xl.px};text-align:center}\n",
        )
        // Respect Reduce Motion (DESIGN.md §6). There is almost no motion here to begin with;
        // what there is stops entirely rather than being shortened.
        append("@media (prefers-reduced-motion: reduce){*{transition:none!important;animation:none!important}}\n")
    }

    private fun vars(palette: AvPalette): String = buildString {
        append("--ground:").append(palette.ground.css()).append(';')
        append("--surface:").append(palette.surface.css()).append(';')
        append("--edge:").append(palette.edge.css()).append(';')
        append("--ink:").append(palette.ink.css()).append(';')
        append("--ink-muted:").append(palette.inkMuted.css()).append(';')
        append("--ink-dim:").append(palette.inkDim.css()).append(';')
        append("--accent-em:").append(palette.accentEmphasis.css()).append(';')
        append("--accent-edge:").append(palette.accentEdge.css()).append(';')
        append("--photo:").append(palette.photoPlaceholder.css()).append(';')
    }

    /**
     * A type token as CSS.
     *
     * `line-height` is emitted as a **unitless multiplier**, never as a fixed px. `DESIGN.md` §12
     * is explicit: a fixed value clips Devanagari and Gurmukhi line boxes, and the archive is
     * exactly where a mixed-script vault ends up being read years later.
     */
    private fun type(token: AvTextStyle, stack: String): String =
        "font-family:$stack;font-size:${token.sizeSp}px;line-height:${token.lineHeight};" +
            "font-weight:${token.weight};"

    /**
     * One at a time, advanced by the reader. Sixteen lines of vanilla JavaScript, no dependency,
     * and the archive still reads perfectly with scripting disabled — every card after the first
     * carries `hidden`, so a browser with no JS shows the first message and the plain-text files
     * carry the rest.
     */
    private fun script(): String =
        """
        (function () {
          var cards = Array.prototype.slice.call(document.querySelectorAll('.card'));
          var prev = document.getElementById('prev');
          var next = document.getElementById('next');
          if (!prev || !next || cards.length < 2) { return; }
          var at = 0;
          function show(i) {
            cards[at].classList.add('hidden');
            at = Math.max(0, Math.min(cards.length - 1, i));
            cards[at].classList.remove('hidden');
            prev.disabled = at === 0;
            next.disabled = at === cards.length - 1;
            window.scrollTo(0, 0);
          }
          prev.addEventListener('click', function () { show(at - 1); });
          next.addEventListener('click', function () { show(at + 1); });
          document.addEventListener('keydown', function (e) {
            if (e.key === 'ArrowLeft') { show(at - 1); }
            if (e.key === 'ArrowRight') { show(at + 1); }
          });
          show(0);
        })();
        """.trimIndent()

    // -----------------------------------------------------------------------------------------
    // Names and escaping
    // -----------------------------------------------------------------------------------------

    /**
     * `2024-03-14-priya-a1b2c3d4.txt`.
     *
     * Date first so a plain directory listing sorts chronologically with no tool at all. The id
     * fragment disambiguates two messages from the same person on the same day; it is not an
     * index, and there is deliberately no `0001-` sequence anywhere — a running number is the
     * first step towards a count, and `DESIGN.md` §13 is a rule about what the product may
     * *look* like, not only about what it computes.
     */
    private fun uniqueName(item: ExportItem, used: MutableSet<String>): String {
        val who = slug(item.author) ?: if (item.authoredByOwner) "yours" else "message"
        val base = "${item.createdOn}-$who-${item.id.filter(Char::isLetterOrDigit).take(8)}"
        var candidate = "$base.txt"
        var suffix = 1
        while (!used.add(candidate)) {
            candidate = "$base-$suffix.txt"
            suffix += 1
        }
        return candidate
    }

    /**
     * ASCII-only, lowercase, hyphenated — or null when the name has no ASCII in it at all.
     *
     * Names in this product are frequently Devanagari, Gurmukhi or Tamil. The zip format does
     * carry UTF-8 filenames, but the tools that will open this archive in fifteen years may not,
     * and a name that unzips as mojibake is worse than no name. Non-ASCII names fall back to the
     * neutral form and lose nothing: the real name is inside the file, in the script it belongs
     * to, where it will render correctly forever.
     */
    private fun slug(name: String?): String? {
        if (name.isNullOrBlank()) return null
        val cleaned = name.lowercase()
            .map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
            .joinToString("")
            .trim('-')
            .replace(Regex("-+"), "-")
            .take(24)
        return cleaned.takeIf { it.isNotEmpty() }
    }

    private fun mediaEntryName(media: ExportMedia): String =
        "media/${media.id}.${extensionFor(media.mime)}"

    private fun extensionFor(mime: String): String = when (mime.substringBefore(';').trim()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/gif" -> "gif"
        "audio/mpeg" -> "mp3"
        "audio/mp4", "audio/x-m4a" -> "m4a"
        "audio/ogg" -> "ogg"
        "video/mp4" -> "mp4"
        else -> "bin"
    }

    private fun ZipOutputStream.putTextEntry(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    /**
     * HTML-escape. Everything a contributor wrote goes through this.
     *
     * Not defensive theatre: a message really can contain `<`, `&` or a stray quote, and the one
     * artefact that must still be correct in fifteen years is not the place to find out. Single
     * quotes are escaped too, because attribute values here are double-quoted but the archive may
     * be reprocessed by tools that are not.
     */
    private fun escape(text: String): String = buildString(text.length + 16) {
        text.forEach { char ->
            when (char) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(char)
            }
        }
    }
}

/** Token dp/sp values as CSS pixels. */
private val Float.px: String get() = "${this}px"

/**
 * Packed ARGB from the generated tokens. Never a hand-written hex string.
 *
 * Opaque colours stay `#rrggbb`, which is what every palette token is. A colour that carries an
 * alpha — the shadow layers of [AvElevation] all do — becomes `rgba()` with the alpha as an exact
 * eighth of 255, rather than a fraction rounded by hand into the stylesheet.
 */
private fun AvColor.css(): String =
    if (alphaChannel == 0xFF) {
        // Locale.ROOT throughout: a device set to a locale with its own digits or a decimal
        // comma would otherwise write a stylesheet no browser can parse.
        String.format(Locale.ROOT, "#%02x%02x%02x", redChannel, greenChannel, blueChannel)
    } else {
        String.format(
            Locale.ROOT,
            "rgba(%d,%d,%d,%s)",
            redChannel,
            greenChannel,
            blueChannel,
            // Trimmed to three places: enough to round-trip an 8-bit alpha, and it keeps the
            // stylesheet readable for whoever opens the archive in fifteen years.
            String.format(Locale.ROOT, "%.3f", alphaChannel / 255f).trimEnd('0').trimEnd('.'),
        )
    }

/**
 * An elevation token as a CSS `box-shadow`, layer for layer and in the token's own order.
 *
 * `DESIGN.md` §3: weight comes from motion and from this one soft shadow, never from texture.
 * The archive has no motion, so the shadow is the whole of it — which is exactly why it is
 * emitted rather than copied. [AvShadowKind.INNER] becomes `inset`; nothing is dropped.
 */
private fun AvElevationLevel.css(): String = layers.joinToString(",") { layer ->
    buildString {
        if (layer.kind == AvShadowKind.INNER) append("inset ")
        append(layer.xDp.px).append(' ')
        append(layer.yDp.px).append(' ')
        append(layer.blurDp.px).append(' ')
        append(layer.spreadDp.px).append(' ')
        append(layer.colour.css())
    }
}
