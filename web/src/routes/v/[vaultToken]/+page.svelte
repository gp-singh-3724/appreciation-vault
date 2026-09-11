<script lang="ts">
	/**
	 * /v/[vaultToken] — the read-only web vault for iPhone recipients (TECH.md §4).
	 *
	 * One message at a time (DESIGN.md §8.3), no search (TECH.md §6.2), no feed
	 * and no counters (DESIGN.md §13). The reader itself is
	 * `$lib/components/reveal/VaultReader.svelte`.
	 *
	 * ── WHY "WHO TO CALL" IS ON THIS PAGE ──
	 *
	 * This is the only vault an iPhone recipient has, and `IDEA.md` §6.1 is
	 * explicit about who opens a vault and when: someone at their genuine worst,
	 * looking for evidence they are valued. Android answers that with a crisis
	 * screen one tap from the moment-of-need screen. Until there is an iOS app,
	 * this page is where the same answer has to live — beneath the card, on the
	 * ground under the messages, never over them and never as a banner.
	 *
	 * It is on the reader and nowhere else on the web: not on `/c` (the
	 * contributor is not the person at risk) and not on the reveal ceremony,
	 * which DESIGN.md §7 owns as choreography and which already offers "Open
	 * your vault" in one tap. The reader is also the revisit surface — the
	 * ceremony happens once, and every return to the messages arrives here — so
	 * one mounting covers both readings.
	 */
	import VaultReader from '$lib/components/reveal/VaultReader.svelte';
	import CrisisResources from '$lib/safety/CrisisResources.svelte';
	import { m } from '$lib/paraglide/messages.js';
	import type { PageData } from './$types';

	let { data }: { data: PageData } = $props();
</script>

<svelte:head>
	<!-- Never the recipient's name: a tab title is visible over a shoulder. -->
	<title>{m.vault_heading()}</title>
</svelte:head>

<VaultReader payload={data.payload} />

<CrisisResources />
