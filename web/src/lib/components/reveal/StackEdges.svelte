<script lang="ts">
	/**
	 * The stack, seen side-on.
	 *
	 * DESIGN.md §7 — "Progress is a physical stack, not a progress bar. You can
	 * see how much is left because you can see the cards." These marks are the
	 * EDGES of those cards: one per card, the ones already read standing a
	 * little taller and warmer, the ones still to come lying low.
	 *
	 * THIS IS NOT A PROGRESS BAR AND NOT A COUNTER, and the difference is not
	 * cosmetic — DESIGN.md §13 is a constitution and it forbids both. So:
	 *   - there is no track, no fill and no percentage;
	 *   - there is no number on this screen anywhere. The artboard
	 *     (design/Main.dc.html) carries a "1 of 6" line under these marks and it
	 *     is deliberately NOT implemented: "a number turns love into a score";
	 *   - past a dozen the marks become a window rather than a tally, so the
	 *     stack still reads as a stack and never as a count to get through.
	 *
	 * It is `aria-hidden`: to a screen reader a row of ticks is noise. The
	 * reading state carries its own text alternative.
	 */
	interface Props {
		count: number;
		/** Index of the card being read; -1 before the seal is broken. */
		index: number;
	}

	let { count, index }: Props = $props();

	/**
	 * Beyond this the row would stop reading as the edge of a pile and start
	 * reading as a bar to fill. A window of the stack around where the reader
	 * is standing keeps the physical metaphor and reveals no total.
	 */
	const MAX_EDGES = 12;

	let windowed = $derived(count > MAX_EDGES);

	let start = $derived(
		windowed
			? Math.min(Math.max(0, index - Math.floor(MAX_EDGES / 2)), count - MAX_EDGES)
			: 0
	);

	let edges = $derived(
		Array.from({ length: Math.min(count, MAX_EDGES) }, (_, offset) => {
			const card = start + offset;
			return { card, read: card <= index };
		})
	);
</script>

<div class="edges" class:windowed aria-hidden="true">
	{#each edges as edge (edge.card)}
		<span class="edge" class:read={edge.read}></span>
	{/each}
</div>

<style>
	.edges {
		display: flex;
		gap: var(--av-layout-mark-gap);
		align-items: flex-end;
		/* Content-sized like everything else; the tallest mark sets the height. */
		min-height: var(--av-space-md);
	}

	/* The pile continues past what is drawn, so its ends dissolve. */
	.windowed {
		-webkit-mask-image: linear-gradient(
			to right,
			transparent 0,
			#000 var(--av-space-lg),
			#000 calc(100% - var(--av-space-lg)),
			transparent 100%
		);
		mask-image: linear-gradient(
			to right,
			transparent 0,
			#000 var(--av-space-lg),
			#000 calc(100% - var(--av-space-lg)),
			transparent 100%
		);
	}

	.edge {
		width: var(--av-layout-mark-width);
		height: var(--av-space-base);
		border-radius: var(--av-radius-mark);
		background: var(--av-colour-mark-idle);
		transition:
			height var(--av-duration-card-advance) var(--av-ease-card-advance),
			background-color var(--av-duration-card-advance) var(--av-ease-card-advance);
	}

	.edge.read {
		height: var(--av-space-md);
		/* The accent appears essentially only during the ceremony (DESIGN.md §5). */
		background: var(--av-colour-accent);
	}
</style>
