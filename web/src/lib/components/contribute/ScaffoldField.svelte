<script lang="ts">
	interface Props {
		id: string;
		/** Form field name: `what_happened` or `why_it_mattered` (FEATURES.md §3). */
		fieldName: string;
		label: string;
		hint?: string | undefined;
		value: string;
		/** Field 1 is taller than field 2, per the artboard. */
		lines: number;
		onchange: (value: string) => void;
		onsettle: () => void;
	}

	let { id, fieldName, label, hint, value = $bindable(), lines, onchange, onsettle }: Props =
		$props();

	/*
	 * Auto-grow. `field-sizing: content` does this natively where it exists; this
	 * is the fallback, and it is not cosmetic — a textarea that scrolls
	 * internally hides what someone has already written, and at 200% type it
	 * hides most of it (DESIGN.md §11).
	 */
	function grow(el: HTMLTextAreaElement) {
		el.style.blockSize = 'auto';
		el.style.blockSize = `${el.scrollHeight}px`;
	}

	function autogrow(el: HTMLTextAreaElement) {
		if (CSS.supports('field-sizing', 'content')) return;
		grow(el);
		const handler = () => grow(el);
		el.addEventListener('input', handler);
		return { destroy: () => el.removeEventListener('input', handler) };
	}
</script>

<div class="field">
	<label class="label" for={id}>{label}</label>
	{#if hint}
		<p class="hint" id="{id}-hint">{hint}</p>
	{/if}
	<textarea
		{id}
		name={fieldName}
		rows={lines}
		bind:value
		use:autogrow
		aria-describedby={hint ? `${id}-hint` : undefined}
		oninput={(e) => onchange(e.currentTarget.value)}
		onblur={onsettle}
		autocomplete="off"
		spellcheck="true"
	></textarea>
</div>

<!--
	NO CHARACTER OR WORD COUNTER, anywhere near this box. DESIGN.md §13: "a
	number turns love into a score." A live count would also make the nudge's
	eight-word threshold visible as a target, which is the precise opposite of
	what PROMPTS.md §4 asks for — "the word count only ever triggers a question,
	never a judgement."
-->
<style>
	.field {
		display: block;
	}

	.label {
		display: block;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	/*
	 * No `opacity` here. `--av-colour-ink-dim` is already the dim step and is
	 * contrast-gated at generation time (DESIGN.md §12 gate 3); compositing it
	 * down in CSS defeats that gate silently, downstream of where anything
	 * checks it. This hint is the PROMPTS.md §2 question — half the specificity
	 * mechanism, at 13px, for an audience DESIGN.md §11 says skews old. If it
	 * ever needs to sit quieter than the label, that is a token to author in
	 * shared/design, not an alpha multiplier here.
	 */
	.hint {
		margin: var(--av-space-xxs) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	textarea {
		display: block;
		inline-size: 100%;
		margin-block-start: var(--av-space-sm);
		padding: var(--av-space-md) var(--av-layout-row-padding-x);

		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-input);
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);

		/* The contributor writes in the same serif the recipient will read it in. */
		font-family: var(--av-type-prose-input-family);
		font-size: var(--av-type-prose-input-size);
		line-height: var(--av-type-prose-input-line-height);

		/*
		 * `rows` sets the starting size and `field-sizing` grows it from there.
		 * There is no `height` and no `max-block-size`: a long message must be
		 * fully visible, and a scrollbar inside a 200%-scaled box is a trap.
		 */
		field-sizing: content;
		resize: vertical;
		overflow: hidden;
	}

	textarea::placeholder {
		color: var(--av-colour-ink-dim);
	}

	textarea:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 1px;
		border-color: var(--av-colour-ink);
	}

	:global(html[lang='hi']) textarea {
		font-family: var(--av-type-message-indic-family);
		line-height: var(--av-type-message-indic-line-height);
	}
</style>
