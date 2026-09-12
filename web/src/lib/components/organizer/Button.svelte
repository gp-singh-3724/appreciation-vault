<script lang="ts">
	/**
	 * One control, three weights. The pill and its height come from the layout
	 * tokens so the artboards and this agree without anyone eyeballing it.
	 *
	 * DESIGN.md §6 — the transition is the fitted micro-tap bezier from
	 * motion.json, and it is a colour change only. No celebratory motion outside
	 * the reveal, ever, and that includes a button that bounces.
	 *
	 * `min-height` rather than `height`: at 200% text scaling a fixed-height
	 * control clips its own label (DESIGN.md §11).
	 */
	import type { Snippet } from 'svelte';

	interface Props {
		variant?: 'primary' | 'quiet' | 'plain';
		href?: string;
		type?: 'button' | 'submit';
		name?: string;
		value?: string;
		disabled?: boolean;
		/** Opens in a new tab. Only ever used for the WhatsApp handoff. */
		external?: boolean;
		wide?: boolean;
		/**
		 * A click handler, for the one control that cannot be a form or a link:
		 * the OS share sheet, which only exists as a JavaScript call
		 * (`navigator.share`). Everything else on these screens is a `<form>`
		 * submit or an `<a>` on purpose, so that it still works with no
		 * JavaScript — keep it that way. If a new caller wants this, check first
		 * whether a form would do.
		 */
		onclick?: (event: MouseEvent) => void;
		children: Snippet;
	}

	let {
		variant = 'quiet',
		href,
		type = 'button',
		name,
		value,
		disabled = false,
		external = false,
		wide = false,
		onclick,
		children
	}: Props = $props();
</script>

{#if href}
	<a
		class="control {variant}"
		class:wide
		{href}
		target={external ? '_blank' : undefined}
		rel={external ? 'noopener noreferrer' : undefined}
	>
		{@render children()}
	</a>
{:else}
	<button class="control {variant}" class:wide {type} {name} {value} {disabled} {onclick}>
		{@render children()}
	</button>
{/if}

<style>
	.control {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		gap: var(--av-space-base);
		min-height: var(--av-layout-control-height);
		padding: var(--av-space-md) var(--av-space-xxl);
		border-radius: var(--av-radius-pill);
		border: 1px solid transparent;
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		line-height: var(--av-type-ui-large-line-height);
		text-align: center;
		text-decoration: none;
		cursor: pointer;
		background: transparent;
		transition:
			background-color var(--av-duration-micro-tap) var(--av-ease-micro-tap),
			color var(--av-duration-micro-tap) var(--av-ease-micro-tap),
			border-color var(--av-duration-micro-tap) var(--av-ease-micro-tap);
	}

	.wide {
		width: 100%;
	}

	.primary {
		background: var(--av-colour-ink);
		color: var(--av-colour-ground);
		border-color: var(--av-colour-ink);
	}

	.primary:hover:not(:disabled),
	.primary:focus-visible:not(:disabled) {
		background: var(--av-colour-ink-muted);
		border-color: var(--av-colour-ink-muted);
	}

	.quiet {
		color: var(--av-colour-accent-emphasis);
		border-color: var(--av-colour-accent-edge);
	}

	.quiet:hover:not(:disabled),
	.quiet:focus-visible:not(:disabled) {
		background: var(--av-colour-surface);
	}

	.plain {
		min-height: 0;
		padding: var(--av-space-sm) 0;
		color: var(--av-colour-ink-dim);
		font-size: var(--av-type-ui-small-size);
	}

	.plain:hover:not(:disabled),
	.plain:focus-visible:not(:disabled) {
		color: var(--av-colour-ink-muted);
	}

	.control:disabled {
		cursor: default;
		opacity: 0.55;
	}
</style>
