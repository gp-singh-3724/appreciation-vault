<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';

	interface Props {
		/**
		 * `closed` — the link itself is finished. `down` — we are.
		 *
		 * The distinction matters more than it looks. Collapsing an outage into
		 * "this link is no longer open" tells a contributor, wrongly, that there
		 * is nothing to come back for, and they close the tab and the message is
		 * gone. It leaks nothing: a 500 does not depend on whether the token was
		 * real, so it is not an oracle the way distinguishing revoked from
		 * expired would be.
		 */
		reason: 'closed' | 'down';
	}

	let { reason }: Props = $props();
</script>

<!--
	What a dead link looks like.

	`app.resolve_link` raises ONE indistinguishable error for "no such link",
	"revoked", "expired" and "already full" — deliberately, so the endpoint is
	not an oracle for guessing tokens (TECH.md §6). That secrecy requirement is
	usually where a product ends up showing a stranger a 404 with a stack trace,
	and this is the one screen where the person on the other side did nothing
	wrong: they tapped a link a friend sent them.

	So: same surface, same warmth, one sentence about what to do next, and no
	detail about which of the four reasons it was.
-->
<section class="closed">
	{#if reason === 'down'}
		<h1>{m.contribute_unavailable_heading()}</h1>
		<p>{m.contribute_unavailable_body()}</p>
	{:else}
		<h1>{m.contribute_link_invalid_heading()}</h1>
		<p>{m.contribute_link_invalid_body()}</p>
	{/if}
</section>

<style>
	h1 {
		margin: 0;
		font-family: var(--av-type-title-family);
		font-size: var(--av-type-title-size);
		line-height: var(--av-type-title-line-height);
		font-weight: var(--av-type-title-weight);
		color: var(--av-colour-ink);
		text-wrap: pretty;
	}

	p {
		margin: var(--av-space-md) 0 0;
		max-inline-size: var(--av-measure-prose);
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink-muted);
		text-wrap: pretty;
	}
</style>
