/**
 * One locale-resolution contract for every surface that compiles Paraglide.
 *
 * WHY THIS FILE EXISTS. The options used to live only in `vite.config.ts`, while
 * `package.json`'s `i18n:compile` (and therefore `npm run check`, and therefore
 * CI) invoked the CLI with no options at all. So two different runtimes were
 * generated from one catalogue: the build shipped `cookie → preferredLanguage →
 * baseLocale` reading `av_locale`, and the typechecked tree had `cookie →
 * globalVariable → baseLocale` reading `PARAGLIDE_LOCALE`. A locale bug of the
 * exact kind this product cannot afford — "nobody can reach hi.json" — is
 * invisible in that gap, because the file being checked is not the file being
 * served. Both the CLI and `paraglideVitePlugin()` load this config from the
 * project directory, so it is now one source of truth. (The plugin's inline
 * options still win over it by precedence; they say the same thing.)
 *
 * THE STRATEGY, in order, and each step is a product decision:
 *
 *   1. `cookie` — the contributor's own one tap, written by the self-labelling
 *      switch on /c (`LocaleSwitch.svelte`, `hooks.server.ts`). It is first
 *      because an explicit choice outranks every guess, for the life of the
 *      cookie, on a phone that may be shared and may have the "wrong" system
 *      language for the person holding it right now.
 *
 *   2. `preferredLanguage` — Accept-Language, AS A HINT AND ONLY AS A HINT. It
 *      is the best opening guess for a first-time visitor arriving from
 *      WhatsApp with no cookie, and it is why a Hindi-set phone now lands on
 *      Hindi instead of on English. It is not trusted beyond that: an in-app
 *      webview's header is not a statement about the human, which is exactly
 *      why the switch sits above it and wins.
 *
 *   3. `baseLocale` — `en`. The end of the chain, never a silent default for a
 *      person whose phone said otherwise.
 *
 * NO `url` STRATEGY, deliberately. A contributor link is a bare opaque token
 * (`TECH.md` §6); prefixing it with /en or /hi would rewrite every link already
 * pasted into a WhatsApp thread (§7.2) and would put a locale in a path that is
 * supposed to carry nothing but a secret.
 *
 * NO `localStorage` STRATEGY. The cookie is what the server can read before the
 * first byte, and a locale resolved only after hydration is a flash of the wrong
 * language on the one screen a person sees exactly once.
 */

/** @type {import('@inlang/paraglide-js').ParaglideConfig} */
export default {
	strategy: ['cookie', 'preferredLanguage', 'baseLocale'],
	cookieName: 'av_locale'
};
