/**
 * The test that was missing.
 *
 * Every other worker test mocks the port, so 231 of them passed while the port
 * called five RPCs that do not exist and two with the wrong arguments — and
 * while the entire scheduler schema was unreachable over HTTP. Mocked tests
 * validate the mock; only this one validates the contract.
 *
 * It runs against the live local stack when AV_LIVE_URL is set, and skips
 * otherwise so CI without Docker stays green.
 */
import { describe, it, expect } from 'vitest';

const URL = process.env.AV_LIVE_URL ?? 'http://127.0.0.1:54321';
const SERVICE_KEY = process.env.AV_SERVICE_KEY ??
  'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6InNlcnZpY2Vfcm9sZSIsImV4cCI6MTk4MzgxMjk5Nn0.EGIM96RAZx35lJzdJsyH-qQwv8Hdp7fsn3W0YpN81IU';

async function live(): Promise<boolean> {
  try {
    const r = await fetch(`${URL}/rest/v1/`, { headers: { apikey: SERVICE_KEY } });
    return r.status < 500;
  } catch { return false; }
}

async function rpc(fn: string, body: unknown) {
  return fetch(`${URL}/rest/v1/rpc/${fn}`, {
    method: 'POST',
    headers: {
      apikey: SERVICE_KEY,
      Authorization: `Bearer ${SERVICE_KEY}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(body),
  });
}

describe('the scheduler RPC surface actually exists', async () => {
  const up = await live();
  const maybe = up ? it : it.skip;

  maybe('scheduler_tick is reachable and runs jobs', async () => {
    const res = await rpc('scheduler_tick', { p_worker: 'contract-test', p_limit: 5 });
    expect(res.status).toBe(200);
    const body = await res.json() as { ok: number; failed: number; worker: string };
    expect(typeof body.ok).toBe('number');
    expect(typeof body.failed).toBe('number');
    expect(body.worker).toBe('contract-test');
  });

  maybe('scheduler_health reports the heartbeat alerting depends on', async () => {
    const res = await rpc('scheduler_health', {});
    expect(res.status).toBe(200);
    const h = await res.json() as Record<string, unknown>;
    // TECH.md §7.1: the heartbeat is the only thing separating "nothing went
    // wrong" from "nothing ran", and held_for_human is a reveal that passed the
    // end of the recipient's local day and needs a person, not a retry.
    for (const k of ['last_heartbeat_at', 'due_now', 'overdue', 'held_for_human', 'claimed']) {
      expect(h).toHaveProperty(k);
    }
  });

  maybe('the internal app schema stays unreachable over HTTP', async () => {
    // app also holds stamp(), current_person_id() and the sealing helpers.
    // Exposing the schema to fix the worker would have been the wrong fix.
    const res = await rpc('tick', { p_worker: 'x' });
    expect(res.status).toBeGreaterThanOrEqual(400);
  });

  maybe('the scheduler is not reachable with the anon key', async () => {
    const anon = 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6ImFub24iLCJleHAiOjE5ODM4MTI5OTZ9.CRXP1A7WOeoJeXxjNni43kdQwgnWNReilDMblYTn_I0';
    const res = await fetch(`${URL}/rest/v1/rpc/scheduler_tick`, {
      method: 'POST',
      headers: { apikey: anon, Authorization: `Bearer ${anon}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({ p_worker: 'attacker', p_limit: 5 }),
    });
    expect(res.status).toBeGreaterThanOrEqual(400);
  });
});
