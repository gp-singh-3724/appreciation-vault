/**
 * Keeps the Supabase project awake — the Auth half.
 *
 * TECH.md §7.0 gotcha 1 — "Supabase free projects pause after 7 days of
 * inactivity. A 12-tester/14-day closed test will have quiet days, and a paused
 * project means a tester hits an error. Keep a cron ping alive, or go Pro."
 *
 * The Postgres half needs no code of its own: `scheduler_tick` hits the
 * database every minute, and a project that is being ticked is not idle. This
 * touches Auth (GoTrue), which the tick does not, and which magic-link login
 * depends on.
 *
 * Not a database call, so it lives outside `SchedulerRpc`: GoTrue's health
 * endpoint is unauthenticated and returns no user data.
 *
 * Failure is reported as `null` and never thrown — a flaky auth probe must not
 * fail the nightly invocation that also ticks the queue.
 *
 * Delete this the day the project moves to Supabase Pro.
 */
export async function pingAuthHealth(
  supabaseUrl: string,
  fetchImpl: typeof fetch = fetch,
): Promise<number | null> {
  try {
    const response = await fetchImpl(`${supabaseUrl}/auth/v1/health`, { method: 'GET' });
    return response.status;
  } catch {
    return null;
  }
}
