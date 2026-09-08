<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';

	/*
	 * SCAFFOLD. The reader is milestone 2 — one message at a time, content-sized
	 * cards (DESIGN.md §11), no search (TECH.md §6.2), no feed (DESIGN.md §13).
	 */
</script>

<svelte:head>
	<title>{m.vault_heading()}</title>
</svelte:head>

<h1>{m.vault_heading()}</h1>

<p class="ui">{m.vault_scaffold_notice()}</p>
