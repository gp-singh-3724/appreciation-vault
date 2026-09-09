/**
 * ══════════════════════════════════════════════════════════════════════════
 *  THE STUB BOUNDARY. Read this before believing any part of this milestone
 *  "works end to end".
 * ══════════════════════════════════════════════════════════════════════════
 *
 * There is no Razorpay merchant account and no Paddle vendor account for this
 * project. Everything that does NOT need one is real and tested:
 *
 *   ✔ webhook signature verification (both providers), against constructed
 *     known-answer vectors
 *   ✔ event normalisation from documented payload shapes
 *   ✔ the payment state machine and its ordering guarantees
 *   ✔ metadata redaction, money handling, provider routing
 *
 * Exactly one thing needs credentials, and it is isolated here:
 *
 *   ✘ the outbound HTTPS call that creates an order / transaction.
 *
 * `LiveTransport` below is the real implementation — real URL, real auth
 * header, real body, real response parsing. It is not simulated and it does not
 * fabricate a response. What it lacks is a key. With no key configured,
 * `unconfiguredTransport()` is installed instead and every call rejects with
 * `PaymentProviderUnconfigured`, which the order route turns into a 503.
 *
 * ── Activating it ─────────────────────────────────────────────────────────
 *
 * Set the secrets (see `config.ts`) and nothing else changes:
 *
 *     wrangler secret put RAZORPAY_KEY_ID
 *     wrangler secret put RAZORPAY_KEY_SECRET
 *     wrangler secret put RAZORPAY_WEBHOOK_SECRET
 *     wrangler secret put PADDLE_API_KEY
 *     wrangler secret put PADDLE_WEBHOOK_SECRET
 *     wrangler secret put PADDLE_PRICE_BOOK          # {"USD":"pri_...","EUR":"pri_..."}
 *
 * `paymentProviders()` sees the keys, builds `LiveTransport`, and the same
 * adapter code that is under test today starts making real calls. There is no
 * second code path to switch on and no mock left in the tree pretending to be
 * a provider.
 *
 * ── What is deliberately NOT here ─────────────────────────────────────────
 *
 * No canned success responses. A fake `{"id":"order_fake","status":"created"}`
 * would make the order route look green in a test and be a lie about whether
 * the integration works. If you want to exercise the adapter against a body you
 * control, pass a `Transport` explicitly — the tests do, and that is a test
 * double at the call site, not a stub baked into production wiring.
 */

/** The one thing an adapter needs from the network. A single method, on purpose. */
export interface Transport {
	request(input: TransportRequest): Promise<TransportResponse>;
}

export interface TransportRequest {
	readonly method: 'GET' | 'POST';
	readonly url: string;
	readonly headers: Readonly<Record<string, string>>;
	readonly body?: string;
}

export interface TransportResponse {
	readonly status: number;
	readonly body: string;
}

export class PaymentProviderUnconfigured extends Error {
	override readonly name = 'PaymentProviderUnconfigured';
	readonly provider: string;
	constructor(provider: string) {
		super(`payment provider ${provider} has no credentials configured`);
		this.provider = provider;
	}
}

export class PaymentProviderError extends Error {
	override readonly name = 'PaymentProviderError';
	readonly status: number;
	/**
	 * A short provider error CODE only. Never the response body: a provider's
	 * error body can echo the request, and although this integration sends no
	 * content (see `metadata.ts`), a logger that will print a provider body is a
	 * loaded gun aimed at TECH.md §6.
	 */
	readonly code: string;
	constructor(status: number, code: string) {
		super(`payment provider rejected the request (${status})`);
		this.status = status;
		this.code = code;
	}
}

/** Nine seconds. An organizer is on a checkout screen waiting for this. */
const TIMEOUT_MS = 9_000;

export class LiveTransport implements Transport {
	async request(input: TransportRequest): Promise<TransportResponse> {
		const controller = new AbortController();
		const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
		try {
			const response = await fetch(input.url, {
				method: input.method,
				headers: input.headers,
				body: input.body,
				signal: controller.signal
			});
			return { status: response.status, body: await response.text() };
		} catch {
			// Timeout or transport failure. The URL is not secret but the headers
			// carry an API key, so nothing about this request is echoed.
			throw new PaymentProviderError(0, 'transport_failed');
		} finally {
			clearTimeout(timer);
		}
	}
}

/**
 * Installed whenever credentials are absent. Every call fails loudly and
 * immediately — it never returns a plausible-looking order.
 */
export function unconfiguredTransport(provider: string): Transport {
	return {
		request(): Promise<TransportResponse> {
			return Promise.reject(new PaymentProviderUnconfigured(provider));
		}
	};
}
