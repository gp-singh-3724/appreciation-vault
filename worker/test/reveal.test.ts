/**
 * TECH.md §7.1 — the reveal "deserves more test coverage than any other part of
 * the system." These run against a fake clock and a fake port: no Docker, no
 * Supabase, no cron trigger. `wrangler dev` cannot fire a cron at all, so this
 * file, not the dev server, is how the reveal path is exercised.
 */
import { describe, expect, it } from 'vitest';
import { runClaimedJob } from '../src/jobs/runner';
import { revealJob } from '../src/jobs/reveal';
import {
  COLLECTION_ID,
  FakePort,
  LATE_BUT_SAME_DAY,
  NOT_AFTER,
  RUN_AT,
  WRONG_DAY,
  revealJobRow,
  testContext,
} from './fakes';

describe('reveal', () => {
  it('fires at the scheduled instant', async () => {
    const { ctx, port } = testContext(RUN_AT);

    const outcome = await runClaimedJob(revealJobRow(), ctx);

    expect(outcome).toBe('done');
    expect(port.revealCalls).toHaveLength(1);
    expect(port.revealCalls[0]?.collectionId).toBe(COLLECTION_ID);
    expect(port.completed[0]?.outcome).toBe('done');
  });

  // Rule 3: "Arriving at 23:50 local is late but still a birthday."
  it('fires at 23:50 local, inside not_after', async () => {
    const { ctx, port } = testContext(LATE_BUT_SAME_DAY);

    const outcome = await runClaimedJob(revealJobRow(), ctx);

    expect(outcome).toBe('done');
    expect(port.revealCalls).toHaveLength(1);
  });

  // Rule 3: "00:10 the next day is the wrong day, and firing it is worse than
  // holding it. Past not_after -> needs_attention and page a human."
  it('holds at 00:10 the next local day and pages instead of firing', async () => {
    const { ctx, port } = testContext(WRONG_DAY);

    const outcome = await runClaimedJob(revealJobRow(), ctx);

    expect(outcome).toBe('needs_attention');
    expect(port.revealCalls).toHaveLength(0); // the handler never ran
    expect(port.completed[0]?.outcome).toBe('needs_attention');
    expect(port.failed).toHaveLength(0); // held, not failed: a retry must not fire it
  });

  it('holds one microsecond past not_after', async () => {
    const { ctx, port } = testContext(new Date(Date.parse(NOT_AFTER) + 1).toISOString());

    expect(await runClaimedJob(revealJobRow(), ctx)).toBe('needs_attention');
    expect(port.revealCalls).toHaveLength(0);
  });

  it('fires exactly at not_after', async () => {
    const { ctx, port } = testContext(NOT_AFTER);

    expect(await runClaimedJob(revealJobRow(), ctx)).toBe('done');
    expect(port.revealCalls).toHaveLength(1);
  });

  // Rule 1: idempotency comes from the guard. A replay must not double-reveal.
  it('is a no-op when the collection was already revealed', async () => {
    const port = new FakePort();
    port.revealResult = {
      already_revealed: true,
      revealed_item_count: 0,
      held_item_count: 0,
      rejected_item_count: 0,
    };
    const { ctx } = testContext(RUN_AT, port);

    const outcome = await runClaimedJob(revealJobRow(), ctx);

    expect(outcome).toBe('noop');
    expect(port.completed[0]?.outcome).toBe('noop');
    expect(port.failed).toHaveLength(0);
  });

  it('replaying the same job twice reveals once', async () => {
    const port = new FakePort();
    const { ctx } = testContext(RUN_AT, port);

    await runClaimedJob(revealJobRow(), ctx);
    port.revealResult = {
      already_revealed: true,
      revealed_item_count: 0,
      held_item_count: 0,
      rejected_item_count: 0,
    };
    const second = await runClaimedJob(revealJobRow(), ctx);

    expect(second).toBe('noop');
    expect(port.completed.map((c) => c.outcome)).toEqual(['done', 'noop']);
  });

  // Rule 4: "Incomplete moderation must never block a reveal."
  it('reveals what is approved when the organizer stopped short', async () => {
    const port = new FakePort();
    port.revealResult = {
      already_revealed: false,
      revealed_item_count: 9,
      held_item_count: 3,
      rejected_item_count: 0,
    };
    const { ctx } = testContext(RUN_AT, port);

    const outcome = await runClaimedJob(revealJobRow(), ctx);

    expect(outcome).toBe('done');
    expect(port.completed[0]?.outcome).toBe('done');
  });

  // STRATEGY.md §3: payment gates scheduling, not firing. Once the row exists
  // the reveal is unconditional — nothing in the handler may consult `paid`.
  it('completes even when every message was rejected', async () => {
    const port = new FakePort();
    port.revealResult = {
      already_revealed: false,
      revealed_item_count: 0,
      held_item_count: 0,
      rejected_item_count: 5,
    };
    const { ctx } = testContext(RUN_AT, port);

    expect(await runClaimedJob(revealJobRow(), ctx)).toBe('done');
  });

  it('rejects a payload that is not a collection id, without retrying blind', async () => {
    const port = new FakePort();
    const { ctx } = testContext(RUN_AT, port);

    const outcome = await runClaimedJob(revealJobRow({ payload: { collection_id: 'nope' } }), ctx);

    expect(outcome).toBe('failed');
    expect(port.revealCalls).toHaveLength(0);
    expect(port.failed[0]?.errorCode).toBe('bad_payload');
  });

  it('a job with no not_after is never treated as late', async () => {
    const { ctx, port } = testContext('2030-01-01T00:00:00.000Z');

    expect(await runClaimedJob(revealJobRow({ not_after: null }), ctx)).toBe('done');
    expect(port.revealCalls).toHaveLength(1);
  });

  it('an unparseable not_after holds rather than fires', async () => {
    const { ctx, port } = testContext(RUN_AT);

    expect(await runClaimedJob(revealJobRow({ not_after: 'not-a-date' }), ctx)).toBe(
      'needs_attention',
    );
    expect(port.revealCalls).toHaveLength(0);
  });

  it('is declared to hold, not expire, when late', () => {
    // Guards the policy itself: flipping this to 'expire' would make a missed
    // reveal disappear silently, which rule 3 forbids.
    expect(revealJob.onLate).toBe('needs_attention');
  });
});
