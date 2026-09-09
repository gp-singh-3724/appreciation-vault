<script lang="ts">
	/**
	 * /v/[vaultToken] — the read-only web vault for iPhone recipients (TECH.md §4).
	 *
	 * One message at a time (DESIGN.md §8.3), no search (TECH.md §6.2), no feed
	 * and no counters (DESIGN.md §13). The reader itself is
	 * `$lib/components/reveal/VaultReader.svelte`.
	 */
	import VaultReader from '$lib/components/reveal/VaultReader.svelte';
	import { m } from '$lib/paraglide/messages.js';
	import type { PageData } from './$types';

	let { data }: { data: PageData } = $props();
</script>

<svelte:head>
	<!-- Never the recipient's name: a tab title is visible over a shoulder. -->
	<title>{m.vault_heading()}</title>
</svelte:head>

<VaultReader payload={data.payload} />
