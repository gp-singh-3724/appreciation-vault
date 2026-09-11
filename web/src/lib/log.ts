/**
 * TECH.md §6 — "No message content in logs. Ever. Scrub at the logger, from the
 * first commit. Impossible to retrofit, because by then the leaks are already
 * written to disk."
 *
 * So this is the only logger in the web app, and it takes structured fields,
 * never a free-form string. The value type is deliberately narrow: you cannot
 * pass an object, which is how message bodies get logged by accident.
 *
 * Link tokens are secrets too (TECH.md §6 — only the hash is stored), so they
 * are never a field value. Log `token_present`, never the token.
 */

type Scalar = string | number | boolean | null;

export type LogFields = Record<string, Scalar>;

export type LogLevel = 'debug' | 'info' | 'warn' | 'error';

/**
 * Field names that must never appear. Not a scrubber — a tripwire. A scrubber
 * invites people to log content and trust it gets cleaned; this throws in dev
 * and drops the field in production.
 */
const FORBIDDEN = new Set([
	'body',
	'what_happened',
	'why_it_mattered',
	'message',
	'text',
	'content',
	'token',
	'vault_token',
	'collection_token',
	'email',
	'display_name'
]);

export function log(level: LogLevel, event: string, fields: LogFields = {}): void {
	const safe: LogFields = {};
	for (const [key, value] of Object.entries(fields)) {
		if (FORBIDDEN.has(key)) {
			// `import.meta.env` is Vite's; under `node --test` (tools/web-test-loader.mjs)
			// it is undefined, and a logger that throws on its own guard is worse
			// than one that drops the field.
			if (import.meta.env?.DEV) {
				throw new Error(
					`log("${event}"): field "${key}" may carry message content or a secret. TECH.md §6.`
				);
			}
			continue;
		}
		safe[key] = value;
	}

	const line = JSON.stringify({ level, event, ...safe });

	if (level === 'error') console.error(line);
	else if (level === 'warn') console.warn(line);
	else console.log(line);
}
