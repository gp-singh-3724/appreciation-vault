/**
 * The drift guard.
 *
 * web/ and worker/ are deliberately independent npm packages ("no npm
 * workspaces, no root package.json" — web/package.json), so four crypto modules
 * exist twice. Duplication is tolerable for a type or a constant and NOT
 * tolerable here: two copies of an envelope format that drift by one byte
 * produce a web app that cannot read what the worker sealed, discovered by a
 * user whose vault will not open.
 *
 * So the copies are byte-identical and this test says so. If a future change
 * touches one, this goes red until it touches the other — which is the cheapest
 * available substitute for a shared package, and strictly better than a comment
 * asking people to remember.
 *
 * If the web app ever needs a genuinely different implementation, the honest
 * move is to delete this test in the same commit, with a note saying why.
 */
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

/**
 * Paths are relative to the worker package root, which is vitest's cwd. Each
 * file is asserted non-empty first, so a moved directory fails loudly instead
 * of comparing two empty strings and passing.
 */
const SHARED = ['envelope.ts', 'keywrapper.ts', 'cache.ts', 'vault-keys.ts'] as const;

function read(path: string): string {
  const text = readFileSync(path, 'utf8');
  if (text.length < 500) {
    throw new Error(`${path} is missing or implausibly short (${text.length} bytes)`);
  }
  return text;
}

describe('web and worker crypto copies do not drift', () => {
  for (const file of SHARED) {
    it(`${file} is byte-identical in both packages`, () => {
      const worker = read(`src/crypto/${file}`);
      const web = read(`../web/src/lib/server/crypto/${file}`);
      expect(web).toBe(worker);
    });
  }

  it('every shared copy says it is a canonical copy', () => {
    for (const file of SHARED) {
      expect(read(`src/crypto/${file}`)).toContain('CANONICAL COPY');
    }
  });

  it('rotation.ts is worker-only and has no web copy', () => {
    // Re-encrypting a vault is a batch job. If this ever appears in the web
    // package, something is doing it inside a request.
    expect(() => read('../web/src/lib/server/crypto/rotation.ts')).toThrow();
  });
});
