import type { LayoutServerLoad } from './$types';
import { THEME_COOKIE, themeFromCookie } from '$lib/theme';
import { getLocale } from '$lib/paraglide/runtime';

/**
 * Resolves the theme from the cookie on the server so that `data-theme` is
 * already correct in the first painted frame — no flash (DESIGN.md §5.1, dark
 * is the primary mode). `hooks.server.ts` writes the attribute onto `<html>`
 * from the same helper; this load hands the value to the client so a toggle can
 * read it without re-parsing the cookie.
 */
export const load: LayoutServerLoad = ({ cookies }) => {
	return {
		theme: themeFromCookie(cookies.get(THEME_COOKIE)),
		locale: getLocale()
	};
};
