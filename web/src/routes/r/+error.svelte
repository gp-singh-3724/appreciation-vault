<script lang="ts">
	/**
	 * A reveal link that does not resolve, or cannot be opened right now.
	 *
	 * Two sentences, chosen by status and nothing else:
	 *
	 *   404  Expired, revoked, mistyped, or never real — they all land here and
	 *        they all say the same thing, because a page that distinguished them
	 *        would be an oracle for guessing tokens (TECH.md §6).
	 *   503  A real link the server could not render completely. Told apart from
	 *        404 on purpose: someone told "not valid" on their birthday has no
	 *        reason to try again in five minutes, and nothing has been lost.
	 *   429  Too many opens from one address. Same room, same tone.
	 *
	 * The tone matters more than usual. Someone may have arrived here on their
	 * birthday expecting the thing this product exists for. So: no error code, no
	 * warning colour, no red anything, no "oops". One sentence, in the same room
	 * as everything else.
	 */
	import { page } from '$app/state';
	import { m } from '$lib/paraglide/messages.js';
	import { t } from '$lib/components/reveal/copy';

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
