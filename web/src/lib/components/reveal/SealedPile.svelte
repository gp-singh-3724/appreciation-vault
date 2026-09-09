<script lang="ts">
	/**
	 * The pile, before anything is opened.
	 *
	 * design/Main.dc.html renders three cards, offset and slightly rotated, the
	 * two underneath dimmed. They are empty on purpose: nothing is readable
	 * before the reader opens it, and there is no illustration, no stock imagery
	 * and no decorative gradient standing in for one (DESIGN.md §1, §13). What
	 * is on screen is a stack of cards and a sentence.
	 *
	 * A `min-height` is the one place in this feature where a size is set: the
	 * silhouettes hold no content, so there is nothing here that could clip at
	 * 200% text scaling (DESIGN.md §11 governs content-sized surfaces, and this
	 * is not one).
	 *
	 * It breathes. One very slow, very small opacity drift on the top card while
	 * the reader decides whether to open it — under a percent of scale, no
	 * translation, and it stops the moment the seal breaks. DESIGN.md §6 forbids
	 * celebratory motion outside the reveal; this IS the reveal, and it is the
	 * held pause made visible. It is suppressed entirely under Reduce Motion.
	 */
	import { gatheredTransform, transformStyle, VISIBLE_STACK_DEPTH } from '$lib/motion';

	interface Props {
		/** How many cards deep the pile looks. Capped: it is a pile, not a tally. */
		depth?: number;
		/** Set while the held pause is running, after the seal is broken. */
		holding?: boolean;
		/**
		 * The held pause itself, in ms, straight off the ceremony plan. The breath
		 * lasts exactly as long as the pause does, so the two cannot drift apart.
		 */
		breathMs?: number;
	}

	let { depth = VISIBLE_STACK_DEPTH, holding = false, breathMs = 0 }: Props = $props();

	let cards = $derived(
		Array.from({ length: Math.min(Math.max(depth, 1), VISIBLE_STACK_DEPTH) }, (_, i) => i)
	);

	let breathing = $derived(holding && breathMs > 0);
</script>

<!--
	Stack levels are POSITIVE, and that is not a detail. Nothing between here and
	the root element creates a stacking context, so a negative z-index would put
	the lower two cards at a negative stack level of the ROOT — painted before the
	backgrounds of ordinary block descendants, and therefore underneath the
	opaque `background: var(--av-colour-ground)` on `.screen` in Reveal.svelte.
	The pile would render as one card. `VISIBLE_STACK_DEPTH - cardDepth` gives
	3 / 2 / 1: top card in front, deepest behind, all of them on screen.
-->
<div class="pile" class:breathing style="--av-pile-breath: {Math.max(breathMs, 1)}ms" aria-hidden="true">
	{#each cards as cardDepth (cardDepth)}
		<div
			class="silhouette"
			class:top={cardDepth === 0}
			style={transformStyle(gatheredTransform(cardDepth), VISIBLE_STACK_DEPTH - cardDepth)}
		></div>
	{/each}
</div>

<style>
	.pile {
		display: grid;
		width: var(--av-layout-card-width);
		max-width: 100%;
	}

	.silhouette {
		grid-area: 1 / 1 / 2 / 2;
		/* Nothing is inside these, so a minimum is a shape, not a content box. */
		min-height: calc(var(--av-space-xxxl) * 5);
		background: var(--av-colour-surface);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-card);
		box-shadow: var(--av-shadow-card);
		transform-origin: 50% 15%;
		transition: opacity var(--av-duration-ceremony-settle) linear;
	}

	/*
	 * The held pause, made visible. Anticipation is most of the ceremony
	 * (DESIGN.md §7), so the pile does one slow breath rather than nothing at
	 * all — no translation, nothing bouncy.
	 */
	.breathing .silhouette.top {
		animation: breathe var(--av-pile-breath) ease-in-out infinite alternate;
	}

	@keyframes breathe {
		from {
			opacity: 1;
		}
		to {
			opacity: 0.82;
		}
	}

	/* A full ceremony is genuinely harmful with a vestibular disorder (§6). */
	@media (prefers-reduced-motion: reduce) {
		.breathing .silhouette.top {
			animation: none;
		}
	}
</style>
