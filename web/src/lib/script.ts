/**
 * Which script a message is written in, and therefore which type tokens it gets.
 *
 * ── WHY THIS EXISTS ──
 *
 * `shared/design/type.json` generates four sets of message tokens — the Latin
 * default plus `indic`, `gurmukhi` and `tamil` — and until now the web used
 * two of them. Both message cards branched on Devanagari alone, so a Punjabi or
 * Tamil message was rendered at Latin metrics while
 * `--av-type-message-gurmukhi-*` and `--av-type-message-tamil-*` sat generated
 * and unreferenced. `type.json`'s own `$gap` key says so, and Android has always
 * routed all three correctly through `Primitives.kt:messageToken`.
 *
 * It is not cosmetic. `styles/fonts.css` measures all five faces into one shared
 * vertical box and records the consequence: **Tamil overhangs that box by 5.3%**
 * (U+0B86 ஆ descends to -443 against the -390 the box allows), so Tamil set
 * below about 1.53 line-height draws into the leading and clips. The Latin
 * default is 1.56 — close enough to hide it — but the token that is actually
 * correct for Tamil is 1.78, and x-heights differ enough (Source Serif 475,
 * Gurmukhi 536, Tamil 554, Devanagari 623) that the sizes are compensated per
 * script rather than by `size-adjust`.
 *
 * ── THE SETS ARE ANDROID'S, DELIBERATELY ──
 *
 * Copied from `Primitives.kt` rather than reinvented, because a message written
 * on a phone and re-read on the web must not change shape. The web's previous
 * inline list had drifted: it carried `doi` and `brx` and was missing `bho`.
 * `messageTokenParity` in `script.test.mts` pins the two lists against each
 * other by reading the Kotlin, so the next divergence fails a test instead of
 * rendering differently on one platform.
 *
 * A script subtag is not consulted: `pa-Arab` (Shahmukhi, written in Arabic
 * script) routes to Gurmukhi and renders wrongly. That is Android's documented
 * limitation and it is inherited here on purpose — the honest place to fix it is
 * the contributor's language picker, which only ever emits bare `hi`/`pa`/`ta`/
 * `en` today. `pnb` (Western Punjabi) is absent for the same reason: it is
 * normally written in Shahmukhi.
 */

/** The token family a message body is set in. `latin` is the default. */
export type MessageScript = 'latin' | 'indic' | 'gurmukhi' | 'tamil';

const DEVANAGARI_LANGUAGES = new Set(['hi', 'mr', 'ne', 'sa', 'bho', 'mai', 'kok']);
const GURMUKHI_LANGUAGES = new Set(['pa']);
const TAMIL_LANGUAGES = new Set(['ta']);

/**
 * `hi-IN` → `indic`, `ta` → `tamil`, `en` and anything unrecognised → `latin`.
 *
 * Unrecognised falls to Latin rather than throwing: `body_lang` is derived from
 * the script a contributor actually typed in (`contribute/bodyLang.ts`), and a
 * body in a script this product has no face for should render in the default
 * face rather than not render at all.
 */
export function messageScript(lang: string | null | undefined): MessageScript {
	const base = (lang ?? '').toLowerCase().split('-')[0] ?? '';
	if (DEVANAGARI_LANGUAGES.has(base)) return 'indic';
	if (GURMUKHI_LANGUAGES.has(base)) return 'gurmukhi';
	if (TAMIL_LANGUAGES.has(base)) return 'tamil';
	return 'latin';
}
