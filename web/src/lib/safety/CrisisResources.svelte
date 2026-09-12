<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	/**
	 * Who to call, beneath the card in the web vault.
	 *
	 * ── WHY THIS IS ON THE WEB VAULT AT ALL ──
	 *
	 * `/v/[vaultToken]` is the only vault an iPhone recipient has (TECH.md §4), and `IDEA.md` §6.1
	 * is the whole reason the Android app has a crisis screen: someone opens this at their genuine
	 * worst. Android puts that one tap from the moment-of-need screen. Until there is an iOS app,
	 * this is where the same thing has to live for half the recipients.
	 *
	 * ── WHERE IT IS DELIBERATELY NOT ──
	 *
	 *   · NOT on `/c/[token]`. The contributor is not the person at risk. A helpline on a "write
	 *     something for your aunt" form changes what forty relatives think this product is.
	 *   · NOT on the reveal ceremony. On Android the crisis line exists only in the
	 *     moment-of-need screen, never in the reveal, and `Settled.svelte` already offers "Open
	 *     your vault" in one tap. DESIGN.md §7 owns that beat as choreography, and a helpline
	 *     inside a birthday ceremony is the wrong register by a mile.
	 *   · NOT above the card, not over it, and not as a banner (DESIGN.md §13, STRATEGY.md §4.2).
	 *     It sits on the ground beneath the messages, where someone who needs it will find it and
	 *     someone re-reading a note from their mother never has it pushed at them.
	 *
	 * ── THE ANDROID SEMANTICS, PRESERVED EXACTLY ──
	 *
	 *   · `tel:` hands the number to the dialer and the person presses call. Never an auto-dial:
	 *     the owner keeps the last word at the moment they are least able to undo a mistake. (On
	 *     Android that is `ACTION_DIAL`, never `ACTION_CALL`, for the same reason plus the
	 *     permission it avoids.)
	 *   · `sms:` prefills the keyword and the person presses send.
	 *   · A web link opens in a new tab, with `rel="noopener noreferrer"` — never an in-app
	 *     WebView or an iframe. This product must not sit between a person and a counselling
	 *     service, and the referrer must not carry the vault token to a third party.
	 *   · The row states what it does and what it reaches, visibly: "Call +912227546669 · Day and
	 *     night", the line Android's `CrisisRow` draws. Half this page's audience is on a device
	 *     where `tel:` does nothing, so the digits cannot live only inside the href. `reachFor`
	 *     in `region.ts` argues the rest.
	 *   · No severity, no priority, no icon, no colour coding. Every row renders identically, in
	 *     the authored order: free, national, day-and-night, human-answered first; the worldwide
	 *     directories last.
	 *   · The emergency number is one quiet closing sentence, never a row and never first.
	 *   · Nothing is recorded. No event, no beacon, no log line, not even locally. A person's
	 *     worst night does not become a row in a table (IDEA.md §6.3).
	 *
	 * The list itself is generated from `shared/.../CrisisDirectory.kt` — one verified list for
	 * both platforms, one quarterly diff.
	 */
	import {
		CRISIS_REGION_IDS,
		currentTimeZone,
		FALLBACK_REGION,
		hrefFor,
		listingFor,
		opensInNewTab,
		regionForTimeZone,
		type CrisisRegionId
	} from './region';
	import { crisisRowLine, emergencySentence, regionLabel } from './copy';

	/**
	 * SSR renders the worldwide list, and the browser resolves the real region on mount.
	 *
	 * Not a prop and not a server decision on purpose: resolving on the server would mean either
	 * the server's own time zone (a confident wrong answer) or a geo header, and `region.ts`
	 * argues at length why no header is read. So the first paint is the fallback — which is a real
	 * list of worldwide directories, never an empty state — and it is below the fold anyway.
	 */
	let region = $state<CrisisRegionId>(FALLBACK_REGION);

	/** True once the chooser has been used: after that the clock does not get another vote. */
	let chosen = $state(false);

	/**
	 * True once the browser has had its say. The chooser is rendered only then, because with
	 * JavaScript off it would be a control that silently does nothing — and a dead control on
	 * this block is the same broken promise as a dead phone number, in miniature. Without it the
	 * reader still gets the worldwide directories, which are a real list.
	 */
	let resolved = $state(false);

	/*
	 * Effects never run during SSR, which is exactly the guard this needs.
	 *
	 * Nothing is persisted — no localStorage, no cookie. Android stores a region override in
	 * SharedPreferences and is right to, because that is the owner's own phone; this page can be
	 * a borrowed laptop or a shared family tablet, and the set of things this block leaves behind
	 * on a device it does not own is deliberately empty.
	 */
	$effect(() => {
		resolved = true;
		if (chosen) return;
		region = regionForTimeZone(currentTimeZone());
	});

	let listing = $derived(listingFor(region));

	/* The chooser writes `region` through the binding; this only stops the clock overriding it. */
	function choose(): void {
		chosen = true;
	}
</script>

<section class="crisis" aria-labelledby="crisis-title">
	<h2 class="title" id="crisis-title">{m.crisis_title()}</h2>

	<!-- The two sentences. Rule 3 of CrisisCopy: the second one is what stops people ruling
	     themselves out, and it is not an optional flourish. -->
	<p class="line">{m.crisis_intro()}</p>
	<p class="line">{m.crisis_reassurance()}</p>

	<ul class="rows">
		{#each listing.resources as resource (resource.id)}
			<li>
				<a
					class="row"
					href={hrefFor(resource.contact)}
					target={opensInNewTab(resource.contact) ? '_blank' : undefined}
					rel={opensInNewTab(resource.contact) ? 'noopener noreferrer' : undefined}
				>
					<span class="name">{resource.name}</span>
					<span class="description">{resource.description}</span>
					<!-- "Call +912227546669 · Day and night", visible and read aloud. `copy.ts`
					     argues why the digits cannot live only inside the href. -->
					<span class="reach">{crisisRowLine(resource)}</span>
				</a>
			</li>
		{/each}
	</ul>

	<!-- Every region, always reachable, not only when the clock's guess fails. A person who has
	     moved country knows better than a heuristic, and a traveller needs the list of the place
	     they are in. -->
	{#if resolved}
		<p class="elsewhere">
			<label for="crisis-region">{m.crisis_elsewhere()}</label>
			<select id="crisis-region" bind:value={region} onchange={choose}>
				{#each CRISIS_REGION_IDS as id (id)}
					<option value={id}>{regionLabel(id)}</option>
				{/each}
			</select>
		</p>
	{/if}

	<p class="emergency">{emergencySentence(listing.emergencyNumber)}</p>
</section>

<style>
	.crisis {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-md);
		padding: var(--av-space-xxxl) var(--av-layout-screen-padding-x)
			var(--av-layout-screen-padding-bottom);
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
		/* A rule, not a heading block: the change of subject is stated by one hairline. */
		border-top: 1px solid var(--av-colour-edge-subtle);
	}

	.title {
		margin: 0;
		max-width: var(--av-measure-prose);
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		line-height: var(--av-type-ui-large-line-height);
		font-weight: var(--av-type-ui-large-weight);
		color: var(--av-colour-ink);
	}

	.line {
		margin: 0;
		max-width: var(--av-measure-prose);
		text-wrap: pretty;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-muted);
	}

	.rows {
		list-style: none;
		margin: var(--av-space-base) 0 0;
		padding: 0;
		display: flex;
		flex-direction: column;
		gap: var(--av-layout-row-gap);
		max-width: var(--av-measure-prose);
	}

	.row {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-xxs);
		min-height: var(--av-layout-row-min-height);
		padding: var(--av-layout-row-padding-y) var(--av-layout-row-padding-x);
		background: var(--av-colour-surface);
		border: 1px solid var(--av-colour-edge-subtle);
		border-radius: var(--av-radius-row);
		text-decoration: none;
		color: inherit;
	}

	.row:hover,
	.row:focus-visible {
		border-color: var(--av-colour-edge);
	}

	.name {
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink);
	}

	.description {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-muted);
		text-wrap: pretty;
	}

	/*
	 * The action, the number and the hours, as one line of visible body text — the same line
	 * Android draws. Digits wrap rather than push the row sideways: a long international number
	 * beside a narrow phone must not cost a horizontal scrollbar on this screen.
	 */
	.reach {
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		overflow-wrap: anywhere;
	}

	.elsewhere {
		display: flex;
		align-items: center;
		gap: var(--av-space-base);
		margin: var(--av-space-base) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}

	.elsewhere select {
		font-family: inherit;
		font-size: inherit;
		color: var(--av-colour-ink-muted);
		background: var(--av-colour-surface);
		border: 1px solid var(--av-colour-edge-subtle);
		border-radius: var(--av-radius-input);
		/* Comfortably tappable for a reader who may be old or shaking (DESIGN.md §11). */
		min-height: 44px;
		padding: 0 var(--av-space-base);
	}

	.emergency {
		margin: var(--av-space-base) 0 0;
		max-width: var(--av-measure-prose);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}
</style>
