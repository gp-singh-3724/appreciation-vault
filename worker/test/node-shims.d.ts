/**
 * The worker compiles against `@cloudflare/workers-types` only — a Worker has
 * no `node:child_process`. The one place that needs it is `test/live-stack.ts`,
 * which shells out to `psql` to stage scheduler fixtures on the local stack
 * (schema `app` is deliberately unreachable over PostgREST, so the fixtures
 * cannot be set up through HTTP). Declaring just the one function keeps
 * `@types/node` — and its known global conflicts with workers-types — out of
 * the worker's typecheck.
 *
 * Ambient declaration only: never imported at runtime, never picked up by
 * vitest (its include is `*.test.ts`).
 */
declare module 'node:child_process' {
  export interface ExecFileSyncOptions {
    readonly encoding: 'utf8';
    readonly input?: string;
    readonly stdio?: ReadonlyArray<'pipe' | 'ignore' | 'inherit'>;
    readonly timeout?: number;
  }
  export function execFileSync(
    file: string,
    args: readonly string[],
    options: ExecFileSyncOptions,
  ): string;
}
