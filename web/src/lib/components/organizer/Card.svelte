<script lang="ts">
	/**
	 * The one material (DESIGN.md §3): a card, separated from the ground by a
	 * defined edge and a tight shadow rather than by contrast. No texture, no
	 * second metaphor.
	 *
	 * `sunken` is the row idiom from the artboards — the same object, set into
	 * the ground rather than lifted off it, for lists of things.
	 */
	import type { Snippet } from 'svelte';

	interface Props {
		sunken?: boolean;
		children: Snippet;
	}

	let { sunken = false, children }: Props = $props();
</script>

<div class="card" class:sunken>
	{@render children()}
</div>

<style>
	.card {
		background: var(--av-colour-surface);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-card);
		box-shadow: var(--av-shadow-card);
		padding: var(--av-layout-card-padding-top) var(--av-layout-card-padding-x)
			var(--av-layout-card-padding-bottom);
		/* DESIGN.md §11 — content-sized. Never a height. */
		display: flex;
		flex-direction: column;
		gap: var(--av-space-md);
	}

	.sunken {
		background: var(--av-colour-surface-sunken);
		border-color: var(--av-colour-edge-subtle);
		border-radius: var(--av-radius-row);
		box-shadow: var(--av-shadow-none);
		padding: var(--av-layout-row-padding-y) var(--av-layout-row-padding-x);
		gap: var(--av-space-base);
	}
</style>
