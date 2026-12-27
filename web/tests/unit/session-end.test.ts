import { describe, expect, it } from 'vitest';
import { createIdleSession, pauseSession, startSession } from '$lib/domain/focus/engine';
import {
	adjustPomodoroMinutes,
	ghostElapsedMs,
	manualStopStatus,
	phaseTargetMs
} from '$lib/domain/focus/session-end';
import { sessionToRemote } from '$lib/data/sync/mappers';
import { DEFAULT_PREFERENCES } from '$lib/domain/entities/types';

const T0 = new Date('2026-12-27T10:00:00Z');
const later = (min: number) => new Date(T0.getTime() + min * 60_000);
const d = { prefs: DEFAULT_PREFERENCES, blockMinutes: 60, pomodoroMinutes: null };

describe('manualStopStatus (#1112 parity)', () => {
	it('counts a minute or more of Flowtime or Stopwatch as completed', () => {
		expect(manualStopStatus('flowtime', 60_000)).toBe('completed');
		expect(manualStopStatus('stopwatch', 600_000)).toBe('completed');
		expect(manualStopStatus('stopwatch', 59_999)).toBe('skipped');
	});
	it('never completes a countdown stopped early', () => {
		expect(manualStopStatus('pomodoro', 24 * 60_000)).toBe('skipped');
		expect(manualStopStatus('timeblock', 50 * 60_000)).toBe('skipped');
	});
});

describe('phaseTargetMs', () => {
	it('gives each Pomodoro phase its own length', () => {
		const prefs = { ...DEFAULT_PREFERENCES, pomodoroWorkMinutes: 40 };
		expect(phaseTargetMs('pomodoro', 'work', { ...d, prefs })).toBe(40 * 60_000);
		expect(phaseTargetMs('pomodoro', 'shortBreak', d)).toBe(5 * 60_000);
		expect(phaseTargetMs('pomodoro', 'longBreak', d)).toBe(15 * 60_000);
		expect(phaseTargetMs('pomodoro', 'work', { ...d, pomodoroMinutes: 30 })).toBe(30 * 60_000);
	});
	it('leaves count-up modes open and sizes the Flowtime break by the focus done', () => {
		expect(phaseTargetMs('stopwatch', 'work', d)).toBeNull();
		expect(phaseTargetMs('flowtime', 'work', d)).toBeNull();
		expect(phaseTargetMs('flowtime', 'shortBreak', { ...d, flowWorkMs: 60 * 60_000 })).toBe(10 * 60_000);
		expect(phaseTargetMs('timeblock', 'work', { ...d, blockMinutes: 90 })).toBe(90 * 60_000);
	});
});

describe('ghostElapsedMs', () => {
	it('keeps a countdown on the wall clock, capped at its length', () => {
		const s = startSession(createIdleSession('pomodoro'), T0);
		expect(ghostElapsedMs(s, later(10))).toBe(10 * 60_000);
		expect(ghostElapsedMs(s, later(90))).toBe(25 * 60_000);
	});
	it('does not count time away for a paused or an open-ended session', () => {
		const paused = pauseSession(startSession(createIdleSession('pomodoro'), T0), later(4));
		expect(ghostElapsedMs(paused, later(60))).toBe(4 * 60_000);
		const open = { ...startSession(createIdleSession('stopwatch'), T0), elapsedMs: 120_000 };
		expect(ghostElapsedMs(open, later(60))).toBe(120_000);
	});
});

it('bounds the Pomodoro stepper like the native apps', () => {
	expect(adjustPomodoroMinutes(5, -5)).toBe(5);
	expect(adjustPomodoroMinutes(118, 5)).toBe(120);
});

it('never pushes a break as a work session', () => {
	const done = { ...startSession(createIdleSession('pomodoro'), T0), status: 'completed' as const };
	expect(sessionToRemote({ ...done, phase: 'work' })).not.toBeNull();
	expect(sessionToRemote({ ...done, phase: 'shortBreak' })).toBeNull();
});
