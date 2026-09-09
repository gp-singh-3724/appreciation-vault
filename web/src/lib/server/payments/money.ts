/**
 * Money, in the only representation this codebase permits: an integer number of
 * minor units plus an ISO 4217 currency code.
 *
 * TECH.md §3 — "Price per geography from the start — the data model should never
 * assume one currency." Two mistakes follow from ignoring that, and both are
 * silent:
 *
 *  1. **A float.** `0.1 + 0.2` is not `0.3`, and the moment a price is a float
 *     the amount that reaches the provider disagrees with the amount stored in
 *     `collection.amount_minor` by a paisa. Every provider's API already speaks
 *     minor units — Razorpay takes paise, Paddle returns strings of minor units
 *     — so a float is a conversion we invent and then have to undo.
 *
 *  2. **Assuming two decimal places.** `amount / 100` is right for INR and USD,
 *     wrong for JPY (0) and wrong for KWD and BHD (3). Paddle is a
 *     merchant-of-record worldwide, so those currencies are reachable on day
 *     one of global launch, not hypothetically.
 *
 * So the exponent is data, not arithmetic, and an unknown currency is refused
 * rather than defaulted to 2. A refused currency is a deploy-time error the
 * moment a new market opens; a defaulted one is a hundredfold mispricing that
 * nobody notices until a customer does.
 *
 * ── Why `number` and not `bigint` ──────────────────────────────────────────
 *
 * `collection.amount_minor` is a Postgres `bigint`, but PostgREST carries it as
 * a JSON number and the generated `Database` type says `number`. Introducing
 * `bigint` here would mean a lossy conversion at exactly the boundary this
 * module exists to protect. `Number.isSafeInteger` is checked on construction
 * instead: 2^53 minor units is ~90 trillion rupees, which is not a card payment.
 */

/** An ISO 4217 alphabetic code, uppercase. The DB check constraint is `^[A-Z]{3}$`. */
export type CurrencyCode = string & { readonly __iso4217?: never };

/**
 * ISO 4217 minor-unit exponents for the currencies this product can plausibly
 * take money in. Deliberately explicit rather than "default 2 with exceptions":
 * the exceptions are the whole point of the table.
 *
 * Razorpay settles INR (and a handful of others on international accounts);
 * Paddle covers the rest as merchant of record.
 */
const MINOR_UNIT_EXPONENT: Readonly<Record<string, number>> = {
	// Zero-decimal. `amount` IS the whole unit; dividing by 100 overcharges 100x.
	JPY: 0,
	KRW: 0,
	VND: 0,
	CLP: 0,
	ISK: 0,
	UGX: 0,
	RWF: 0,
	XAF: 0,
	XOF: 0,
	// Three-decimal Gulf currencies. Dividing by 100 undercharges 10x.
	KWD: 3,
	BHD: 3,
	OMR: 3,
	JOD: 3,
	TND: 3,
	// Two-decimal.
	INR: 2,
	USD: 2,
	EUR: 2,
	GBP: 2,
	AED: 2,
	SAR: 2,
	SGD: 2,
	AUD: 2,
	NZD: 2,
	CAD: 2,
	CHF: 2,
	SEK: 2,
	NOK: 2,
	DKK: 2,
	PLN: 2,
	CZK: 2,
	HUF: 2,
	RON: 2,
	TRY: 2,
	ZAR: 2,
	BRL: 2,
	MXN: 2,
	ARS: 2,
	HKD: 2,
	TWD: 2,
	MYR: 2,
	THB: 2,
	PHP: 2,
	IDR: 2,
	LKR: 2,
	NPR: 2,
	BDT: 2,
	PKR: 2,
	ILS: 2,
	KES: 2,
	NGN: 2,
	GHS: 2,
	EGP: 2
};

export interface Money {
	/** Uppercase ISO 4217. */
	readonly currency: CurrencyCode;
	/** Integer count of minor units. Never negative, never fractional. */
	readonly minor: number;
}

export class MoneyError extends Error {
	override readonly name = 'MoneyError';
}

export function isKnownCurrency(code: string): boolean {
	return Object.prototype.hasOwnProperty.call(MINOR_UNIT_EXPONENT, code);
}

/** How many decimal places this currency has. Throws for an unlisted currency. */
export function minorUnitExponent(code: CurrencyCode): number {
	const exponent = MINOR_UNIT_EXPONENT[code];
	if (exponent === undefined) throw new MoneyError(`unsupported currency: ${code}`);
	return exponent;
}

/**
 * The only constructor. Every path that produces a `Money` — a price book, a
 * provider webhook, a reconciliation read — goes through here, so there is
 * exactly one place where a bad amount can enter the system.
 */
export function money(currency: string, minor: number): Money {
	const code = currency.toUpperCase();
	if (!/^[A-Z]{3}$/.test(code)) throw new MoneyError('currency must be three letters');
	if (!isKnownCurrency(code)) throw new MoneyError(`unsupported currency: ${code}`);
	if (!Number.isSafeInteger(minor)) {
		// Catches NaN, Infinity, 12.5 and anything past 2^53.
		throw new MoneyError('amount must be a safe integer number of minor units');
	}
	if (minor < 0) throw new MoneyError('amount must not be negative');
	return { currency: code, minor };
}

/**
 * Providers send minor units as JSON strings at least as often as numbers —
 * Paddle's `details.totals.total` is `"1000"`, Razorpay's `amount` is `1000`.
 * Accepting both here means neither adapter has to hand-roll a parse, and
 * neither can accidentally accept `"10.00"`.
 */
export function moneyFromProvider(currency: unknown, minor: unknown): Money {
	if (typeof currency !== 'string') throw new MoneyError('currency is not a string');
	if (typeof minor === 'number') return money(currency, minor);
	if (typeof minor === 'string') {
		// Strict: digits only. `Number("10.00")` is 10 and `parseInt("10.9")` is 10;
		// both would silently accept a major-unit amount as a minor-unit one.
		if (!/^\d{1,15}$/.test(minor)) throw new MoneyError('amount is not an integer string');
		return money(currency, Number(minor));
	}
	throw new MoneyError('amount is neither a number nor a string');
}

/** Equality, currency included. Two amounts in different currencies are never equal. */
export function moneyEquals(a: Money, b: Money): boolean {
	return a.currency === b.currency && a.minor === b.minor;
}

/**
 * For display and for provider payloads that want a decimal string. Never used
 * for arithmetic — there is no arithmetic on money in this codebase, because
 * the organizer pays one price once (STRATEGY.md §3: "One-off, priced like a
 * nice card, not a subscription").
 */
export function formatMinorUnits(value: Money): string {
	const exponent = minorUnitExponent(value.currency);
	if (exponent === 0) return String(value.minor);
	const digits = String(value.minor).padStart(exponent + 1, '0');
	const cut = digits.length - exponent;
	return `${digits.slice(0, cut)}.${digits.slice(cut)}`;
}
