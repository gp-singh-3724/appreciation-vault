/**
 * Known-answer vectors for webhook signature verification.
 *
 * ── Why these exist and what they are worth ───────────────────────────────
 *
 * There is no Razorpay account and no Paddle account for this project, so no
 * signature produced by a real provider can be captured. That does NOT make the
 * verification untestable — the scheme is public and deterministic, and the
 * question a test needs to answer is "does our verifier agree with the
 * documented construction", which is answerable offline.
 *
 * Three independent anchors, because any one of them alone could be wrong in
 * the same way as the code:
 *
 *  1. **RFC 4231 test case 2** pins `hmacSha256Hex` itself against a vector
 *     published by the IETF and computed by nobody in this repo. If that fails,
 *     the primitive is broken and nothing built on it means anything.
 *
 *  2. **Pinned digests** below, computed once with Node's `crypto.createHmac`
 *     — a different implementation from the WebCrypto one under test — and
 *     frozen as literals. A change that breaks *both* implementations still
 *     fails against these, which is the point of pinning rather than
 *     recomputing.
 *
 *  3. **Cross-implementation checks** in `signature.test.ts`, which recompute
 *     with `node:crypto` at test time over generated bodies, so the agreement
 *     is not limited to the two payloads pinned here.
 *
 * The bodies are the documented payload shapes from each provider's webhook
 * reference, with every identifier replaced by an obviously-fake one. They
 * contain no message content, which is also true of the real thing — see
 * `metadata.ts`.
 *
 * ── What this canNOT establish ────────────────────────────────────────────
 *
 * That a real Razorpay or Paddle deployment signs the bytes we think it signs.
 * If a provider changed its scheme tomorrow, these vectors would keep passing.
 * That is a limit of having no account, and it is stated rather than papered
 * over.
 */

/* ── external anchor: RFC 4231, test case 2 ───────────────────────────────── */

export const RFC4231_CASE_2 = {
	key: 'Jefe',
	data: 'what do ya want for nothing?',
	hmacSha256Hex: '5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843'
} as const;

/* ── Razorpay ─────────────────────────────────────────────────────────────── */

export const RAZORPAY_WEBHOOK_SECRET = 'av_test_webhook_secret';
export const RAZORPAY_KEY_SECRET = 'av_test_key_secret';
export const RAZORPAY_KEY_ID = 'rzp_test_TESTKEYID01';

export const TEST_COLLECTION_ID = '4f1c6d2a-8b3e-4c17-9f5a-2d6e8b1c0a37';

/**
 * `payment.captured`, the event that unlocks scheduling. Exactly the bytes the
 * signature below was computed over — reformatting this string invalidates it,
 * which is the property a raw-body verifier must have.
 */
export const RAZORPAY_CAPTURED_BODY =
	'{"entity":"event","account_id":"acc_TESTACCOUNT","event":"payment.captured","contains":["payment"],"payload":{"payment":{"entity":{"id":"pay_TESTPAYMENT01","entity":"payment","amount":49900,"currency":"INR","status":"captured","order_id":"order_TESTORDER01","method":"upi","notes":{"collection_id":"4f1c6d2a-8b3e-4c17-9f5a-2d6e8b1c0a37"}}}},"created_at":1767225600}';

/** hex HMAC-SHA256(body, RAZORPAY_WEBHOOK_SECRET). */
export const RAZORPAY_CAPTURED_SIGNATURE =
	'5d292009d4d2c11c6030326e2d0e240cb4c4d5f6139663bdf3a2f23df2aaf79b';

/** hex HMAC-SHA256("order_TESTORDER01|pay_TESTPAYMENT01", RAZORPAY_KEY_SECRET). */
export const RAZORPAY_CHECKOUT_SIGNATURE =
	'4474ad898712d0058a83f025210d1878bbd00517c136795ac3a95f09bbffa826';

export const RAZORPAY_ORDER_ID = 'order_TESTORDER01';
export const RAZORPAY_PAYMENT_ID = 'pay_TESTPAYMENT01';

/* ── Paddle ───────────────────────────────────────────────────────────────── */

export const PADDLE_WEBHOOK_SECRET = 'pdl_ntfset_01test';

/** Unix seconds; the `ts` inside the signed payload AND inside the header. */
export const PADDLE_TS = 1767225600;

export const PADDLE_COMPLETED_BODY =
	'{"event_id":"evt_01TESTEVENT0000000000000","event_type":"transaction.completed","occurred_at":"2026-01-01T00:00:00.000000Z","notification_id":"ntf_01TEST","data":{"id":"txn_01TESTTRANSACTION000000","status":"completed","currency_code":"USD","custom_data":{"collection_id":"4f1c6d2a-8b3e-4c17-9f5a-2d6e8b1c0a37"},"details":{"totals":{"subtotal":"900","tax":"180","total":"1080","grand_total":"1080","currency_code":"USD"}}}}';

/** hex HMAC-SHA256(`${PADDLE_TS}:${body}`, PADDLE_WEBHOOK_SECRET). */
export const PADDLE_COMPLETED_SIGNATURE =
	'e0c0ee8c408339ad82c0e8209e663cddafff074230f9d1b1c20a13ddbe9432cd';

export function paddleSignatureHeader(ts: number, h1: string): string {
	return `ts=${ts};h1=${h1}`;
}
