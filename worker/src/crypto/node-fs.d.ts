/**
 * Minimal ambient declarations for the two Node APIs the tests in this
 * directory need. Nothing under src/ outside a `.test.ts` may use them.
 *
 * worker/tsconfig.json pins `types: ["@cloudflare/workers-types"]` — correctly,
 * because the worker runs on workerd and must not compile against Node globals.
 * @types/node is therefore absent, and adding it would mean editing
 * worker/package.json, which belongs to another area of this build.
 *
 * Declaring exactly two things keeps that runtime boundary honest: a stray
 * `fs.writeFileSync` or `process.exit` in production code is still a compile
 * error, because neither is declared here.
 */
declare module 'node:fs' {
  export function readFileSync(path: string, encoding: 'utf8'): string;
}

/** Used only by live.test.ts, to find the local stack and skip without it. */
declare const process: {
  readonly env: Readonly<Record<string, string | undefined>>;
};
