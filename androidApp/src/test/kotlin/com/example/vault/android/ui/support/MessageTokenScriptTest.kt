package com.example.vault.android.ui.support

import com.example.vault.shared.design.generated.AvFontFamily
import com.example.vault.shared.design.generated.AvTextStyle
import com.example.vault.shared.design.generated.AvType
import com.example.vault.shared.model.LanguageTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * `DESIGN.md` §4.1, made into an assertion.
 *
 * The section's whole point is that falling back to a system font mid-message destroys the
 * tactile illusion exactly where it matters, and that a card sized against English clips Indic
 * text. Both failures are silent — they look like a rendering quirk, not like a bug — so the
 * routing that prevents them is pinned here rather than trusted.
 *
 * The negative assertions matter more than the positive ones. Routing `pa` to *some* token would
 * pass a naive test; what has to be true is that `pa` never reaches the **Latin** token, which is
 * what it used to do.
 */
class MessageTokenScriptTest {

    // ---- each script gets its own token ------------------------------------------------------

    @Test
    fun `hi routes to the Devanagari token`() {
        assertSame(AvType.messageIndic, messageToken(LanguageTag("hi")))
    }

    @Test
    fun `pa routes to the Gurmukhi token`() {
        assertSame(AvType.messageGurmukhi, messageToken(LanguageTag("pa")))
    }

    @Test
    fun `ta routes to the Tamil token`() {
        assertSame(AvType.messageTamil, messageToken(LanguageTag("ta")))
    }

    @Test
    fun `en routes to the Latin token`() {
        assertSame(AvType.message, messageToken(LanguageTag("en")))
    }

    // ---- and never to the Latin one ----------------------------------------------------------

    @Test
    fun `no Indic language falls through to the Latin token`() {
        for (tag in listOf("hi", "pa", "ta", "mr", "ne")) {
            assertNotSame(
                AvType.message,
                messageToken(LanguageTag(tag)),
                "\"$tag\" fell through to AvType.message — that is the platform-fallback failure " +
                    "DESIGN.md §4.1 names, and it renders the message in a system face.",
            )
        }
    }

    @Test
    fun `the three Indic tokens are three distinct tokens`() {
        val tokens = listOf("hi", "pa", "ta").map { messageToken(LanguageTag(it)) }
        assertEquals(
            3,
            tokens.distinct().size,
            "hi, pa and ta must not share a token: their line boxes differ, which is the entire " +
                "reason DESIGN.md §4.1 forbids deriving an Indic role from the Latin one.",
        )
    }

    // ---- and each carries its own face and its own, taller, line box -------------------------

    @Test
    fun `each script token names its own font family`() {
        assertEquals(AvFontFamily.DEVANAGARI, messageToken(LanguageTag("hi")).family)
        assertEquals(AvFontFamily.GURMUKHI, messageToken(LanguageTag("pa")).family)
        assertEquals(AvFontFamily.TAMIL, messageToken(LanguageTag("ta")).family)
        assertEquals(AvFontFamily.BODY, messageToken(LanguageTag("en")).family)
    }

    @Test
    fun `every Indic token is leaded more generously than the Latin one`() {
        val latin = AvType.message.lineHeight
        for (tag in listOf("hi", "pa", "ta")) {
            val token = messageToken(LanguageTag(tag))
            assertTrue(
                token.lineHeight > latin,
                "\"$tag\" has line-height ${token.lineHeight}, not more than Latin's $latin. " +
                    "Indic line boxes are taller; a value derived from the Latin token clips.",
            )
        }
    }

    /**
     * The multiplier has to stay a multiplier. `AvTextStyle.lineHeight` is a bare Float by
     * construction, so the thing that can actually go wrong is somebody authoring a dp value in
     * `type.json` that survives because it is numerically legal. 1.0..3.0 is the same window the
     * token loader enforces on the way in; asserting it here means the app fails a unit test
     * rather than clipping on a device.
     */
    @Test
    fun `line heights are unitless multipliers, not dp values that lost their unit`() {
        for (token in indicTokens + AvType.message) {
            assertTrue(
                token.lineHeight in 1.0f..3.0f,
                "line-height ${token.lineHeight} is outside 1.0..3.0 — almost certainly a fixed " +
                    "dp/px line box, which clips Devanagari, Gurmukhi and Tamil.",
            )
        }
    }

    /**
     * Tamil's deepest glyph (U+0B86 ஆ) bottoms out at -443/1000em, 0.053em below the -390 that
     * the shared web descent box allows. It draws into the leading instead of clipping only while
     * the half-leading exceeds that overhang: (lineHeight - 1.426) / 2 > 0.053, i.e. lineHeight
     * above roughly 1.53. `web/src/lib/styles/fonts.css` derives the 1.426 content box.
     */
    @Test
    fun `the Tamil token leaves enough half-leading for Tamil's descenders`() {
        val contentBox = 1.426f
        val overhang = 0.053f
        val halfLeading = (AvType.messageTamil.lineHeight - contentBox) / 2f
        assertTrue(
            halfLeading > overhang,
            "messageTamil line-height ${AvType.messageTamil.lineHeight} leaves $halfLeading em of " +
                "half-leading, which does not clear Tamil's $overhang em overhang below the " +
                "shared descent box. The loops of ஆ and ஜ will clip.",
        )
    }

    // ---- tag parsing --------------------------------------------------------------------------

    @Test
    fun `region and case are ignored, script subtags and unknown tags are not Indic`() {
        assertSame(AvType.messageGurmukhi, messageToken(LanguageTag("pa-IN")))
        assertSame(AvType.messageTamil, messageToken(LanguageTag("TA-LK")))
        assertSame(AvType.messageIndic, messageToken(LanguageTag("HI-in")))
        assertSame(AvType.message, messageToken(LanguageTag("pt")))
        assertSame(AvType.message, messageToken(LanguageTag("pan")))
    }

    private val indicTokens: List<AvTextStyle>
        get() = listOf(AvType.messageIndic, AvType.messageGurmukhi, AvType.messageTamil)
}
