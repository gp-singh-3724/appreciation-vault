<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import { messageScript } from '$lib/script';
	/**
	 * One contributed message, as the organizer reviews it.
	 *
	 * FEATURES.md §4.6: "A 'write anything to this person' link is an abuse
	 * vector. This is not optional work." The organizer reads every message
	 * before it reaches the recipient, and approves or rejects it. That is the
	 * whole of the v1 safety story, so this card has to make reading easy and
	 * rejecting unambiguous.
	 *
	 * Three things the design does on purpose:
	 *
	 *  - The message is set in the serif at message size, on the card, the same
	 *    way the recipient will eventually read it. Reviewing it in a dense
	 *    admin table would be reviewing a different object.
	 *  - The two fields stay separate, labelled with THIS anchor's own labels
	 *    (PROMPTS.md §2 — "What happened" is wrong for a remembered sentence).
	 *  - Reject is a plain word, not a red destructive button. There is no red
	 *    anywhere in this palette and DESIGN.md §13 rules out alarm colours on
	 *    a surface that touches grief.
	 *
	 * DESIGN.md §4.1 — a message written in Devanagari is set in the Devanagari
	 * face at its own size and leading. Falling back to the Latin serif
	 * mid-message "destroys the entire tactile illusion in the one place it
	 * matters".
	 */
	import { enhance } from '$app/forms';
	import Card from './Card.svelte';
	import { promptFieldLabels, promptTitle } from './prompt-labels';
	import { formatInstantIn } from './words';
	import { isUndecided } from './moderation';

	interface Props {
		message: {
			id: string;
			authorName: string | null;
			promptId: string;
			createdAt: string;
			whatHappened: string;
			whyItMattered: string;
			bodyLang: string;
			moderationState: 'pending' | 'approved' | 'rejected' | 'auto_held';
		};
		recipientName: string;
		recipientTimezone: string;
		/** False once the collection has revealed — the organizer's job is over then. */
		decidable: boolean;
	}

	let { message, recipientName, recipientTimezone, decidable }: Props = $props();

	const labels = $derived(promptFieldLabels(message.promptId, recipientName));
	const script = $derived(messageScript(message.bodyLang));

	const standing = $derived(
		message.moderationState === 'approved'
			? `${recipientName} will see this.`
			: message.moderationState === 'rejected'
				? `${recipientName} will not see this.`
				: 'Not decided yet.'
	);
</script>

<Card>
	<p class="anchor">{promptTitle(message.promptId, recipientName)}</p>

	<div
		class="body"
		class:indic={script === 'indic'}
		class:gurmukhi={script === 'gurmukhi'}
		class:tamil={script === 'tamil'}
	>
		<p class="label">{labels.whatHappened}</p>
		<p class="text">{message.whatHappened}</p>

		{#if message.whyItMattered.trim()}
			<p class="label">{labels.whyItMattered}</p>
			<p class="text">{message.whyItMattered}</p>
		{/if}
	</div>

	<p class="attr">
		{#if message.authorName}
			{message.authorName}
		{:else}
			<!--
				Not "Anonymous". The contributor gave a name; the database is not
				currently disclosing it to the organizer (see the note on
				listMessages in the organizer data layer). Saying so is honest;
				printing "Anonymous" would be a claim about the message.
			-->
			Their name is not shown to you
		{/if}
		<span class="when">{formatInstantIn(message.createdAt, recipientTimezone)}</span>
	</p>

	{#if decidable}
		<form method="POST" action="?/moderate" use:enhance class="decide">
			<input type="hidden" name="itemId" value={message.id} />
			<button
				class="decision keep"
				type="submit"
				name="decision"
				value="approved"
				aria-pressed={message.moderationState === 'approved'}
			>
				{message.moderationState === 'approved' ? 'Keeping this' : 'Keep this'}
			</button>
			<button
				class="decision drop"
				type="submit"
				name="decision"
				value="rejected"
				aria-pressed={message.moderationState === 'rejected'}
			>
				{message.moderationState === 'rejected' ? 'Not sending this' : 'Do not send this'}
			</button>
			<!-- Nothing to undo on a card nobody has ruled on — `auto_held` included. -->
			{#if !isUndecided(message.moderationState)}
				<button class="decision undo" type="submit" name="decision" value="pending">
					{m.organizer_card_undecide()}				</button>
			{/if}
		</form>
	{:else}
		<p class="standing">{standing}</p>
	{/if}
</Card>

<style>
	.anchor {
		margin: 0;
		font-family: var(--av-type-eyebrow-family);
		font-size: var(--av-type-eyebrow-size);
		line-height: var(--av-type-eyebrow-line-height);
		font-weight: var(--av-type-eyebrow-weight);
		letter-spacing: var(--av-type-eyebrow-tracking);
		text-transform: uppercase;
		color: var(--av-colour-ink-dim);
	}

	.body {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-xs);
		max-width: var(--av-measure-message);
	}

	.label {
		margin: var(--av-space-md) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}

	.label:first-child {
		margin-top: 0;
	}

	.text {
		margin: 0;
		font-family: var(--av-type-message-family);
		font-size: var(--av-type-message-size);
		line-height: var(--av-type-message-line-height);
		font-weight: var(--av-type-message-weight);
		color: var(--av-colour-ink);
		text-wrap: pretty;
		white-space: pre-wrap;
	}

	.indic .text {
		font-family: var(--av-type-message-indic-family);
		font-size: var(--av-type-message-indic-size);
		line-height: var(--av-type-message-indic-line-height);
	}

	.gurmukhi .text {
		font-family: var(--av-type-message-gurmukhi-family);
		font-size: var(--av-type-message-gurmukhi-size);
		line-height: var(--av-type-message-gurmukhi-line-height);
	}

	/* Tamil below ~1.53 clips — see the note in reveal/MessageCard.svelte. */
	.tamil .text {
		font-family: var(--av-type-message-tamil-family);
		font-size: var(--av-type-message-tamil-size);
		line-height: var(--av-type-message-tamil-line-height);
	}

	.attr {
		margin: 0;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-muted);
		display: flex;
		flex-wrap: wrap;
		gap: var(--av-space-base);
	}

	.when {
		color: var(--av-colour-ink-dim);
	}

	.decide {
		display: flex;
		flex-wrap: wrap;
		gap: var(--av-space-md);
		margin: 0;
		padding-top: var(--av-space-base);
		border-top: 1px solid var(--av-colour-edge-subtle);
	}

	.decision {
		background: none;
		cursor: pointer;
		padding: var(--av-space-base) var(--av-space-lg);
		border-radius: var(--av-radius-pill);
		border: 1px solid var(--av-colour-edge);
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		color: var(--av-colour-ink-muted);
		transition:
			background-color var(--av-duration-micro-tap) var(--av-ease-micro-tap),
			border-color var(--av-duration-micro-tap) var(--av-ease-micro-tap),
			color var(--av-duration-micro-tap) var(--av-ease-micro-tap);
	}

	.decision:hover,
	.decision:focus-visible {
		border-color: var(--av-colour-accent-edge);
		color: var(--av-colour-ink);
	}

	.keep[aria-pressed='true'] {
		background: var(--av-colour-ink);
		border-color: var(--av-colour-ink);
		color: var(--av-colour-ground);
	}

	/*
	 * Rejection is marked by the edge going quiet, not by an alarm colour. There
	 * is no red in this palette and there is not going to be one.
	 */
	.drop[aria-pressed='true'] {
		border-color: var(--av-colour-edge-subtle);
		color: var(--av-colour-ink-dim);
		text-decoration: line-through;
	}

	.undo {
		border-color: transparent;
		color: var(--av-colour-ink-dim);
	}

	.standing {
		margin: 0;
		padding-top: var(--av-space-base);
		border-top: 1px solid var(--av-colour-edge-subtle);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-dim);
	}
</style>
