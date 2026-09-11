<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';

	interface Props {
		name: string;
		/** Returned once by `submit_contribution`, never stored anywhere but here. */
		receiptSecret: string;
	}

	let { name, receiptSecret }: Props = $props();
</script>

<!--
	The end of the flow, and the only place in it that asks the contributor for
	anything.

	STRATEGY.md §4: "At the end, and only at the end: 'Someone could be
	collecting these for you too.' → their own empty vault." Putting it any
	earlier turns a favour for a friend into a funnel, and this product cannot
	afford to read as one — §13's last line is that a single dark pattern makes
	the whole claim a lie.

	So it is one sentence and one link, below the confirmation, with nothing
	urgent about it. No count of who else has written (DESIGN.md §13, and it
	would leak the guest list). No share sheet. No "invite three friends".
-->
<section class="sent">
	<h1>{m.contribute_sent_heading({ name })}</h1>
	<p class="body">{m.contribute_sent_body({ name })}</p>
	<!--
		"Ananya does not know yet" — HERE AND NOWHERE ELSE ON THE FLOW. Surprise is
		the default (FEATURES.md §3.1) and this is the one sentence that says so to
		the contributor, which matters because the obvious worry on the way out is
		"have I just spoiled something". Above the anchors it would have done the
		opposite job: the first thing a person reads should be who they are writing
		for, not a secret they are now responsible for keeping.
	-->
	<p class="body">{m.contribute_sent_surprise({ name })}</p>

	<hr />

	<p class="offer">{m.contribute_own_vault_offer()}</p>
	<a class="cta" href="/">{m.contribute_own_vault_cta()}</a>

	{#if receiptSecret}
		<!--
			FEATURES.md §3.1, the tenth correction: `author_revocable` was a
			decorative flag until it had a mechanism, because a contributor has no
			account and no way back in. This link IS the mechanism. It is shown
			once, here, and it is the contributor's copy of the receipt — nothing
			else in the product can reach the message they just wrote.
		-->
		<p class="undo">
			<span>{m.contribute_undo_offer()}</span>
			<a href="/c/undo/{receiptSecret}" rel="nofollow">{m.contribute_undo_cta()}</a>
		</p>
		<p class="undo-note">{m.contribute_undo_note()}</p>
	{/if}
</section>

<style>
	.sent {
		display: block;
	}

	h1 {
		margin: 0;
		font-family: var(--av-type-title-family);
		font-size: var(--av-type-title-size);
		line-height: var(--av-type-title-line-height);
		font-weight: var(--av-type-title-weight);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	.body {
		margin: var(--av-space-md) 0 0;
		max-inline-size: var(--av-measure-prose);
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink-muted);
		text-wrap: pretty;
	}

	hr {
		margin-block: var(--av-space-xxl);
		border: 0;
		border-block-start: 1px solid var(--av-colour-edge-subtle);
	}

	.offer {
		margin: 0;
		max-inline-size: var(--av-measure-prose);
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	/*
	 * Outlined, not filled. The filled ink button on this surface belongs to
	 * "send this to Ananya"; the offer of a vault of one's own must not compete
	 * with the thing the contributor actually came to do.
	 */
	.cta {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		margin-block-start: var(--av-space-md);
		min-block-size: var(--av-layout-control-height);
		padding-inline: var(--av-space-xl);
		border: 1px solid var(--av-colour-ink);
		border-radius: var(--av-radius-pill);
		background: transparent;
		color: var(--av-colour-ink);
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		text-decoration: none;
		text-wrap: pretty;
	}

	.cta:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 3px;
	}

	.undo {
		margin: var(--av-space-xxl) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}

	.undo a {
		color: var(--av-colour-accent-emphasis);
		text-underline-offset: 0.2em;
	}

	.undo-note {
		margin: var(--av-space-xs) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}
</style>
