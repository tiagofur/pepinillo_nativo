// @vitest-environment jsdom
import 'fake-indexeddb/auto';
import { IDBFactory } from 'fake-indexeddb';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
	closeDb,
	getPreferences,
	listAllTasks,
	listSessions,
	openDb,
	savePreferences,
	saveSession,
	upsertTask
} from '$lib/data/local/idb';
import { createIdleSession } from '$lib/domain/focus/engine';
import type { FocusSession, Task } from '$lib/domain/entities/types';

vi.mock('$app/environment', () => ({ browser: true, dev: false, building: false }));

const MINUTE = 60_000;

/** A page load: every store starts from what IndexedDB holds. */
async function load() {
	vi.resetModules();
	const { app } = await import('$lib/stores/app.svelte');
	const { focus } = await import('$lib/stores/focus.svelte');
	return { app, focus };
}

/** A 25-minute Pomodoro left running when the tab closed. */
function openSession(minutesAgo: number, over: Partial<FocusSession> = {}): FocusSession {
	const startedAt = new Date(Date.now() - minutesAgo * MINUTE).toISOString();
	return {
		...createIdleSession('pomodoro', {}),
		id: 'open',
		status: 'running',
		phase: 'work',
		targetMs: 25 * MINUTE,
		startedAt,
		segmentStartedAt: startedAt,
		...over
	};
}

const stored = async (id: string) => (await listSessions()).find((s) => s.id === id);

describe('focus store', () => {
	beforeEach(async () => {
		vi.stubGlobal('matchMedia', () => ({ matches: false, addEventListener() {} }));
		// The stores of the previous test still hold the old database open.
		await closeDb();
		globalThis.indexedDB = new IDBFactory();
		await openDb();
	});

	afterEach(() => vi.unstubAllGlobals());

	it('credits a session that ended while the tab was closed to its task', async () => {
		await upsertTask({
			id: 't1',
			title: 'API',
			status: 'active',
			completedPomodoros: 1,
			estimatedPomodoros: 3
		} as Task);
		await saveSession(openSession(40, { taskId: 't1' }));
		const { focus } = await load();
		await focus.init();
		focus.resumeGhost();
		await vi.waitFor(async () => {
			expect(await stored('open')).toMatchObject({ status: 'completed', taskId: 't1' });
			expect((await listAllTasks())[0].completedPomodoros).toBe(2);
		});
	});

	it('starts nothing until the open session is resumed or discarded', async () => {
		await saveSession(openSession(5));
		const { focus } = await load();
		await focus.init();
		focus.start();
		focus.toggle();
		expect(focus.idle).toBe(true);
		focus.discardGhost();
		focus.start();
		expect(focus.running).toBe(true);
	});

	it('keeps offering the open session when two callers load at once', async () => {
		await saveSession(openSession(5));
		const { focus } = await load();
		await Promise.all([focus.init(), focus.init()]);
		expect(focus.ghost?.id).toBe('open');
		expect((await stored('open'))?.status).toBe('running');
	});

	it('leaves alone a session that is running in another tab', async () => {
		vi.stubGlobal('navigator', {
			language: 'en',
			locks: { query: async () => ({ held: [{ name: 'pepinillo-live-session' }] }) }
		});
		await saveSession(openSession(5));
		const { focus } = await load();
		await focus.init();
		expect(focus.ghost).toBeNull();
		expect((await stored('open'))?.status).toBe('running');
	});

	it('applies a paid default mode once the plan is known', async () => {
		await savePreferences({ ...(await getPreferences()), defaultMode: 'flowtime' });
		const { app, focus } = await load();
		await focus.init();
		expect(focus.mode).toBe('pomodoro');
		app.setTier('pepinillo_plus');
		focus.applyDefaultMode();
		expect(focus.mode).toBe('flowtime');
	});

	it('keeps the mode the user picked over the default one', async () => {
		await savePreferences({ ...(await getPreferences()), defaultMode: 'flowtime' });
		const { app, focus } = await load();
		await focus.init();
		focus.selectMode('stopwatch');
		app.setTier('pepinillo_plus');
		focus.applyDefaultMode();
		expect(focus.mode).toBe('stopwatch');
	});

	it('marks a session as changed when its note is saved', async () => {
		const old = new Date(Date.now() - 10 * MINUTE).toISOString();
		await saveSession(openSession(40, { status: 'completed', updatedAt: old }));
		const { focus } = await load();
		await focus.init();
		focus.journalPrompt = { sessionId: 'open' };
		focus.saveJournal(4, 'Bien');
		await vi.waitFor(async () => {
			const row = await stored('open');
			expect(row).toMatchObject({ journal: 'Bien', satisfactionRating: 4 });
			expect(row!.updatedAt! > old).toBe(true);
		});
	});

	it('shows new lengths from Settings on the idle stage', async () => {
		const { app, focus } = await load();
		await focus.init();
		app.setTier('pepinillo_plus');
		focus.selectMode('timeblock');
		app.prefs.timeBlockMinutes = 90;
		focus.settingsChanged();
		expect(focus.blockMinutes).toBe(90);
	});
});
