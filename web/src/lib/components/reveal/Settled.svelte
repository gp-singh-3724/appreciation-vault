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
	 * NOTHING IS COUNTED HERE, and nothing is offered either. No "you received N
	 * messages", no share prompt, no next step, no re-engagement hook
	 * (DESIGN.md §13). The only link is into the reader's own vault, and it is
	 * phrased as somewhere to go, never as something to do.
	 */
	import { t } from './copy';

	interface Props {
		/** Where the vault lives, if this reader has a link to one. */
		vaultPath?: string | null;
	}

	let { vaultPath = null }: Props = $props();
</script>

<div class="settled">
	<p class="title">{t('reveal_settled_title')}</p>
	<p class="body">{t('reveal_settled_body')}</p>
	{#if vaultPath}
		<a class="vault" href={vaultPath}>{t('reveal_settled_vault')}</a>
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
