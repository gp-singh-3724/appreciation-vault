/**
 * TECH.md §6: "No message content in logs. Ever. Scrub at the logger, from the
 * first commit. Impossible to retrofit, because by then the leaks are already
 * written to disk."
 *
 * These tests are the enforcement. If one of them starts failing, the fix is
 * never to change the assertion.
 */
import { describe, expect, it } from 'vitest';
import { createLogger, errorFields } from '../src/log';
import { runClaimedJob } from '../src/jobs/runner';
import { FakePort, RUN_AT, revealJobRow, testContext } from './fakes';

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
  it('a full job run never writes the payload to the log', async () => {
    const { lines, sink } = capture();
    const port = new FakePort();
    const { ctx } = testContext(RUN_AT, port);
    const log = createLogger({ level: 'debug', sink });

    await runClaimedJob(
      revealJobRow({
        // Payloads are IDs only (FEATURES.md §3) — but the logger must not be
        // the thing that assumes so.
        payload: { collection_id: '22222222-2222-4222-8222-222222222222', body: SECRET },
      }),
      { ...ctx, log },
    );

    const all = lines.join('\n');
    expect(all).not.toContain('mattered');
    expect(all).toContain('job.finished');
  });
});
