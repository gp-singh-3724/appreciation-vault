/**
 * Webhook signature verification.
 *
 * This is the file that matters most in this milestone. Everything else here is
 * a bug if it is wrong; this is a hole. A verifier that accepts a forged
 * `payment.captured` lets a stranger mark any collection paid, which is exactly
 * the vulnerability `0005_create_collection_and_payment_acl.sql` closed at the
 * SQL layer — reopened at the HTTP layer.
 *
 * The tests are written against the documented schemes, not against captured
 * traffic, because there is no merchant account. See `vectors.ts` for what that
 * does and does not establish.
 *
 * NOTE ON LOCATION: the payment core lives in `web/src/lib/server/payments/`
 * because that is where the HTTP surface is, and it is deliberately
 * framework-free — no `$lib` aliases, no `$env`, WebCrypto and `fetch` only — so
 * the worker can import the same files it reconciles against. The test runner
 * lives here, so the tests do too. The modules exercised below are the ones
 * that run in production, not a copy.
 */

import { createHmac, randomBytes } from 'node:crypto';
import { describe, expect, it } from 'vitest';

import { PaddleAdapter, parseSignatureHeader } from '../../../web/src/lib/server/payments/paddle';
import { RazorpayAdapter } from '../../../web/src/lib/server/payments/razorpay';
import {
	hmacSha256Hex,
	timingSafeEqualHex,
	timingSafeEqualString
} from '../../../web/src/lib/server/payments/verify';
import type { RawWebhook } from '../../../web/src/lib/server/payments/provider';
import {
	PADDLE_COMPLETED_BODY,
	PADDLE_COMPLETED_SIGNATURE,
	PADDLE_TS,
	PADDLE_WEBHOOK_SECRET,
	paddleSignatureHeader,
	RAZORPAY_CAPTURED_BODY,
	RAZORPAY_CAPTURED_SIGNATURE,
	RAZORPAY_CHECKOUT_SIGNATURE,
	RAZORPAY_KEY_ID,
	RAZORPAY_KEY_SECRET,
	RAZORPAY_ORDER_ID,
	RAZORPAY_PAYMENT_ID,
	RAZORPAY_WEBHOOK_SECRET,
	RFC4231_CASE_2
} from './vectors';

const razorpay = new RazorpayAdapter({
	keyId: RAZORPAY_KEY_ID,
	keySecret: RAZORPAY_KEY_SECRET,
	webhookSecret: RAZORPAY_WEBHOOK_SECRET
});

const paddle = new PaddleAdapter({
	apiKey: 'pdl_test_apikey',
	webhookSecret: PADDLE_WEBHOOK_SECRET,
	priceBook: { USD: 'pri_01test' }
});

/** Receipt time inside Paddle's tolerance of the pinned `ts`. */
const PADDLE_RECEIVED_AT = new Date(PADDLE_TS * 1000);

function razorpayWebhook(body: string, signature: string | null, eventId = 'evt_rzp_1'): RawWebhook {
	const headers = new Headers({ 'x-razorpay-event-id': eventId });
	if (signature !== null) headers.set('x-razorpay-signature', signature);
	return { headers, body, receivedAt: new Date(1767225600_000) };
}

function paddleWebhook(body: string, header: string | null, receivedAt = PADDLE_RECEIVED_AT): RawWebhook {
	const headers = new Headers();
	if (header !== null) headers.set('paddle-signature', header);
	return { headers, body, receivedAt };
}

/* ── the primitive ────────────────────────────────────────────────────────── */

describe('hmacSha256Hex', () => {
	it('matches RFC 4231 test case 2', async () => {
		// An anchor computed by the IETF, not by this repo. If this fails,
		// everything below is meaningless.
		await expect(hmacSha256Hex(RFC4231_CASE_2.key, RFC4231_CASE_2.data)).resolves.toBe(
			RFC4231_CASE_2.hmacSha256Hex
		);
	});

	it('agrees with node:crypto over random inputs', async () => {
		// Cross-implementation: WebCrypto (production) against OpenSSL (node).
		for (let i = 0; i < 25; i += 1) {
			const secret = randomBytes(24).toString('hex');
			const payload = JSON.stringify({ n: i, blob: randomBytes(40).toString('base64') });
			const expected = createHmac('sha256', secret).update(payload).digest('hex');
			await expect(hmacSha256Hex(secret, payload)).resolves.toBe(expected);
		}
	});

	it('is sensitive to a single byte of the payload', async () => {
		const a = await hmacSha256Hex('k', 'payload');
		const b = await hmacSha256Hex('k', 'payloae');
		expect(a).not.toBe(b);
	});
});

describe('timingSafeEqual', () => {
	it('is true only for identical strings', () => {
		expect(timingSafeEqualString('abc', 'abc')).toBe(true);
		expect(timingSafeEqualString('abc', 'abd')).toBe(false);
		expect(timingSafeEqualString('abc', 'ab')).toBe(false);
		expect(timingSafeEqualString('', '')).toBe(true);
	});

	it('treats hex as case-insensitive but nothing else as equal', () => {
		expect(timingSafeEqualHex('AABB', 'aabb')).toBe(true);
		expect(timingSafeEqualHex('AABB', 'aabc')).toBe(false);
	});

	it('does not short-circuit on the first differing character', () => {
		// Behavioural proxy: a prefix match of length 63 and a mismatch at 0 must
		// both be false. (Wall-clock timing is not asserted — it is unmeasurable
		// under a JIT — but the implementation walks the whole buffer.)
		const a = 'f'.repeat(64);
		expect(timingSafeEqualHex(a, `${'f'.repeat(63)}e`)).toBe(false);
		expect(timingSafeEqualHex(a, `e${'f'.repeat(63)}`)).toBe(false);
	});
});

/* ── Razorpay ─────────────────────────────────────────────────────────────── */

describe('RazorpayAdapter.verifyWebhook', () => {
	it('accepts the pinned known-answer vector', async () => {
		const verdict = await razorpay.verifyWebhook(
			razorpayWebhook(RAZORPAY_CAPTURED_BODY, RAZORPAY_CAPTURED_SIGNATURE)
		);
		expect(verdict).toEqual({ ok: true });
	});

	it('accepts an uppercase hex signature', async () => {
		const verdict = await razorpay.verifyWebhook(
			razorpayWebhook(RAZORPAY_CAPTURED_BODY, RAZORPAY_CAPTURED_SIGNATURE.toUpperCase())
		);
		expect(verdict).toEqual({ ok: true });
	});

	it('rejects a body altered by one character', async () => {
		// 49900 paise -> 4990. The signature is over bytes, so this must fail even
		// though the JSON stays valid and every field name is untouched.
		const tampered = RAZORPAY_CAPTURED_BODY.replace('"amount":49900', '"amount":4990');
		expect(tampered).not.toBe(RAZORPAY_CAPTURED_BODY);
		const verdict = await razorpay.verifyWebhook(
			razorpayWebhook(tampered, RAZORPAY_CAPTURED_SIGNATURE)
		);
		expect(verdict).toEqual({ ok: false, reason: 'signature_mismatch' });
	});

	it('verifies the bytes as sent, not a re-serialised equivalent', async () => {
		// The single most likely implementation mistake in a webhook handler:
		// `await request.json()` and then re-stringifying before verifying. The
		// two documents are equal as JSON and different as bytes, so the MAC does
		// not survive the trip — a verifier written that way rejects real traffic,
		// until someone "fixes" it by not verifying.
		//
		// The pinned vector cannot show this (it was produced by
		// `JSON.stringify`, so its round trip is a fixed point), so this signs a
		// pretty-printed body — which is what a body arriving over the wire with
		// any formatting at all looks like.
		const asSent = JSON.stringify(JSON.parse(RAZORPAY_CAPTURED_BODY), null, 2);
		const signature = createHmac('sha256', RAZORPAY_WEBHOOK_SECRET).update(asSent).digest('hex');

		await expect(razorpay.verifyWebhook(razorpayWebhook(asSent, signature))).resolves.toEqual({
			ok: true
		});

		const reserialised = JSON.stringify(JSON.parse(asSent));
		expect(reserialised).not.toBe(asSent);
		await expect(
			razorpay.verifyWebhook(razorpayWebhook(reserialised, signature))
		).resolves.toEqual({ ok: false, reason: 'signature_mismatch' });
	});

	it('rejects a signature made with the wrong secret', async () => {
		// The key-secret / webhook-secret mix-up, which is the mistake the file
		// header of razorpay.ts exists to prevent.
		const wrong = createHmac('sha256', RAZORPAY_KEY_SECRET)
			.update(RAZORPAY_CAPTURED_BODY)
			.digest('hex');
		const verdict = await razorpay.verifyWebhook(razorpayWebhook(RAZORPAY_CAPTURED_BODY, wrong));
		expect(verdict).toEqual({ ok: false, reason: 'signature_mismatch' });
	});

	it('rejects a missing signature header', async () => {
		const verdict = await razorpay.verifyWebhook(razorpayWebhook(RAZORPAY_CAPTURED_BODY, null));
		expect(verdict).toEqual({ ok: false, reason: 'missing_signature' });
	});

	it('rejects signatures of the wrong shape before computing anything', async () => {
		for (const bad of ['', 'not-hex', 'ab', RAZORPAY_CAPTURED_SIGNATURE.slice(0, 63), `${RAZORPAY_CAPTURED_SIGNATURE}0`]) {
			const verdict = await razorpay.verifyWebhook(razorpayWebhook(RAZORPAY_CAPTURED_BODY, bad));
			expect(verdict.ok).toBe(false);
		}
	});

	it('refuses to verify at all when no webhook secret is configured', async () => {
		const unconfigured = new RazorpayAdapter({ keyId: '', keySecret: '', webhookSecret: '' });
		const verdict = await unconfigured.verifyWebhook(
			razorpayWebhook(RAZORPAY_CAPTURED_BODY, RAZORPAY_CAPTURED_SIGNATURE)
		);
		// Never `{ok:true}`. An empty secret must not become an accept-all.
		expect(verdict).toEqual({ ok: false, reason: 'not_configured' });
	});
});

describe('RazorpayAdapter.verifyCheckoutHandshake', () => {
	it('accepts the pinned vector', async () => {
		await expect(
			razorpay.verifyCheckoutHandshake(
				RAZORPAY_ORDER_ID,
				RAZORPAY_PAYMENT_ID,
				RAZORPAY_CHECKOUT_SIGNATURE
			)
		).resolves.toBe(true);
	});

	it('rejects the order and payment ids swapped', async () => {
		// The `|` separator is what makes this detectable. Concatenating without
		// one would let `order_A|pay_B` and `order_A|pay` + `_B` collide.
		await expect(
			razorpay.verifyCheckoutHandshake(
				RAZORPAY_PAYMENT_ID,
				RAZORPAY_ORDER_ID,
				RAZORPAY_CHECKOUT_SIGNATURE
			)
		).resolves.toBe(false);
	});

	it('rejects a handshake signed with the WEBHOOK secret', async () => {
		const wrong = createHmac('sha256', RAZORPAY_WEBHOOK_SECRET)
			.update(`${RAZORPAY_ORDER_ID}|${RAZORPAY_PAYMENT_ID}`)
			.digest('hex');
		await expect(
			razorpay.verifyCheckoutHandshake(RAZORPAY_ORDER_ID, RAZORPAY_PAYMENT_ID, wrong)
		).resolves.toBe(false);
	});
});

/* ── Paddle ───────────────────────────────────────────────────────────────── */

describe('parseSignatureHeader', () => {
	it('parses the documented form', () => {
		expect(parseSignatureHeader(`ts=1671552777;h1=${'a'.repeat(64)}`)).toEqual({
			ts: 1671552777,
			h1: 'a'.repeat(64)
		});
	});

	it('is order independent and tolerates unknown fields', () => {
		expect(parseSignatureHeader(`h1=${'b'.repeat(64)};ts=42;h2=whatever`)).toEqual({
			ts: 42,
			h1: 'b'.repeat(64)
		});
	});

	it('takes the FIRST value when a field is repeated', () => {
		// A header carrying two h1 values must not be resolvable by trying both
		// and keeping whichever verifies.
		const parsed = parseSignatureHeader(`ts=1;h1=${'c'.repeat(64)};h1=${'d'.repeat(64)}`);
		expect(parsed?.h1).toBe('c'.repeat(64));
	});

	it('rejects malformed input', () => {
		expect(parseSignatureHeader('')).toBeNull();
		expect(parseSignatureHeader('ts=1')).toBeNull();
		expect(parseSignatureHeader(`h1=${'a'.repeat(64)}`)).toBeNull();
		expect(parseSignatureHeader(`ts=abc;h1=${'a'.repeat(64)}`)).toBeNull();
		expect(parseSignatureHeader('ts=1;h1=zz')).toBeNull();
		expect(parseSignatureHeader(`ts=1;h1=${'a'.repeat(63)}`)).toBeNull();
	});
});

describe('PaddleAdapter.verifyWebhook', () => {
	it('accepts the pinned known-answer vector', async () => {
		const verdict = await paddle.verifyWebhook(
			paddleWebhook(
				PADDLE_COMPLETED_BODY,
				paddleSignatureHeader(PADDLE_TS, PADDLE_COMPLETED_SIGNATURE)
			)
		);
		expect(verdict).toEqual({ ok: true });
	});

	it('signs `ts:body`, not the body alone', async () => {
		// If the implementation ever drops the timestamp prefix, this passes
		// nothing: a MAC over the bare body must NOT verify.
		const bodyOnly = createHmac('sha256', PADDLE_WEBHOOK_SECRET)
			.update(PADDLE_COMPLETED_BODY)
			.digest('hex');
		const verdict = await paddle.verifyWebhook(
			paddleWebhook(PADDLE_COMPLETED_BODY, paddleSignatureHeader(PADDLE_TS, bodyOnly))
		);
		expect(verdict).toEqual({ ok: false, reason: 'signature_mismatch' });
	});

	it('rejects a moved timestamp even when the digest is otherwise valid', async () => {
		// `ts` is inside the MAC, so an attacker cannot slide the replay window.
		const verdict = await paddle.verifyWebhook(
			paddleWebhook(
				PADDLE_COMPLETED_BODY,
				paddleSignatureHeader(PADDLE_TS + 1, PADDLE_COMPLETED_SIGNATURE)
			)
		);
		expect(verdict).toEqual({ ok: false, reason: 'signature_mismatch' });
	});

	it('rejects a replay outside the tolerance window', async () => {
		const late = new Date((PADDLE_TS + 301) * 1000);
		const verdict = await paddle.verifyWebhook(
			paddleWebhook(
				PADDLE_COMPLETED_BODY,
				paddleSignatureHeader(PADDLE_TS, PADDLE_COMPLETED_SIGNATURE),
				late
			)
		);
		expect(verdict).toEqual({ ok: false, reason: 'timestamp_out_of_tolerance' });
	});

	it('accepts a retry inside the tolerance window, in both directions', async () => {
		for (const skew of [-299, -30, 30, 299]) {
			const verdict = await paddle.verifyWebhook(
				paddleWebhook(
					PADDLE_COMPLETED_BODY,
					paddleSignatureHeader(PADDLE_TS, PADDLE_COMPLETED_SIGNATURE),
					new Date((PADDLE_TS + skew) * 1000)
				)
			);
			expect(verdict).toEqual({ ok: true });
		}
	});

	it('checks the MAC BEFORE the timestamp', async () => {
		// Both wrong. The reported reason must be the signature, not the clock:
		// rejecting on an unauthenticated timestamp first would answer questions
		// about our clock to anyone who asks.
		const verdict = await paddle.verifyWebhook(
			paddleWebhook(
				PADDLE_COMPLETED_BODY,
				paddleSignatureHeader(1, 'f'.repeat(64)),
				new Date((PADDLE_TS + 10_000) * 1000)
			)
		);
		expect(verdict).toEqual({ ok: false, reason: 'signature_mismatch' });
	});

	it('rejects a body altered by one character', async () => {
		const tampered = PADDLE_COMPLETED_BODY.replace('"grand_total":"1080"', '"grand_total":"1"');
		const verdict = await paddle.verifyWebhook(
			paddleWebhook(tampered, paddleSignatureHeader(PADDLE_TS, PADDLE_COMPLETED_SIGNATURE))
		);
		expect(verdict).toEqual({ ok: false, reason: 'signature_mismatch' });
	});

	it('rejects a missing or malformed header', async () => {
		await expect(paddle.verifyWebhook(paddleWebhook(PADDLE_COMPLETED_BODY, null))).resolves.toEqual(
			{ ok: false, reason: 'missing_signature' }
		);
		await expect(
			paddle.verifyWebhook(paddleWebhook(PADDLE_COMPLETED_BODY, 'garbage'))
		).resolves.toEqual({ ok: false, reason: 'malformed_signature' });
	});

	it('refuses to verify at all when no webhook secret is configured', async () => {
		const unconfigured = new PaddleAdapter({ apiKey: '', webhookSecret: '', priceBook: {} });
		const verdict = await unconfigured.verifyWebhook(
			paddleWebhook(
				PADDLE_COMPLETED_BODY,
				paddleSignatureHeader(PADDLE_TS, PADDLE_COMPLETED_SIGNATURE)
			)
		);
		expect(verdict).toEqual({ ok: false, reason: 'not_configured' });
	});

	it('agrees with node:crypto over generated bodies', async () => {
		for (let i = 0; i < 20; i += 1) {
			const body = JSON.stringify({ event_id: `evt_${i}`, blob: randomBytes(32).toString('hex') });
			const ts = PADDLE_TS + i;
			const h1 = createHmac('sha256', PADDLE_WEBHOOK_SECRET).update(`${ts}:${body}`).digest('hex');
			const verdict = await paddle.verifyWebhook(
				paddleWebhook(body, paddleSignatureHeader(ts, h1), new Date(ts * 1000))
			);
			expect(verdict).toEqual({ ok: true });
		}
	});
});
