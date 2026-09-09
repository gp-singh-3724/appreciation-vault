/**
 * Money: minor units and an ISO currency, always. Never a float, never one
 * currency assumed (TECH.md §3).
 */

import { describe, expect, it } from 'vitest';

import {
	formatMinorUnits,
	MoneyError,
	minorUnitExponent,
	money,
	moneyEquals,
	moneyFromProvider
} from '../../../web/src/lib/server/payments/money';

describe('construction', () => {
	it('accepts an integer count of minor units', () => {
		expect(money('INR', 49_900)).toEqual({ currency: 'INR', minor: 49_900 });
		expect(money('inr', 0)).toEqual({ currency: 'INR', minor: 0 });
	});

	it('refuses a float', () => {
		// The whole reason this type exists.
		expect(() => money('USD', 10.5)).toThrow(MoneyError);
		expect(() => money('USD', 0.1 + 0.2)).toThrow(MoneyError);
	});

	it('refuses NaN, Infinity and anything past 2^53', () => {
		expect(() => money('USD', Number.NaN)).toThrow(MoneyError);
		expect(() => money('USD', Number.POSITIVE_INFINITY)).toThrow(MoneyError);
		expect(() => money('USD', Number.MAX_SAFE_INTEGER + 2)).toThrow(MoneyError);
	});

	it('refuses a negative amount', () => {
		expect(() => money('USD', -1)).toThrow(MoneyError);
	});

	it('refuses a currency it does not know rather than defaulting to two decimals', () => {
		// Defaulting is how a KWD price becomes a 10x undercharge.
		expect(() => money('XYZ', 100)).toThrow(MoneyError);
		expect(() => money('US', 100)).toThrow(MoneyError);
		expect(() => money('USDD', 100)).toThrow(MoneyError);
	});
});

describe('minor unit exponents', () => {
	it('knows the zero-decimal currencies', () => {
		expect(minorUnitExponent('JPY')).toBe(0);
		expect(minorUnitExponent('KRW')).toBe(0);
	});

	it('knows the three-decimal currencies', () => {
		expect(minorUnitExponent('KWD')).toBe(3);
		expect(minorUnitExponent('BHD')).toBe(3);
	});

	it('formats each correctly', () => {
		// ¥1500 is 1500 yen, not ¥15.00. KWD 3000 fils is 3.000 dinar, not 30.00.
		expect(formatMinorUnits(money('JPY', 1_500))).toBe('1500');
		expect(formatMinorUnits(money('INR', 49_900))).toBe('499.00');
		expect(formatMinorUnits(money('KWD', 3_000))).toBe('3.000');
		expect(formatMinorUnits(money('USD', 5))).toBe('0.05');
		expect(formatMinorUnits(money('KWD', 5))).toBe('0.005');
	});
});

describe('parsing what a provider sent', () => {
	it('accepts a JSON number (Razorpay) and a digit string (Paddle)', () => {
		expect(moneyFromProvider('INR', 49_900)).toEqual({ currency: 'INR', minor: 49_900 });
		expect(moneyFromProvider('USD', '1080')).toEqual({ currency: 'USD', minor: 1_080 });
	});

	it('refuses a decimal string', () => {
		// `"10.00"` means ten dollars in major units. Accepting it as minor units
		// would charge ten cents; `parseInt` would silently do exactly that.
		expect(() => moneyFromProvider('USD', '10.00')).toThrow(MoneyError);
		expect(() => moneyFromProvider('USD', '10.9')).toThrow(MoneyError);
		expect(() => moneyFromProvider('USD', ' 1080')).toThrow(MoneyError);
		expect(() => moneyFromProvider('USD', '')).toThrow(MoneyError);
		expect(() => moneyFromProvider('USD', '-5')).toThrow(MoneyError);
	});

	it('refuses a non-string currency or a missing amount', () => {
		expect(() => moneyFromProvider(null, 100)).toThrow(MoneyError);
		expect(() => moneyFromProvider('USD', undefined)).toThrow(MoneyError);
	});
});

describe('equality', () => {
	it('is never true across currencies', () => {
		// 100 INR is not 100 JPY, and a comparison that says otherwise is how a
		// reconciliation confirms the wrong payment.
		expect(moneyEquals(money('INR', 100), money('INR', 100))).toBe(true);
		expect(moneyEquals(money('INR', 100), money('JPY', 100))).toBe(false);
	});
});
