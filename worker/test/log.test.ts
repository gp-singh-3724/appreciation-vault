/**
 * TECH.md §6: "No message content in logs. Ever. Scrub at the logger, from the
 * first commit. Impossible to retrofit, because by then the leaks are already
 * written to disk."
 *
 * These tests are the enforcement. If one of them starts failing, the fix is
 * never to change the assertion.
 */
import { describe, expect, it } from 'vitest';
import { CRON_QUEUE } from '../src/crons';
import { handleFetch, handleScheduled } from '../src/handlers';
import { createLogger, errorFields } from '../src/log';
import { ADMIN_TOKEN, events, harness, healthRow, testEnv, tickRow } from './fakes';

function capture() {
  const lines: string[] = [];
  return { lines, sink: (line: string) => lines.push(line) };
}

const SECRET = 'you made me feel like I mattered when nobody else did';

describe('logger', () => {
  it('replaces any non-scalar field instead of stringifying it', () => {
    const { lines, sink } = capture();
    const log = createLogger({ level: 'debug', sink });

    // The type system rejects this; a cast is how it would ever happen in
    // practice, so that is what is tested.
    log.info('x', { body: { what_happened: SECRET } } as never);

    expect(lines[0]).not.toContain('mattered');
    expect(lines[0]).toContain('[redacted:non-scalar]');
  });

  it('truncates long strings', () => {
    const { lines, sink } = capture();
    createLogger({ level: 'debug', sink }).info('x', { note: 'a'.repeat(1000) });
    const record = JSON.parse(lines[0] ?? '{}') as { note: string };
    expect(record.note.length).toBeLessThanOrEqual(257);
  });

  it('honours the level threshold', () => {
    const { lines, sink } = capture();
    const log = createLogger({ level: 'warn', sink });
    log.debug('a');
    log.info('b');
    log.warn('c');
    expect(lines).toHaveLength(1);
  });
});

describe('errorFields', () => {
  it('drops the message of a PostgREST error, keeping only the code', () => {
    // PostgREST puts row values in `details`/`hint`, and a constraint violation
    // can quote an item body verbatim.
    const fields = errorFields({
      code: '23514',
      message: `check constraint violated: ${SECRET}`,
      details: SECRET,
      hint: SECRET,
    });

    expect(fields['error_code']).toBe('23514');
    expect(fields['error_message']).toBeNull();
    expect(JSON.stringify(fields)).not.toContain('mattered');
  });

  it('distinguishes an unreachable database from one that said no', () => {
    // supabase-js wraps a failed fetch in the PostgrestError shape with a blank
    // code. Both must stay content-free, but they are different incidents.
    const transport = errorFields({ code: '', message: 'TypeError: fetch failed', details: '', hint: '' });
    expect(transport['error_kind']).toBe('transport');
    expect(transport['error_code']).toBeNull();
    expect(transport['error_message']).toBeNull();
  });

  it('keeps the message of errors this codebase raises itself', () => {
    const fields = errorFields(new TypeError('cannot read x'));
    expect(fields['error_code']).toBe('TypeError');
    expect(fields['error_message']).toBe('cannot read x');
  });

  it('says nothing at all about a thrown non-Error', () => {
    expect(errorFields(SECRET)).toEqual({
      error_kind: 'unknown',
      error_code: null,
      error_message: null,
    });
  });
});

describe('end to end', () => {
  // These drive the REAL scheduler path — handleScheduled -> schedulerTick ->
  // the in-memory SchedulerRpc — not a mocked job runner. The previous version
  // of this test drove `runClaimedJob` from a port that called RPCs which did
  // not exist, so it proved the scrub over a code path production never took.

  it('a tick whose per-job result carries content never writes it to the log', async () => {
    const h = harness();
    h.rpc.ticks = [
      tickRow({
        ok: 2,
        failed: 1,
        results: [
          // `app.run_job` returns `result` as an opaque blob. Payloads are IDs
          // only (FEATURES.md §3) — but the logger must not be the thing that
          // assumes so, and a reveal result quoting an item body must not leak.
          { job_id: 1, handled: true, job_type: 'reveal', result: { revealed: 3, body: SECRET } },
          { job_id: 2, held: true, reason: SECRET },
          { job_id: 3, handled: false, job_type: SECRET },
        ],
      }),
    ];
    await handleScheduled(CRON_QUEUE, testEnv(), h.deps);

    const all = h.lines.join('\n');
    expect(all).not.toContain('mattered');
    expect(events(h.lines)).toContain('tick');
    // The held job was counted and paged, with a count and never the reason.
    expect(events(h.lines)).toContain('tick.held_for_human');
  });

  it('a PostgREST failure mid-tick logs the code and nothing that could quote a row', async () => {
    const h = harness();
    h.rpc.ticks = [{ code: '23514', message: `check constraint violated: ${SECRET}`, details: SECRET, hint: SECRET }];

    await expect(handleScheduled(CRON_QUEUE, testEnv(), h.deps)).rejects.toMatchObject({ code: '23514' });
    const all = h.lines.join('\n');
    expect(all).not.toContain('mattered');
    expect(all).toContain('"error_code":"23514"');
  });

  it('a health probe failure is logged code-only and the response body carries no message', async () => {
    const h = harness();
    h.rpc.health = { code: 'PGRST202', message: SECRET, details: SECRET, hint: SECRET };
    const res = await handleFetch(
      new Request('https://worker.test/health', { headers: { authorization: `Bearer ${ADMIN_TOKEN}` } }),
      testEnv(),
      h.deps,
    );
    expect(res.status).toBe(503);
    expect(await res.text()).not.toContain('mattered');
    expect(h.lines.join('\n')).not.toContain('mattered');
  });

  it('the admin summary of a tick is scalars only', async () => {
    const h = harness();
    h.rpc.health = healthRow();
    h.rpc.ticks = [tickRow({ ok: 1, results: [{ job_id: 7, handled: true, job_type: 'reveal', result: { body: SECRET } }] })];
    const res = await handleFetch(
      new Request('https://worker.test/admin/run', {
        method: 'POST',
        headers: { authorization: `Bearer ${ADMIN_TOKEN}`, 'content-type': 'application/json' },
        body: JSON.stringify({ cron: CRON_QUEUE }),
      }),
      testEnv(),
      h.deps,
    );
    const body = await res.text();
    expect(res.status).toBe(200);
    expect(body).not.toContain('mattered');
    for (const value of Object.values(JSON.parse(body) as Record<string, unknown>)) {
      expect(['string', 'number']).toContain(typeof value);
    }
  });
});
