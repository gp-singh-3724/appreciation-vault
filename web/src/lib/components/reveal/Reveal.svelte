<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	/**
	 * The reveal ceremony. design/Main.dc.html is the visual and motion spec;
	 * DESIGN.md §7 is the written one.
	 *
	 * "The one place expressive design is correct. Built from choreography, since
	 * there is no imagery." Everything on this screen is type, one card material
	 * and motion. There is no illustration, no stock image, no gradient standing
	 * in for a photograph and no texture bitmap anywhere in the feature.
	 *
	 * ── WHAT THIS SCREEN DELIBERATELY DOES NOT HAVE ──
	 * The artboard carries a `"1 of 6"` line beneath the stack marks. It is not
	 * implemented, and that is the single deviation from the artboard in this
	 * component. DESIGN.md §13 is a constitution: "No counters, streaks or
	 * badges. A number turns love into a score, and the moment someone reads
	 * their vault as a score the premise is dead." The sealed line says who
	 * wrote in WORDS ("and three others"), which is a sentence, not a score.
	 * There is also no share prompt, no next step, no badge and no red dot.
	 *
	 * ── PARAMETERISED, NOT HARDCODED ──
	 * Nothing here knows what a birthday is. The occasion resolves to a ceremony
	 * intensity through the tokens (DESIGN.md §7.1), and Stage 2's "someone
	 * going through a hard time" already resolves to `gentle` with no change in
	 * this file. `prefers-reduced-motion` resolves into the same plan object, so
	 * the reduced variant cannot be forgotten in one branch.
	 */
	import { untrack } from 'svelte';
	import { planForOccasion, prefersReducedMotion, playSettle, setSoundEnabled, soundEnabled } from '$lib/motion';
	// `./ceremony-machine.svelte` and not `./reveal.svelte`: a module named
	// `reveal.svelte.ts` would resolve to this component on a case-insensitive
	// filesystem, which is a failure that only shows up on someone else's macOS.
	import { RevealCeremony } from './ceremony-machine.svelte';
	import CardStack from './CardStack.svelte';
	import SealedPile from './SealedPile.svelte';
	import Settled from './Settled.svelte';
	import StackEdges from './StackEdges.svelte';
	import { sealedLine, soundLabel } from './copy';
	import type { RevealPayload } from './types';

	interface Props {
		payload: RevealPayload;
		/** Called once, when the reader breaks the seal. */
		onOpened?: () => void;
		/** `/o/account/claim?token=…` — the route decides; this only passes it on. */
		claimPath?: string | null;
	}

	let { payload, onOpened, claimPath = null }: Props = $props();

	let reduced = $derived(prefersReducedMotion.current);
	let ceremony = $state<RevealCeremony | null>(null);
	let soundOn = $state(false);
	let advanceButton = $state<HTMLButtonElement | null>(null);
	let settledHeading = $state<HTMLDivElement | null>(null);

	/*
	 * The plan is built on the client, because the occasion → intensity mapping
	 * is a CSS custom property (DESIGN.md §7.1) and only the browser can read
	 * it. On the server this component renders the sealed state, which has not
	 * moved yet — so there is nothing to resolve and nothing to flash.
	 *
	 * Rebuilt if Reduce Motion changes, but only while the reveal is still
	 * sealed: restarting a ceremony half way through would be worse than
	 * finishing it under the plan it began with.
	 */
	$effect(() => {
		const isReduced = reduced;
		const existing = untrack(() => ceremony);
		if (existing && existing.phase !== 'sealed') return;

		existing?.destroy();
		ceremony = new RevealCeremony({
			count: payload.messages.length,
			plan: planForOccasion(payload.occasion, {
				reducedMotion: isReduced,
				revisit: payload.alreadyOpened
			}),
			onOpened
		});
	});

	$effect(() => {
		soundOn = soundEnabled();
	});

	$effect(() => {
		return () => untrack(() => ceremony)?.destroy();
	});

	let phase = $derived(ceremony?.phase ?? 'sealed');
	let index = $derived(ceremony?.index ?? -1);
	let plan = $derived(ceremony?.plan ?? null);
	let showsPile = $derived(phase === 'sealed' || phase === 'holding');
	/*
	 * The stack stays mounted through `settled` and dissolves, rather than
	 * disappearing the instant the gather finishes. The gift becoming the thing
	 * you keep (DESIGN.md §7) is one continuous movement, not a cut.
	 */
	let showsStack = $derived(phase === 'reading' || phase === 'gathering' || phase === 'settled');

	/*
	 * Focus follows the ceremony, so a keyboard or screen-reader user is never
	 * stranded on a control that has just been removed from the page.
	 */
	$effect(() => {
		if (phase === 'reading') advanceButton?.focus({ preventScroll: true });
		else if (phase === 'settled') settledHeading?.focus({ preventScroll: true });
	});

	function toggleSound(): void {
		soundOn = !soundOn;
		setSoundEnabled(soundOn);
		// Turning it on is itself the gesture that unlocks audio, and hearing the
		// tone once is the only way to judge whether it is wanted in this room.
		if (soundOn) playSettle();
	}

	function onKeydown(event: KeyboardEvent): void {
		if (phase !== 'reading') return;
		// Space and Enter already reach the advance button when it has focus;
		// duplicating them here would advance twice.
		if (event.key === 'ArrowRight' || event.key === 'ArrowDown' || event.key === 'PageDown') {
			event.preventDefault();
			ceremony?.advance();
		}
	}

	/* A swipe is how a phone reader will reach for the next card. */
	let swipeFrom: { x: number; y: number } | null = null;
	let swipeHandled = false;
	const SWIPE_THRESHOLD_PX = 40;

	function onPointerDown(event: PointerEvent): void {
		// Cleared HERE, not only in the click handler. A touch browser suppresses
		// the synthetic click once the pointer travels past its own slop (~8-16px),
		// which any gesture over SWIPE_THRESHOLD_PX always does — so on a phone the
		// click that was meant to clear this flag never arrives. Left set, the tap
		// straight after a swipe would be swallowed and the screen would read as
		// broken. A fresh gesture starts unhandled, whatever the last one did.
		swipeHandled = false;
		swipeFrom = { x: event.clientX, y: event.clientY };
	}

	function onPointerUp(event: PointerEvent): void {
		const from = swipeFrom;
		swipeFrom = null;
		if (!from || phase !== 'reading') return;
		const dx = event.clientX - from.x;
		const dy = event.clientY - from.y;
		// Up, or leftward: both mean "away with this one, show me the next".
		if (-dy > SWIPE_THRESHOLD_PX || -dx > SWIPE_THRESHOLD_PX) {
			swipeHandled = true;
			ceremony?.advance();
		}
	}

	/**
	 * A mouse swipe on the overlay IS followed by a click, and at `none`
	 * intensity there is no per-card beat to swallow the second one — so the
	 * reveal would skip a card. The swipe consumes that click. Touch sends no
	 * click after a drag, so the flag is also cleared on the next `pointerdown`
	 * above; this handler is only the mouse half.
	 */
	function onAdvanceClick(): void {
		if (swipeHandled) {
			swipeHandled = false;
			return;
		}
		ceremony?.advance();
	}
</script>

<svelte:window onkeydown={onKeydown} />

<div class="screen">
	<header class="header">
		<p class="eyebrow">
			{payload.recipientName}{#if payload.occasionDateLabel}<span class="dot"> · </span
				>{payload.occasionDateLabel}{/if}
		</p>
	</header>

	<!--
		The stage is the live region: every card except the one being read is
		`aria-hidden`, so what a screen reader is offered here is exactly the one
		message the reader is on — never a wall (DESIGN.md §8.3).
	-->
	<div class="stage" aria-live="polite">
		{#if showsPile}
			<SealedPile
				depth={payload.messages.length}
				holding={phase === 'holding'}
				breathMs={plan?.heldPauseMs ?? 0}
			/>
		{:else if showsStack && ceremony}
			<CardStack
				messages={payload.messages}
				position={ceremony.position}
				gather={ceremony.gather}
				{index}
				crossFade={plan?.crossFade ?? false}
				faded={phase === 'settled'}
			/>
		{/if}

		{#if phase === 'reading'}
			<!--
				The advance affordance, outside the object: DESIGN.md §3 forbids
				affordance chrome on the card itself. It covers the stage and is
				invisible, so a tap anywhere moves the reveal on — which is what
				design/Main.dc.html does — while assistive technology and a
				keyboard still get a real, labelled button.
			-->
			<!--
				The swipe lives on this button rather than on the stage: a swipe is a
				second way to reach the same action, so it belongs on the thing that
				already has the role, the label and the keyboard behaviour.
			-->
			<button
				class="advance"
				type="button"
				bind:this={advanceButton}
				onclick={onAdvanceClick}
				onpointerdown={onPointerDown}
				onpointerup={onPointerUp}
				onpointercancel={() => (swipeFrom = null)}
			>
				<span class="visually-hidden">{m.reveal_advance()}</span>
			</button>
		{/if}
	</div>

	<footer class="footer">
		{#if phase === 'sealed'}
			<p class="sealed-line">
				{sealedLine(payload.namedContributors, payload.otherContributorCount)}
			</p>
			<button class="open" type="button" onclick={() => ceremony?.open()}>
				{m.reveal_open()}
			</button>
			{#if plan?.soundOffered}
				<!-- Off by default, always. A reveal may be opened on a train (§7). -->
				<button class="sound" type="button" aria-pressed={soundOn} onclick={toggleSound}>
					{soundLabel(soundOn)}
				</button>
			{/if}
		{:else if phase === 'reading' || phase === 'gathering'}
			<!-- Progress is the physical stack, seen side-on. Never a bar, never a count. -->
			<StackEdges count={payload.messages.length} {index} />
		{:else if phase === 'settled'}
			<div class="settled-focus" bind:this={settledHeading} tabindex="-1">
				<Settled vaultPath={payload.vaultPath} {claimPath} />
			</div>
		{/if}
	</footer>
</div>

<style>
	.screen {
		display: flex;
		flex-direction: column;
		min-height: 100svh;
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
		/* A departing card lifts past the header; the screen is what clips it. */
		overflow: hidden;
	}

	.header {
		padding: var(--av-layout-screen-padding-top) var(--av-layout-screen-padding-x) 0;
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

	/* Svelte trims the whitespace inside the span, so the gap is padding. */
	.dot {
		padding: 0 var(--av-space-xs);
	}

	.stage {
		position: relative;
		flex: 1 1 auto;
		display: flex;
		justify-content: center;
		align-items: flex-start;
		padding: var(--av-space-xl) var(--av-layout-card-gutter-x) 0;
		/* Nothing here sets a height: the tallest card sizes the stack. */
		min-height: 0;
	}

	.advance {
		position: absolute;
		inset: 0;
		width: 100%;
		background: transparent;
		border: 0;
		padding: 0;
		margin: 0;
		cursor: pointer;
		color: inherit;
		/* Above the cards, so a tap anywhere on the stage advances the reveal. */
		z-index: 1000;
	}

	/*
	 * Never `disabled` while the per-card beat runs: disabling it would drop
	 * keyboard focus onto the body mid-ceremony. `RevealCeremony.advance()`
	 * already refuses to move early, so an eager tap is simply ignored.
	 */

	.footer {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: var(--av-space-xl);
		padding: var(--av-space-xl) var(--av-layout-screen-padding-x)
			var(--av-layout-screen-padding-bottom);
	}

	.sealed-line {
		margin: 0;
		max-width: var(--av-measure-prose);
		text-align: center;
		text-wrap: pretty;
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink-muted);
	}

	.open {
		min-height: var(--av-layout-control-height);
		padding: 0 var(--av-space-xxl);
		border-radius: var(--av-radius-pill);
		border: 1px solid var(--av-colour-accent-edge);
		background: transparent;
		/* The accent appears essentially only during the ceremony (DESIGN.md §5). */
		color: var(--av-colour-accent);
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		line-height: var(--av-type-ui-large-line-height);
		cursor: pointer;
		transition:
			color var(--av-duration-micro-tap) var(--av-ease-micro-tap),
			border-color var(--av-duration-micro-tap) var(--av-ease-micro-tap);
	}

	.open:hover,
	.open:focus-visible {
		color: var(--av-colour-accent-emphasis);
		border-color: var(--av-colour-accent);
	}

	.sound {
		background: none;
		border: 0;
		padding: var(--av-space-xs) var(--av-space-base);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		cursor: pointer;
	}

	.sound:hover,
	.sound:focus-visible {
		color: var(--av-colour-ink-muted);
	}

	.settled-focus:focus {
		outline: none;
	}

	.visually-hidden {
		position: absolute;
		width: 1px;
		height: 1px;
		padding: 0;
		margin: -1px;
		overflow: hidden;
		clip-path: inset(50%);
		white-space: nowrap;
		border: 0;
	}
</style>
