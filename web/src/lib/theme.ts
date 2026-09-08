/**
 * DESIGN.md §5.1 — "Dark mode is not a variant here. It is the primary mode,
 * because this app's most important hour is 2-4am."
 *
 * The value is resolved once per request from a cookie and stamped straight
 * into the `<html data-theme>` attribute, so the first painted frame is already
 * correct. There is no client-side detect-then-swap step anywhere.
 */

export const THEME_COOKIE = 'av_theme';

export type Theme = 'dark' | 'light';

/** Dark is the authored, primary mode. Light is the alternate. */
export const DEFAULT_THEME: Theme = 'dark';

/**
 * Anything other than an explicit opt-in to light resolves to dark: a missing
 * cookie, a stale value, a tampered value.
 */
export function themeFromCookie(value: string | undefined): Theme {
	return value === 'light' ? 'light' : DEFAULT_THEME;
}

/** A year. The choice is a preference, not a session. */
export const THEME_COOKIE_MAX_AGE = 60 * 60 * 24 * 365;
