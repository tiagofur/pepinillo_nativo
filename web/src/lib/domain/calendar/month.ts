/** Month grid of focus and tasks (CalendarView on iPhone). */
import type { FocusSession, Task } from '$lib/domain/entities/types';
import { buildDailyStats, isWorkPhase } from '$lib/domain/stats/daily';
import { localDateKey } from '$lib/domain/tasks/recurrence';

export interface CalendarDay {
	key: string;
	inMonth: boolean;
	focusSeconds: number;
	sessions: number;
	/** 0–4: how strong the day is tinted. */
	level: number;
	/** Active tasks planned for, or due on, this day. */
	tasks: number;
}

const LEVEL_MINUTES = [0, 25, 60, 120];

export function focusLevel(seconds: number): number {
	if (seconds <= 0) return 0;
	return LEVEL_MINUTES.filter((m) => seconds / 60 >= m).length;
}

export function taskDay(task: Task): string | null {
	return task.plannedDate ?? task.dueDate ?? null;
}

/** Whole weeks that cover the month. `weekStart`: 0 = Sunday, 1 = Monday. */
export function buildMonth(
	year: number,
	month: number,
	sessions: FocusSession[],
	tasks: Task[],
	weekStart: 0 | 1 = 1
): CalendarDay[] {
	const stats = new Map(buildDailyStats(sessions).map((d) => [d.date, d]));
	const planned = new Map<string, number>();
	for (const task of tasks) {
		const key = task.status === 'active' ? taskDay(task) : null;
		if (key) planned.set(key, (planned.get(key) ?? 0) + 1);
	}

	const lead = (new Date(year, month, 1).getDay() - weekStart + 7) % 7;
	const daysInMonth = new Date(year, month + 1, 0).getDate();
	const cells = Math.ceil((lead + daysInMonth) / 7) * 7;
	return Array.from({ length: cells }, (_, i) => {
		const date = new Date(year, month, 1 - lead + i);
		const key = localDateKey(date);
		const stat = stats.get(key);
		const focusSeconds = stat?.totalFocusSeconds ?? 0;
		return {
			key,
			inMonth: date.getMonth() === month,
			focusSeconds,
			sessions: stat?.sessionsCompleted ?? 0,
			level: focusLevel(focusSeconds),
			tasks: planned.get(key) ?? 0
		};
	});
}

/** What happened, and what is planned, on one day. */
export function dayDetail(
	key: string,
	sessions: FocusSession[],
	tasks: Task[]
): { sessions: FocusSession[]; planned: Task[]; completed: Task[] } {
	return {
		sessions: sessions
			.filter(
				(s) =>
					(s.status === 'completed' || s.status === 'skipped') &&
					isWorkPhase(s.phase) &&
					!!s.startedAt &&
					localDateKey(new Date(s.startedAt)) === key
			)
			.sort((a, b) => (a.startedAt ?? '').localeCompare(b.startedAt ?? '')),
		planned: tasks.filter((x) => x.status === 'active' && taskDay(x) === key),
		completed: tasks.filter(
			(x) => x.completedAt != null && localDateKey(new Date(x.completedAt)) === key
		)
	};
}
