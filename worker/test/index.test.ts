/**
 * The entry module is what Cloudflare actually loads, and it is the one file
 * the rest of the suite drives around rather than through. Two things can go
 * wrong there that no handlers test would notice:
 *
 *  1. It stops importing the real path. This is the bug that shipped: index.ts
 *     built a `SupabaseJobsPort` against RPCs that did not exist while
 *     `scheduler-tick.ts` had zero importers. The suite stayed green.
 *  2. It grows a named export. workerd treats every named export of the entry
 *     module as an entrypoint and refuses to start.
 */
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import * as entry from '../src/index';

const HERE = dirname(fileURLToPath(import.meta.url));

describe('src/index.ts', () => {
  it('exports the handler object and nothing else', () => {
    expect(Object.keys(entry)).toEqual(['default']);
    expect(typeof entry.default.scheduled).toBe('function');
    expect(typeof entry.default.fetch).toBe('function');
  });

  it('reaches the scheduler through handlers.ts and the 0007 wrappers, not a port of its own', () => {
    const source = readFileSync(resolve(HERE, '../src/index.ts'), 'utf8');
    expect(source).toMatch(/from '\.\/handlers'/);
    // The old wiring, by name. If any of these come back, the worker is once
    // again calling something PostgREST does not serve.
    for (const ghost of ['SupabaseJobsPort', 'claim_jobs', 'reveal_collection', 'worker_health', "schema: 'app'"]) {
      expect(source).not.toContain(ghost);
    }
  });

  it('the only RPC names in the scheduler path are the two migration 0007 exposes', () => {
    const files = ['../src/index.ts', '../src/handlers.ts', '../src/db/scheduler-tick.ts', '../src/db/client.ts'];
    const names = new Set<string>();
    for (const f of files) {
      const source = readFileSync(resolve(HERE, f), 'utf8');
      for (const m of source.matchAll(/rpc\(\s*'([a-z_]+)'/g)) names.add(m[1] ?? '');
    }
    expect([...names].sort()).toEqual(['scheduler_health', 'scheduler_tick']);
  });
});
