<script lang="ts">
	/** Mac task inspector: a column on the right edge on desktop, a sheet on
	 * smaller screens. Same grouped rows as Settings. */
	import { MediaQuery } from 'svelte/reactivity';
	import { plan } from '$lib/stores/plan.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import { listSessions } from '$lib/data/local/idb';
	import type { Task } from '$lib/domain/entities/types';
	import { isWorkPhase } from '$lib/domain/stats/daily';
	import { suggestEnergy } from '$lib/domain/tasks/energy';
	import { planPatch, quickDayKey } from '$lib/domain/tasks/plan';
	import { RECURRENCE_PRESETS, type RecurrencePresetKey } from '$lib/domain/tasks/recurrence';
	import { formatDuration } from '$lib/format/duration';
	import NumberRow from '$lib/features/settings/NumberRow.svelte';
	import SelectRow from '$lib/features/settings/SelectRow.svelte';
	import Icon from '$lib/design/Icon.svelte';
	import Sheet from '$lib/design/Sheet.svelte';
	import { ENERGIES, PRIORITIES, QUICK_DAYS } from './taskMenu';

	let {
		task,
		onclose,
		onfocus
	}: { task: Task | null; onclose: () => void; onfocus: (task: Task) => void } = $props();

	const desktop = new MediaQuery('min-width: 1024px');

	let subtask = $state('');
	let history = $state<{ sessions: number; seconds: number } | null>(null);

	let taskId = $derived(task?.id);
	$effect(() => {
		const id = taskId;
		history = null;
		if (!id) return;
		let current = true;
		void listSessions().then((all) => {
			if (!current) return;
			const mine = all.filter((s) => s.taskId === id && isWorkPhase(s.phase));
			history = {
				sessions: mine.filter((s) => s.status === 'completed').length,
				seconds: mine.reduce((sum, s) => sum + s.elapsedMs / 1000, 0)
			};
		});
		return () => (current = false);
	});

	function update(patch: Partial<Task>): void {
		if (task) void plan.updateTask(task.id, patch);
	}

	async function addSubtask(): Promise<void> {
		if (!task || !subtask.trim()) return;
		const title = subtask;
		subtask = '';
		await plan.addSubtask(task.id, title);
	}

	function remove(): void {
		if (!task) return;
		void plan.deleteTask(task.id); // the toast offers to undo it
		onclose();
	}

	const NEVER = 'never';
	const CUSTOM = 'custom';
	let repeat = $derived.by(() => {
		if (!task?.recurrenceRule) return NEVER;
		return RECURRENCE_PRESETS.find((p) => p.rrule === task.recurrenceRule)?.key ?? CUSTOM;
	});
	let repeatOptions = $derived([
		{ id: NEVER, label: t('plan.recurrence.never') },
		...RECURRENCE_PRESETS.map((p) => ({
			id: p.key as string,
			label: t(`plan.recurrence.${p.key}` as MessageKey),
			disabled: !plan.canUseRecurrence()
		})),
		// A rule made on another device that has no preset here.
		...(repeat === CUSTOM ? [{ id: CUSTOM, label: t('plan.recurrence.custom') }] : [])
	]);

	function setRepeat(id: string): void {
		if (task && id !== CUSTOM) {
			void plan.setRecurrence(task.id, id === NEVER ? null : (id as RecurrencePresetKey));
		}
	}
</script>

{#if desktop.current}
	{#if task}
		<aside class="inspector" aria-label={t('plan.inspector')}>{@render body(task)}</aside>
	{/if}
{:else}
	<Sheet open={task !== null} {onclose} title={t('plan.inspector')}>
		{#if task}{@render body(task)}{/if}
	</Sheet>
{/if}

{#snippet body(task: Task)}
	{@const done = task.status === 'completed'}
	<header>
		<button
			class="check pressable"
			aria-label={t(done ? 'plan.markIncomplete' : 'plan.complete')}
			aria-pressed={done}
			onclick={() => void plan.toggleComplete(task.id)}
		>
			{#if done}<Icon name="check" size={12} />{/if}
		</button>
		<input
			class="title"
			value={task.title}
			aria-label={t('plan.taskTitle')}
			onchange={(e) => {
				const title = e.currentTarget.value.trim();
				if (title) update({ title });
				else e.currentTarget.value = task.title;
			}}
			onkeydown={(e) => e.key === 'Enter' && e.currentTarget.blur()}
		/>
		{#if desktop.current}
			<button class="icon pressable" aria-label={t('common.close')} onclick={onclose}>
				<Icon name="close" size={14} />
			</button>
		{/if}
	</header>

	<div class="scroll">
		<section>
			<h3 class="form-title">{t('plan.notes')}</h3>
			<textarea
				rows="3"
				placeholder={t('plan.notesPlaceholder')}
				aria-label={t('plan.notes')}
				value={task.notes ?? ''}
				onchange={(e) => update({ notes: e.currentTarget.value })}
			></textarea>
		</section>

		<section>
			<h3 class="form-title">{t('plan.planning')}</h3>
			<div class="form-group">
				<SelectRow
					label={t('plan.priority')}
					value={task.priority}
					options={PRIORITIES.map((id) => ({
						id,
						label: t(`plan.priority.${id}` as MessageKey)
					}))}
					onchange={(priority) => update({ priority })}
				/>
				<SelectRow
					label={t('plan.energy')}
					value={task.energy}
					options={ENERGIES.map((id) => ({ id, label: t(`plan.energy.${id}` as MessageKey) }))}
					onchange={(energy) => update({ energy })}
				/>
				<NumberRow
					label={t('plan.estPomos')}
					value={task.estimatedPomodoros}
					min={1}
					max={Math.max(8, task.estimatedPomodoros)}
					unit=""
					onchange={(estimatedPomodoros) => update({ estimatedPomodoros })}
				/>
				<div class="form-row">
					<span>{t('plan.scheduleFor')}</span>
					<input
						type="date"
						aria-label={t('plan.scheduleFor')}
						value={task.plannedDate ?? ''}
						onchange={(e) => update(planPatch(e.currentTarget.value || null))}
					/>
				</div>
				<div class="days">
					{#each QUICK_DAYS as day (day.id)}
						{@const key = quickDayKey(day.id)}
						<button
							class="pressable"
							aria-pressed={task.plannedDate === key}
							onclick={() => update(planPatch(task.plannedDate === key ? null : key))}
						>
							{t(day.key)}
						</button>
					{/each}
				</div>
				<label class="form-row">
					<span>{t('plan.dueDate')}</span>
					<input
						type="date"
						value={task.dueDate ?? ''}
						onchange={(e) => update({ dueDate: e.currentTarget.value || null })}
					/>
				</label>
				<SelectRow
					label={t('plan.recurrence')}
					value={repeat}
					options={repeatOptions}
					onchange={setRepeat}
				/>
			</div>
			<button
				class="hint pressable"
				onclick={() => update({ energy: suggestEnergy(new Date().getHours()) })}
			>
				<Icon name="sparkles" size={13} />
				{t('plan.energySuggest')}
			</button>
		</section>

		<section>
			<h3 class="form-title">{t('plan.subtasks')}</h3>
			<div class="form-group">
				{#each task.subtasks ?? [] as s (s.id)}
					<div class="form-row sub">
						<button
							class="check pressable"
							aria-pressed={s.isCompleted}
							aria-label="{t('plan.complete')}: {s.title}"
							onclick={() => void plan.toggleSubtask(task.id, s.id)}
						>
							{#if s.isCompleted}<Icon name="check" size={12} />{/if}
						</button>
						<span class:done={s.isCompleted}>{s.title}</span>
						<button
							class="icon pressable"
							aria-label="{t('plan.subtaskDelete')}: {s.title}"
							onclick={() => void plan.deleteSubtask(task.id, s.id)}
						>
							<Icon name="close" size={12} />
						</button>
					</div>
				{/each}
				{#if plan.canUseSubtasks()}
					<div class="form-row">
						<input
							class="add"
							placeholder={t('plan.subtaskAdd')}
							aria-label={t('plan.subtaskAdd')}
							bind:value={subtask}
							onkeydown={(e) => e.key === 'Enter' && void addSubtask()}
						/>
					</div>
				{:else}
					<p class="form-row form-value">
						<span>{t('plan.subtasksGate')}</span>
						<a href="/upgrade">{t('plan.upgradeCta')}</a>
					</p>
				{/if}
			</div>
		</section>

		<section>
			<h3 class="form-title">{t('plan.analytics')}</h3>
			<div class="form-group">
				<div class="form-row">
					<span>{t('plan.history.time')}</span>
					<span class="form-value nums">{formatDuration(history?.seconds ?? 0)}</span>
				</div>
				<div class="form-row">
					<span>{t('dash.kpi.sessions')}</span>
					<span class="form-value nums">{history?.sessions ?? 0}</span>
				</div>
				<div class="form-row">
					<span>{t('plan.history.pomodoros')}</span>
					<span class="form-value nums">{task.completedPomodoros ?? 0}</span>
				</div>
			</div>
		</section>

		<button class="delete pressable" onclick={remove}>
			<Icon name="trash" size={14} />
			{t('plan.delete')}
		</button>
	</div>

	<footer>
		<button class="btn btn-primary pressable" disabled={done} onclick={() => onfocus(task)}>
			<Icon name="play" size={14} />
			{t('plan.focusSession')}
		</button>
	</footer>
{/snippet}

<style>
	.inspector {
		display: flex;
		flex-direction: column;
		width: 300px;
		flex: none;
		min-height: 0;
		border-left: 1px solid var(--border);
	}

	header {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		padding: var(--space-3) var(--space-4);
	}

	.inspector header {
		border-bottom: 1px solid var(--border);
	}

	.title {
		flex: 1;
		min-width: 0;
		padding: 4px 6px;
		border: none;
		border-radius: 6px;
		background: none;
		font-size: 0.9375rem;
		font-weight: 600;
	}

	.scroll {
		display: flex;
		flex-direction: column;
		gap: var(--space-5);
		padding: var(--space-3) var(--space-4);
	}

	.inspector .scroll {
		flex: 1;
		min-height: 0;
		overflow-y: auto;
		scrollbar-width: thin;
	}

	.check {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		width: 18px;
		height: 18px;
		flex: none;
		padding: 0;
		border: 1.5px solid var(--faint);
		border-radius: 50%;
		background: none;
		color: var(--on-brand);
		cursor: pointer;
	}

	.check[aria-pressed='true'] {
		border-color: var(--brand);
		background: var(--brand);
	}

	.icon {
		display: inline-flex;
		padding: 5px;
		border: none;
		border-radius: 50%;
		background: var(--surface-sunken);
		color: var(--muted);
		cursor: pointer;
	}

	textarea {
		display: block;
		width: 100%;
		padding: var(--space-2) var(--space-3);
		border: 1px solid var(--hairline);
		border-radius: 10px;
		background: var(--surface-alt);
		resize: vertical;
	}

	input[type='date'] {
		padding: 2px 6px;
		border: 1px solid var(--border);
		border-radius: 7px;
		background: var(--surface);
		font-size: var(--text-sm);
	}

	@media (pointer: coarse) {
		input[type='date'] {
			font-size: 16px; /* iOS zooms into smaller fields */
		}
	}

	.days {
		display: flex;
		gap: 6px;
		padding-bottom: var(--space-2);
	}

	.days button {
		flex: 1;
		min-height: max(26px, calc(var(--touch-target) - 8px));
		padding: 0 4px;
		border: none;
		border-radius: 7px;
		background: var(--surface-sunken);
		font-size: var(--text-xs);
		cursor: pointer;
	}

	.days button[aria-pressed='true'] {
		background: var(--brand);
		color: var(--on-brand);
	}

	.days + :global(.form-row) {
		border-top: 1px solid var(--border);
	}

	.hint,
	.delete {
		display: inline-flex;
		align-items: center;
		align-self: flex-start;
		gap: 6px;
		margin-top: var(--space-2);
		padding: 4px 6px;
		border: none;
		border-radius: 6px;
		background: none;
		color: var(--brand);
		font-size: var(--text-xs);
		cursor: pointer;
	}

	.delete {
		color: var(--danger);
		font-size: var(--text-sm);
	}

	.sub {
		justify-content: flex-start;
		gap: var(--space-2);
	}

	.sub span {
		flex: 1;
		min-width: 0;
		overflow-wrap: anywhere;
	}

	.sub .done {
		color: var(--muted);
		text-decoration: line-through;
	}

	.add {
		width: 100%;
		border: none;
		background: none;
	}

	.add:focus {
		outline: none;
		box-shadow: none;
	}

	footer {
		padding: var(--space-3) var(--space-4);
	}

	.inspector footer {
		border-top: 1px solid var(--border);
	}

	footer .btn {
		width: 100%;
		font-size: var(--text-sm);
	}
</style>
