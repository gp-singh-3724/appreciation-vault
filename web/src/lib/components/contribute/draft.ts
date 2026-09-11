/**
 * The contributor's draft, and the only definition of "can this be sent".
 *
 * Two jobs:
 *
 * 1. SURVIVE A FLAKY CONNECTION. A contributor on an Indian mobile network is
 *    one tunnel away from losing everything they just typed, and there is no
 *    account to recover it from — TECH.md §8: contributors never authenticate.
 *    So the draft is written to localStorage on every keystroke-ish change and
 *    read back on load.
 *
 * 2. DECIDE SUBMISSION, AND NOTHING ELSE DECIDES IT. `canSubmit()` looks at one
 *    thing: is there anything in the first field. It does not import `nudge.ts`
 *    and must never learn to. PROMPTS.md §4 — "Neither blocks submission,
 *    ever" — is enforced here by the shape of the code, not by a comment.
 *
 * NO IMPORTS ON PURPOSE, same reasoning as nudge.ts: `node --test` loads this
 * file directly. The storage handle is injected rather than reached for, so the
 * persistence path is testable without a DOM.
 */

import type { NudgeId } from './nudge';

/** Bumped if the stored shape changes; an unrecognised version is discarded. */
export const DRAFT_VERSION = 1;

export interface ContributionDraft {
	/** DB anchor id (`anchor.showed_up`, …), or null before one is picked. */
	promptId: string | null;
	whatHappened: string;
	whyItMattered: string;
	authorName: string;
	/**
	 * PROMPTS.md §4 — "The nudge appears once, is dismissible, and never
	 * repeats." Stored in the draft rather than in component state so that
	 * reloading the page after a dropped connection does not resurrect a nudge
	 * the contributor has already answered or waved away.
	 */
	nudgeShown: NudgeId | null;
	nudgeSettled: boolean;
}

export function emptyDraft(): ContributionDraft {
	return {
		promptId: null,
		whatHappened: '',
		whyItMattered: '',
		authorName: '',
		nudgeShown: null,
		nudgeSettled: false
	};
}

/**
 * THE ONLY GATE ON SUBMISSION.
 *
 * `submit_contribution` (supabase/migrations/0003_functions.sql) raises on an
 * empty `what_happened`, so this mirrors the one server-side requirement and
 * adds nothing of its own. In particular it ignores `whyItMattered`: the second
 * field carries the meaning, but a message that is only an event still holds a
 * fact the reader cannot argue with (PROMPTS.md §1), and demanding both fields
 * would be exactly the block §4 forbids.
 */
export function canSubmit(draft: ContributionDraft): boolean {
	return submitProblem(draft) === null;
}

/**
 * WHY a draft cannot be sent, so the page can say the true thing.
 *
 * Two states, two sentences, two focus targets. Before this was one function
 * and one message, "Write something in the first box" fired for a contributor
 * who had not picked an anchor yet — and the first box it named did not exist
 * on the screen, so the focus call went nowhere and the message was wrong.
 *
 *   'anchor'  nothing is chosen, so no boxes are open. Say "pick one above"
 *             and put focus on the picker.
 *   'empty'   an anchor is chosen and the first box is blank. Say so, and put
 *             focus in that box.
 *
 * Still not a quality judgement of any kind (PROMPTS.md §4).
 */
export type SubmitProblem = 'anchor' | 'empty';

export function submitProblem(draft: ContributionDraft): SubmitProblem | null {
	if (draft.promptId === null) return 'anchor';
	if (draft.whatHappened.trim().length === 0) return 'empty';
	return null;
}

/* ── persistence ───────────────────────────────────────────────────────── */

/** The slice of `Storage` used here, so tests can pass a Map-backed stub. */
export interface DraftStore {
	getItem(key: string): string | null;
	setItem(key: string, value: string): void;
	removeItem(key: string): void;
}

/**
 * FNV-1a over the link secret.
 *
 * The key is derived rather than literal because TECH.md §6 classes the link
 * token as a secret; writing it into a localStorage key would leave a second,
 * longer-lived copy of it lying around on a shared family phone long after the
 * tab is closed. A 32-bit digest is plenty to tell two drafts apart on one
 * device and is not a credential if it leaks.
 */
export function draftKey(token: string): string {
	let h = 0x811c9dc5;
	for (let i = 0; i < token.length; i++) {
		h ^= token.charCodeAt(i);
		h = Math.imul(h, 0x01000193) >>> 0;
	}
	return `av.contribute.${h.toString(36)}`;
}

export function loadDraft(store: DraftStore | null, token: string): ContributionDraft {
	if (!store) return emptyDraft();
	let raw: string | null = null;
	try {
		raw = store.getItem(draftKey(token));
	} catch {
		// Private mode, disabled storage, quota. Never fatal: a draft that
		// cannot be restored is a nuisance, a page that will not render is a
		// lost message.
		return emptyDraft();
	}
	if (!raw) return emptyDraft();

	try {
		const parsed: unknown = JSON.parse(raw);
		if (typeof parsed !== 'object' || parsed === null) return emptyDraft();
		const d = parsed as Record<string, unknown>;
		if (d.v !== DRAFT_VERSION) return emptyDraft();
		return {
			promptId: typeof d.promptId === 'string' ? d.promptId : null,
			whatHappened: typeof d.whatHappened === 'string' ? d.whatHappened : '',
			whyItMattered: typeof d.whyItMattered === 'string' ? d.whyItMattered : '',
			authorName: typeof d.authorName === 'string' ? d.authorName : '',
			nudgeShown:
				d.nudgeShown === 'more_detail' || d.nudgeShown === 'one_time' ? d.nudgeShown : null,
			nudgeSettled: d.nudgeSettled === true
		};
	} catch {
		return emptyDraft();
	}
}

export function saveDraft(store: DraftStore | null, token: string, draft: ContributionDraft): void {
	if (!store) return;
	try {
		store.setItem(draftKey(token), JSON.stringify({ v: DRAFT_VERSION, ...draft }));
	} catch {
		// Quota or a locked-down browser. The in-memory draft is unaffected and
		// the contributor can still send; swallowing is correct here.
	}
}

export function clearDraft(store: DraftStore | null, token: string): void {
	if (!store) return;
	try {
		store.removeItem(draftKey(token));
	} catch {
		/* see saveDraft */
	}
}
