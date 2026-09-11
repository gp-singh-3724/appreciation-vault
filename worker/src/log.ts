/**
 * Structured logging.
 *
 * TECH.md §6: "No message content in logs. Ever. Scrub at the logger, from the
 * first commit. Impossible to retrofit, because by then the leaks are already
 * written to disk."
 *
 * Three rules enforced here, not by discipline elsewhere:
 *
 *  1. `LogFields` is scalars only, at the type level. A job payload, a row, a
 *     Response body — none of them can be passed without a compile error.
 *  2. `sanitise` re-checks at runtime, because `unknown` casts and JSON from the
 *     database can defeat the type system. Non-scalars become a marker string,
 *     never a stringified object.
 *  3. Error *messages* are logged only for transport-level errors. A PostgREST
 *     error carries `details`/`hint` that can quote row values — including an
 *     item body — so those errors contribute a code and nothing else.
 */
import type { LogLevelName } from './env';

export type LogValue = string | number | boolean | null;
export type LogFields = Readonly<Record<string, LogValue>>;

const LEVEL_ORDER: Record<LogLevelName, number> = {
  debug: 10,
  info: 20,
  warn: 30,
  error: 40,
};

const REDACTED = '[redacted:non-scalar]';

export interface Logger {
  debug(event: string, fields?: LogFields): void;
  info(event: string, fields?: LogFields): void;
  warn(event: string, fields?: LogFields): void;
  error(event: string, fields?: LogFields): void;
  /** Derive a logger that stamps `fields` onto every record. */
  with(fields: LogFields): Logger;
}

function sanitise(fields: LogFields | undefined): Record<string, LogValue> {
  const out: Record<string, LogValue> = {};
  if (!fields) return out;
  for (const key of Object.keys(fields)) {
    const value: unknown = fields[key];
    if (value === null) {
      out[key] = null;
    } else if (typeof value === 'string') {
      // Bound the width so a stray identifier list cannot become a paragraph.
      out[key] = value.length > 256 ? `${value.slice(0, 256)}…` : value;
    } else if (typeof value === 'number') {
      out[key] = Number.isFinite(value) ? value : REDACTED;
    } else if (typeof value === 'boolean') {
      out[key] = value;
    } else {
      out[key] = REDACTED;
    }
  }
  return out;
}

export interface LoggerOptions {
  readonly level: LogLevelName;
  /** Injectable for tests. Defaults to the console. */
  readonly sink?: (line: string) => void;
}

export function createLogger(options: LoggerOptions, base: LogFields = {}): Logger {
  const threshold = LEVEL_ORDER[options.level];
  const sink = options.sink ?? ((line: string) => console.log(line));
  const baseFields = sanitise(base);

  const emit = (level: LogLevelName, event: string, fields?: LogFields): void => {
    if (LEVEL_ORDER[level] < threshold) return;
    const record = {
      level,
      event,
      ts: new Date().toISOString(),
      ...baseFields,
      ...sanitise(fields),
    };
    sink(JSON.stringify(record));
  };

  return {
    debug: (event, fields) => emit('debug', event, fields),
    info: (event, fields) => emit('info', event, fields),
    warn: (event, fields) => emit('warn', event, fields),
    error: (event, fields) => emit('error', event, fields),
    with: (fields) => createLogger(options, { ...baseFields, ...sanitise(fields) }),
  };
}

/** A logger that swallows everything. Used in tests that assert on behaviour, not output. */
export const nullLogger: Logger = {
  debug: () => {},
  info: () => {},
  warn: () => {},
  error: () => {},
  with: () => nullLogger,
};

/**
 * The only sanctioned way to put an error into a log record.
 *
 * `error_message` is populated exclusively for errors that cannot have touched
 * user content: `ConfigError`, `RpcShapeError`, `HeartbeatStaleError`,
 * network/runtime failures.
 * Anything originating in PostgREST contributes `error_code` alone.
 */
export function errorFields(error: unknown): LogFields {
  if (isPostgrestLike(error)) {
    // supabase-js wraps a failed fetch in the same shape but leaves `code`
    // blank. Without this branch a database that is unreachable and a database
    // that rejected the call look identical in the log — and they need
    // different responses at 3am.
    const code = typeof error.code === 'string' && error.code !== '' ? error.code : null;
    return {
      error_kind: code === null ? 'transport' : 'postgrest',
      error_code: code,
      error_message: null,
    };
  }
  if (error instanceof Error) {
    return {
      error_kind: 'runtime',
      error_code: error.name,
      error_message: contentSafeError(error) ? error.message : null,
    };
  }
  return { error_kind: 'unknown', error_code: null, error_message: null };
}

/** Errors this codebase raises itself, whose messages are literals we wrote. */
const CONTENT_SAFE_ERRORS = new Set([
  'ConfigError',
  'RpcShapeError',
  'HeartbeatStaleError',
  'RangeError',
  'TypeError',
  'SyntaxError',
]);

function contentSafeError(error: Error): boolean {
  return CONTENT_SAFE_ERRORS.has(error.name);
}

interface PostgrestLike {
  code?: unknown;
  details?: unknown;
  hint?: unknown;
  message?: unknown;
}

function isPostgrestLike(error: unknown): error is PostgrestLike {
  if (typeof error !== 'object' || error === null) return false;
  return 'code' in error && ('details' in error || 'hint' in error);
}
