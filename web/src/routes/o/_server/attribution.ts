/**
 * Who wrote, said once each.
 *
 * Since 0011 §1 the database tells the organizer the contributor's name on every
 * message they are being asked to judge (the branch app.person_visible was
 * missing). That turns on a second fact with it: `public.submit_contribution`
 * mints a FRESH person row for every submission, deliberately and permanently —
 * 0008 §2 removed the caller-supplied author id because an unauthenticated
 * caller who could claim to BE an existing person could plant a message "from" a
 * dead parent, which IDEA.md §6 calls the one failure this product cannot
 * survive. De-duplicating contributors is therefore not something the write path
 * can ever do.
 *
 * So it is done here, where it is only a sentence: one aunt who writes twice is
 * two person rows with one name, and "Priya, Priya and Arjun have written for
 * Ananya" reads as a bug in the product at the exact moment the organizer is
 * being told who loves this person. The reveal path already de-duplicates the
 * same way (`$lib/server/reveal/source.ts` — distinct names for the sealed
 * line); this is that rule on the organizer's side of the product.
 *
 * WHAT THIS DOES NOT CLAIM. Two different people who both type "Priya" collapse
 * into one name here, because nothing in the data can tell them apart — a
 * contributor never authenticates and has no identity beyond what they typed.
 * Under-naming is the right way to be wrong: the alternative prints the same name
 * twice, which reads as a defect, and neither version is a count of anything.
 * Nothing in this module produces a number for the screen (DESIGN.md §13).
 */

export interface Attributed {
	readonly authorName: string | null;
}

export interface Attribution {
	/** Distinct names, in the order they first wrote. Never a count. */
	readonly names: string[];
	/**
	 * Messages whose author the database did not disclose. Not de-duplicated,
	 * because there is nothing to de-duplicate by: an undisclosed author has no
	 * name to compare. Expected to be zero wherever 0011 is applied, and the
	 * surfaces still read correctly if it is not.
	 */
	readonly unnamed: number;
}

/** Case- and whitespace-insensitive, first spelling wins. */
export function attribution(messages: readonly Attributed[]): Attribution {
	const names: string[] = [];
	const seen = new Set<string>();
	let unnamed = 0;

	for (const message of messages) {
		const name = message.authorName?.trim() ?? '';
		if (name === '') {
			unnamed += 1;
			continue;
		}
		const key = name.replace(/\s+/g, ' ').toLocaleLowerCase();
		if (seen.has(key)) continue;
		seen.add(key);
		names.push(name);
	}

	return { names, unnamed };
}
