<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import { compressImage, NotAnImage, type CompressedImage } from './compressImage';

	interface Props {
		/** Where to PUT the compressed bytes: `<current path>/media`. */
		uploadPath: string;
	}

	let { uploadPath }: Props = $props();

	/**
	 * What the upload endpoint hands back: a signed descriptor the server minted
	 * from the bytes it stored (`$lib/server/media/tickets.ts`). Opaque here on
	 * purpose — the browser cannot edit the key, the size or the hash inside it,
	 * and the form action refuses anything that is not one.
	 */
	type Attached = { media: string; mime: string; byte_size: number };

	let phase = $state<'idle' | 'preparing' | 'attached' | 'failed'>('idle');
	let preview = $state<CompressedImage | null>(null);
	let attached = $state<Attached | null>(null);
	let failure = $state<'generic' | 'wrong_kind' | null>(null);
	let input = $state<HTMLInputElement | null>(null);

	function release() {
		if (preview) URL.revokeObjectURL(preview.previewUrl);
		preview = null;
	}

	/*
	 * EVERY FAILURE PATH HERE ENDS IN THE SAME PLACE: the photo is gone and the
	 * message is untouched. DESIGN.md §10 — "assume no photo. Photos are optional
	 * on every item; the card must be complete without one." Losing a message
	 * because a JPEG would not decode would be an appalling trade, so nothing in
	 * this component can reach the submit button.
	 */
	async function choose(event: Event) {
		const file = (event.currentTarget as HTMLInputElement).files?.[0];
		if (!file) return;

		release();
		attached = null;
		failure = null;
		phase = 'preparing';

		try {
			const image = await compressImage(file);
			preview = image;

			const response = await fetch(uploadPath, {
				method: 'POST',
				headers: { 'content-type': image.mime },
				body: image.blob
			});
			if (!response.ok) throw new Error(String(response.status));

			const result = (await response.json()) as Partial<Attached>;
			if (typeof result.media !== 'string' || result.media.length === 0) {
				throw new Error('no descriptor');
			}
			attached = result as Attached;
			phase = 'attached';
		} catch (err) {
			release();
			failure = err instanceof NotAnImage ? 'wrong_kind' : 'generic';
			phase = 'failed';
		}
	}

	function remove() {
		release();
		attached = null;
		failure = null;
		phase = 'idle';
		if (input) input.value = '';
	}
</script>

<div class="photo">
	<!--
		The hidden field is what the form actually submits. It is absent unless an
		upload has completed, so a photo that never made it simply is not
		mentioned in the POST.
	-->
	{#if attached}
		<input type="hidden" name="media" value={attached.media} />
	{/if}

	<label class="control">
		<span class="label">{m.contribute_photo_add()}</span>
		<span class="hint">{m.contribute_photo_hint()}</span>
		<!--
			`capture` is deliberately NOT set: DESIGN.md §10 says every photo in
			this product is a real one from a real phone, and that means the
			camera roll and a saved screenshot, not a fresh shot of the ceiling.
		-->
		<input
			bind:this={input}
			type="file"
			accept="image/*"
			onchange={choose}
			aria-describedby="photo-state"
		/>
	</label>

	<p class="state" id="photo-state" role="status" aria-live="polite">
		{#if phase === 'preparing'}
			{m.contribute_photo_preparing()}
		{:else if phase === 'failed'}
			{failure === 'wrong_kind' ? m.contribute_photo_wrong_kind() : m.contribute_photo_failed()}
		{/if}
	</p>

	{#if preview && phase === 'attached'}
		<figure class="thumb">
			<!--
				Aspect-preserving, never cropped (DESIGN.md §10), so a tall chat
				screenshot stays legible rather than being squared off. `alt` is
				empty on purpose: this is a preview of a picture the contributor
				just chose and is looking at, and inventing a description of a
				stranger's photograph would be worse than silence.
			-->
			<img src={preview.previewUrl} alt="" width={preview.width} height={preview.height} />
			<figcaption>
				<button type="button" onclick={remove}>{m.contribute_photo_remove()}</button>
			</figcaption>
		</figure>
	{/if}
</div>

<style>
	.photo {
		display: block;
	}

	.control {
		display: block;
		padding: var(--av-space-md) var(--av-layout-row-padding-x);
		border: 1px dashed var(--av-colour-edge);
		border-radius: var(--av-radius-input);
		background: transparent;
		cursor: pointer;
	}

	.control:focus-within {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 2px;
	}

	.label {
		display: block;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink);
	}

	.hint {
		display: block;
		margin-block-start: var(--av-space-xxs);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.control input {
		display: block;
		margin-block-start: var(--av-space-base);
		max-inline-size: 100%;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		color: var(--av-colour-ink-muted);
	}

	.state:empty {
		display: none;
	}

	.state {
		margin: var(--av-space-base) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.thumb {
		margin: var(--av-space-md) 0 0;
	}

	.thumb img {
		display: block;
		max-inline-size: 100%;
		block-size: auto;
		border-radius: var(--av-radius-input);
		/* DESIGN.md §10 — warm placeholder behind a loading photo, never grey. */
		background: var(--av-colour-photo-placeholder);
	}

	.thumb figcaption {
		margin-block-start: var(--av-space-base);
	}

	.thumb button {
		min-block-size: 2.75em;
		padding: 0 var(--av-space-sm);
		border: 0;
		background: none;
		color: var(--av-colour-ink-dim);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		text-decoration: underline;
		text-underline-offset: 0.2em;
		cursor: pointer;
	}

	.thumb button:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 2px;
	}
</style>
