<script lang="ts">
	/**
	 * The end of the ceremony. design/Main.dc.html:
	 *   "These are yours now."
	 *   "They will be here whenever you want them."
	 *
	 * DESIGN.md §7 — "the stack settles into the vault at the end: the gift
	 * becoming the thing you keep." The stack has just done that; this is the
	 * sentence that names it.
	 *
	 * NOTHING IS COUNTED HERE, and nothing is sold either. No "you received N
	 * messages", no share prompt, no re-engagement hook (DESIGN.md §13). Two
	 * links, both phrased as somewhere to go, never as something to do:
	 *
	 *   - the reader's own web vault, under a vault token;
	 *   - the claim, `/o/account/claim?token=…`, which is how these messages
	 *     reach the Android app at all. The web reveal is the iPhone mitigation
	 *     (TECH.md §4); the app is the product, and a recipient who has never
	 *     signed in has no other way to bring the vault into it. The reveal
	 *     link they are holding is their proof of possession — see the header
	 *     of `supabase/migrations/0010_*.sql` for what that does and does not
	 *     protect against.
	 */
	import { t } from './copy';

	interface Props {
		/** Where the vault lives, if this reader has a link to one. */
		vaultPath?: string | null;
		/** Where the vault becomes theirs on an account, if this reveal can be claimed. */
		claimPath?: string | null;
	}

	let { vaultPath = null, claimPath = null }: Props = $props();
</script>

<div class="settled">
	<p class="title">{t('reveal_settled_title')}</p>
	<p class="body">{t('reveal_settled_body')}</p>
	{#if claimPath}
		<a class="vault" href={claimPath}>{t('reveal_settled_keep')}</a>
	{/if}
	{#if vaultPath}
		<a class="vault quiet" href={vaultPath}>{t('reveal_settled_vault')}</a>
	{/if}
</div>

<style>
	.settled {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: var(--av-space-xl);
		text-align: center;
		animation: arrive var(--av-duration-ceremony-settle) ease-out both;
	}

	.title {
		margin: 0;
		font-family: var(--av-type-title-family);
		font-size: var(--av-type-title-size);
		line-height: var(--av-type-title-line-height);
		font-weight: var(--av-type-title-weight);
		color: var(--av-colour-ink);
	}

	.body {
		margin: 0;
		max-width: var(--av-measure-prose);
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-dim);
	}

	.vault {
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		line-height: var(--av-type-ui-large-line-height);
		color: var(--av-colour-accent);
		text-decoration: none;
		border-bottom: 1px solid var(--av-colour-accent-edge);
		padding-bottom: var(--av-space-xxs);
	}

	.vault:hover,
	.vault:focus-visible {
		color: var(--av-colour-accent-emphasis);
	}

	/* The second way out sits below the first, in ink rather than accent. */
	.vault.quiet {
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-dim);
		border-bottom-color: var(--av-colour-edge);
	}

	.vault.quiet:hover,
	.vault.quiet:focus-visible {
		color: var(--av-colour-ink);
	}

	@keyframes arrive {
		from {
			opacity: 0;
		}
		to {
			opacity: 1;
		}
	}

	/*
	 * The reduced variant is still an occasion: the closing words cross-fade in
	 * over the authored cross-fade duration rather than appearing instantly.
	 * app.css flattens every animation under Reduce Motion with `!important`;
	 * this more specific rule puts back exactly the fade and nothing else.
	 */
	@media (prefers-reduced-motion: reduce) {
		div.settled {
			animation-duration: var(--av-reduced-cross-fade) !important;
		}
	}
</style>
