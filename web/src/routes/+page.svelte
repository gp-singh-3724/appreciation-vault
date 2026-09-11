<script lang="ts">
	import { m } from '$lib/paraglide/messages.js';
	import Screen from '$lib/components/organizer/Screen.svelte';
	import Card from '$lib/components/organizer/Card.svelte';
	import Button from '$lib/components/organizer/Button.svelte';
	import Note from '$lib/components/organizer/Note.svelte';

	/**
	 * THE ONE MOMENT THIS PRODUCT ASKS A PERSON FOR SOMETHING.
	 *
	 * `SentPanel.svelte` puts one sentence and one link at the end of the
	 * contributor flow — STRATEGY.md §4: "At the end, and only at the end:
	 * 'Someone could be collecting these for you too.' → their own empty vault."
	 * That link pointed at `/`, and `/` was a single <h1> with the app name. A
	 * heading is worse than no offer: the person arrives having just written
	 * something intimate for somebody they love, and the product answers with
	 * nothing. It also makes the Stage 1→2 gate ("contributors open their own
	 * empty vault at a measurable rate") structurally unmeasurable.
	 *
	 * THE ORDER IS EmptyStateScreen's ORDER, AND IT IS THE POINT. Front door B —
	 * keep one of your own — is first and is what this page is about. Collecting
	 * for somebody else sits quietly below a rule, because leading with it would
	 * turn a page about this person's own words into another ask, which is the
	 * mistake EmptyStateScreen.kt's header spends a paragraph refusing.
	 *
	 * WHAT IS DELIBERATELY NOT HERE:
	 *
	 *  - No /o/new or /o/signin as the destination of the offer. "You only need an
	 *    account to organise a collection" is the wrong door for somebody who was
	 *    just asked whether they want to keep their own things.
	 *  - No web "add your own". A contributor who seeded on the web would be
	 *    seeding before any claim by construction, and would then hit AV004 when
	 *    the real vault arrived — the growth feature would cost people the gift
	 *    vault it exists to advertise. It waits for the fundamental change.
	 *  - No count of anything, anywhere: no "2,000 people", no testimonials, no
	 *    social proof (DESIGN.md §13 — a number turns love into a score, and a
	 *    number about OTHER people's love is worse).
	 *  - No Play badge, because there is no Play listing yet. `ANDROID_APP_URL`
	 *    below is the same pattern as `VaultScreens.COLLECTION_WEB_ORIGIN`: a row
	 *    whose destination does not exist is not drawn, because rendered is not
	 *    the same as works, and a dead tap target here reads as a broken product.
	 *
	 * The copy is English and inline rather than in `web/messages/*.json` for the
	 * same reason `components/organizer/words.ts` gives: the catalogue is another
	 * area's file, and these sentences have a known expiry date — they are
	 * rewritten the day the app is actually installable. `<title>` still comes
	 * from the catalogue, because the app's name is the one string here that is
	 * already translated.
	 *
	 * Indexing: app.html carries `noindex, nofollow` for the whole site, which is
	 * right while the product is in closed testing and means nothing on this page
	 * may depend on being found by a search engine. It is written to be arrived
	 * at from a link somebody was sent.
	 */

	/** Set this when the listing exists. Until then the app row is not drawn. */
	const ANDROID_APP_URL: string | null = null;
</script>

<svelte:head>
	<title>{m.app_name()}</title>
</svelte:head>

<Screen
	eyebrow={m.app_name()}
	title="Somewhere to keep what people have said about you"
	lede="Not a feed and not a gallery — a small, private place for the things you would actually want to read on a bad day, and one screen that hands you one of them when you do."
>
	<Card>
		<span class="label">One of your own</span>
		<Note>
			It starts with what is already on your phone: a photo, a message somebody sent you that you
			never deleted, a line you do not want to lose. You write nothing for anyone and nobody is
			waiting for you to.
		</Note>
		<Note tone="quiet">
			It stays yours. Nobody is shown it, nothing about it is posted anywhere, and there is no
			score, no streak and nothing to keep up.
		</Note>

		{#if ANDROID_APP_URL}
			<Button variant="primary" href={ANDROID_APP_URL} external wide>Get the app</Button>
		{:else}
			<!--
				The honest version of "Get the app". There is no Play listing and no
				waiting list to put anybody on (a waiting list would be a mailbox this
				product has no business holding).
			-->
			<Note tone="marked">
				The app is not out yet. It is Android first and it is being tried with a small group of
				people before anyone else gets it, so there is nothing to install from this page today.
			</Note>
		{/if}

		<Note tone="quiet">
			On an iPhone there is no app at all yet, and that is worth saying plainly rather than
			hiding: if somebody collects something for you, it opens in your browser on the day, on any
			phone, and it keeps working. The app is for keeping things of your own.
		</Note>
	</Card>

	<hr />

	<!--
		Below the rule, and quieter: the organizer door. This is the one place an
		account is mentioned, because the person who reads forty messages before a
		birthday is the one person who needs one.
	-->
	<Card sunken>
		<span class="label">Or collect something for someone else</span>
		<Note tone="quiet">
			A handful of people each write down one thing they remember. You read all of it first, and
			on the morning of their birthday it is there for them at once. That is the part you are
			signed in for — because you are the one who reads it before they do.
		</Note>
		<Button variant="quiet" href="/o">Collect for someone</Button>
	</Card>

	<Note tone="quiet">
		This costs nothing, now or later. There is no advertising in it, nothing in it is sold, and
		what people write is never read by us.
	</Note>
</Screen>

<style>
	.label {
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		color: var(--av-colour-ink);
	}

	/* The rule from the artboards: a separation, not a divider drawn for its own sake. */
	hr {
		width: 100%;
		height: 1px;
		margin: 0;
		border: 0;
		background: var(--av-colour-edge-subtle);
	}
</style>
