package com.example.vault.android.auth

/**
 * Reading the claim secret out of whatever the recipient pasted.
 *
 * The organizer sends a link — `https://<host>/r/<secret>` — and a person who received it on
 * WhatsApp will paste the whole thing, or the message around it, or just the tail they managed
 * to select. All of those should work. What is accepted is anything that contains a well-formed
 * secret, and a well-formed secret is the shape `web/src/lib/server/reveal/secret.ts` checks:
 * 32–128 URL-safe characters (`app.mint_secret()` produces 64 lowercase hex, and the bounds are
 * wider on purpose so a link already in a chat thread survives a change of mint format).
 *
 * The same server function, `claim_vault(p_reveal_token)` (0010 §6), also takes the **handover
 * code** an organizer can mint from the web — `AVH-XXXX-XXXX-…`, Crockford base32, written for
 * a human to copy. So a pasted code is normalised here exactly as `web/src/lib/server/recovery/
 * code.ts` normalises it, and sent through the same door. Two shapes, one function.
 *
 * Nothing here verifies anything. The secret is opaque to this app; the server decides whether
 * it is real, by hash, and refuses a wrong one with the same answer as a revoked one. This only
 * makes sure a stray space or a trailing full stop does not turn a real link into "that link did
 * not match", which would read to the person as the messages being gone.
 */
object RevealLink {

    /** `REVEAL_SECRET_PATTERN` in `web/src/lib/server/reveal/secret.ts`, verbatim. */
    private val SECRET = Regex("""[A-Za-z0-9_-]{32,128}""")

    /** The path prefixes a recipient link is minted under. `/v/` is the read-only web vault. */
    private val PATHS = listOf("/r/", "/v/")

    /** What ends a path segment in a pasted URL. */
    private val TERMINATORS = setOf('/', '?', '#', ' ', '\n', '\t', '\r')

    /**
     * The secret in [pasted], or null when there is none.
     *
     * A path segment after `/r/` or `/v/` is preferred when the text has one, so a URL with
     * something secret-shaped elsewhere in it cannot be misread; the secret is the run of
     * URL-safe characters at the start of the segment, so a full stop after the link is not
     * part of it. Failing that, a handover code if the text normalises to one — checked
     * **before** the bare-secret shape, because a dashed code is 33 URL-safe characters and
     * would pass as a secret, while a real 64-hex secret can never normalise to 24. Failing
     * that, the text itself if it *is* a secret: a person who pasted only the tail still gets in.
     */
    fun tokenOf(pasted: String): String? {
        val text = pasted.trim()
        if (text.isEmpty()) return null

        for (path in PATHS) {
            val at = text.indexOf(path)
            if (at < 0) continue
            val segment = text.substring(at + path.length).takeWhile { it !in TERMINATORS }
            SECRET.find(segment)?.takeIf { it.range.first == 0 }?.let { return it.value }
        }

        HandoverCode.normalise(text).takeIf { it.length == HandoverCode.LENGTH }?.let { return it }

        return text.takeIf(SECRET::matches)
    }

    /**
     * `normaliseCode` from `web/src/lib/server/recovery/code.ts`, transliterated.
     *
     * Crockford base32 without I, L, O, U; `O` reads as `0`, `I` and `L` as `1`; case folded;
     * every separator dropped; the `AVH`/`AVR` label stripped only when the length says it is a
     * label and not the first three characters of the body.
     */
    internal object HandoverCode {
        const val LENGTH: Int = 24
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private val PREFIXES = listOf("AVR", "AVH")

        fun normalise(input: String): String {
            val folded = input.uppercase()
                .replace('O', '0')
                .replace('I', '1')
                .replace('L', '1')
                .filter { it in ALPHABET }
            for (prefix in PREFIXES) {
                if (folded.length == LENGTH + prefix.length && folded.startsWith(prefix)) {
                    return folded.substring(prefix.length)
                }
            }
            return folded
        }
    }
}
