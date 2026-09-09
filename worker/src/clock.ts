/**
 * The clock is injected everywhere, never read from `Date.now()` inside a job.
 *
 * TECH.md §7.1 makes the reveal scheduler the highest-consequence component in
 * the product, and the only way to test "fires at 23:50 local, holds at 00:10"
 * cheaply is to own time. `wrangler dev` will not fire a cron trigger for you,
 * so a fake clock is the primary test instrument, not a convenience.
 */
export interface Clock {
  now(): Date;
}

export const systemClock: Clock = {
  now: () => new Date(),
};

export interface FakeClock extends Clock {
  /** Move time forward. Negative values are rejected: time does not go back. */
  advance(millis: number): void;
  /** Jump to an absolute instant. Use for DST-boundary cases. */
  set(instant: Date | string): void;
}

export function fakeClock(start: Date | string): FakeClock {
  let current = toDate(start);
  return {
    now: () => new Date(current.getTime()),
    advance(millis: number) {
      if (!Number.isFinite(millis) || millis < 0) {
        throw new RangeError('fakeClock.advance requires a non-negative finite duration');
      }
      current = new Date(current.getTime() + millis);
    },
    set(instant: Date | string) {
      current = toDate(instant);
    },
  };
}

function toDate(value: Date | string): Date {
  const d = value instanceof Date ? new Date(value.getTime()) : new Date(value);
  if (Number.isNaN(d.getTime())) throw new RangeError('invalid instant');
  return d;
}

export const SECOND = 1_000;
export const MINUTE = 60 * SECOND;
export const HOUR = 60 * MINUTE;
export const DAY = 24 * HOUR;
