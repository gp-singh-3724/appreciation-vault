<script lang="ts">
	/**
	 * The share link, and the two things that actually happen to it: it gets
	 * copied, and it gets pasted into WhatsApp.
	 *
	 * TECH.md §6 — the link carries an opaque secret in the path, never a JWT,
	 * and only its hash is stored. So:
	 *
	 *   - the full URL is shown as selectable text, because the copy button is a
	 *     convenience and a clipboard API that quietly fails (insecure context,
	 *     permissions, an older browser) must not be the only way out;
	 *   - it is never fetched, never put in a query string, and never logged.
	 *     `<meta name="referrer" content="no-referrer">` in app.html and the
	 *     no-store headers on this route are the rest of that story.
	 *
	 * WhatsApp gets a first-class affordance because that is where it goes.
	 */
	import Button from './Button.svelte';
	import { whatsappHref } from './words';

	interface Props {
		url: string;
		recipientName: string;
		/** Overrides the default invitation for the nudge case. */
		shareHref?: string;
		shareLabel?: string;
	}

	let { url, recipientName, shareHref, shareLabel = 'Send it on WhatsApp' }: Props = $props();

	let copied = $state(false);
	let copyFailed = $state(false);
	let timer: ReturnType<typeof setTimeout> | undefined;

	async function copy() {
		try {
			await navigator.clipboard.writeText(url);
			copied = true;
			copyFailed = false;
		} catch {
			copied = false;
			copyFailed = true;
		}
		clearTimeout(timer);
		timer = setTimeout(() => {
			copied = false;
		}, 4000);
	}
</script>

<div class="share">
	<p class="url">{url}</p>

	<div class="actions">
		<Button variant="quiet" href={shareHref ?? whatsappHref(recipientName, url)} external>
			{shareLabel}
		</Button>
		<button class="copy" type="button" onclick={copy}>
			{copied ? 'Copied' : 'Copy the link'}
		</button>
	</div>

	<!--
		aria-live so the confirmation reaches a screen reader; it is a status,
		not an alert, so it never interrupts.
	-->
	<p class="status" aria-live="polite">
		{#if copyFailed}
			Your browser would not let the page copy it. Select the link above and copy it yourself.
		{/if}
	</p>
</div>

<style>
	.share {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-md);
	}

	.url {
		margin: 0;
		padding: var(--av-space-md) var(--av-space-lg);
		border-radius: var(--av-radius-input);
		border: 1px solid var(--av-colour-edge);
		background: var(--av-colour-ground);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: 1.5;
		color: var(--av-colour-ink-muted);
		/* A long opaque token has no spaces to break on. */
		overflow-wrap: anywhere;
		user-select: all;
	}

	.actions {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: var(--av-space-md);
	}

	.copy {
		background: none;
		border: none;
		padding: var(--av-space-sm) 0;
		cursor: pointer;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		color: var(--av-colour-ink-dim);
		transition: color var(--av-duration-micro-tap) var(--av-ease-micro-tap);
	}

	.copy:hover,
	.copy:focus-visible {
		color: var(--av-colour-ink-muted);
	}

	.status:empty {
		display: none;
	}

	.status {
		margin: 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
