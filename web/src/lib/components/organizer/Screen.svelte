<script lang="ts">
	/**
	 * The organizer screen shell.
	 *
	 * DESIGN.md §1.2 sets the bar: "Anything that draws attention to the
	 * container subtracts from the product." The organizer surface is admin, so
	 * it gets the same restraint — an eyebrow, a title, a line of prose, and the
	 * work. No chrome, no dashboard.
	 *
	 * DESIGN.md §11: content-sized from the first commit. Nothing here has a
	 * fixed height, and the padding comes from layout tokens so 200% text
	 * scaling grows the box instead of clipping it.
	 */
	import type { Snippet } from 'svelte';

	interface Props {
		eyebrow?: string;
		title: string;
		lede?: string;
		/** A quiet way back. Rendered as a link, never as a chevron with no label. */
		back?: { href: string; label: string };
		children: Snippet;
	}

	let { eyebrow, title, lede, back, children }: Props = $props();
</script>

<div class="screen">
	{#if back}
		<a class="back" href={back.href}>{back.label}</a>
	{/if}

	<header>
		{#if eyebrow}<p class="eyebrow">{eyebrow}</p>{/if}
		<h1>{title}</h1>
		{#if lede}<p class="lede">{lede}</p>{/if}
	</header>

	{@render children()}
</div>

<style>
	.screen {
		max-width: 34rem;
		margin: 0 auto;
		padding: var(--av-layout-screen-padding-top) var(--av-layout-screen-padding-x)
			var(--av-layout-screen-padding-bottom);
		display: flex;
		flex-direction: column;
		gap: var(--av-space-xl);
	}

	.back {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-decoration: none;
	}

	.back:hover,
	.back:focus-visible {
		color: var(--av-colour-ink-muted);
	}

	header {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-base);
	}

	.eyebrow {
		margin: 0;
		font-family: var(--av-type-eyebrow-family);
		font-size: var(--av-type-eyebrow-size);
		line-height: var(--av-type-eyebrow-line-height);
		font-weight: var(--av-type-eyebrow-weight);
		letter-spacing: var(--av-type-eyebrow-tracking);
		text-transform: uppercase;
		color: var(--av-colour-ink-dim);
	}

	h1 {
		margin: 0;
		font-family: var(--av-type-title-family);
		font-size: 1.5rem;
		line-height: var(--av-type-title-line-height);
		font-weight: var(--av-type-title-weight);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	.lede {
		margin: 0;
		max-width: var(--av-measure-prose);
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink-muted);
		text-wrap: pretty;
	}
</style>
