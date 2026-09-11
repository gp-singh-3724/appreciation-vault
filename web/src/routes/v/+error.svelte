<script lang="ts">
	/**
	 * A vault link that does not resolve.
	 *
	 * The twin of `r/+error.svelte`, and deliberately identical to it: expired,
	 * revoked, mistyped, or never real all land here and all say the same thing,
	 * because a page that distinguished them would be an oracle for guessing
	 * tokens (TECH.md §6).
	 *
	 * Without this file `error(404, 'link_not_valid')` in `v/[vaultToken]/
	 * +page.server.ts` falls through to SvelteKit's built-in error component,
	 * which shows a bare "404" and the raw message key in unstyled UA type. The
	 * tone matters more than usual here: someone may have come back to re-read
	 * the thing this product exists for. So: no error code, no warning colour,
	 * no red anything, no "oops". One sentence, in the same room as everything
	 * else.
	 */
	import { page } from '$app/state';
	import { m } from '$lib/paraglide/messages.js';
	import { t } from '$lib/components/reveal/copy';

	// 503 is "not right now" and 429 is "too many opens"; everything else is
	// "not valid", identically. See r/+error.svelte.
	const line = $derived(
		page.status === 503
			? t('link_not_right_now')
			: page.status === 429
				? t('link_too_many')
				: m.link_not_valid()
	);
</script>

<svelte:head>
	<title>{m.app_name()}</title>
</svelte:head>

<div class="screen">
	<p class="line">{line}</p>
</div>

<style>
	.screen {
		display: flex;
		align-items: center;
		justify-content: center;
		min-height: 100svh;
		padding: var(--av-layout-screen-padding-top) var(--av-layout-screen-padding-x);
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
	}

	.line {
		margin: 0;
		max-width: var(--av-measure-prose);
		text-align: center;
		text-wrap: pretty;
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink-muted);
	}
</style>
