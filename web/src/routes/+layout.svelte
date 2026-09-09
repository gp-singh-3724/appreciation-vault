<script lang="ts">
	import '../app.css';
	import type { Snippet } from 'svelte';
	import type { LayoutData } from './$types';
	import { m } from '$lib/paraglide/messages.js';

	let { data, children }: { data: LayoutData; children: Snippet } = $props();

	/*
	 * The attribute is already on <html> from the server (hooks.server.ts), so
	 * this only keeps it in step after a client-side theme change. It is not
	 * what prevents the flash.
	 */
	$effect(() => {
		document.documentElement.dataset.theme = data.theme;
	});
</script>

<a class="skip-link ui" href="#main">{m.skip_to_content()}</a>

<main id="main">
	{@render children()}
</main>
