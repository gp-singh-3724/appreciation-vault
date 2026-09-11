<script lang="ts">
	import { onMount } from 'svelte';
	import { enhance } from '$app/forms';
	import { page } from '$app/state';
	import { m } from '$lib/paraglide/messages.js';
	import { PROMPT_ANCHORS, type PromptAnchor } from '$lib/prompts';

	import { DB_ANCHOR_ID, promptIdFromDb } from '$lib/components/contribute/anchors';
	import { nudgeFor, type NudgeId } from '$lib/components/contribute/nudge';
	import {
		clearDraft,
		emptyDraft,
		loadDraft,
		saveDraft,
		submitProblem,
		type SubmitProblem
	} from '$lib/components/contribute/draft';
	import { workedExample } from '$lib/components/contribute/examples';

	import AnchorPicker from '$lib/components/contribute/AnchorPicker.svelte';
	import LinkClosed from '$lib/components/contribute/LinkClosed.svelte';
	import NudgeNote from '$lib/components/contribute/NudgeNote.svelte';
	import PhotoAttach from '$lib/components/contribute/PhotoAttach.svelte';
	import RecipientHeader from '$lib/components/contribute/RecipientHeader.svelte';
	import ScaffoldField from '$lib/components/contribute/ScaffoldField.svelte';
	import SentPanel from '$lib/components/contribute/SentPanel.svelte';
	import WorkedExample from '$lib/components/contribute/WorkedExample.svelte';

	import type { ActionData, PageData } from './$types';

	let { data, form }: { data: PageData; form: ActionData } = $props();

	/*
	 * ══════════════════════════════════════════════════════════════════════════
	 * The contributor flow. TECH.md §10 — "the surface that decides whether the
	 * product works". Under two minutes, on a stranger's phone, from a WhatsApp
	 * link, with no account (TECH.md §8) and no AI anywhere in it
	 * (FEATURES.md §1.2).
	 *
	 * See who it is for → pick an anchor → two fields with per-anchor labels and
	 * a worked example → optional photo → send. The offer of a vault of their
	 * own comes after that, and only after.
	 * ══════════════════════════════════════════════════════════════════════════
	 */

	const token = $derived(page.params.token ?? '');
	const name = $derived(data.available ? data.recipientName : '');
	const locale = $derived(data.available ? data.locale : 'en');
	/**
	 * The organizer's name, or null until `collection_preview` returns it.
	 *
	 * It is used for two sentences and nothing else: who is putting this together
	 * (orientation — a relative who has been forwarded a link three times has no
	 * idea whose collection this is), and who reads every message before the day.
	 * The second one renders either way; see the footer.
	 */
	const organizer = $derived(data.available ? data.organizerName : null);

	/*
	 * Seeded from the URL DURING RENDER, not in `onMount`. `?prompt_id=` is what
	 * the no-JS picker submits, so the server has to open the right pair of
	 * fields in the response itself — reading it after mount would mean the
	 * fields never appear at all for someone with JavaScript off, which is the
	 * whole point of that fallback.
	 */
	let draft = $state({
		...emptyDraft(),
		promptId: page.url.searchParams.get('prompt_id')
	});
	let store: Storage | null = $state(null);
	let restored = $state(false);
	let sending = $state(false);
	/**
	 * Set only when the contributor presses send and it cannot go: no anchor
	 * chosen yet ('anchor'), or an anchor chosen and the first box blank
	 * ('empty'). The sentence and the focus target follow the state — see
	 * `submitProblem` in draft.ts for why the two are never conflated.
	 */
	let sendProblem = $state<SubmitProblem | null>(null);
	/** The contributor's own timezone. Filled in on mount; empty on the server. */
	let timezone = $state('');

	/*
	 * The anchors, in PROMPTS.md §2 order, filtered to the ones the collection
	 * actually offers. `public.prompt.ordinal` and `PROMPT_ANCHORS` agree on the
	 * order today; `PROMPT_ANCHORS` is the one that renders, because the order is
	 * itself a lever (PROMPTS.md §7) and it must not silently change because a
	 * row was re-numbered.
	 *
	 * "Something else" is last because it is last in that array and this filter
	 * is stable — never because of a sort key. §2.6: always present, always last,
	 * never the default.
	 */
	const anchors = $derived.by<readonly PromptAnchor[]>(() => {
		if (!data.available) return [];
		const offered = new Set(data.offeredAnchorIds);
		if (offered.size === 0) return PROMPT_ANCHORS;
		return PROMPT_ANCHORS.filter((a) => offered.has(DB_ANCHOR_ID[a.id]));
	});

	const chosen = $derived.by<PromptAnchor | null>(() => {
		if (!draft.promptId) return null;
		const id = promptIdFromDb(draft.promptId);
		return anchors.find((a) => a.id === id) ?? null;
	});

	/* PROMPTS.md §2 — two fields, fact first, significance second, and the
	   labels change per anchor. Anchor 2 inverts what goes in them (§2.2). */
	const field1 = $derived(chosen?.fields[0] ?? null);
	const field2 = $derived(chosen?.fields[1] ?? null);
	const example = $derived(chosen ? workedExample(chosen.id) : null);

	/**
	 * Are the two boxes open? Nothing about the send beat exists before they are.
	 *
	 * The button used to be a full-width ink pill on first paint, under an empty
	 * screen with nothing to send — and on the no-JS path it posted an empty body
	 * and earned a 22023 from `submit_contribution`, so the first thing that
	 * happened to a contributor with JavaScript off was an error. Hiding it is not
	 * disabling it (see the note on the button): once an anchor is chosen it is
	 * always pressable, whatever is in the boxes.
	 */
	const ready = $derived(chosen !== null && field1 !== null && field2 !== null);

	const visibleNudge = $derived.by<NudgeId | null>(() =>
		draft.nudgeShown && !draft.nudgeSettled ? draft.nudgeShown : null
	);

	const failure = $derived(form && 'reason' in form ? form.reason : null);

	/* ── the draft: written on change, restored on open ──────────────────── */

	onMount(() => {
		try {
			store = window.localStorage;
		} catch {
			store = null; // private mode, storage disabled. Not fatal.
		}
		const saved = loadDraft(store, token);
		// A `?prompt_id=` in the URL is the no-JS picker's choice and is newer
		// than whatever was last saved, so it wins.
		draft = { ...saved, promptId: draft.promptId ?? saved.promptId };

		/*
		 * The contributor's own timezone, resolved on the CLIENT and only on the
		 * client. Reading it during render would hand `submit_contribution` the
		 * edge worker's zone instead of the person's, and the new `Person` row
		 * (FEATURES.md §3 — a contributor is a Person with no account) would
		 * carry the wrong one for good. A junk or missing value is harmless:
		 * `app.is_iana_timezone` falls back to the collection's zone.
		 */
		try {
			timezone = Intl.DateTimeFormat().resolvedOptions().timeZone ?? '';
		} catch {
			timezone = '';
		}

		restored = true;
	});

	$effect(() => {
		if (!restored) return;
		saveDraft(store, token, $state.snapshot(draft));
	});

	/* ── the nudge (PROMPTS.md §4) ───────────────────────────────────────── */

	/**
	 * Evaluated when the contributor leaves a field, never as they type — a
	 * question that appears mid-sentence reads as a correction.
	 *
	 * ONCE, AND ONLY ONCE. §4: "The nudge appears once, is dismissible, and
	 * never repeats." The guard is `nudgeShown !== null`, and `nudgeShown` lives
	 * in the saved draft, so it does not come back after a reload on a dropped
	 * connection either.
	 *
	 * NOTHING IN THIS FUNCTION TOUCHES SUBMISSION.
	 */
	function settle() {
		if (draft.nudgeShown !== null) return;
		const found = nudgeFor({
			whatHappened: draft.whatHappened,
			whyItMattered: draft.whyItMattered,
			locale
		});
		if (found) draft.nudgeShown = found;
	}

	function dismissNudge() {
		draft.nudgeSettled = true;
	}

</script>

<svelte:head>
	<title>{data.available
			? m.contribute_heading({ name })
			: data.reason === 'down'
				? m.contribute_unavailable_heading()
				: m.contribute_link_invalid_heading()}</title>
</svelte:head>

{#if !data.available}
	<LinkClosed reason={data.reason} />
{:else if form?.sent}
	<SentPanel {name} receiptSecret={form.receiptSecret} />
{:else}
	<RecipientHeader
		{name}
		occasion={data.occasion}
		revealLocalDate={data.revealLocalDate}
		{locale}
	/>

	{#if organizer}
		<!--
			ORIENTATION, IN THE FIRST TEN SECONDS. The header says who and when; this
			says who asked. A contributor arrives from a WhatsApp thread she may not
			have been the first recipient of, and "For Ananya" on its own leaves her
			guessing who set this up and who she is really doing a favour for.

			NO PRONOUNS, here or in the moderation line below — PROMPTS.md §5: the
			name, always, never "she". Hindi, Punjabi and Tamil all carry gender in
			the verb as well as the pronoun, and nothing on this page knows the
			gender of either person. Degrades to nothing at all rather than to
			"Someone is putting this together", which reads as an anonymous sender on
			the one surface that has to feel like a person asking a favour.
		-->
		<p class="framing">{m.contribute_framing({ organizer, name })}</p>
	{/if}

	<!--
		TWO FORMS, ON PURPOSE, AND THE SPLIT IS A PRIVACY DECISION.

		The picker is a GET form so that a contributor with no JavaScript can
		choose an anchor and get the right pair of labels back. The writing form
		is a separate POST, so the GET can never carry a message body up into a
		query string — and therefore never into a web server's access log, which
		TECH.md §6 forbids absolutely ("No message content in logs. Ever.").

		With JavaScript the GET never fires: choosing a radio sets state and the
		fields open in place.
	-->
	<form method="GET" class="picker-form">
		<AnchorPicker
			{anchors}
			{name}
			bind:selected={draft.promptId}
			onselect={(id) => {
				draft.promptId = id;
				sendProblem = null;
			}}
		/>
		<noscript>
			<button type="submit" class="continue">{m.contribute_continue()}</button>
		</noscript>
	</form>

	<form
		method="POST"
		class="write"
		use:enhance={() => {
			sending = true;
			return async ({ result, update }) => {
				sending = false;
				// The draft is cleared only once the message is actually with the
				// server. Any other outcome — offline, 502, a closed link — leaves
				// every word exactly where it was.
				if (result.type === 'success') clearDraft(store, token);
				await update({ reset: false });
			};
		}}
	>
		<input type="hidden" name="prompt_id" value={draft.promptId ?? ''} />
		<input type="hidden" name="author_timezone" value={timezone} />

		{#if chosen && field1 && field2}
			{#if example}
				<WorkedExample text={example} />
			{/if}

			<ScaffoldField
				id="what-happened"
				fieldName={field1.key}
				label={field1.label(name)}
				hint={field1.hint?.(name)}
				bind:value={draft.whatHappened}
				lines={4}
				onchange={() => (sendProblem = null)}
				onsettle={settle}
			/>

			{#if visibleNudge === 'more_detail'}
				<NudgeNote nudge={visibleNudge} ondismiss={dismissNudge} />
			{/if}

			<ScaffoldField
				id="why-it-mattered"
				fieldName={field2.key}
				label={field2.label(name)}
				hint={field2.hint?.(name)}
				bind:value={draft.whyItMattered}
				lines={3}
				onchange={() => {}}
				onsettle={settle}
			/>

			{#if visibleNudge === 'one_time'}
				<NudgeNote nudge={visibleNudge} ondismiss={dismissNudge} />
			{/if}

			<div class="who-from">
				<label class="label" for="author-name">{m.contribute_name_label()}</label>
				<p class="hint" id="author-name-hint">{m.contribute_name_hint({ name })}</p>
				<input
					id="author-name"
					name="author_name"
					type="text"
					autocomplete="name"
					bind:value={draft.authorName}
					aria-describedby="author-name-hint"
				/>
			</div>

			<!-- JS-only: the compressor is the point, and a raw 4 MB upload over a
			     mobile connection is not a graceful degradation. Its absence costs
			     the photo and never the message. -->
			<PhotoAttach uploadPath="{page.url.pathname}/media" />
		{:else}
			<p class="start-hint">{m.contribute_start_hint()}</p>
		{/if}

		<!-- Nothing at all before an anchor is chosen: no coach line with no boxes
		     above it, no send pill, and no empty box of whitespace either. The
		     failure sentences are the one thing that must still render without a
		     chosen anchor, because a no-JS POST comes back with no `?prompt_id=`
		     and the contributor has to be told what happened. -->
		{#if ready || failure}
			<footer class="send">
				{#if ready}
					<p class="coach">{m.contribute_coach({ name })}</p>

					<!--
						THE ORGANIZER READS EVERY MESSAGE, AND THE CONTRIBUTOR IS TOLD SO,
						HERE, BEFORE SHE SENDS.

						The organizer is told this plainly ("Nothing anyone writes reaches
						Ananya until you have read it"). The contributor was told the
						opposite shape — "So Ananya knows who this is from", "It sits in
						Ananya's vault until the day" — and nothing on this page mentioned
						the organizer at all. Moderation is right and it stays; the
						undisclosed residue is not, and the cost of the omission is not lost
						contributions but self-censorship: PROMPTS.md §2-5 deliberately ask
						for intimate, specific disclosures, and a person who learns later
						that a cousin read it will write the generic praise IDEA.md §3
						Problem 3 exists to defeat.

						FRAMED AS THE PROTECTION IT IS, not as surveillance, because that is
						what it is for — an open "write anything to this person" link is an
						abuse vector (FEATURES.md §4.6) and the reading is what keeps
						something cruel out of a grieving person's vault.

						NEAR SEND, AND NOT ON THE SENT PANEL. DESIGN.md §7 owns that beat as
						choreography, and a disclosure that arrives after the words are gone
						is not a disclosure.
					-->
					<p class="protection">
						{organizer
							? m.contribute_moderation({ organizer, name })
							: m.contribute_moderation_unnamed({ name })}
					</p>
				{/if}

				{#if sendProblem === 'anchor'}
					<p class="problem" role="status" aria-live="polite">{m.contribute_start_hint()}</p>
				{:else if sendProblem === 'empty' || failure === 'empty'}
					<p class="problem" role="status" aria-live="polite">{m.contribute_error_empty()}</p>
				{:else if failure === 'busy'}
					<p class="problem" role="status" aria-live="polite">{m.contribute_error_busy()}</p>
				{:else if failure === 'link'}
					<p class="problem" role="status" aria-live="polite">{m.contribute_error_link()}</p>
				{:else if failure === 'generic'}
					<p class="problem" role="status" aria-live="polite">{m.contribute_error_generic()}</p>
				{/if}

				{#if ready}
					<!--
						HIDDEN UNTIL AN ANCHOR IS CHOSEN, AND NEVER `disabled` AFTER THAT.
						Those are different mechanisms and only one of them is allowed:
						PROMPTS.md §4 — "Neither blocks submission, ever" — so from the
						moment the boxes exist the button is pressable no matter how short
						or how generic what is in them is. What it is NOT is a full-width
						ink pill on an empty first paint, promising a send with nothing to
						send; with JavaScript off that button posted an empty body and
						answered a first-time contributor with an error.

						The click handler below refuses only two things, and says which:
						no anchor picked yet (so no boxes are open — focus goes to the
						picker), or an empty first box, which is the same 22023
						`submit_contribution` raises (focus goes to that box). It is a check
						for "is there anything here", not for whether it is good enough.
						The 'anchor' branch is now unreachable from this button and is kept
						because `submitProblem` is the one definition of sendability.
					-->
					<button
						type="submit"
						class="primary"
						onclick={(event) => {
							const problem = submitProblem($state.snapshot(draft));
							if (problem === null) return;
							event.preventDefault();
							sendProblem = problem;
							const target =
								problem === 'anchor'
									? document.querySelector<HTMLInputElement>('input[name="prompt_id"]')
									: document.getElementById('what-happened');
							target?.focus();
						}}
					>
						{sending ? m.contribute_submit_sending() : m.contribute_submit({ name })}
					</button>

					<p class="reassure">{m.contribute_no_account()}</p>
					{#if restored && store && draft.whatHappened.length > 0}
						<p class="reassure">{m.contribute_saved_locally()}</p>
					{/if}
				{/if}
			</footer>
		{/if}
	</form>
{/if}

<style>
	.picker-form,
	.write {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-lg);
	}

	/*
	 * The framing line sits directly under the header, in the same quiet register
	 * as the occasion line above it — it is orientation, not an announcement, and
	 * it must not compete with the anchors that are the actual work of the page.
	 * `-lg` pulls it up against the header it belongs to, out of the layout's
	 * uniform column gap.
	 */
	.framing {
		margin: calc(-1 * var(--av-space-lg)) 0 0;
		max-inline-size: var(--av-measure-prose);
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.start-hint {
		margin: 0;
		font-family: var(--av-type-ui-base-family);
		font-size: var(--av-type-ui-base-size);
		line-height: var(--av-type-ui-base-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.who-from .label {
		display: block;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
	}

	/*
	 * No `opacity` — see the note in ScaffoldField.svelte. The contrast gate
	 * runs on the token at generation time; multiplying alpha over it in a
	 * component puts the result past the last thing that checks.
	 */
	.who-from .hint {
		margin: var(--av-space-xxs) 0 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		color: var(--av-colour-ink-dim);
		text-wrap: pretty;
	}

	.who-from input {
		display: block;
		inline-size: 100%;
		margin-block-start: var(--av-space-sm);
		min-block-size: var(--av-layout-control-height);
		padding: var(--av-space-md) var(--av-layout-row-padding-x);
		border: 1px solid var(--av-colour-edge);
		border-radius: var(--av-radius-input);
		background: var(--av-colour-ground);
		color: var(--av-colour-ink);
		font-family: var(--av-type-prose-input-family);
		font-size: var(--av-type-prose-input-size);
		line-height: var(--av-type-prose-input-line-height);
	}

	.who-from input:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 1px;
		border-color: var(--av-colour-ink);
	}

	.send {
		display: flex;
		flex-direction: column;
		gap: var(--av-space-md);
		margin-block-start: var(--av-space-base);
	}

	.coach,
	.protection,
	.reassure,
	.problem {
		margin: 0;
		font-family: var(--av-type-ui-small-family);
		font-size: var(--av-type-ui-small-size);
		line-height: var(--av-type-ui-small-line-height);
		text-wrap: pretty;
	}

	.coach {
		color: var(--av-colour-ink-dim);
		max-inline-size: var(--av-measure-prose);
	}

	/*
	 * Same size and colour as the coach line above it, deliberately. This is a
	 * true thing a contributor is entitled to know, not a warning and not fine
	 * print: bolder would make the organizer's reading feel like a threat, and
	 * smaller would make a disclosure something to be found.
	 */
	.protection {
		color: var(--av-colour-ink-dim);
		max-inline-size: var(--av-measure-prose);
	}

	.problem {
		color: var(--av-colour-ink-muted);
	}

	.reassure {
		color: var(--av-colour-ink-dim);
		text-align: center;
	}

	/*
	 * The artboard's ink pill. `min-block-size` and padding, never `height`, so
	 * "Send to Ananya" at 200% wraps to two lines and the button grows around it
	 * instead of clipping (DESIGN.md §11).
	 */
	.primary,
	.continue {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		inline-size: 100%;
		min-block-size: var(--av-layout-control-height);
		padding: var(--av-space-md) var(--av-space-xl);
		border: 1px solid var(--av-colour-ink);
		border-radius: var(--av-radius-pill);
		background: var(--av-colour-ink);
		color: var(--av-colour-surface);
		font-family: var(--av-type-ui-large-family);
		font-size: var(--av-type-ui-large-size);
		line-height: var(--av-type-ui-large-line-height);
		text-align: center;
		text-wrap: pretty;
		cursor: pointer;
		transition: opacity var(--av-duration-micro-tap) var(--av-ease-micro-tap);
	}

	.primary:active {
		opacity: 0.9;
	}

	.primary:focus-visible,
	.continue:focus-visible {
		outline: 2px solid var(--av-colour-ink);
		outline-offset: 3px;
	}
</style>
