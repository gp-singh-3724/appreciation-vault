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
 *
 * Every trigger ticks the queue. The database does the rest (0004: `app.tick`
 * claims, runs, reaps and records the heartbeat in one call), so the three
 * strings differ only in what happens AFTER the tick.
 */

/** Tick the scheduled_jobs queue. TECH.md §5: polled every minute. */
export const CRON_QUEUE = '* * * * *';

/**
 * Tick, then supervise. Reads `scheduler_health` and throws if the heartbeat
 * that `app.tick` writes has gone stale, so Cloudflare records a failed
 * invocation even when no external probe is watching /health (TECH.md §7.1:
 * "a job every five minutes that must succeed").
 */
export const CRON_HEARTBEAT = '*/5 * * * *';

/**
 * Tick, then the Auth keepalive (§7.0 gotcha 1). The nightly tz recompute of
 * §7.1 rule 2 is the database's own `maintenance.recompute_reveals` job, run
 * by the tick like everything else.
 */
export const CRON_NIGHTLY = '8 3 * * *';
