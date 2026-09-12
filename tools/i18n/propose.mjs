/**
 * Draft an extraction plan for one component, for a human to review.
 *
 * It proposes; `extract.mjs` applies. Anything it is not sure about it reports
 * as SKIPPED rather than guessing, because a wrong `find` would rewrite markup
 * nobody looked at. In particular it never touches a string containing `{`:
 * interpolation decides where a `{name}` goes in a translated sentence, and
 * that is a judgement about the sentence, not about the syntax.
 *
 *   node tools/i18n/propose.mjs <file> <keyPrefix> > plan.json
 */
import { readFileSync } from 'node:fs';

const [file, prefix] = process.argv.slice(2);
const src = readFileSync(file, 'utf8');
// Comments hold prose that is not copy; never extract from them.
const masked = src.replace(/<!--[\s\S]*?-->/g, (m) => ' '.repeat(m.length))
                  .replace(/\/\*[\s\S]*?\*\//g, (m) => ' '.repeat(m.length));

const slug = (t) => t.toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '').split('_').slice(0, 5).join('_');
const keys = [];
const skipped = [];
const seen = new Set();

function add(key, en, find, replace) {
  if (seen.has(find)) return;
  if (masked.split(find).length - 1 !== 1) { skipped.push(`${key}: "${find.slice(0,50)}" not unique`); return; }
  seen.add(find);
  keys.push({ key, en, find, replace });
}

for (const m of masked.matchAll(/\b(title|lede|eyebrow|label|shareLabel|hint|placeholder)="([^"]{4,})"/g)) {
  const [, prop, text] = m;
  if (text.includes('{')) { skipped.push(`${prop}="${text.slice(0,40)}…" has interpolation`); continue; }
  add(`${prefix}_${prop}_${slug(text)}`.slice(0, 60), text, m[0], `${prop}={m.${`${prefix}_${prop}_${slug(text)}`.slice(0,60)}()}`);
}

for (const m of masked.matchAll(/>(\s*)([A-Z][^<>{}]{8,}?)(\s*)</g)) {
  const text = m[2].trim();
  if (!/[a-z]/.test(text)) continue;
  const key = `${prefix}_${slug(text)}`.slice(0, 60);
  add(key, text.replace(/\s+/g, ' '), m[0], `>${m[1]}{m.${key}()}${m[3]}<`);
}

console.error(`${file}: ${keys.length} proposed, ${skipped.length} skipped`);
for (const s of skipped) console.error(`  SKIP ${s}`);
console.log(JSON.stringify({ file, imports: true, keys }, null, 2));
