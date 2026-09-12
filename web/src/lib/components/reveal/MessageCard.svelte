<script lang="ts">
	import { messageScript } from '$lib/script';
	/**
	 * One message, as an object with edges and weight.
	 *
	 * DESIGN.md §3 — the card is the ONE material in this product. There is no
	 * texture image on it, no paper grain and no noise overlay: it reads as a
	 * physical thing because of how it moves (see `$lib/motion/choreography`),
	 * not because of a bitmap. §3 also forbids affordance chrome on the card
	 * itself, so there is no button, no menu and no chevron anywhere in here —
	 * every action in this feature lives outside the object.
	 *
	 * CONTENT-SIZED, FROM THE FIRST COMMIT (DESIGN.md §11). Nothing in this file
	 * sets a height. A fixed-height card with 200%-scaled text overflows, and
	 * Devanagari line boxes are taller than Latin ones — the card has to grow.
	 *
	 * The body renders as the two fields it was written in, fact first and
	 * significance second (PROMPTS.md §2). FEATURES.md §3.1: flattening them to
	 * one string "loses the two-field scaffold that the one-at-a-time reader and
	 * the printed book both need."
	 */
	import type { RevealMessage } from './types';
	import { attribution } from './copy';

	interface Props {
		message: RevealMessage;
		/** Position and opacity, from the choreography. Never anything else. */
		style?: string;
		/** Marks the card the reader is on, for assistive technology. */
		current?: boolean;
		/** Hidden from the accessibility tree while it is only stack scenery. */
		presentational?: boolean;
	}

	let { message, style = '', current = false, presentational = false }: Props = $props();

	/**
	 * DESIGN.md §4.1 — the face is chosen by the SCRIPT THE MESSAGE IS IN, not by
	 * the reader's UI locale. A Hindi message inside an English UI must not fall
	 * through to a system font mid-message; that is the exact failure §4.1 calls
	 * out, and it destroys the tactile illusion in the one place it matters.
	 */
	let script = $derived(messageScript(message.bodyLang));
</script>

<article
	class="card"
	class:indic={script === 'indic'}
	class:gurmukhi={script === 'gurmukhi'}
	class:tamil={script === 'tamil'}
	{style}
	lang={message.bodyLang}
	aria-current={current ? 'true' : undefined}
	aria-hidden={presentational ? 'true' : undefined}
>
	{#if message.photoUrl}
		<!--
			DESIGN.md §10 — every photo here is a real one from a real phone: bad
			crops, low resolution, saved chat screenshots. `contain` inside a
			warm-toned box, so a tall thin screenshot letterboxes rather than
			cropping, and NEVER a face cropped by a fixed aspect ratio.
		-->
		<div class="photo">
			<img src={message.photoUrl} alt="" decoding="async" />
		</div>
	{/if}

	<div class="body">
		<p class="message">{message.whatHappened}</p>
		{#if message.whyItMattered.trim() !== ''}
			<p class="message significance">{message.whyItMattered}</p>
		{/if}

		<div class="attribution">
			<div class="author">{attribution(message.authorName)}</div>
			{#if message.dateLabel}
				<div class="date">{message.dateLabel}</div>
			{/if}
		</div>
	</div>
</article>

<style>
	.card {
		/* One material, used consistently (DESIGN.md §3). */
		background: var(--av-colour-surface);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-card);
		/* A soft, tight shadow and a defined edge — not a 2011 drop shadow. */
		box-shadow: var(--av-shadow-card);
		overflow: hidden;
		/* Content-sized. No height, no max-height, ever (DESIGN.md §11). */
		width: 100%;
		/* The card is the thing that moves; give the compositor a hint. */
		will-change: transform, opacity;
		transform-origin: 50% 15%;
	}

	.photo {
		/* A warm placeholder while it loads, never a grey box or a spinner (§10). */
		background: var(--av-colour-photo-placeholder);
		line-height: 0;
	}

	.photo img {
		display: block;
		width: 100%;
		height: auto;
		/*
		 * Aspect-preserving fit inside a maximum, per §10. `contain` is what
		 * keeps a tall saved screenshot whole; the warm ground shows beside it.
		 */
		max-height: 44vh;
		object-fit: contain;
		object-position: center;
		border-radius: var(--av-radius-photo);
	}

	.body {
		padding: var(--av-layout-card-padding-top) var(--av-layout-card-padding-x)
			var(--av-layout-card-padding-bottom);
	}

	.message {
		margin: 0;
		font-family: var(--av-type-message-family);
		font-size: var(--av-type-message-size);
		line-height: var(--av-type-message-line-height);
		font-weight: var(--av-type-message-weight);
		letter-spacing: var(--av-type-message-tracking);
		color: var(--av-colour-ink);
		max-width: var(--av-measure-message);
		text-wrap: pretty;
	}

	/*
	 * Fact, then significance. Separated by space rather than by a rule or a
	 * label — the reader is reading a letter, not a form (DESIGN.md §4).
	 */
	.significance {
		margin-top: var(--av-space-md);
	}

	.indic .message {
		font-family: var(--av-type-message-indic-family);
		font-size: var(--av-type-message-indic-size);
		line-height: var(--av-type-message-indic-line-height);
		font-weight: var(--av-type-message-indic-weight);
		letter-spacing: var(--av-type-message-indic-tracking);
	}

	.gurmukhi .message {
		font-family: var(--av-type-message-gurmukhi-family);
		font-size: var(--av-type-message-gurmukhi-size);
		line-height: var(--av-type-message-gurmukhi-line-height);
		font-weight: var(--av-type-message-gurmukhi-weight);
		letter-spacing: var(--av-type-message-gurmukhi-tracking);
	}

	/*
	 * Tamil's line-height is the one that is load-bearing rather than fine-tuning:
	 * `styles/fonts.css` measures U+0B86 descending to -443 against the -390 the
	 * shared vertical box allows, so Tamil set below about 1.53 draws into the
	 * leading and clips. The token is 1.78.
	 */
	.tamil .message {
		font-family: var(--av-type-message-tamil-family);
		font-size: var(--av-type-message-tamil-size);
		line-height: var(--av-type-message-tamil-line-height);
		font-weight: var(--av-type-message-tamil-weight);
		letter-spacing: var(--av-type-message-tamil-tracking);
	}

	.attribution {
		margin-top: var(--av-layout-attribution-gap-y);
		/* The sans, used sparingly: names and dates (DESIGN.md §4). */
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-muted);
	}

	.date {
		margin-top: var(--av-space-xxs);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
