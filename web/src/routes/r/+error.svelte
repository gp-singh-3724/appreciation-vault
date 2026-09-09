<script lang="ts">
	/**
	 * A reveal link that does not resolve.
	 *
	 * Expired, revoked, mistyped, or never real — they all land here and they all
	 * say the same thing, because a page that distinguished them would be an
	 * oracle for guessing tokens (TECH.md §6).
	 *
	 * The tone matters more than usual. Someone may have arrived here on their
	 * birthday expecting the thing this product exists for. So: no error code, no
	 * warning colour, no red anything, no "oops". One sentence, in the same room
	 * as everything else.
	 */
	import { m } from '$lib/paraglide/messages.js';
</script>

<svelte:head>
	<title>{m.app_name()}</title>
</svelte:head>

<div class="screen">
	<p class="line">{m.link_not_valid()}</p>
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
