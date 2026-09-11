<script lang="ts">
	import type { Snippet } from 'svelte';
	import { page } from '$app/state';
	import LocaleSwitch from '$lib/components/contribute/LocaleSwitch.svelte';

	let { children }: { children: Snippet } = $props();

	/*
	 * ── /c IS THE ONE LIGHT SURFACE IN THE PRODUCT ──────────────────────────
	 *
	 * DESIGN.md §5.1 makes dark the primary mode because the app's most
	 * important hour is 2–4am. This surface is the exception, and design/
	 * Contribute.dc.html is drawn in light for the reason: it is not the app. It
	 * opens from a WhatsApp link, on a stranger's phone, in daylight, and it is
	 * the only screen in the product that a person sees exactly once.
	 *
	 * Everything downstream keys off `<html data-theme>`, because that is where
	 * tokens.generated.css switches palettes — light on bare `:root`, dark under
	 * `[data-theme="dark"]` and the `prefers-color-scheme` block. Not one colour
	 * value is re-authored here; only the attribute is set.
	 *
	 * WHY IT IS DONE TWICE. `hooks.server.ts` stamps the attribute into the very
	 * first byte from the theme cookie, and it does not know about this route.
	 * So:
	 *   · the raw <script> below runs while <head> is still parsing, before the
	 *     body exists and therefore before any paint — a flash of the dark app
	 *     on a daylight surface is exactly what §5.1 refuses to ship;
	 *   · the effect covers a client-side navigation, where Svelte inserts head
	 *     content with innerHTML and scripts do not execute, and restores the
	 *     visitor's own theme on the way out.
	 *
	 * The clean version of this is three lines in `hooks.server.ts` — force
	 * light for a path under /c before the replace — and it should move there
	 * the next time that file is open. It is not this milestone's file.
	 */
	const FORCE_LIGHT =
		'<script>document.documentElement.setAttribute("data-theme","light")<\/script>';

	$effect(() => {
		const root = document.documentElement;
		const previous = root.dataset.theme;
		root.dataset.theme = 'light';
		return () => {
			root.dataset.theme = previous ?? page.data.theme ?? 'dark';
		};
	});
</script>

<svelte:head>
	{@html FORCE_LIGHT}
</svelte:head>

<div class="sheet">
	<!--
		The language switch belongs to the LAYOUT, not to the page: a contributor
		who needs Hindi needs it on the closed-link explanation and on the take-it-
		back screen too, and those are the two places where being unable to read
		the page costs the most. It is above everything because a person scanning
		for her own language scans the top.
	-->
	<LocaleSwitch />
	{@render children()}
</div>

<style>
	/*
	 * The artboard's screen is `--av-colour-surface` with the input boxes a step
	 * brighter on `--av-colour-ground`. That is the reverse of the dark app,
	 * where the card lifts off the ground, and it is deliberate: on paper the
	 * thing you write into is the brightest thing on the page.
	 */
	.sheet {
		min-block-size: 100dvh;
		background: var(--av-colour-surface);
		color: var(--av-colour-ink);
		font-family: var(--av-font-sans);

		/*
		 * DESIGN.md §11 — 200% text scaling must not clip, so there is no height
		 * anywhere in this file, only padding and `min-block-size`. The measure
		 * is in `ch`, so the column grows with the type rather than trapping it.
		 */
		inline-size: 100%;
		max-inline-size: 34rem;
		margin-inline: auto;
		padding-block: var(--av-layout-screen-padding-top) var(--av-layout-screen-padding-bottom);
		padding-inline: var(--av-layout-screen-padding-x);
		display: flex;
		flex-direction: column;
		gap: var(--av-space-xl);
	}
</style>
