<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import type { PromptAnchor } from '$lib/prompts';
	import { DB_ANCHOR_ID } from './anchors';

	interface Props {
		anchors: readonly PromptAnchor[];
		name: string;
		/** DB anchor id, or null before anything is picked. */
		selected: string | null;
		onselect: (dbAnchorId: string) => void;
	}

	let { anchors, name, selected = $bindable(), onselect }: Props = $props();
</script>

<!--
	REAL RADIOS. The visual is a list of soft rows (design/Contribute.dc.html),
	but the mechanism underneath is a native radio group inside a fieldset with a
	legend, because DESIGN.md §11 makes this audience — grandparents, screen
	readers, switch access, voice control — the core case rather than the edge
	one. Roving-tabindex div soup reimplements arrow keys, announcement, "3 of 6",
	and form submission, and gets at least one of them wrong.

	It also means the picker works with no JavaScript at all: the fallback
	Continue button below submits the choice as a GET, and the page comes back
	with the right anchor's fields open.

	NO VISIBLE NUMBERING. DOM order carries the ordering lever (PROMPTS.md §7);
	printing "1." beside them would put a count on the screen, and DESIGN.md §13
	has no exceptions.
-->
<fieldset class="picker">
	<legend class="eyebrow">{m.contribute_pick_heading({ name })}</legend>
	<p class="hint" id="picker-hint">{m.contribute_pick_hint()}</p>

	<div class="rows">
		{#each anchors as anchor (anchor.id)}
			{@const dbId = DB_ANCHOR_ID[anchor.id]}
			<label class="row" class:chosen={selected === dbId}>
				<input
					type="radio"
					name="prompt_id"
					value={dbId}
					aria-describedby="picker-hint"
					checked={selected === dbId}
					onchange={() => onselect(dbId)}
				/>
				<span class="title">{anchor.title(name)}</span>
			</label>
		{/each}
	</div>
</fieldset>

<style>
	.picker {
		border: 0;
		margin: 0;
		padding: 0;
		min-inline-size: 0;
	}

	.eyebrow {
		padding: 0;
		font-family: var(--av-type-eyebrow-family);
		font-size: var(--av-type-eyebrow-size);
		line-height: var(--av-type-eyebrow-line-height);
		font-weight: var(--av-type-eyebrow-weight);
		letter-spacing: var(--av-type-eyebrow-tracking);
		text-transform: uppercase;
		color: var(--av-colour-ink-dim);
	}

	.hint {
		margin: var(--av-space-sm) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.rows {
		margin-block-start: var(--av-space-md);
		display: flex;
		flex-direction: column;
		gap: var(--av-space-base);
	}

	/*
	 * `min-block-size` and padding only — never `height`. A row holding a long
	 * anchor title at 200% simply becomes two lines and gets taller, which is
	 * the whole of DESIGN.md §11 in one property.
	 */
	.row {
		display: flex;
		align-items: center;
		gap: var(--av-space-md);
		min-block-size: var(--av-layout-control-height);
		padding: var(--av-space-md) var(--av-layout-row-padding-x);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-input);
		background: var(--av-colour-surface-sunken);
		color: var(--av-colour-ink-muted);
		cursor: pointer;
		transition:
			background var(--av-duration-micro-tap) var(--av-ease-micro-tap),
			color var(--av-duration-micro-tap) var(--av-ease-micro-tap),
			border-color var(--av-duration-micro-tap) var(--av-ease-micro-tap);
	}

	/*
	 * The artboard fills the chosen row with ink and reverses the text. That is
	 * the strongest available "this one" that costs no accent — DESIGN.md §5,
	 * the accent "appears essentially only during the ceremony", and a picker
	 * on the contributor form is not a ceremony.
	 */
	.row.chosen {
		background: var(--av-colour-ink);
		border-color: var(--av-colour-ink);
		color: var(--av-colour-surface);
	}

	/*
	 * The native control is kept in the layout, focusable and hit-testable, and
	 * given a real appearance rather than being hidden. A visually-hidden radio
	 * loses its focus ring for sighted keyboard users, and the row is a
	 * `<label>`, so the whole row is the target either way.
	 */
	.row input {
		flex-shrink: 0;
		inline-size: 1.05em;
		block-size: 1.05em;
		margin: 0;
		accent-color: var(--av-colour-accent-emphasis);
	}

	.row.chosen input {
		accent-color: var(--av-colour-surface);
	}

	.title {
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		text-wrap: pretty;
	}

	/* Contributors skew old; the focus ring is not decoration (DESIGN.md §11). */
	.row:focus-within {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 2px;
	}
</style>
