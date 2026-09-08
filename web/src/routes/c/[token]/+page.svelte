<script lang="ts">
	import type { PageData } from './$types';
	import { m } from '$lib/paraglide/messages.js';
	import { PROMPT_ANCHORS } from '$lib/prompts';

	let { data }: { data: PageData } = $props();

	/*
	 * SCAFFOLD. The anchors are listed to prove the catalogue and the name
	 * interpolation are wired in both locales — the picker, the form, the draft
	 * persistence and the nudge are milestone 2.
	 */
	const name = $derived(data.recipientName);
</script>

<svelte:head>
	<title>{m.contribute_heading({ name })}</title>
</svelte:head>

<h1>{m.contribute_heading({ name })}</h1>

<p class="ui">{m.contribute_scaffold_notice()}</p>

<!--
	An unordered list on purpose. The order of the anchors is load-bearing
	(PROMPTS.md §7) and DOM order carries it; rendering visible numbers beside
	them would put a count on the screen, and DESIGN.md §13 has no exceptions.
-->
<ul>
	{#each PROMPT_ANCHORS as anchor (anchor.id)}
		<li>
			<p>{anchor.title(name)}</p>
			<dl>
				{#each anchor.fields as field (field.key)}
					<dt class="ui">{field.label(name)}</dt>
					{#if field.hint}
						<dd class="ui">{field.hint(name)}</dd>
					{/if}
				{/each}
			</dl>
		</li>
	{/each}
</ul>
