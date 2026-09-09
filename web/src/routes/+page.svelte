<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';

	/*
	 * Scaffold root. There is no marketing surface in milestone 1, and there
	 * never is a feed, a counter or an activity stream anywhere in this product
	 * (DESIGN.md §13). The two real surfaces are /c/[token] and /v/[vaultToken].
	 */
</script>

<svelte:head>
	<title>{m.app_name()}</title>
</svelte:head>

<h1>{m.app_name()}</h1>
