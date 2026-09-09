<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';

	interface Props {
		text: string;
	}

	let { text }: Props = $props();
</script>

<!--
	PROMPTS.md §4.1 — "Show a real worked example beside the field, for the
	anchor they picked. Modelling beats instruction."

	It sits ABOVE the boxes, not below them and not behind a "see an example"
	disclosure. A contributor who has already frozen at the sight of a text box
	will not go looking for help, and the thing that unfreezes them is seeing
	that a real message is allowed to be this ordinary and this specific.

	It is set in the reading serif at message size, because it is a message —
	the same face the recipient will read it in — while the labels around it stay
	in the UI sans. Seeing the difference is part of what it teaches.
-->
<figure class="example">
	<figcaption class="label">{m.contribute_example_label()}</figcaption>
	<blockquote>{text}</blockquote>
</figure>

<style>
	.example {
		margin: 0;
		padding: var(--av-layout-card-padding-top) var(--av-layout-card-padding-x)
			var(--av-layout-card-padding-bottom);
		border: 1px solid var(--av-colour-edge-subtle);
		border-radius: var(--av-radius-card);
		background: var(--av-colour-surface-sunken);
	}

	.label {
		font-family: var(--av-type-eyebrow-family);
		font-size: var(--av-type-eyebrow-size);
		line-height: var(--av-type-eyebrow-line-height);
		font-weight: var(--av-type-eyebrow-weight);
		letter-spacing: var(--av-type-eyebrow-tracking);
		text-transform: uppercase;
		color: var(--av-colour-ink-dim);
	}

	blockquote {
		margin: var(--av-space-base) 0 0;
		max-inline-size: var(--av-measure-message);
		font-family: var(--av-type-message-family);
		font-size: var(--av-type-message-size);
		line-height: var(--av-type-message-line-height);
		font-weight: var(--av-type-message-weight);
		color: var(--av-colour-ink-muted);
		text-wrap: pretty;
	}

	/* DESIGN.md §4.1 — Devanagari needs its own size and leading, not Latin's. */
	:global(html[lang='hi']) blockquote {
		font-family: var(--av-type-message-indic-family);
		font-size: var(--av-type-message-indic-size);
		line-height: var(--av-type-message-indic-line-height);
	}
</style>
