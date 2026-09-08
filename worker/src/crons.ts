/**
 * The cron strings, in their own module.
 *
 * They must match `triggers.crons` in wrangler.jsonc string for string —
 * `ScheduledController.cron` is compared against them literally.
 *
 * They live here rather than in index.ts because workerd treats every named
 * export of the entry module as an entrypoint: exporting a plain string
 * alongside `export default` fails the runtime at startup with
 * "the provided value is not of type 'function or ExportedHandler'".
 * The entry module exports the handler and nothing else.
 */

/** Poll the scheduled_jobs table. TECH.md §5. */
export const CRON_QUEUE = '* * * * *';

/** The heartbeat, off the queue on purpose. TECH.md §7.1. */
export const CRON_HEARTBEAT = '*/5 * * * *';

/** tz_recompute (§7.1 rule 2), then keepalive (§7.0 gotcha 1). */
export const CRON_NIGHTLY = '8 3 * * *';
