import type { Theme } from '$lib/theme';

declare global {
	namespace App {
		interface Locals {
			theme: Theme;
		}

		interface PageData {
			theme: Theme;
			locale: string;
		}

		/**
		 * TECH.md §5 — edge-hosted on Cloudflare Workers. Kept deliberately thin:
		 * bindings are added here as they are actually introduced, and the real
		 * shapes come from `wrangler types` once there are any.
		 */
		interface Platform {
			env?: Record<string, unknown>;
			cf?: { timezone?: string; country?: string };
			ctx?: { waitUntil(promise: Promise<unknown>): void };
		}
	}
}

export {};
