<script lang="ts">
	/**
	 * A sentence of plain prose. Used for everything this surface has to say
	 * about state — DESIGN.md §13 forbids counters and badges, so status here is
	 * a sentence or it is nothing.
	 *
	 * There is no `variant="error"` and no alarm colour, on purpose. Nothing an
	 * organizer can do on this surface warrants a red panel, and this product
	 * touches grief often enough that alarm styling has to be unavailable rather
	 * than merely unused.
	 */
	import type { Snippet } from 'svelte';

	interface Props {
		tone?: 'body' | 'quiet' | 'marked';
		children: Snippet;
	}

	let { tone = 'body', children }: Props = $props();
</script>

<p class={tone}>{@render children()}</p>

<style>
	p {
		margin: 0;
		max-width: var(--av-measure-prose);
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	.quiet {
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-dim);
	}

	/* Something the organizer should notice, said in the accent rather than shouted. */
	.marked {
		padding-left: var(--av-space-md);
		border-left: 2px solid var(--av-colour-accent-edge);
		color: var(--av-colour-ink-muted);
	}
</style>
