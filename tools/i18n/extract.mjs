/**
 * Move hardcoded English out of a component and into the catalogue.
 *
 * Not a codemod — it does no parsing and guesses nothing. It takes an explicit
 * list of {key, en, find, replace} and applies it, then writes the keys into
 * `messages/en.json` and records them as pending for every other locale. The
 * judgement (which strings are user-visible, what each key is called, where a
 * `{name}` goes) stays with the person calling it, because that judgement is
 * the actual work and a regex sweep over Svelte markup gets it wrong.
 *
 *   node tools/i18n/extract.mjs <plan.json>
 *
 * plan.json: { "file": "web/src/...", "keys": [ {key, en, find, replace}, ... ] }
 *
 * `find` must appear exactly once in the file, or it refuses — a replacement
 * that matched twice would silently rewrite something nobody looked at.
 */
import { readFileSync, writeFileSync } from 'node:fs';

const plan = JSON.parse(readFileSync(process.argv[2], 'utf8'));
const plans = Array.isArray(plan) ? plan : [plan];

const settings = JSON.parse(readFileSync('web/project.inlang/settings.json', 'utf8'));
const en = JSON.parse(readFileSync('web/messages/en.json', 'utf8'));
const pending = JSON.parse(readFileSync('web/messages/pending.json', 'utf8'));

let added = 0;
for (const p of plans) {
  let src = readFileSync(p.file, 'utf8');
  for (const { key, en: text, find, replace } of p.keys) {
    if (key in en) throw new Error(`${key} already exists in en.json`);
    const n = src.split(find).length - 1;
    if (n !== 1) throw new Error(`${p.file}: "${find.slice(0, 60)}" appears ${n} times, expected 1`);
    src = src.replace(find, replace);
    en[key] = text;
    added++;
  }
  if (p.imports && !src.includes("$lib/paraglide/messages")) {
    src = src.replace(/(<script[^>]*>\n)/, `$1\timport { m } from '$lib/paraglide/messages.js';\n`);
  }
  writeFileSync(p.file, src);
  console.log(`${p.file}: ${p.keys.length} string(s) extracted`);
}

writeFileSync('web/messages/en.json', JSON.stringify(en, null, 2) + '\n');
for (const locale of settings.locales) {
  if (locale === settings.baseLocale) continue;
  const list = new Set(pending[locale] ?? []);
  for (const p of plans) for (const { key } of p.keys) list.add(key);
  pending[locale] = [...list].sort();
}
writeFileSync('web/messages/pending.json', JSON.stringify(pending, null, 2) + '\n');
console.log(`\n${added} key(s) added to en.json, recorded pending for: ${settings.locales.filter(l => l !== settings.baseLocale).join(', ')}`);
