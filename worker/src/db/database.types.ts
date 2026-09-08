/**
 * PLACEHOLDER — regenerate with `make types` (tools/gen-types.sh).
 *
 * The real file is emitted by `supabase gen types typescript --local` and the
 * identical output is written to BOTH:
 *   web/src/lib/db/database.types.ts
 *   worker/src/db/database.types.ts
 * Both are committed; `make check` fails if either is stale.
 *
 * This hand-written stand-in exists only so the worker type-checks before the
 * schema agent's migrations land and before anyone has a local stack running.
 * It declares exactly the `app` functions listed in `contract.ts` — nothing
 * else — so that once real types replace it, any drift in an RPC name or
 * argument list surfaces as a compile error in `supabase-port.ts` rather than
 * as a 404 at 3am on a birthday.
 *
 * DO NOT hand-edit once generation is wired up.
 */

export type Json = string | number | boolean | null | { [key: string]: Json | undefined } | Json[];

export type Database = {
  __InternalSupabase: {
    PostgrestVersion: '13.0.5';
  };
  app: {
    Tables: { [_ in never]: never };
    Views: { [_ in never]: never };
    Functions: {
      claim_jobs: {
        Args: {
          p_worker_id: string;
          p_limit: number;
          p_job_types: string[] | null;
          p_now: string;
        };
        Returns: {
          job_id: string;
          job_type: string;
          dedupe_key: string | null;
          run_at: string;
          not_after: string | null;
          attempts: number;
          payload: Json;
        }[];
      };
      complete_job: {
        Args: {
          p_job_id: string;
          p_worker_id: string;
          p_outcome: string;
        };
        Returns: undefined;
      };
      fail_job: {
        Args: { p_job_id: string; p_worker_id: string; p_error_code: string };
        Returns: string;
      };
      reveal_collection: {
        Args: { p_collection_id: string; p_now: string };
        Returns: {
          already_revealed: boolean;
          revealed_item_count: number;
          held_item_count: number;
          rejected_item_count: number;
        };
      };
      send_collection_nudge: {
        Args: { p_collection_id: string; p_now: string };
        Returns: { notified_count: number; skipped: boolean };
      };
      close_collection_contributions: {
        Args: { p_collection_id: string; p_now: string };
        Returns: {
          changed: boolean;
          submitted_item_count: number;
          pending_moderation_count: number;
        };
      };
      recompute_reveal_instants: {
        Args: { p_now: string };
        Returns: {
          examined_count: number;
          changed_count: number;
          now_overdue_count: number;
        };
      };
      record_heartbeat: {
        Args: { p_worker_id: string; p_now: string };
        Returns: { beat_at: string; seconds_since_previous: number | null };
      };
      keepalive_ping: {
        Args: { p_now: string };
        Returns: { pinged_at: string };
      };
      worker_health: {
        Args: { p_now: string };
        Returns: {
          last_heartbeat_at: string | null;
          heartbeat_age_seconds: number | null;
          pending_count: number;
          running_count: number;
          overdue_count: number;
          needs_attention_count: number;
        };
      };
    };
    Enums: {
      job_state: 'pending' | 'running' | 'done' | 'failed' | 'needs_attention' | 'expired';
      job_type:
        | 'reveal'
        | 'nudge'
        | 'deadline_close'
        | 'tz_recompute'
        | 'heartbeat'
        | 'keepalive';
    };
    CompositeTypes: { [_ in never]: never };
  };
  api: {
    Tables: { [_ in never]: never };
    Views: { [_ in never]: never };
    Functions: { [_ in never]: never };
    Enums: { [_ in never]: never };
    CompositeTypes: { [_ in never]: never };
  };
  public: {
    Tables: { [_ in never]: never };
    Views: { [_ in never]: never };
    Functions: { [_ in never]: never };
    Enums: { [_ in never]: never };
    CompositeTypes: { [_ in never]: never };
  };
};
