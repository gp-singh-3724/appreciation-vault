<script lang="ts">
	/**
	 * /r/[token] — the reveal.
	 *
	 * This file is thin on purpose: the ceremony lives in
	 * `$lib/components/reveal`, so the same choreography can be reached from
	 * anywhere without dragging a route with it.
	 */
	import { page } from '$app/state';
	import Reveal from '$lib/components/reveal/Reveal.svelte';
	import type { RevealPayload } from '$lib/components/reveal/types';
	import { t } from '$lib/components/reveal/copy';
	import { m } from '$lib/paraglide/messages.js';
	import type { PageData } from './$types';

	let { data }: { data: PageData } = $props();

	/**
	 * "The ceremony happens once" (`shared/design/ceremony.json` →
	 * `occasions.revisit`). The server cannot tell us whether this reader has
	 * already been through it — opening the link is not a state transition the
	 * server is allowed to record here (see `+page.server.ts`) — so the fact
	 * that the ceremony has been seen is remembered on the device.
	 *
	 * The token is NOT the storage key. It is a secret in the URL, and copying
	 * it into `localStorage` would widen its exposure for no benefit; a small
	 * non-cryptographic digest is enough to tell one link from another, which is
	 * all this needs to do.
	 */
	const SEEN_PREFIX = 'av_reveal_seen:';

	function digest(value: string): string {
		// FNV-1a, 32-bit. Not a security primitive and not used as one.
		let hash = 0x811c9dc5;
		for (let i = 0; i < value.length; i += 1) {
			hash ^= value.charCodeAt(i);
			hash = Math.imul(hash, 0x01000193) >>> 0;
		}
		return hash.toString(36);
	}

	function seenKey(): string {
		return SEEN_PREFIX + digest(page.params.token ?? '');
	}

	let seenBefore = $state(false);

	$effect(() => {
		try {
			seenBefore = window.localStorage.getItem(seenKey()) === '1';
		} catch {
			// Private mode, or storage blocked. Running the full ceremony again is
			// the kinder failure.
			seenBefore = false;
		}
	});

	function rememberOpened(): void {
		try {
			window.localStorage.setItem(seenKey(), '1');
		} catch {
			/* Not remembering is survivable. */
		}
	}

	let payload = $derived<RevealPayload>({
		...data.payload,
		alreadyOpened: data.payload.alreadyOpened || seenBefore
	});

	/**
	 * "Keep these in the app." The same secret that opened this page is the
	 * recipient's proof of possession for claiming the vault onto an account
	 * (`/o/account/claim`, 0010). It goes across as a query parameter, under
	 * /o's own no-store / no-referrer headers, and the claim page never renders
	 * it back into HTML — its form posts to the URL it is already in. Not
	 * offered once the recipient has bound an account: the link still opens
	 * the reveal, but can no longer move the vault.
	 */
	const claimPath = $derived(
		payload.claimable
			? `/o/account/claim?token=${encodeURIComponent(page.params.token ?? '')}`
			: null
	);
</script>

<svelte:head>
	<!--
		Deliberately not "Ananya · 14 March". A tab title and a history entry are
		visible over a shoulder and in a screen share; the recipient's name and
		occasion do not belong in either (TECH.md §6, and DESIGN.md §1.2 — the
		container should never draw attention to itself).
	-->
	<title>{m.app_name()}</title>
</svelte:head>

<Reveal {payload} onOpened={rememberOpened} {claimPath} />

<noscript>
	<!--
		The ceremony is choreography, so without scripting there is no ceremony.
		Say so plainly rather than showing a stack that cannot be opened.
	-->
	<p class="noscript">{t('reveal_noscript')}</p>
</noscript>

<style>
	.noscript {
		padding: var(--av-layout-screen-padding-top) var(--av-layout-screen-padding-x);
		font-family: var(--av-type-prose-family);
		font-size: var(--av-type-prose-size);
		line-height: var(--av-type-prose-line-height);
		color: var(--av-colour-ink-muted);
	}
</style>
