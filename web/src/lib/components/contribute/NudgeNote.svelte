<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import type { NudgeId } from './nudge';

	interface Props {
		nudge: NudgeId;
		ondismiss: () => void;
	}

	let { nudge, ondismiss }: Props = $props();

	const question = $derived(nudge === 'one_time' ? m.nudge_one_time() : m.nudge_more_detail());
</script>

<!--
	THE NUDGE. PROMPTS.md §4.

	Read the markup for what it does NOT contain: no dialog, no modal, no focus
	trap, no `aria-invalid`, no `alert`, no styling that borrows from an error,
	and — most importantly — nothing anywhere in this component that can reach
	the submit button. It is a question printed under a box. The contributor can
	answer it, dismiss it, or ignore it and press send, and all three are fine.

	`role="status"` with `aria-live="polite"` rather than `role="alert"`: it
	waits for a pause in speech instead of interrupting. Someone who has just
	typed a sentence about their father's funeral should not be barked at.

	It appears once and never repeats (§4), which is enforced by the caller
	pinning it into the draft — so it does not come back after a reload either.
-->
<aside class="nudge" role="status" aria-live="polite">
	<p class="question">{question}</p>
	<button type="button" class="dismiss" onclick={ondismiss}>{m.nudge_dismiss()}</button>
</aside>

<style>
	.nudge {
		display: flex;
		flex-wrap: wrap;
		align-items: baseline;
		gap: var(--av-space-base) var(--av-space-md);
		margin-block-start: var(--av-space-base);
		padding: var(--av-space-md) var(--av-layout-row-padding-x);
		border: 1px dashed var(--av-colour-edge);
		border-radius: var(--av-radius-row);
		background: transparent;
	}

	.question {
		margin: 0;
		flex: 1 1 18ch;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-muted);
		text-wrap: pretty;
	}

	/*
	 * Dismiss is a plain text button, quieter than the row it sits in. Making it
	 * look like a real button would give the nudge the weight of a decision, and
	 * it is not one.
	 */
	.dismiss {
		flex: 0 0 auto;
		min-block-size: 2.75em;
		padding: 0 var(--av-space-sm);
		border: 0;
		background: none;
		color: var(--av-colour-ink-dim);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		text-decoration: underline;
		text-underline-offset: 0.2em;
		cursor: pointer;
	}

	.dismiss:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 2px;
		border-radius: var(--av-radius-mark);
	}
</style>
