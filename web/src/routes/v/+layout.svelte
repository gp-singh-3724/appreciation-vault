<script lang="ts">
	/**
	 * The language switch, on the vault.
	 *
	 * `/v/[vaultToken]` is the only vault an iPhone recipient has (TECH.md §4),
	 * and unlike the contributor form it is a surface she comes back to — for
	 * years, on whatever device she has then. Locale resolution here is
	 * `cookie → preferredLanguage → baseLocale`, so a recipient whose browser
	 * reports the wrong preferred language, or who reads a language her phone
	 * was not set up in, had no way to change it: the switch was mounted on
	 * `/c` only, which is a page she never sees.
	 *
	 * The copy on this route reads `getLocale()` through
	 * `lib/components/reveal/copy.ts` and `lib/safety/copy.ts`, so the cookie
	 * this switch sets does reach every string on the page, including the crisis
	 * block beneath the card.
	 *
	 * ── WHY NOT ON /r AND /o TOO ──
	 *
	 * `/r` is the reveal, and the whole page is one choreographed beat that
	 * DESIGN.md §7 owns. Putting a control above its first frame is a design
	 * decision, not a plumbing one, and it should be made by whoever owns that
	 * section rather than slipped in beside a layout file.
	 *
	 * `/o` is worse than untranslated — it is hardcoded English with no
	 * `getLocale()` call anywhere in the tree, so a switch there would be a
	 * control that visibly does nothing. It goes in the same change that makes
	 * the organizer screens translatable at all.
	 */
	import type { Snippet } from 'svelte';
	import LocaleSwitch from '$lib/components/locale/LocaleSwitch.svelte';

	let { children }: { children: Snippet } = $props();
</script>

<div class="vault-shell">
	<LocaleSwitch />
	{@render children()}
</div>

<style>
	.vault-shell {
		display: flex;
		flex-direction: column;
		/*
		 * The switch sits above the card and out of its way. It is not a header:
		 * the reader below it is the page, and DESIGN.md keeps chrome off the
		 * surface where the words are.
		 */
		gap: var(--av-space-md);
		min-height: 100%;
	}
</style>
