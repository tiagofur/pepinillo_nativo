/** Context menu of a task (MacPlanView contextMenu), shared by table and list. */
import type { Task } from '$lib/domain/entities/types';
import { planPatch, quickDayKey } from '$lib/domain/tasks/plan';
import type { ContextMenuItem } from '$lib/features/shell/ContextMenu.svelte';
import { t } from '$lib/i18n/i18n.svelte';
import type { MessageKey } from '$lib/i18n/messages';
import { plan } from '$lib/stores/plan.svelte';

// Mac menu order: Priority sorted(by: >) → high, medium, low, none.
export const PRIORITIES = ['high', 'medium', 'low', 'none'] as const;
export const ENERGIES = ['deep', 'shallow', 'admin'] as const;

export const QUICK_DAYS = [
	{ id: 'today', key: 'plan.filter.today' },
	{ id: 'tomorrow', key: 'plan.planTomorrow' },
	{ id: 'weekend', key: 'plan.planWeekend' }
] as const;

export function taskMenu(
	task: Task,
	actions: { rename: () => void; focus: () => void; inspect: () => void }
): ContextMenuItem[] {
	const completed = task.status === 'completed';
	const update = (patch: Partial<Task>) => void plan.updateTask(task.id, patch);
	const clearDay: ContextMenuItem = {
		id: 'planRemove',
		label: t('plan.removeDate'),
		destructive: true,
		onselect: () => update(planPatch(null))
	};
	return [
		{ id: 'inspect', label: t('plan.inspector'), onselect: actions.inspect },
		{ id: 'rename', label: t('plan.context.rename'), onselect: actions.rename },
		{ id: 'sep0', kind: 'separator' },
		{ id: 'focus', label: t('plan.focusTask'), disabled: completed, onselect: actions.focus },
		{
			id: 'toggle',
			label: t(completed ? 'plan.markIncomplete' : 'plan.complete'),
			onselect: () => void plan.toggleComplete(task.id)
		},
		{ id: 'sep1', kind: 'separator' },
		{
			id: 'priority',
			label: t('plan.priority'),
			kind: 'submenu',
			children: PRIORITIES.map((priority) => ({
				id: priority,
				label: t(`plan.priority.${priority}` as MessageKey),
				checked: task.priority === priority,
				onselect: () => update({ priority })
			}))
		},
		{
			id: 'energy',
			label: t('plan.energy'),
			kind: 'submenu',
			children: ENERGIES.map((energy) => ({
				id: energy,
				label: t(`plan.energy.${energy}` as MessageKey),
				checked: task.energy === energy,
				onselect: () => update({ energy })
			}))
		},
		{
			id: 'planFor',
			label: t('plan.scheduleFor'),
			kind: 'submenu',
			children: [
				...QUICK_DAYS.map((day) => ({
					id: day.id,
					label: t(day.key),
					checked: task.plannedDate === quickDayKey(day.id),
					onselect: () => update(planPatch(quickDayKey(day.id)))
				})),
				...(task.plannedDate ? [clearDay] : [])
			]
		},
		{ id: 'sep2', kind: 'separator' },
		{
			id: 'delete',
			label: t('plan.delete'),
			destructive: true,
			onselect: () => void plan.deleteTask(task.id)
		}
	];
}
