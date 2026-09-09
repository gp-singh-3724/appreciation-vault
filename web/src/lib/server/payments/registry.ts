/**
 * Runtime provider selection.
 *
 * TECH.md §3: "Provider choice is a runtime concern, not an architectural one."
 * This file is the whole of that concern — one map, one routing rule — and it is
 * the only place in the codebase that decides Razorpay-or-Paddle. Every other
 * module takes a `PaymentProvider`.
 *
 * ── The routing rule ──────────────────────────────────────────────────────
 *
 * By CURRENCY, not by IP geolocation and not by the browser's locale.
 *
 * Currency is the only input that is actually decisive: it is what the price
 * book is keyed on, it is what determines which merchant can settle, and it is
 * what the buyer sees. Geolocation would route an NRI paying in USD from a
 * Mumbai IP to Razorpay, which cannot settle USD on a domestic account; locale
 * would route a British organizer whose phone is set to `hi-IN` to a UPI screen
 * they cannot use.
 *
 * The currency itself is chosen upstream, from the organizer's market, and
 * arrives here already decided.
 */

import type { CurrencyCode } from './money';
import type { PaymentProvider, ProviderId } from './provider';

export class NoProviderForCurrency extends Error {
	override readonly name = 'NoProviderForCurrency';
	readonly currency: string;
	constructor(currency: string) {
		super(`no payment provider is configured for ${currency}`);
		this.currency = currency;
	}
}

export class PaymentRegistry {
	private readonly byId: ReadonlyMap<ProviderId, PaymentProvider>;
	/**
	 * Preference order when more than one provider can settle a currency.
	 * Razorpay first: it is the domestic acquirer for INR, which means lower
	 * fees, UPI, and no cross-border markup for the market this product starts
	 * in (STRATEGY.md §3, TECH.md §3).
	 */
	private readonly order: readonly ProviderId[] = ['razorpay', 'paddle'];

	constructor(providers: readonly PaymentProvider[]) {
		this.byId = new Map(providers.map((provider) => [provider.id, provider]));
	}

	/** Exact lookup — how a webhook route finds the adapter that must verify it. */
	get(id: ProviderId): PaymentProvider | null {
		return this.byId.get(id) ?? null;
	}

	/** Routing — how an order route finds the adapter that can take this money. */
	forCurrency(currency: CurrencyCode): PaymentProvider {
		const code = currency.toUpperCase();
		for (const id of this.order) {
			const provider = this.byId.get(id);
			if (provider !== undefined && provider.supports(code)) return provider;
		}
		throw new NoProviderForCurrency(code);
	}

	/**
	 * Whether a currency can be charged at all. Used to fail a market opening at
	 * config time rather than at an organizer's checkout.
	 */
	canCharge(currency: CurrencyCode): boolean {
		try {
			this.forCurrency(currency);
			return true;
		} catch {
			return false;
		}
	}
}
