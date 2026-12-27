<script lang="ts">
	/**
	 * Mac tasks table (MacPlanView) from 1024px up: Done / Title / Priority /
	 * Energy / Pomodoros / Due. Click selects, double click renames, ⓘ opens
	 * the inspector; rows drag to reorder or onto Focus in the sidebar.
	 */
	import { tick } from 'svelte';
	import { plan } from '$lib/stores/plan.svelte';
	import { currentLocale, t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import { dueInfo, formatDueShort, subtaskProgress } from '$lib/domain/tasks/plan';
	import type { Task, TaskPriority } from '$lib/domain/entities/types';
	import Icon from '$lib/design/Icon.svelte';
	import EnergyIcon from './EnergyIcon.svelte';

	let {
		tasks,
		selectedId,
		compact = false,
		reorderable = false,
		renameId = $bindable(null),
		onselect,
		oninspect,
		oncontext
	}: {
		tasks: Task[];
		selectedId: string | null;
		/** Inspector open: drop the Energy column. */
		compact?: boolean;
		reorderable?: boolean;
		/** Row in inline title edit. */
		renameId?: string | null;
		onselect: (id: string) => void;
		oninspect: (id: string) => void;
		oncontext: (task: Task, x: number, y: number) => void;
	} = $props();

	const ARROW: Record<TaskPriority, string> = { none: '', low: '↓', medium: '−', high: '↑' };

	let editEl = $state<HTMLInputElement | null>(null);
	$effect(() => {
		if (renameId) void tick().then(() => editEl?.select());
	});

	function commit(task: Task, value: string): void {
		if (renameId !== task.id) return; // Escape already left the field
		renameId = null;
		const title = value.trim();
		if (title && title !== task.title) void plan.updateTask(task.id, { title });
	}

	function dueLabel(task: Task): string {
		const info = dueInfo(task);
		if (info.kind === 'none') return '—';
		if (info.kind === 'date') return formatDueShort(info.dateKey ?? '', currentLocale());
		return t(`plan.due.${info.kind}`);
	}

	function onRowKey(e: KeyboardEvent, i: number): void {
		if (e.target !== e.currentTarget || e.metaKey || e.ctrlKey || e.altKey) return;
		const task = tasks[i];
		if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
			const next = tasks[i + (e.key === 'ArrowDown' ? 1 : -1)];
			if (!next) return;
			onselect(next.id);
			document.getElementById(`task-${next.id}`)?.focus();
		} else if (e.key === 'Enter') oninspect(task.id);
		else if (e.key === 'F2') renameId = task.id;
		else if (e.key === 'Delete' || e.key === 'Backspace') void plan.deleteTask(task.id);
		else return;
		e.preventDefault();
	}

	// ---- Drag: reorder inside the table, or drop on Focus in the sidebar ----
	let dragId = $state<string | null>(null);
	let dropAt = $state<number | null>(null);

	function dragStart(e: DragEvent, task: Task): void {
		dragId = task.id;
		e.dataTransfer?.setData('text/pepinillo-task', task.id);
		if (e.dataTransfer) e.dataTransfer.effectAllowed = 'move';
	}

	function dragOver(e: DragEvent & { currentTarget: HTMLElement }, i: number): void {
		if (!dragId || !reorderable) return;
		e.preventDefault();
		const box = e.currentTarget.getBoundingClientRect();
		dropAt = e.clientY > box.top + box.height / 2 ? i + 1 : i;
	}

	function drop(e: DragEvent): void {
		if (!dragId || dropAt === null) return;
		e.preventDefault();
		const from = tasks.findIndex((x) => x.id === dragId);
		// The target index is counted without the moved row.
		void plan.reorder(dragId, dropAt > from ? dropAt - 1 : dropAt);
		dragEnd();
	}

	function dragEnd(): void {
		dragId = null;
		dropAt = null;
	}
</script>

<div class="table" class:compact role="grid" aria-label={t('plan.title')}>
	<div class="row head" role="row">
		<span role="columnheader">{t('plan.done')}</span>
		<span role="columnheader">{t('plan.taskTitle')}</span>
		<span role="columnheader">{t('plan.priority')}</span>
		<span class="energy" role="columnheader">{t('plan.energy')}</span>
		<span role="columnheader">{t('plan.pomodoros')}</span>
		<span role="columnheader">{t('plan.dueDate')}</span>
	</div>

	{#each tasks as task, i (task.id)}
		{@const done = task.status === 'completed'}
		{@const selected = selectedId === task.id}
		{@const subs = subtaskProgress(task)}
		<div
			id="task-{task.id}"
			class="row"
			class:selected
			class:done
			class:drop-before={dropAt === i}
			class:drop-after={dropAt === tasks.length && i === tasks.length - 1}
			role="row"
			aria-selected={selected}
			tabindex={selected || (!tasks.some((x) => x.id === selectedId) && i === 0) ? 0 : -1}
			draggable={renameId !== task.id}
			onclick={() => onselect(task.id)}
			onkeydown={(e) => onRowKey(e, i)}
			oncontextmenu={(e) => {
				e.preventDefault();
				oncontext(task, e.clientX, e.clientY);
			}}
			ondragstart={(e) => dragStart(e, task)}
			ondragover={(e) => dragOver(e, i)}
			ondrop={drop}
			ondragend={dragEnd}
		>
			<span role="gridcell">
				<button
					class="check pressable"
					tabindex="-1"
					aria-label="{t(done ? 'plan.markIncomplete' : 'plan.complete')}: {task.title}"
					aria-pressed={done}
					onclick={(e) => {
						e.stopPropagation();
						void plan.toggleComplete(task.id);
					}}
				>
					{#if done}<Icon name="check" size={11} />{/if}
				</button>
			</span>
			<span class="title" role="gridcell">
				{#if renameId === task.id}
					<input
						bind:this={editEl}
						value={task.title}
						aria-label={t('plan.context.rename')}
						onclick={(e) => e.stopPropagation()}
						onblur={(e) => commit(task, e.currentTarget.value)}
						onkeydown={(e) => {
							if (e.key === 'Enter') commit(task, e.currentTarget.value);
							if (e.key === 'Escape') renameId = null;
						}}
					/>
				{:else}
					<!-- svelte-ignore a11y_no_static_element_interactions -->
					<span class="text" title={task.title} ondblclick={() => (renameId = task.id)}>
						{task.title}
					</span>
					{#if subs.total > 0}<span class="mini nums">{subs.done}/{subs.total}</span>{/if}
					{#if task.recurrenceRule}<Icon name="repeat" size={12} />{/if}
					<button
						class="info pressable"
						tabindex="-1"
						title={t('plan.inspector')}
						aria-label={t('plan.inspector')}
						onclick={(e) => {
							e.stopPropagation();
							oninspect(task.id);
						}}
					>
						<Icon name="info" size={14} />
					</button>
				{/if}
			</span>
			<span class="priority {task.priority}" role="gridcell">
				{#if task.priority === 'none'}
					—
				{:else}
					<i aria-hidden="true">{ARROW[task.priority]}</i>
					{t(`plan.priority.${task.priority}` as MessageKey)}
				{/if}
			</span>
			<span class="energy" role="gridcell">
				<EnergyIcon energy={task.energy} size={14} />
				{t(`plan.energy.${task.energy}` as MessageKey)}
			</span>
			<span class="pomos nums" role="gridcell">
				<Icon name="timer" size={13} />
				{task.completedPomodoros ?? 0}/{task.estimatedPomodoros}
			</span>
			<span class="due" class:overdue={dueInfo(task).kind === 'overdue'} role="gridcell">
				{dueLabel(task)}
			</span>
		</div>
	{/each}
</div>

<style>
	.table {
		padding: 0 var(--space-3);
		font-size: var(--text-sm);
	}

	.row {
		position: relative;
		display: grid;
		grid-template-columns: 34px minmax(0, 1fr) 104px 128px 92px 92px;
		align-items: center;
		column-gap: var(--space-3);
		min-height: 32px;
		padding: 0 var(--space-2);
		border-bottom: 1px solid var(--border);
		cursor: default;
	}

	.compact .row {
		grid-template-columns: 34px minmax(0, 1fr) 84px 72px 84px;
	}

	.compact .energy {
		display: none;
	}

	.head {
		position: sticky;
		top: 0;
		z-index: 2;
		min-height: 28px;
		background: var(--bg);
		font-size: var(--text-2xs);
		font-weight: 600;
	}

	.head span + span {
		border-left: 1px solid var(--border);
		padding-left: var(--space-2);
		margin-left: calc(-1 * var(--space-2));
	}

	.row:not(.head):hover {
		background: var(--surface-alt);
	}

	.row:focus-visible {
		border-radius: 6px;
	}

	/* Mac selection: solid accent, everything on the row turns white */
	.row.selected {
		border-color: transparent;
		border-radius: 6px;
		background: var(--brand);
		color: var(--on-brand);
	}

	.row.selected :global(*) {
		color: var(--on-brand) !important;
	}

	.row.done .text {
		color: var(--muted);
		text-decoration: line-through;
	}

	.drop-before::before,
	.drop-after::after {
		content: '';
		position: absolute;
		inset: auto 0;
		height: 2px;
		border-radius: 2px;
		background: var(--mode-flowtime);
	}

	.drop-before::before {
		top: -1px;
	}

	.drop-after::after {
		bottom: -1px;
	}

	.check {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		width: 15px;
		height: 15px;
		margin-left: 5px;
		padding: 0;
		border: 1.5px solid var(--faint);
		border-radius: 50%;
		background: none;
		color: var(--on-brand);
		cursor: pointer;
	}

	/* 15px drawn, 30px to hit */
	.check::after {
		content: '';
		position: absolute;
		width: 30px;
		height: 30px;
	}

	.check[aria-pressed='true'] {
		border-color: var(--brand);
		background: var(--brand);
	}

	.selected .check {
		border-color: var(--on-brand);
	}

	.title,
	.energy,
	.pomos,
	.priority {
		display: flex;
		align-items: center;
		gap: 6px;
		min-width: 0;
	}

	.title {
		color: var(--ink);
	}

	.text {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.title input {
		width: 100%;
		min-height: 24px;
		padding: 0 6px;
		border: 1px solid var(--brand);
		border-radius: 5px;
		background: var(--bg);
		color: var(--ink) !important;
	}

	.mini {
		font-size: var(--text-2xs);
		color: var(--muted);
	}

	.info {
		display: inline-flex;
		margin-left: auto;
		padding: 4px;
		border: none;
		background: none;
		color: var(--muted);
		opacity: 0;
		cursor: pointer;
	}

	.row:hover .info,
	.row.selected .info {
		opacity: 1;
	}

	.priority i {
		width: 10px;
		font-style: normal;
		font-weight: 700;
	}

	.high i {
		color: #e53935;
	}
	.medium i {
		color: #fb8c00;
	}
	.low i {
		color: #1e88e5;
	}

	.priority.none,
	.pomos :global(svg),
	.due {
		color: var(--muted);
	}

	.due.overdue {
		color: var(--danger);
		font-weight: 550;
	}
</style>
