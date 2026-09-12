<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	/**
	 * The read-only web vault. design/Reader.dc.html is the artboard.
	 *
	 * TECH.md §4 — "iPhone recipients in v1 get the read-only web vault.
	 * Adequate, not good." It exists until the iOS target arrives at Stage 2.
	 *
	 * ── THE THREE RULES THIS SCREEN EXISTS TO KEEP ──
	 *
	 * 1. ONE MESSAGE AT A TIME, NEVER A SCROLLING WALL. DESIGN.md §8.3 — "a wall
	 *    of praise reads as noise and invites dismissal" — and §13 rules out a
	 *    feed outright. So the vault holds one card, and the only way to another
	 *    one is to ask for it. There is no list view and no "see all".
	 *
	 * 2. NO SEARCH. TECH.md §6.2 decides this explicitly for v1: the web vault
	 *    has no local corpus, and the alternative — decrypting the whole vault
	 *    into the browser tab — changes what the privacy policy has to say. Do
	 *    not recover it later with a blind index or deterministic encryption
	 *    either; both leak frequency, and these messages are short and
	 *    emotionally templated.
	 *
	 * 3. NOTHING IS COUNTED. No "12 messages", no position indicator, no numeral
	 *    anywhere (DESIGN.md §13). Where you are in the vault is shown the same
	 *    way it is in the reveal: as the edge of a stack of cards.
	 *
	 * Motion here is deliberately the QUIET one. DESIGN.md §6: "No celebratory
	 * motion outside the reveal. Ever." The vault runs on the `none` ceremony
	 * intensity, which is the plain card-advance spring with no held pause, no
	 * haptic and no sound. Re-reading is not a ceremony; the ceremony happens
	 * once.
	 */
	import { untrack } from 'svelte';
	import { Spring } from 'svelte/motion';
	import { planForIntensity, prefersReducedMotion } from '$lib/motion';
	import CardStack from './CardStack.svelte';
	import StackEdges from './StackEdges.svelte';
	
	import type { VaultPayload } from './types';

	interface Props {
		payload: VaultPayload;
	}

	let { payload }: Props = $props();

	let plan = $derived(
		planForIntensity('none', { reducedMotion: prefersReducedMotion.current })
	);

	let index = $state(0);
	let position = new Spring(0, { stiffness: 1, damping: 1 });

	/* The spring's parameters are tokens, so they follow the plan rather than
	   being set once at construction. */
	$effect(() => {
		position.stiffness = plan.entry.stiffness;
		position.damping = plan.entry.damping;
	});

	/*
	 * `untrack` on the write: `Spring.set` touches the spring's own reactive
	 * state, and tracking that here would make this effect re-run on every
	 * animation frame for as long as the spring is moving.
	 */
	$effect(() => {
		const target = index;
		untrack(() => void position.set(target));
	});

	let current = $derived(payload.messages[index] ?? null);
	let hasPrevious = $derived(index > 0);
	let hasNext = $derived(index < payload.messages.length - 1);

	function go(delta: number): void {
		const next = index + delta;
		if (next < 0 || next >= payload.messages.length) return;
		index = next;
	}

	function onKeydown(event: KeyboardEvent): void {
		if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
			event.preventDefault();
			go(1);
		} else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
			event.preventDefault();
			go(-1);
		}
	}

	let swipeFrom: { x: number; y: number } | null = null;
	const SWIPE_THRESHOLD_PX = 40;

	function onPointerDown(event: PointerEvent): void {
		swipeFrom = { x: event.clientX, y: event.clientY };
	}

	function onPointerUp(event: PointerEvent): void {
		const from = swipeFrom;
		swipeFrom = null;
		if (!from) return;
		const dx = event.clientX - from.x;
		if (Math.abs(dx) < SWIPE_THRESHOLD_PX) return;
		go(dx < 0 ? 1 : -1);
	}
</script>

<svelte:window onkeydown={onKeydown} />

<div class="screen">
	<header class="header">
		<p class="eyebrow">{current ? current.authorName : payload.recipientName}</p>
	</header>

	<!-- One card. Every other message is `aria-hidden` inside the stack. -->
	<div
		class="stage"
		role="group"
		aria-label={m.vault_reader_label()}
		aria-live="polite"
		onpointerdown={onPointerDown}
		onpointerup={onPointerUp}
		onpointercancel={() => (swipeFrom = null)}
	>
		{#if payload.messages.length > 0}
			<CardStack
				messages={payload.messages}
				position={plan.crossFade ? index : position.current}
				{index}
				crossFade={plan.crossFade}
			/>
		{/if}
	</div>

	<footer class="footer">
		<div class="controls">
			<button
				class="step"
				type="button"
				onclick={() => go(-1)}
				disabled={!hasPrevious}
				aria-label={m.vault_previous()}
			>
				<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M15 5l-7 7 7 7" /></svg>
			</button>

			<StackEdges count={payload.messages.length} {index} />

			<button
				class="step"
				type="button"
				onclick={() => go(1)}
				disabled={!hasNext}
				aria-label={m.vault_next()}
			>
				<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 5l7 7-7 7" /></svg>
			</button>
		</div>

		<p class="intro">{m.vault_intro()}</p>
	</footer>
</div>

<style>
	.screen {
		display: flex;
		flex-direction: column;
		min-height: 100svh;
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
		overflow: hidden;
	}

	.header {
		padding: var(--av-layout-screen-padding-top) var(--av-layout-screen-padding-x) 0;
		text-align: center;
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

	.stage {
		flex: 1 1 auto;
		display: flex;
		justify-content: center;
		align-items: center;
		padding: var(--av-space-xl) var(--av-layout-card-gutter-x);
		min-height: 0;
	}

	.footer {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: var(--av-space-xl);
		padding: 0 var(--av-layout-screen-padding-x) var(--av-layout-screen-padding-bottom);
	}

	.controls {
		display: flex;
		align-items: center;
		gap: var(--av-space-lg);
	}

	.step {
		display: flex;
		align-items: center;
		justify-content: center;
		/* Comfortably tappable for a contributor audience that skews old (§11). */
		min-width: 48px;
		min-height: 48px;
		background: none;
		border: 0;
		padding: 0;
		cursor: pointer;
		color: var(--av-colour-ink-muted);
	}

	.step:disabled {
		color: var(--av-colour-edge);
		cursor: default;
	}

	.step svg {
		width: 22px;
		height: 22px;
		fill: none;
		stroke: currentColor;
		stroke-width: 1.5;
		stroke-linecap: round;
		stroke-linejoin: round;
	}

	.intro {
		margin: 0;
		max-width: var(--av-measure-prose);
		text-align: center;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
