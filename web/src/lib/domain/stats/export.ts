/** Focus history as a spreadsheet file. */
import type { FocusSession, Task } from '$lib/domain/entities/types';
import { isWorkPhase } from './daily';

function cell(value: string | number): string {
	let text = String(value);
	// A task title that starts like a formula must stay text in Excel.
	if (typeof value === 'string' && /^[=+\-@\t\r]/.test(text)) text = `'${text}`;
	return /[",\r\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
}

export function sessionsToCsv(sessions: FocusSession[], tasks: Task[]): string {
	const titles = new Map(tasks.map((x) => [x.id, x.title]));
	const rows = sessions
		.filter(
			(s) =>
				(s.status === 'completed' || s.status === 'skipped') && isWorkPhase(s.phase) && s.startedAt
		)
		.sort((a, b) => (a.startedAt ?? '').localeCompare(b.startedAt ?? ''))
		.map((s) => [
			s.startedAt ?? '',
			s.mode,
			(s.elapsedMs / 60_000).toFixed(1),
			s.status,
			titles.get(s.taskId ?? '') ?? '',
			s.satisfactionRating ?? '',
			s.journal ?? ''
		]);
	const header = ['started_at', 'mode', 'minutes', 'status', 'task', 'rating', 'note'];
	return [header, ...rows].map((row) => row.map(cell).join(',')).join('\r\n');
}
