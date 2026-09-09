<script lang="ts">
	/**
	 * The pile of cards, positioned by the choreography.
	 *
	 * LAYOUT NOTE, AND IT IS LOAD-BEARING. The cards are stacked with CSS grid —
	 * every card in the same grid cell — rather than with `position: absolute`.
	 * That is what lets the stack be content-sized (DESIGN.md §11): the container
	 * takes the height of the tallest message, so a long message, a Devanagari
	 * message with its taller line boxes, and a reader at 200% text scaling all
	 * grow the stack instead of overflowing a fixed box. An absolutely-positioned
	 * stack needs a height, and a height is exactly what §11 says never to fix.
	 *
	 * Two rendering paths, both from `$lib/motion`:
	 *   - the full choreography, driven by one spring holding a fractional
	 *     position, so the whole stack moves together like paper;
	 *   - the reduced variant, where nothing moves at all and the pile behind is
	 *     drawn as motionless silhouettes so progress is still visible.
	 */
	import MessageCard from './MessageCard.svelte';
	import type { RevealMessage } from './types';
	import { stackTransforms, transformStyle, VISIBLE_STACK_DEPTH, gatheredTransform } from '$lib/motion';

	interface Props {
		messages: readonly RevealMessage[];
		/** Fractional position of the stack, from the spring. */
		position: number;
		/** 0 → 1 as the stack gathers into the vault at the end. */
		gather?: number;
		/** Index of the card being read. */
		index: number;
		crossFade?: boolean;
		/** Fades the whole pile out once it has settled. */
		faded?: boolean;
	}

	let { messages, position, gather = 0, index, crossFade = false, faded = false }: Props = $props();

	let transforms = $derived(stackTransforms(messages.length, position, { gather, crossFade }));

	/**
	 * The stack settling INTO the vault, not merely closing: as the cards gather
	 * back into a pile the whole pile also sinks and draws back a little, which
	 * is what makes it read as being put somewhere rather than tidied away
	 * (DESIGN.md §7 — "the gift becoming the thing you keep").
	 *
	 * Nothing here runs in the reduced variant; that one does not move at all.
	 */
	let settleStyle = $derived(
		crossFade || gather <= 0
			? ''
			: `transform: translate3d(0, calc(var(--av-layout-stack-offset-y) * ${(gather * 3).toFixed(3)}), 0) scale(${(1 - 0.05 * gather).toFixed(4)})`
	);

	/**
	 * The silhouettes behind the top card in the reduced variant. They never
	 * move; they only stop being there when the pile runs out.
	 *
	 * Emitted DEEPEST FIRST, because they all share one stack level (see
	 * `GHOST_STACK_LEVEL`) and DOM order is then what paints them back to front.
	 */
	let ghostDepths = $derived(
		crossFade
			? Array.from(
					{ length: Math.min(VISIBLE_STACK_DEPTH - 1, Math.max(0, messages.length - 1 - index)) },
					(_, i) => i + 1
				).reverse()
			: []
	);

	/**
	 * Zero, never negative. Nothing between this stack and the root element
	 * creates a stacking context, so a negative z-index here would put the
	 * silhouettes at a negative stack level of the ROOT — painted before the
	 * backgrounds of ordinary block descendants, and so hidden underneath the
	 * opaque `background: var(--av-colour-ground)` on `.screen` in Reveal.svelte.
	 * That would leave the reduced variant a single card fading in a void, which
	 * is the "disabled feature" DESIGN.md §6 rules out. Zero sits below every
	 * card slot, whose lowest level is 1 (`messages.length - i`).
	 */
	const GHOST_STACK_LEVEL = 0;
</script>

<div class="stack" class:faded style={settleStyle}>
	{#each ghostDepths as depth (depth)}
		{@const ghost = gatheredTransform(depth)}
		<div class="ghost" style={transformStyle(ghost, GHOST_STACK_LEVEL)} aria-hidden="true"></div>
	{/each}

	<!--
		Every card stays mounted. A card removed the moment its opacity hits zero
		cannot cross-fade, and the reduced variant is a cross-fade; a card
		mounted only when it becomes visible would also pop rather than rise.
		Cards that are not being read are `aria-hidden`, so a screen reader is
		only ever offered the one message the reader is on.
	-->
	{#each messages as message, i (message.id)}
		{@const transform = transforms[i]}
		{#if transform}
			<div class="slot" style={transformStyle(transform, messages.length - i)}>
				<MessageCard {message} current={i === index} presentational={i !== index} />
			</div>
		{/if}
	{/each}
</div>

<style>
	.stack {
		display: grid;
		width: var(--av-layout-card-width);
		max-width: 100%;
		/* A departing card lifts above the stack; do not clip it here. */
		overflow: visible;
		transition: opacity var(--av-duration-ceremony-settle) linear;
		transform-origin: 50% 20%;
	}

	.faded {
		opacity: 0;
	}

	.slot,
	.ghost {
		/* Every card occupies the same cell, so the tallest one sizes the stack. */
		grid-area: 1 / 1 / 2 / 2;
		align-self: start;
		transform-origin: 50% 15%;
	}

	.ghost {
		/*
		 * Stretched to the reading card's own height, so the pile is sized by
		 * content like everything else and only its bottom edge shows.
		 */
		align-self: stretch;
		background: var(--av-colour-surface);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-card);
		box-shadow: var(--av-shadow-card);
	}

	/*
	 * DESIGN.md §6 — the reduced variant is "a cross-fade with held timing, not a
	 * disabled feature", and this is the one place in the app that needs the
	 * blanket `transition-duration: 0.01ms !important` in app.css lifted. Both
	 * declarations are `!important`, so the more specific selector below wins.
	 * Only opacity is allowed back; nothing here moves.
	 */
	@media (prefers-reduced-motion: reduce) {
		.stack > .slot,
		.stack > .ghost {
			transition:
				opacity var(--av-reduced-cross-fade) linear !important;
		}

		.stack {
			transition: opacity var(--av-reduced-cross-fade) linear !important;
		}
	}
</style>
