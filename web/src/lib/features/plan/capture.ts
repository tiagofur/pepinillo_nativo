/** The one way to turn typed text into a task (Plan row, ⌘K palette). */
import type { Task } from '$lib/domain/entities/types';
import { parsedQuickAddOverrides } from '$lib/domain/tasks/natural-date';
import { formatDueShort } from '$lib/domain/tasks/plan';
import { currentLocale, t } from '$lib/i18n/i18n.svelte';
import { plan } from '$lib/stores/plan.svelte';
import { toast } from '$lib/stores/toast.svelte';

/**
 * A date at the end of the text plans the task and leaves the title (#994);
 * the toast can take the date off again. Null when the free cap blocks it, so
 * the caller keeps the text. Returns `dated` so callers don't toast twice.
 */
export async function captureTask(
	text: string,
	defaults: Partial<Task> = {}
): Promise<{ task: Task; dated: boolean } | null> {
	const { title, overrides } = parsedQuickAddOverrides(text, new Date());
	const task = await plan.addTask(title, { ...defaults, ...overrides });
	if (!task) return null;
	if (!overrides.plannedDate) return { task, dated: false };
	const date = formatDueShort(overrides.plannedDate, currentLocale());
	toast.action(t('plan.taskParsedBanner', { title, date }), t('plan.removeDate'), () => {
		void plan.updateTask(task.id, {
			plannedDate: null,
			scheduledForToday: false,
			title: text.trim()
		});
	});
	return { task, dated: true };
}
