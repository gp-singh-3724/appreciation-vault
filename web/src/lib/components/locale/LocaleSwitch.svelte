<script lang="ts">
	import { page } from '$app/state';
	import { m } from '$lib/paraglide/messages.js';
	import { getLocale, locales } from '$lib/paraglide/runtime';
	import { localeHref } from './localeChoice';

	/**
	 * SELF-LABELLING, which is the only kind that works here.
	 *
	 * Each option is written in its own language — "English", "हिन्दी" — so the
	 * person who needs the other one can recognise it without being able to read
	 * the language she is currently being shown. That is why both labels are
	 * identical in `en.json` and `hi.json`: they were authored as a pair (and then
	 * never wired to anything, which is what this component fixes).
	 *
	 * NO FLAG, NO GLOBE, NO "Language:" PREFIX. A flag is a country and not a
	 * language, an icon here would be the only icon on the surface, and a prefix
	 * would have to be in one of the two languages and so would help exactly half
	 * the people who need this.
	 *
	 * Adding a locale to `project.inlang/settings.json` means adding its own-
	 * language label here; an unlabelled locale is filtered out rather than
	 * rendered as a bare code.
	 */
	const LABELS: Record<string, () => string> = {
		en: m.locale_en,
		hi: m.locale_hi
	};

	const current = $derived(getLocale());
	const options = $derived(locales.filter((locale) => locale in LABELS));
</script>

{#if options.length > 1}
	<!--
		Links, not a form and not a button: the switch has to work on a phone with
		no JavaScript running, because the contributor most likely to need Hindi is
		the one least likely to have a browser this product was tested on. The
		server turns the href into a cookie and a redirect (`hooks.server.ts`).

		`data-sveltekit-reload` IS THE WHOLE MECHANISM, not a hint. Without it the
		switch is dead for every contributor who DOES have JavaScript, which is
		most of them, and it fails silently — the URL sits at `?locale=hi`, the
		page stays English, and the switch still offers हिन्दी. Two reasons, either
		one sufficient:

		  · Neither `+layout.server.ts` nor `c/[token]/+page.server.ts` reads
		    `event.url`, so `uses.url` is false and the client router does not
		    re-fetch anything at all for a same-route query-string change. The
		    server hook never runs on the tap.
		  · Even if it did, a hook that answers a __data.json request with a 30x
		    gets rebuilt as `{"type":"redirect"}` JSON by Kit, and that rebuild
		    copies no headers — the Set-Cookie is dropped on the floor.

		Reloading makes every tap an ordinary document navigation, which is the
		one thing `hooks.server.ts` is built for and the one thing that works with
		nothing running in the browser. The hook now survives the data-request
		path too (belt and braces), but this attribute is what keeps the common
		case on the road it was designed for.
	-->
	<p class="locales">
		{#each options as locale (locale)}
			{#if locale === current}
				<!-- The one in use is plain ink and not a link: tapping it would be a
				     round trip to the same page. `aria-current` says which it is
				     without a tick, a dot or a count. -->
				<span class="in-use" lang={locale} aria-current="true">{LABELS[locale]()}</span>
			{:else}
				<a
					class="other"
					href={localeHref(page.url, locale)}
					lang={locale}
					hreflang={locale}
					rel="nofollow"
					data-sveltekit-reload
				>
					{LABELS[locale]()}
				</a>
			{/if}
		{/each}
	</p>
{/if}

<style>
	/*
	 * Top of the sheet, inline-end, small and quiet. It is the first thing a
	 * person who cannot read the page needs and close to the last thing anyone
	 * else should notice, so it gets position rather than weight.
	 */
	.locales {
		display: flex;
		flex-wrap: wrap;
		justify-content: flex-end;
		align-items: baseline;
		gap: var(--av-space-md);
		margin: 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
	}

	.in-use {
		color: var(--av-colour-ink);
	}

	/*
	 * A real underlined link. DESIGN.md §11 — this audience is the core case, and
	 * a colour-only link on a light surface is the first thing to disappear for
	 * them. The tap target is padded out to something a thumb can find on a bus.
	 */
	.other {
		color: var(--av-colour-ink-dim);
		text-decoration: underline;
		text-underline-offset: 0.2em;
		padding-block: var(--av-space-xs);
	}

	.other:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 2px;
	}
</style>
