/**
 * Job payloads carry IDs and nothing else (FEATURES.md §3, `ScheduledJob`:
 * "payload (IDs only)"). These readers enforce that at the point of use and
 * never place a payload value into an error message — the error text ends up in
 * a log line, and TECH.md §6 has no exceptions.
 */
export class JobPayloadError extends Error {
  override readonly name = 'JobPayloadError';
  constructor(jobType: string, field: string, reason: string) {
    super(`${jobType} payload field ${field}: ${reason}`);
  }
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function requireUuid(payload: unknown, field: string, jobType: string): string {
  if (typeof payload !== 'object' || payload === null || Array.isArray(payload)) {
    throw new JobPayloadError(jobType, field, 'payload is not an object');
  }
  const value: unknown = (payload as Record<string, unknown>)[field];
  if (typeof value !== 'string') {
    throw new JobPayloadError(jobType, field, 'missing or not a string');
  }
  if (!UUID_RE.test(value)) {
    throw new JobPayloadError(jobType, field, 'not a uuid');
  }
  return value;
}
