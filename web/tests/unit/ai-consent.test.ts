import { beforeEach, describe, expect, it, vi } from 'vitest';

const h = vi.hoisted(() => ({
	auth: { user: null as { id: string } | null, configured: true, api: {} as Record<string, unknown> },
	app: { tier: 'everywhere' }
}));
vi.mock('$lib/stores/auth.svelte', () => ({ auth: h.auth }));
vi.mock('$lib/stores/app.svelte', () => ({ app: h.app }));

const { ai } = await import('$lib/stores/ai.svelte');

const stored = new Map<string, string>();
const calls = {
	aiDailyTip: vi.fn(async () => ({ tip: 'Focus early' })),
	aiBurnoutRisk: vi.fn(async () => ({ level: 'low', summary: 'ok' })),
	aiOptimalHours: vi.fn(async () => ({ windows: ['9-11'] })),
	aiWeeklyReport: vi.fn(async () => ({ highlights: [], insights: [] }))
};

async function loadAll(): Promise<void> {
	await Promise.all([ai.loadDailyTip(), ai.loadBurnoutRisk(), ai.loadOptimalHours(), ai.loadWeeklyInsights()]);
}
function sent(): number {
	return Object.values(calls).reduce((n, fn) => n + fn.mock.calls.length, 0);
}

let nextUser = 0;
beforeEach(() => {
	stored.clear();
	vi.stubGlobal('localStorage', {
		getItem: (k: string) => stored.get(k) ?? null,
		setItem: (k: string, v: string) => void stored.set(k, v)
	});
	vi.clearAllMocks();
	h.auth.api = calls;
	h.auth.user = { id: `user-${nextUser++}` };
	h.app.tier = 'everywhere';
	ai.reset();
});

describe('cloud AI consent (#618)', () => {
	it('sends nothing before the user answers', async () => {
		await loadAll();
		expect(sent()).toBe(0);
		expect(ai.dailyTip.status).toBe('consent');
		expect(ai.weeklyInsights.status).toBe('consent');
	});

	it('loads once granted and stops, clearing results, when withdrawn', async () => {
		ai.setConsent(true);
		await loadAll();
		expect(sent()).toBe(4);
		expect(ai.dailyTip.data).toBe('Focus early');

		ai.setConsent(false);
		expect(ai.dailyTip.data).toBeNull();
		await loadAll();
		expect(sent()).toBe(4);
		expect(ai.consent).toBe('declined');
	});

	it('asks each account separately', () => {
		ai.setConsent(true);
		const first = h.auth.user;
		h.auth.user = { id: 'someone-else' };
		expect(ai.consent).toBe('undecided');
		h.auth.user = first;
		expect(ai.consent).toBe('granted');
	});

	it('keeps the answer for this page when storage is blocked', () => {
		vi.stubGlobal('localStorage', {
			getItem: () => {
				throw new Error('blocked');
			},
			setItem: () => {
				throw new Error('blocked');
			}
		});
		expect(ai.consent).toBe('undecided');
		ai.setConsent(true);
		expect(ai.consent).toBe('granted');
	});

	it('shows the upgrade state, not the question, without the plan', async () => {
		h.app.tier = 'free';
		await loadAll();
		expect(ai.dailyTip.status).toBe('gated');
		expect(sent()).toBe(0);
	});
});
