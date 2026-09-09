<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';

	interface Props {
		name: string;
		occasion: string;
		/** `YYYY-MM-DD` in the recipient's own timezone, or null if unknown. */
		revealLocalDate: string | null;
		locale: string;
	}

	let { name, occasion, revealLocalDate, locale }: Props = $props();

	/*
	 * Parsed by hand rather than through `new Date(string)`. A bare `YYYY-MM-DD`
	 * is parsed as UTC midnight, so a viewer west of Greenwich is shown the day
	 * before — the recipient's birthday, off by one, on the one screen where the
	 * date is the whole point. This is a plain calendar date in the recipient's
	 * zone (collection.reveal_local_date, the INTENT, FEATURES.md §3.1) and it
	 * must never be reinterpreted against the reader's clock.
	 */
	const formattedDate = $derived.by(() => {
		if (!revealLocalDate) return null;
		const parts = revealLocalDate.split('-').map(Number);
		if (parts.length !== 3 || parts.some((n) => !Number.isFinite(n))) return null;
		const [y, mo, d] = parts;
		/*
		 * `en` alone resolves to US ordering — "March 14". India is the primary
		 * market (STRATEGY.md §2) and the artboard is drawn day-first, so a
		 * region is attached rather than left to the runtime's default. `hi`
		 * already resolves day-first and is passed through untouched.
		 */
		const dateLocale = locale === 'en' ? 'en-IN' : locale;
		try {
			return new Intl.DateTimeFormat(dateLocale, { day: 'numeric', month: 'long' }).format(
				new Date(y, mo - 1, d)
			);
		} catch {
			return null;
		}
	});

	/*
	 * PROMPTS.md §5 governs every line on this screen, not only the anchors:
	 * the recipient's real name, never a pronoun. The artboard reads "Her
	 * birthday is on 14 March"; this reads "Ananya's birthday is on 14 March",
	 * which is warmer and carries no gender.
	 */
	const occasionLine = $derived.by(() => {
		if (!formattedDate) return m.contribute_occasion_undated({ name });
		if (occasion === 'birthday') {
			return m.contribute_occasion_birthday({ name, date: formattedDate });
		}
		return m.contribute_occasion_generic({ name, date: formattedDate });
	});
</script>

<header class="who">
	<!--
		DESIGN.md §10 — "warm placeholder while loading, never a grey box or a
		spinner", and "assume no photo". `person` carries no avatar column in the
		v1 schema, so today this is always the placeholder, and the placeholder is
		what the artboard draws. Purely decorative: the name is right beside it.
	-->
	<div class="avatar" aria-hidden="true"></div>
	<div class="lines">
		<p class="for">{m.contribute_for_name({ name })}</p>
		<p class="occasion">{occasionLine}</p>
	</div>
</header>

<style>
	.who {
		display: flex;
		align-items: center;
		gap: var(--av-space-md);
	}

	.avatar {
		/* Not a fixed box: it grows with the type so it still balances the two
		   lines beside it at 200% (DESIGN.md §11). */
		inline-size: 2.9em;
		block-size: 2.9em;
		flex-shrink: 0;
		border-radius: var(--av-radius-avatar);
		background: linear-gradient(
			150deg,
			var(--av-colour-accent-edge) 0%,
			var(--av-colour-photo-placeholder) 100%
		);
	}

	.lines {
		min-inline-size: 0;
	}

	p {
		margin: 0;
		text-wrap: pretty;
	}

	.for {
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		line-height: var(--av-type-ui-large-line-height);
		color: var(--av-colour-ink);
	}

	.occasion {
		margin-block-start: var(--av-space-xxs);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
