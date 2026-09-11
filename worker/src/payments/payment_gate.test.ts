/**
 * ══════════════════════════════════════════════════════════════════════════
 *  THE NON-NEGOTIABLE, ASSERTED AGAINST THE ACTUAL SOURCE.
 *
 *  STRATEGY.md §3: "Take payment as a precondition of scheduling; once
 *  scheduled, the reveal fires unconditionally. A refund is recoverable; a
 *  missed birthday is not."
 * ══════════════════════════════════════════════════════════════════════════
 *
 * Every other test in this directory checks behaviour the payment layer
 * controls. This one checks a property of code the payment layer does NOT own,
 * which is exactly why it is worth having: the failure it guards against is
 * somebody adding `and c.paid` to the reveal path months from now, with good
 * intentions, in a file nobody in this area is watching.
 *
 * It is a source-level assertion. That is a blunt instrument and it is chosen
 * deliberately — a behavioural test would need a database, a scheduled job and
 * a clock, and would still only cover the paths it happened to exercise. A
 * grep over the reveal path covers all of them and fails loudly on the first
 * commit that breaks it.
 *
 * `supabase/tests/03_payment_gate.sql` is the companion at the SQL layer, and
 * this does not duplicate it: that one enforces the ACL (who may call
 * `mark_collection_paid`), this one enforces the direction of the gate (what
 * the reveal is allowed to read).
 */

import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const REPO = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');

function read(relative: string): string {
	return readFileSync(resolve(REPO, relative), 'utf8');
}

/** Strips `--` line comments so a comment ABOUT payment does not trip the scan. */
function stripSqlComments(sql: string): string {
	return sql
		.split('\n')
		.map((line) => {
			const index = line.indexOf('--');
			return index === -1 ? line : line.slice(0, index);
		})
		.join('\n');
}

/** Strips `//` and `/* *\/` comments, for the same reason. */
function stripTsComments(source: string): string {
	return source.replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/[^\n]*/g, '');
}

/** The body of a `create [or replace] function <name>(...) ... $$;` block. */
function functionBody(sql: string, name: string): string {
	const start = sql.indexOf(`create function ${name}`);
	const index = start === -1 ? sql.indexOf(`create or replace function ${name}`) : start;
	if (index === -1) throw new Error(`function ${name} not found`);
	const end = sql.indexOf('\n$$;', index);
	if (end === -1) throw new Error(`function ${name} has no terminator`);
	return sql.slice(index, end);
}

/** Anything that reads payment state. */
const PAYMENT_TOKENS = ['paid', 'payment_provider', 'payment_ref', 'amount_minor'];

describe('the reveal path never consults payment state', () => {
	const scheduler = stripSqlComments(read('supabase/migrations/0004_scheduler.sql'));

	it('app.execute_reveal reads no payment column', () => {
		// This is the function the worker calls when a reveal job comes due. If a
		// payment check ever appears here, a card that expired between scheduling
		// and the birthday silently cancels the birthday.
		const body = functionBody(scheduler, 'app.execute_reveal');
		for (const token of PAYMENT_TOKENS) {
			expect(body).not.toContain(token);
		}
	});

	it('app.claim_jobs does not filter on payment state', () => {
		// A payment predicate in the claim query would be the same bug, one layer
		// out: the job would simply never be picked up.
		const body = functionBody(scheduler, 'app.claim_jobs');
		for (const token of PAYMENT_TOKENS) {
			expect(body).not.toContain(token);
		}
	});

	it('app.run_job dispatches a reveal without consulting payment state', () => {
		// The database runs the reveal itself (0004 run_job -> execute_reveal). A
		// payment predicate on the dispatch would be the same bug, one layer in.
		const body = functionBody(scheduler, 'app.run_job');
		for (const token of PAYMENT_TOKENS) {
			expect(body).not.toContain(token);
		}
	});

	it('the worker-facing wrapper and the worker itself read no payment state', () => {
		// The worker's whole reveal path is: cron -> handlers.ts -> scheduler-tick.ts
		// -> public.scheduler_tick (0007) -> app.tick. Nothing else in the worker
		// touches a job, so these three files are the entire surface a payment
		// check could be smuggled into on this side of the wire.
		const wrapper = stripSqlComments(read('supabase/migrations/0007_worker_rpc_surface.sql'));
		for (const token of PAYMENT_TOKENS) {
			expect(wrapper).not.toContain(token);
		}
		for (const file of [
			'worker/src/index.ts',
			'worker/src/handlers.ts',
			'worker/src/db/scheduler-tick.ts',
			'worker/src/db/client.ts'
		]) {
			const source = stripTsComments(read(file));
			for (const token of PAYMENT_TOKENS) {
				expect(source, file).not.toContain(token);
			}
		}
	});
});

describe('payment is a precondition of SCHEDULING, and is enforced there', () => {
	const scheduler = stripSqlComments(read('supabase/migrations/0004_scheduler.sql'));

	it('schedule_reveal refuses an unpaid collection', () => {
		// The other half of the invariant: the gate has to exist somewhere, and
		// this is the only place it may be.
		const body = functionBody(scheduler, 'public.schedule_reveal');
		expect(body).toContain('paid');
		expect(body).toContain('payment is required before a reveal can be scheduled');
	});

	it('mark_collection_paid is a guarded transition, so a replay is a no-op', () => {
		const body = functionBody(scheduler, 'public.mark_collection_paid');
		expect(body).toContain('and paid is false');
	});

	it('mark_collection_paid has no un-pay path anywhere in the schema', () => {
		// Nothing in this codebase sets `paid = false`. A refund raises an
		// operator signal (state.ts) and leaves the collection schedulable.
		for (const migration of [
			'supabase/migrations/0001_schema.sql',
			'supabase/migrations/0003_functions.sql',
			'supabase/migrations/0004_scheduler.sql',
			'supabase/migrations/0005_create_collection_and_payment_acl.sql'
		]) {
			const sql = stripSqlComments(read(migration));
			expect(sql).not.toMatch(/set\s+paid\s*=\s*false/i);
		}
	});
});

describe('mark_collection_paid stays service_role only', () => {
	it('0005 revokes it from public, anon and authenticated', () => {
		// It was executable by PUBLIC, which made the whole payment gate
		// bypassable with one RPC call from the publishable key. The revoke is
		// load-bearing; `supabase/tests/03_payment_gate.sql` checks the live ACL,
		// this checks that the migration that produces it still says so.
		const acl = stripSqlComments(
			read('supabase/migrations/0005_create_collection_and_payment_acl.sql')
		);
		expect(acl).toMatch(
			/revoke\s+execute\s+on\s+function\s+public\.mark_collection_paid[\s\S]*?from\s+public,\s*anon,\s*authenticated/i
		);
		// And is never granted back.
		expect(acl).not.toMatch(/grant\s+execute\s+on\s+function\s+public\.mark_collection_paid/i);
	});

	it('no web code path can reach it with anything but the service role key', () => {
		// `supabase.ts` is the anon client and its RPC name union is closed.
		const anonClient = read('web/src/lib/server/supabase.ts');
		expect(anonClient).not.toContain('mark_collection_paid');

		// The one client that can is `payments/service_rpc.ts`, whose RPC union is
		// a single member.
		const serviceClient = read('web/src/lib/server/payments/service_rpc.ts');
		expect(serviceClient).toContain("export type ServiceRoleRpc = 'mark_collection_paid'");
	});

	it('the service role key never reaches the browser', () => {
		// Structural, three ways over:
		//  - it is read only inside `$lib/server/payments/config.ts`, and
		//    `$lib/server` is a SvelteKit-enforced boundary that fails the build
		//    if a component or a universal load imports it;
		//  - `serverConfig()` in env.ts does not expose it, so nothing can obtain
		//    it by asking for the config object;
		//  - no route under src/routes puts it in a response.
		const config = read('web/src/lib/server/payments/config.ts');
		expect(config).toContain('SUPABASE_SERVICE_ROLE_KEY');
		expect(read('web/src/lib/server/env.ts')).not.toContain('SUPABASE_SERVICE_ROLE_KEY');

		for (const route of [
			'web/src/routes/api/webhooks/razorpay/+server.ts',
			'web/src/routes/api/webhooks/paddle/+server.ts'
		]) {
			expect(read(route)).not.toContain('SERVICE_ROLE');
		}
	});
});
