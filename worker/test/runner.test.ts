import { describe, expect, it } from 'vitest';
import { drainQueue, errorCodeFor, runClaimedJob } from '../src/jobs/runner';
import { RpcShapeError } from '../src/db/contract';
import { JobPayloadError } from '../src/jobs/payload';
import { deadlineCloseJob } from '../src/jobs/deadline_close';
import { FakePort, NOT_AFTER, RUN_AT, revealJobRow, testContext, WRONG_DAY } from './fakes';

describe('runner', () => {
  it('fails a job type this binary does not know, rather than completing it', async () => {
    const { ctx, port } = testContext(RUN_AT);

    const outcome = await runClaimedJob(revealJobRow({ job_type: 'from_the_future' }), ctx);

    expect(outcome).toBe('failed');
    expect(port.completed).toHaveLength(0);
    expect(port.failed[0]?.errorCode).toBe('unknown_job_type');
  });

  it('reports a database failure as a retryable failure, not a completion', async () => {
    const port = new FakePort();
    port.revealError = Object.assign(new Error('boom'), {
      code: '40001',
      details: 'row (id, body) = (...)',
      hint: null,
    });
    const { ctx } = testContext(RUN_AT, port);

    expect(await runClaimedJob(revealJobRow(), ctx)).toBe('failed');
    expect(port.completed).toHaveLength(0);
    expect(port.failed[0]?.errorCode).toBe('pg:40001');
  });

  it('one exploding job does not stop the batch', async () => {
    const good = revealJobRow({ job_id: '33333333-3333-4333-8333-333333333333' });
    const bad = revealJobRow({
      job_id: '44444444-4444-4444-8444-444444444444',
      payload: { collection_id: 'not-a-uuid' },
    });
    const port = new FakePort({ claimBatches: [[bad, good]] });
    const { ctx } = testContext(RUN_AT, port);

    const summary = await drainQueue(ctx, { batchSize: 10, maxBatches: 3, jobTypes: null });

    expect(summary.claimed).toBe(2);
    expect(summary.failed).toBe(1);
    expect(summary.done).toBe(1);
    expect(port.revealCalls).toHaveLength(1);
  });

  it('stops claiming once a batch comes back short', async () => {
    const port = new FakePort({ claimBatches: [[revealJobRow()], [revealJobRow()]] });
    const { ctx } = testContext(RUN_AT, port);

    await drainQueue(ctx, { batchSize: 5, maxBatches: 10, jobTypes: null });

    expect(port.claims).toHaveLength(1);
  });

  it('keeps claiming while batches come back full, up to maxBatches', async () => {
    const full = [revealJobRow(), revealJobRow()];
    const port = new FakePort({ claimBatches: [full, full, full, full] });
    const { ctx } = testContext(RUN_AT, port);

    const summary = await drainQueue(ctx, { batchSize: 2, maxBatches: 3, jobTypes: null });

    expect(port.claims).toHaveLength(3);
    expect(summary.batches).toBe(3);
    expect(summary.claimed).toBe(6);
  });

  // A deadline_close that is dropped strands the collection in `collecting`:
  // contributions stay open, the organizer's moderation window (FEATURES.md
  // §4.6) never opens, and the reveal then fires against unmoderated items.
  it('runs a run_anyway job past its window instead of dropping it', async () => {
    const port = new FakePort();
    const { ctx } = testContext(WRONG_DAY, port);

    const outcome = await runClaimedJob(
      revealJobRow({ job_type: 'deadline_close', not_after: NOT_AFTER }),
      ctx,
    );

    expect(outcome).toBe('done');
    expect(port.closeCalls).toHaveLength(1);
    expect(port.completed[0]?.outcome).toBe('done');
  });

  it('declares deadline_close run_anyway, not expire', () => {
    // Guards the policy itself: 'expire' returns before the handler is invoked,
    // which is the one thing deadline_close.ts says must never happen.
    expect(deadlineCloseJob.onLate).toBe('run_anyway');
  });

  it('a failure to record the outcome does not lose the work', async () => {
    const port = new FakePort();
    port.completeJob = async () => {
      throw new Error('network');
    };
    const { ctx } = testContext(RUN_AT, port);

    // The reveal happened; the bookkeeping did not. Re-claiming is safe because
    // the transition is guarded (TECH.md §7.1 rule 1), so this must not throw.
    expect(await runClaimedJob(revealJobRow(), ctx)).toBe('done');
    expect(port.revealCalls).toHaveLength(1);
  });
});

describe('errorCodeFor', () => {
  it('produces short, content-free codes', () => {
    expect(errorCodeFor(new JobPayloadError('reveal', 'collection_id', 'not a uuid'))).toBe(
      'bad_payload',
    );
    expect(errorCodeFor(new RpcShapeError('claim_jobs', 'no rows'))).toBe('rpc_shape');
    expect(errorCodeFor({ code: 'PGRST202', details: 'x', hint: 'y' })).toBe('pg:PGRST202');
    expect(errorCodeFor({ code: '', details: '', hint: '' })).toBe('transport');
    expect(errorCodeFor(new TypeError('x'))).toBe('TypeError');
    expect(errorCodeFor('a string')).toBe('unknown');
  });

  it('never exceeds what a short database column can hold', () => {
    const long = Object.assign(new Error('e'), { code: 'X'.repeat(500) });
    expect(errorCodeFor(long).length).toBeLessThanOrEqual(64);
  });
});
