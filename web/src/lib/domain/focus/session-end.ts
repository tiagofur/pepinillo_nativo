/**
 * How a focus session ends and how an interrupted one comes back — pure rules
 * shared with the native apps (iOS FocusEngine.abandonSession,
 * ManualStopRule and resolveGhostResume).
 */
import type { FocusMode, FocusPhase, FocusSession, Preferences } from '$lib/domain/entities/types';
import { liveElapsedMs } from './engine';
import { flowtimeBreakMinutes, isBreakPhase, pomodoroConfigFrom } from './phases';

/** Below this, stopping a count-up mode is an abandon, not a session (#1112). */
export const MINIMUM_COMPLETED_MS = 60_000;

/**
 * Status recorded when the person presses End Session. Stopping is how
 * Flowtime and Stopwatch finish, so a minute or more counts as completed; a
 * countdown stopped early is always partial credit.
 */
export function manualStopStatus(mode: FocusMode, elapsedMs: number): 'completed' | 'skipped' {
	const countUp = mode === 'flowtime' || mode === 'stopwatch';
	return countUp && elapsedMs >= MINIMUM_COMPLETED_MS ? 'completed' : 'skipped';
}

export interface PhaseDurations {
	prefs: Preferences;
	/** Next Time Block length (the ±5 buttons change it without touching Settings). */
	blockMinutes: number;
	/** Next Pomodoro length chosen with ±5; null follows Settings. */
	pomodoroMinutes: number | null;
	/** Focus done before a Flowtime break: it sets the length of the break. */
	flowWorkMs?: number;
}

/** Length of a phase; null means count-up. */
export function phaseTargetMs(mode: FocusMode, phase: FocusPhase, d: PhaseDurations): number | null {
	if (mode === 'pomodoro') {
		const cfg = pomodoroConfigFrom(d.prefs);
		if (phase === 'shortBreak') return cfg.breakMs;
		if (phase === 'longBreak') return cfg.longBreakMs;
		return d.pomodoroMinutes != null ? d.pomodoroMinutes * 60_000 : cfg.workMs;
	}
	if (mode === 'flowtime' && isBreakPhase(phase)) {
		return flowtimeBreakMinutes(Math.round((d.flowWorkMs ?? 0) / 60_000)) * 60_000;
	}
	if (mode === 'timeblock' && phase === 'work') return d.blockMinutes * 60_000;
	return null;
}

/**
 * Focus already done by a session whose tab was closed. A countdown kept its
 * wall-clock end, so it goes on by the clock; an open-ended session returns to
 * its last saved mark, a lower bound that never credits time away. A paused
 * session had its clock stopped.
 */
export function ghostElapsedMs(ghost: FocusSession, now: Date): number {
	if (ghost.status === 'paused' || ghost.targetMs == null) return ghost.elapsedMs;
	return Math.min(ghost.targetMs, liveElapsedMs(ghost, now));
}

const POMODORO_RANGE = { min: 5, max: 120 };

/** ±5 on the Focus stage for Pomodoro (same bounds as the native steppers). */
export function adjustPomodoroMinutes(current: number, delta: number): number {
	return Math.min(POMODORO_RANGE.max, Math.max(POMODORO_RANGE.min, current + delta));
}
