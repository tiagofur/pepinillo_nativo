import { describe, expect, it } from 'vitest';
import type { FocusSession, Task } from '$lib/domain/entities/types';
import { sessionsToCsv } from '$lib/domain/stats/export';

const base = {
	mode: 'pomodoro',
	status: 'completed',
	phase: 'work',
	elapsedMs: 1_500_000,
	startedAt: '2026-12-01T10:00:00.000Z',
	taskId: 't1',
	journal: ''
} as FocusSession;

describe('sessionsToCsv', () => {
	it('writes work sessions in order and skips breaks and live ones', () => {
		const csv = sessionsToCsv(
			[
				{ ...base, id: '2', startedAt: '2026-12-02T10:00:00.000Z', status: 'skipped' },
				{ ...base, id: '1' },
				{ ...base, id: '3', phase: 'shortBreak' },
				{ ...base, id: '4', status: 'running' }
			],
			[{ id: 't1', title: 'Informe' } as Task]
		);
		expect(csv.split('\r\n')).toEqual([
			'started_at,mode,minutes,status,task,rating,note',
			'2026-12-01T10:00:00.000Z,pomodoro,25.0,completed,Informe,,',
			'2026-12-02T10:00:00.000Z,pomodoro,25.0,skipped,Informe,,'
		]);
	});

	it('quotes text and defuses formulas', () => {
		const csv = sessionsToCsv(
			[{ ...base, id: '1', journal: 'Bien, "muy" bien' }],
			[{ id: 't1', title: '=SUM(A1)' } as Task]
		);
		expect(csv).toContain(`,'=SUM(A1),,"Bien, ""muy"" bien"`);
	});
});
