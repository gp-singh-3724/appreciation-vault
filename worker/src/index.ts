/**
 * Appreciation Vault — scheduled-jobs worker.
 *
 * TECH.md §5: "a `scheduled_jobs` table polled every minute. Boring, debuggable,
 * no new infra." This is that poller. The database does the work
 * (`public.scheduler_tick`, migration 0007); this file is the cron trigger that
 * asks it to, and the /health surface that lets something outside page a human
 * when it stops.
 *
 * See worker/README.md before running anything locally: `wrangler dev` does NOT
 * fire cron triggers.
 */
import type { Env } from './env';
import { handleFetch, handleScheduled } from './handlers';

// NOTE: this module exports the handler and NOTHING else. workerd treats every
// named export of the entry module as an entrypoint, so a stray `export const`
// here fails the runtime at startup. Logic lives in ./handlers, constants in
// ./crons.
export default {
  async scheduled(controller: ScheduledController, env: Env, ctx: ExecutionContext): Promise<void> {
    const work = handleScheduled(controller.cron, env);
    // Keep the isolate alive for the whole run, and still surface a throw so
    // Cloudflare records a failed invocation.
    ctx.waitUntil(work);
    await work;
  },

  async fetch(request: Request, env: Env): Promise<Response> {
    return handleFetch(request, env);
  },
} satisfies ExportedHandler<Env>;
