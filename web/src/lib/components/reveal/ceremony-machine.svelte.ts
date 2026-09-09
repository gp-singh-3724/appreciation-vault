/**
 * The reveal, as a state machine. No markup, so the choreography can be reasoned
 * about (and later tested) without a DOM.
 *
 * DESIGN.md §7, in order:
 *
 *   sealed    the stack, closed. Who wrote, in words. Nothing has moved.
 *   holding   THE HELD PAUSE. "Anticipation is most of the ceremony." Nothing
 *             happens here on purpose, and it is the longest single beat.
 *   reading   cards arrive and settle with weight, ONE AT A TIME, ADVANCED BY
 *             THE READER. Never on a timer — the reader sets the pace.
 *   gathering the stack settles into the vault: the gift becoming the thing you
 *             keep. The one movement the reader does not drive.
 *   settled   "These are yours now."
 *
 * Every timing, spring and haptic comes from the `CeremonyPlan`, which comes
 * from the tokens (DESIGN.md §7.1). Nothing in this file knows what a birthday
 * is, so the Stage 2 "hard time" occasion needs no change here.
 */

import { Spring } from 'svelte/motion';
import { playSettle, softImpact, type CeremonyPlan } from '$lib/motion';

export type RevealPhase = 'sealed' | 'holding' | 'reading' | 'gathering' | 'settled';

export interface RevealOptions {
	readonly count: number;
	readonly plan: CeremonyPlan;
	/** Fires the first time the seal is broken, so the server can record it. */
	readonly onOpened?: () => void;
	/** Fires once the stack has settled into the vault. */
	readonly onSettled?: () => void;
}

export class RevealCeremony {
	readonly count: number;

	#plan: CeremonyPlan;
	#onOpened: (() => void) | undefined;
	#onSettled: (() => void) | undefined;

	/**
	 * The fractional position of the stack. One spring drives every card, which
	 * is what makes the stack move together like paper rather than like a
	 * carousel of independent screens (DESIGN.md §6).
	 *
	 * Its parameters are swapped between the entry and settle springs as the
	 * ceremony moves on; both are over-damped, so nothing ever overshoots.
	 */
	#position: Spring<number>;

	/** 0 → 1 as the stack gathers back into a pile at the end. */
	#gather: Spring<number>;

	phase = $state<RevealPhase>('sealed');

	/** Index of the card being read. -1 until the seal is broken. */
	index = $state(-1);

	/**
	 * True while the per-card beat is still running. It gates the pace so the
	 * ceremony cannot be mashed through — it never delays the response to a tap,
	 * because a tap that appears to do nothing reads as a broken screen.
	 */
	settling = $state(false);

	#timers = new Set<ReturnType<typeof setTimeout>>();
	#sequence = 0;

	constructor(options: RevealOptions) {
		this.count = Math.max(0, Math.trunc(options.count));
		this.#plan = options.plan;
		this.#onOpened = options.onOpened;
		this.#onSettled = options.onSettled;

		this.#position = new Spring(-1, {
			stiffness: options.plan.entry.stiffness,
			damping: options.plan.entry.damping
		});
		this.#gather = new Spring(0, {
			stiffness: options.plan.settle.stiffness,
			damping: options.plan.settle.damping
		});
	}

	get plan(): CeremonyPlan {
		return this.#plan;
	}

	/**
	 * Where the stack is. Under Reduce Motion the spring is not used at all: the
	 * position is the index, and the cross-fade happens in CSS.
	 */
	get position(): number {
		return this.#plan.crossFade ? this.index : this.#position.current;
	}

	get gather(): number {
		return this.#plan.crossFade ? (this.phase === 'settled' ? 1 : 0) : this.#gather.current;
	}

	get canAdvance(): boolean {
		return this.phase === 'reading' && !this.settling;
	}

	get isLast(): boolean {
		return this.index >= this.count - 1;
	}

	/** Breaks the seal. The held pause starts here, and nothing else happens yet. */
	open(): void {
		if (this.phase !== 'sealed') return;
		this.#onOpened?.();

		if (this.count === 0) {
			// Nothing to read is still an occasion, not an error page.
			this.phase = 'settled';
			this.#onSettled?.();
			return;
		}

		this.phase = 'holding';
		this.#after(this.#plan.heldPauseMs, () => {
			this.phase = 'reading';
			this.index = 0;
			this.#moveTo(0);
		});
	}

	/** The reader asking for the next card. The only way the reveal moves forward. */
	advance(): void {
		if (!this.canAdvance) return;

		if (this.isLast) {
			this.#beginGathering();
			return;
		}

		this.index += 1;
		this.#moveTo(this.index);
	}

	/** Clears every pending beat. Call from the component's teardown. */
	destroy(): void {
		for (const timer of this.#timers) clearTimeout(timer);
		this.#timers.clear();
	}

	#moveTo(target: number): void {
		this.settling = true;
		const sequence = ++this.#sequence;

		/*
		 * The beat is measured from the reader's own tap, NOT from the moment the
		 * spring finishes. The ceremony springs take about 680ms to come fully to
		 * rest, and gating on that would leave a reader tapping at a card that is
		 * visibly already in place — which reads as a broken screen, not as
		 * ceremony. The pause is the pacing; the spring is the weight.
		 */
		this.#after(this.#plan.perCardPauseMs, () => {
			if (sequence === this.#sequence) this.settling = false;
		});

		const settled = () => {
			if (sequence !== this.#sequence) return;
			// DESIGN.md §7 — haptics on each settle. Sound only if opted in.
			softImpact(this.#plan.haptic);
			playSettle();
		};

		if (this.#plan.crossFade) {
			/*
			 * Reduce Motion. The card does not travel; it cross-fades in place,
			 * and the beat between cards is preserved so the reveal still has a
			 * rhythm (DESIGN.md §6 — "a cross-fade with held timing").
			 */
			this.#after(this.#plan.crossFadeMs, settled);
			return;
		}

		void this.#position.set(target).then(settled);
	}

	#beginGathering(): void {
		this.phase = 'gathering';
		this.settling = true;
		this.#sequence += 1;

		const finish = () => {
			this.phase = 'settled';
			this.settling = false;
			softImpact(this.#plan.haptic);
			this.#onSettled?.();
		};

		if (this.#plan.crossFade) {
			this.#after(Math.max(this.#plan.crossFadeMs, 1), finish);
			return;
		}

		// The stack settles into the vault on the heavier settle spring.
		this.#position.stiffness = this.#plan.settle.stiffness;
		this.#position.damping = this.#plan.settle.damping;
		void this.#gather.set(1).then(finish);
	}

	#after(ms: number, run: () => void): void {
		if (ms <= 0) {
			run();
			return;
		}
		const timer = setTimeout(() => {
			this.#timers.delete(timer);
			run();
		}, ms);
		this.#timers.add(timer);
	}
}
