<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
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
	 *   - the reader's own web vault, under a vault token. FIRST, AND IN THE
	 *     ACCENT;
	 *   - the claim, `/o/account/claim?token=…`, which is how these messages
	 *     reach the Android app at all. The web reveal is the iPhone mitigation
	 *     (TECH.md §4); the app is the product, and a recipient who has never
	 *     signed in has no other way to bring the vault into it. The reveal
	 *     link they are holding is their proof of possession — see the header
	 *     of `supabase/migrations/0010_*.sql` for what that does and does not
	 *     protect against. SECOND, AND QUIET.
	 *
	 * ── WHY THAT ORDER, WHICH IS THE REVERSE OF WHAT IT WAS ──
	 *
	 * `AuthCopy.kt`'s first rule is "never imply the vault is behind the
	 * account": the messages open, read and export with no account at all, and
	 * the screen that suggests otherwise is the screen that makes someone believe
	 * they have lost a dead parent's words. Putting "Keep these in the app" in
	 * the accent, first, with the account-free vault as the afterthought beneath
	 * it, broke that rule by hierarchy while obeying it word for word — and the
	 * ordering was wrong for the iPhone recipient twice over, since for her the
	 * second link is the only one that opens anything today.
	 *
	 * So: where these already are, then what an account would add. Both still
	 * render; only the weight moved.
	 */
	

	interface Props {
		/** Where the vault lives, if this reader has a link to one. */
		vaultPath?: string | null;
		/** Where the vault becomes theirs on an account, if this reveal can be claimed. */
		claimPath?: string | null;
	}

	let { vaultPath = null, claimPath = null }: Props = $props();
</script>

<div class="settled">
	<p class="title">{m.reveal_settled_title()}</p>
	<p class="body">{m.reveal_settled_body()}</p>
	{#if vaultPath}
		<a class="vault" href={vaultPath}>{m.reveal_settled_vault()}</a>
	{/if}
	{#if claimPath}
		<a class="vault quiet" href={claimPath}>{m.reveal_settled_keep()}</a>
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
