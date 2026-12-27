import { describe, expect, it } from 'vitest';
import { buildMonth, dayDetail, focusLevel } from '$lib/domain/calendar/month';
import type { FocusSession, Task } from '$lib/domain/entities/types';
import { axisTicks, weekBars } from '$lib/domain/stats/chart';
import { lastNDays } from '$lib/domain/stats/daily';
import { formatDuration } from '$lib/format/duration';

function session(day: string, minutes: number, over: Partial<FocusSession> = {}): FocusSession {
	const at = new Date(`${day}T10:00:00`).toISOString();
	return {
		id: `${day}-${minutes}`,
		mode: 'pomodoro',
		status: 'completed',
		phase: 'work',
		startedAt: at,
		elapsedMs: minutes * 60_000,
		segmentStartedAt: null,
		targetMs: null,
		taskId: null,
		journal: '',
		completedAt: at,
		createdAt: at,
		updatedAt: at,
		...over
	};
}

function task(over: Partial<Task>): Task {
	return {
		id: 'a',
		title: 'A',
		status: 'active',
		priority: 'none',
		energy: 'deep',
		estimatedPomodoros: 1,
		list: 'inbox',
		order: 0,
		createdAt: '',
		updatedAt: '',
		...over
	};
}

describe('month grid', () => {
	it('covers February 2026 with whole weeks from Monday', () => {
		const days = buildMonth(2026, 1, [], []);
		expect(days).toHaveLength(35);
		expect(days[0]).toMatchObject({ key: '2026-01-26', inMonth: false });
		expect(days.filter((d) => d.inMonth)).toHaveLength(28);
	});

	it('starts on Sunday when asked', () => {
		expect(buildMonth(2026, 1, [], [], 0)[0].key).toBe('2026-02-01');
	});

	it('puts focus and tasks on their day', () => {
		const days = buildMonth(
			2026,
			1,
			[session('2026-02-10', 30), session('2026-02-10', 40)],
			[
				task({ id: 'a', plannedDate: '2026-02-10', dueDate: '2026-02-20' }),
				task({ id: 'b', dueDate: '2026-02-20' }),
				task({ id: 'c', dueDate: '2026-02-20', status: 'completed' })
			]
		);
		const at = (key: string) => days.find((d) => d.key === key);
		expect(at('2026-02-10')).toMatchObject({ focusSeconds: 4200, sessions: 2, level: 3, tasks: 1 });
		expect(at('2026-02-20')).toMatchObject({ focusSeconds: 0, level: 0, tasks: 1 });
	});

	it('grades focus time', () => {
		expect([0, 60, 25 * 60, 3600, 7200].map(focusLevel)).toEqual([0, 1, 2, 3, 4]);
	});

	it('lists a day without breaks or live sessions', () => {
		const detail = dayDetail(
			'2026-02-10',
			[
				session('2026-02-10', 30),
				session('2026-02-10', 5, { phase: 'shortBreak' }),
				session('2026-02-10', 1, { status: 'running' }),
				session('2026-02-11', 20)
			],
			[task({ status: 'completed', completedAt: new Date('2026-02-10T12:00:00').toISOString() })]
		);
		expect(detail.sessions).toHaveLength(1);
		expect(detail.completed).toHaveLength(1);
		expect(detail.planned).toHaveLength(0);
	});
});

describe('chart', () => {
	it('groups a year in weeks that end today', () => {
		const days = lastNDays([], 365, new Date('2026-12-27T12:00:00'));
		days[364] = { ...days[364], totalFocusSeconds: 600, sessionsCompleted: 1 };
		const bars = weekBars(days);
		expect(bars).toHaveLength(53);
		expect(bars[52]).toMatchObject({ date: '2026-12-21', end: '2026-12-27', seconds: 600 });
		expect(bars.reduce((n, b) => n + b.sessions, 0)).toBe(1);
	});

	it('uses round steps that reach the tallest bar', () => {
		expect(axisTicks(0)).toEqual([0, 5, 10]);
		expect(axisTicks(50 * 60)).toEqual([0, 15, 30, 45, 60]);
		for (const minutes of [7, 61, 299, 900, 5000, 70000]) {
			const ticks = axisTicks(minutes * 60);
			expect(ticks[ticks.length - 1]).toBeGreaterThanOrEqual(minutes);
			expect(ticks.length).toBeLessThanOrEqual(6);
		}
	});

	it('writes durations like the Mac', () => {
		expect([0, 18, 60, 3600, 17640].map(formatDuration)).toEqual([
			'0 min',
			'18 s',
			'1 min',
			'1 h',
			'4 h 54 min'
		]);
	});
});
