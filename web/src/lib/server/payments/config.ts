/**
 * Payment configuration, and the wiring that turns credentials into live
 * adapters.
 *
 * This is the ONLY module in `payments/` that imports a SvelteKit virtual
 * module, and that is deliberate: everything else here is framework-free so the
 * Cloudflare worker (`worker/src/payments/`) and its vitest suite can import the
 * same files that run in production. Anything that imports `$env/...` cannot be
 * loaded outside a Kit build, so all of it lives here and nowhere else.
 *
 * ── Variables ─────────────────────────────────────────────────────────────
 *
 *   SUPABASE_SERVICE_ROLE_KEY   SECRET. Bypasses RLS. See `service_rpc.ts` for
 *                               why this app has it at all and what confines it.
 *
 *   RAZORPAY_KEY_ID             publishable, `rzp_live_...`
 *   RAZORPAY_KEY_SECRET         SECRET — signs the checkout handshake
 *   RAZORPAY_WEBHOOK_SECRET     SECRET — signs webhooks. A DIFFERENT secret.
 *   RAZORPAY_CURRENCIES         optional, comma separated. Default "INR".
 *
 *   PADDLE_API_KEY              SECRET
 *   PADDLE_WEBHOOK_SECRET       SECRET — the notification destination secret
 *   PADDLE_PRICE_BOOK           JSON, {"USD":"pri_…","EUR":"pri_…"}
 *   PADDLE_SANDBOX              "1" to target sandbox-api.paddle.com
 *   PADDLE_TOLERANCE_SECONDS    optional replay window; default 300
 *
 * ── Absent credentials are a supported state, not a boot failure ──────────
 *
 * There is no Razorpay or Paddle account for this project. A missing key
 * therefore must not stop the app from starting — the contributor flow, which
 * is the entire product for everyone except the organizer, involves no payment
 * at all. So each adapter is built with an unconfigured transport when its keys
 * are absent: `createOrder` rejects with `PaymentProviderUnconfigured` (503 at
 * the route) and `verifyWebhook` returns `not_configured` rather than pretending
 * a signature checked out.
 */

import { env as privateEnv } from '$env/dynamic/private';
import { PaddleAdapter, type PaddleConfig } from './paddle';
import { RazorpayAdapter, type RazorpayConfig } from './razorpay';
import { PaymentRegistry } from './registry';
import { LiveTransport } from './transport';
import type { ServiceRoleConfig } from './service_rpc';

export interface PlatformLike {
	env?: Record<string, unknown>;
}

/**
 * Same two sources and same order as `$lib/server/env.ts`: `platform.env` for
 * Workers secrets in production, `$env/dynamic/private` for `.dev.vars` and
 * process env under `vite dev`.
 */
function read(platform: PlatformLike | undefined, name: string): string | undefined {
	const fromPlatform = platform?.env?.[name];
	if (typeof fromPlatform === 'string' && fromPlatform.length > 0) return fromPlatform;
	const fromProcess = (privateEnv as Record<string, string | undefined>)[name];
	if (typeof fromProcess === 'string' && fromProcess.length > 0) return fromProcess;
	return undefined;
}

export class PaymentConfigError extends Error {
	override readonly name = 'PaymentConfigError';
}

/**
 * `null` when the service role key is absent, which is the normal state of a
 * deployment that takes no payments. The webhook routes turn that into a 503 —
 * never into a silent success, because a webhook we answered 200 to and did not
 * act on is a payment the provider will never send again.
 */
export function serviceRoleConfig(platform: PlatformLike | undefined): ServiceRoleConfig | null {
	const supabaseUrl = read(platform, 'SUPABASE_URL');
	const serviceRoleKey = read(platform, 'SUPABASE_SERVICE_ROLE_KEY');
	if (supabaseUrl === undefined || serviceRoleKey === undefined) return null;
	return { supabaseUrl: supabaseUrl.replace(/\/+$/, ''), serviceRoleKey };
}

function razorpayConfig(platform: PlatformLike | undefined): RazorpayConfig {
	const currencies = read(platform, 'RAZORPAY_CURRENCIES');
	return {
		keyId: read(platform, 'RAZORPAY_KEY_ID') ?? '',
		keySecret: read(platform, 'RAZORPAY_KEY_SECRET') ?? '',
		webhookSecret: read(platform, 'RAZORPAY_WEBHOOK_SECRET') ?? '',
		currencies:
			currencies === undefined
				? ['INR']
				: currencies
						.split(',')
						.map((code) => code.trim().toUpperCase())
						.filter((code) => /^[A-Z]{3}$/.test(code))
	};
}

/**
 * The price book is the "price per geography" of TECH.md §3. A malformed one is
 * a hard error rather than an empty default: silently shipping with no prices
 * means every global checkout 503s and the cause is a typo nobody sees.
 */
function paddlePriceBook(raw: string | undefined): Record<string, string> {
	if (raw === undefined) return {};
	let parsed: unknown;
	try {
		parsed = JSON.parse(raw) as unknown;
	} catch {
		throw new PaymentConfigError('PADDLE_PRICE_BOOK is not valid JSON');
	}
	if (parsed === null || typeof parsed !== 'object' || Array.isArray(parsed)) {
		throw new PaymentConfigError('PADDLE_PRICE_BOOK must be an object');
	}
	const book: Record<string, string> = {};
	for (const [currency, priceId] of Object.entries(parsed as Record<string, unknown>)) {
		if (!/^[A-Z]{3}$/.test(currency)) {
			throw new PaymentConfigError(`PADDLE_PRICE_BOOK key is not a currency: ${currency}`);
		}
		if (typeof priceId !== 'string' || !priceId.startsWith('pri_')) {
			throw new PaymentConfigError(`PADDLE_PRICE_BOOK value for ${currency} is not a price id`);
		}
		book[currency] = priceId;
	}
	return book;
}

function paddleConfig(platform: PlatformLike | undefined): PaddleConfig {
	const tolerance = read(platform, 'PADDLE_TOLERANCE_SECONDS');
	const parsedTolerance = tolerance === undefined ? undefined : Number.parseInt(tolerance, 10);
	return {
		apiKey: read(platform, 'PADDLE_API_KEY') ?? '',
		webhookSecret: read(platform, 'PADDLE_WEBHOOK_SECRET') ?? '',
		priceBook: paddlePriceBook(read(platform, 'PADDLE_PRICE_BOOK')),
		sandbox: read(platform, 'PADDLE_SANDBOX') === '1',
		...(parsedTolerance !== undefined &&
		Number.isFinite(parsedTolerance) &&
		parsedTolerance > 0 &&
		parsedTolerance <= 3600
			? { toleranceSeconds: parsedTolerance }
			: {})
	};
}

/**
 * Builds both adapters. Each gets a `LiveTransport` only when it has the keys
 * that would let a call succeed; otherwise it gets nothing and rejects. There
 * is no third "pretend" mode.
 *
 * Not cached in a module variable, for the reason `env.ts` gives: an isolate is
 * reused across requests and a secret can change under it in `wrangler dev`.
 * Construction is a handful of property reads.
 */
export function paymentRegistry(platform: PlatformLike | undefined): PaymentRegistry {
	const razorpay = razorpayConfig(platform);
	const paddle = paddleConfig(platform);

	const razorpayLive = razorpay.keyId.length > 0 && razorpay.keySecret.length > 0;
	const paddleLive = paddle.apiKey.length > 0;

	return new PaymentRegistry([
		new RazorpayAdapter(razorpay, razorpayLive ? new LiveTransport() : undefined),
		new PaddleAdapter(paddle, paddleLive ? new LiveTransport() : undefined)
	]);
}
