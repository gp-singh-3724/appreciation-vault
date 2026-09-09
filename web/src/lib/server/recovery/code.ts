/**
 * The recovery code, and the handover code: one primitive, two uses.
 *
 * A recovery code is a piece of paper in a drawer for years. That single
 * sentence decides every choice in this file.
 *
 * ── The alphabet ─────────────────────────────────────────────────────────────
 *
 * Crockford base32: no I, no L, no O, no U. The excluded four are the ones that
 * a person misreads or mistypes from paper, and `U` is excluded so a random
 * code cannot spell an obscenity — someone will keep this in a drawer and show
 * it to a support agent.
 *
 * Normalisation is therefore not cosmetic. `O` becomes `0`, `I` and `L` become
 * `1`, case is folded, and every separator is dropped. Somebody reading their
 * own handwriting back at 2am gets in.
 *
 * ── The length ───────────────────────────────────────────────────────────────
 *
 * 24 characters = 120 bits. Well past any offline-guessing concern, and — more
 * to the point — past any ONLINE one: `redeem_recovery_code` looks the code up
 * by hash, so the only attack is guessing, and 120 bits is not guessable at any
 * request rate. That is what lets the redemption RPC be a normal
 * `authenticated` function instead of something exotic.
 *
 * Written as six groups of four. Groups are how people copy strings correctly;
 * the groups are dropped on the way in, so nothing depends on them surviving.
 *
 * ── What is never stored ─────────────────────────────────────────────────────
 *
 * Only `sha256(normalised)` reaches the database — the same posture as
 * `collection_link.token_hash` (TECH.md §6): the secret itself is never
 * persisted, so it cannot be read back to anyone, by us or by a stolen
 * snapshot. There is deliberately no label, no hint and no "last four": a hint
 * is a search key, and a search key over a small space is the space.
 *
 * The consequence is stated in the UI rather than hidden: a code is shown once
 * and can only be replaced, never recovered.
 */

import { sha256 } from '../crypto';

/** Crockford base32, minus the four ambiguous letters. */
const ALPHABET = '0123456789ABCDEFGHJKMNPQRSTVWXYZ';

/** 24 characters of the alphabet above = 120 bits. */
const CODE_LENGTH = 24;
const GROUP = 4;

/**
 * Two prefixes, so a support conversation can start with "which of the two did
 * you send me?" rather than with a guess. They are labels, not secrets, and
 * they are stripped by `normaliseCode` before hashing — so the prefix is not
 * part of the entropy and changing it later would not invalidate anything.
 */
export const RECOVERY_PREFIX = 'AVR';
export const HANDOVER_PREFIX = 'AVH';

export type CodeKind = 'recovery' | 'handover';

function prefixFor(kind: CodeKind): string {
	return kind === 'recovery' ? RECOVERY_PREFIX : HANDOVER_PREFIX;
}

/**
 * Rejection sampling, not modulo.
 *
 * 256 is not a multiple of 32 — it is, exactly, so modulo would in fact be
 * uniform here. It is written as rejection sampling anyway because the alphabet
 * is a constant that somebody will one day shorten (dropping a letter that
 * turned out to be confusable), and a modulo bias introduced by that edit would
 * be invisible in every test. The five-bit mask keeps it uniform for any
 * alphabet of 32; a shorter one rejects and redraws.
 */
function randomCharacters(count: number): string {
	let out = '';
	while (out.length < count) {
		const bytes = crypto.getRandomValues(new Uint8Array(count));
		for (const byte of bytes) {
			const index = byte & 0x1f;
			if (index >= ALPHABET.length) continue;
			out += ALPHABET[index];
			if (out.length === count) break;
		}
	}
	return out;
}

/**
 * A fresh code, formatted for a human to write down.
 *
 * `AVR-4K7M-P2XQ-...`. The formatting is for the eye only; `normaliseCode`
 * removes all of it before anything is hashed.
 */
export function mintCode(kind: CodeKind): string {
	const body = randomCharacters(CODE_LENGTH);
	const groups: string[] = [];
	for (let i = 0; i < body.length; i += GROUP) groups.push(body.slice(i, i + GROUP));
	return [prefixFor(kind), ...groups].join('-');
}

/**
 * Everything a person might type, reduced to the one canonical string that
 * gets hashed.
 *
 * Accepts: lower case, spaces, hyphens, the prefix or no prefix, `O` for `0`,
 * `I` or `l` for `1`. Rejects nothing here — validation is `isPlausibleCode`,
 * so that a typo produces "that code does not work" rather than a form error
 * about character classes, which tells an attacker where they got closer.
 */
export function normaliseCode(input: string): string {
	// Crockford's substitutions, and only those. `Q` is a real character of the
	// alphabet and is left alone.
	const upper = input.toUpperCase().replace(/O/g, '0').replace(/[IL]/g, '1');

	let out = '';
	for (const character of upper) {
		if (ALPHABET.includes(character)) out += character;
	}

	// The prefixes are labels, and they are made of alphabet characters, so
	// they survive the filter above and have to be removed — otherwise
	// "AVR-…" and "…" would hash differently and only one of the two would
	// work.
	//
	// Stripping is conditional on the LENGTH, not merely on the leading
	// characters: roughly one code in 32³ has a body that itself begins "AVR",
	// and stripping that unconditionally would silently break exactly those
	// codes, for exactly the people least able to work out why.
	for (const prefix of [RECOVERY_PREFIX, HANDOVER_PREFIX]) {
		if (out.length === CODE_LENGTH + prefix.length && out.startsWith(prefix)) {
			return out.slice(prefix.length);
		}
	}
	return out;
}

/**
 * Length only. Deliberately not "is this a real code" — that question is
 * answered by the database, and answered identically for a wrong code, a spent
 * code and a revoked one.
 */
export function isPlausibleCode(input: string): boolean {
	return normaliseCode(input).length === CODE_LENGTH;
}

/**
 * The 32 bytes that leave this process, as the `\x…` hex literal PostgREST
 * wants for a `bytea` argument.
 *
 * The code itself never goes to the database — not as an RPC parameter, not in
 * an error, not in a log line. If it did, it would sit in the Postgres
 * statement log of any deployment that has one turned on, which is the same
 * mistake as logging a link secret.
 */
export async function codeHashHex(input: string): Promise<string> {
	const digest = await sha256(new TextEncoder().encode(normaliseCode(input)));
	let hex = '';
	for (const byte of digest) hex += byte.toString(16).padStart(2, '0');
	return `\\x${hex}`;
}
