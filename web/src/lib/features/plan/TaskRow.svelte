<script lang="ts">
	import type { Task } from '$lib/domain/entities/types';
	import { subtaskProgress, dueInfo, formatDueShort, planningBucket } from '$lib/domain/tasks/plan';
	import Icon from '$lib/design/Icon.svelte';
	import { plan } from '$lib/stores/plan.svelte';
	import { localDateKey } from '$lib/domain/tasks/recurrence';
	import { t, currentLocale } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';

	let {
		task,
		selected,
		onselect,
		ontoggle,
		onfocus,
		dragging = false,
		ondragstart,
		ondragover,
		ondrop,
		oncontext
	}: {
		task: Task;
		selected: boolean;
		onselect: () => void;
		ontoggle: () => void;
		onfocus: () => void;
		dragging?: boolean;
		ondragstart?: () => void;
		ondragover?: (e: DragEvent) => void;
		ondrop?: () => void;
		oncontext?: (x: number, y: number) => void;
	} = $props();

	// Mac parity: long-press opens the row context menu on touch.
	let pressTimer: ReturnType<typeof setTimeout> | null = null;
	let pressX = 0;
	let pressY = 0;
	// The gesture's synthesized click must not instantly close the menu.
	let suppressClick = false;

	function touchStart(e: TouchEvent): void {
		if (!oncontext) return;
		if (e.touches.length !== 1) {
			touchCancel();
			return;
		}
		const t = e.touches[0];
		if (!t) return;
		pressX = t.clientX;
		pressY = t.clientY;
		pressTimer = setTimeout(() => {
			pressTimer = null;
			suppressClick = true;
			setTimeout(() => (suppressClick = false), 450);
			oncontext?.(pressX, pressY);
		}, 500);
	}

	// Movement with a 10px slop: finger jitter never cancels the press.
	function touchMove(e: TouchEvent): void {
		if (!pressTimer) return;
		const t = e.touches[0];
		if (!t) return;
		if (Math.abs(t.clientX - pressX) > 10 || Math.abs(t.clientY - pressY) > 10) touchCancel();
	}

	function touchCancel(): void {
		if (pressTimer) {
			clearTimeout(pressTimer);
			pressTimer = null;
		}
	}

	function onClickCapture(e: MouseEvent): void {
		if (suppressClick) {
			e.stopPropagation();
			e.preventDefault();
		}
	}

	// Destructors: a pending press must not fire for an unmounted row.
	$effect(() => {
		return () => {
			if (pressTimer) clearTimeout(pressTimer);
		};
	});

	// Native PriorityColors.kt: fixed semantic colors (not theme-dependent).
	const PRIORITY_COLOR: Record<string, string> = {
		none: 'transparent',
		low: '#1e88e5',
		medium: '#fb8c00',
		high: '#e53935'
	};

	// Native EnergyColors.kt: deep=primary, regular=tertiary, light=secondary
	// mapped to the shared brand/grammar palette.
	const ENERGY_COLOR: Record<string, string> = {
		deep: 'var(--energy-deep)',
		shallow: 'var(--energy-shallow)',
		admin: 'var(--energy-admin)'
	};

	const ENERGY_LABEL: Record<string, MessageKey> = {
		deep: 'plan.energy.deep',
		shallow: 'plan.energy.shallow',
		admin: 'plan.energy.admin'
	};

	let dueLabel = $derived.by(() => {
		const info = dueInfo(task);
		if (info.kind === 'none') return '';
		if (info.kind === 'date' && info.dateKey) return formatDueShort(info.dateKey, currentLocale());
		return t(
			info.kind === 'today'
				? 'plan.due.today'
				: info.kind === 'tomorrow'
					? 'plan.due.tomorrow'
					: 'plan.due.overdue'
		);
	});

	// S6 (#991): a past plan reads «Pospuesta · <día original>» even when a due
	// chip exists (brief); a future plan without due shows its chosen day.
	let postponed = $derived.by(() => {
		if (task.status !== 'active' || !task.plannedDate) return false;
		const bucket = planningBucket(task.plannedDate, task.dueDate, task.scheduledForToday === true, task.status);
		return bucket.kind === 'today' && bucket.postponed;
	});
	let postponedLabel = $derived(
		postponed ? `${t('plan.postponed')} · ${formatDueShort(task.plannedDate ?? '', currentLocale())}` : ''
	);

	let subs = $derived(subtaskProgress(task));
</script>

<li
	class="row"
	class:selected
	class:dragging
	draggable="true"
	ondragstart={ondragstart}
	ondragover={ondragover}
	ondrop={ondrop}
	ontouchstart={touchStart}
	ontouchend={touchCancel}
	ontouchmove={touchMove}
	ontouchcancel={touchCancel}
	onclickcapture={onClickCapture}
	oncontextmenu={(e) => {
		if (!oncontext) return;
		e.preventDefault();
		touchCancel();
		oncontext?.(e.clientX || 40, e.clientY || 40);
	}}
>
	<button
		class="check pressable"
		aria-label={t('plan.complete')}
		aria-pressed={task.status === 'completed'}
		onclick={ontoggle}
	>{#if task.status === 'completed'}<Icon name="check" size={13} />{/if}</button>

	<button class="main pressable" onclick={onselect}>
		<span class="priority" style="background: {PRIORITY_COLOR[task.priority]}"></span>
		<span class="title" class:done={task.status === 'completed'}>{task.title}</span>
		<span class="meta">
			{#if subs.total > 0}
				<span class="pill">{subs.done}/{subs.total}</span>
			{/if}
			{#if task.estimatedPomodoros > 0}
				<span class="pill nums">{task.completedPomodoros ?? 0}/{task.estimatedPomodoros}</span>
			{/if}
			{#if task.recurrenceRule}
				<Icon name="repeat" size={13} />
			{/if}
			{#if postponed}
				<span class="pill due postponed">{postponedLabel}</span>
			{/if}
			{#if dueLabel && plan.filter !== 'today'}
				<span class="pill due" class:overdue={task.dueDate && task.dueDate < localDateKey(new Date())}>{dueLabel}</span>
			{/if}
			<span class="pill energy" style="color: {ENERGY_COLOR[task.energy]}; background: color-mix(in srgb, {ENERGY_COLOR[task.energy]} 10%, transparent)">{t(ENERGY_LABEL[task.energy])}</span>
		</span>
	</button>

	<button
		class="focus-btn btn-icon pressable"
		aria-label={t('plan.focusTask')}
		title={t('plan.focusTask')}
		onclick={onfocus}
	><Icon name="play" size={14} /></button>
</li>

<style>
	.row {
		user-select: none;
		-webkit-user-select: none;
		display: flex;
		align-items: center;
		gap: var(--space-2);
		min-height: 56px;
		padding: var(--space-1) var(--space-2);
		border-radius: var(--radius-md);
		border: 1px solid transparent;
		transition: background-color var(--dur-fast) var(--ease-out-quint);
	}

	.row:hover {
		background: var(--surface-alt);
	}

	.row.selected {
		background: var(--brand-softer);
		border-color: var(--brand-soft);
	}

	.row.dragging {
		opacity: 0.45;
	}

	.check {
		flex: none;
		width: 22px;
		height: 22px;
		border-radius: 50%;
		border: 2px solid var(--border-strong);
		display: inline-flex;
		align-items: center;
		justify-content: center;
		padding: 0;
		background: transparent;
		color: var(--on-brand);
		cursor: pointer;
		transition:
			background-color var(--dur-fast) var(--ease-out-quint),
			border-color var(--dur-fast) var(--ease-out-quint);
	}

	.check:hover {
		border-color: var(--brand);
	}

	.check[aria-pressed='true'] {
		background: var(--brand);
		border-color: var(--brand);
	}

	.main {
		flex: 1;
		min-width: 0;
		display: flex;
		align-items: center;
		gap: var(--space-2);
		min-height: 44px;
		background: none;
		border: none;
		cursor: pointer;
		text-align: start;
		padding: 0;
	}

	.priority {
		flex: none;
		width: 8px;
		height: 8px;
		border-radius: 50%;
	}

	.title {
		font-weight: 550;
		color: var(--ink);
		overflow: hidden;
		display: -webkit-box;
		-webkit-box-orient: vertical;
		-webkit-line-clamp: 2;
		line-clamp: 2;
	}

	.title.done {
		text-decoration: line-through;
		color: var(--muted);
	}

	.meta {
		display: flex;
		gap: var(--space-1);
		flex: none;
		margin-left: auto;
		align-items: center;
		color: var(--muted);
	}

	.pill {
		font-size: var(--text-2xs);
		font-weight: 600;
		color: var(--muted);
		background: var(--surface-alt);
		border-radius: var(--radius-pill);
		padding: 2px 8px;
		white-space: nowrap;
	}

	.pill.energy {
		color: var(--ink-secondary);
	}

	.pill.due.overdue {
		color: var(--mode-pomodoro);
		background: var(--mode-pomodoro-soft);
	}

	.pill.due.postponed {
		color: var(--warning, #b45309);
		background: color-mix(in srgb, var(--warning, #b45309) 10%, transparent);
	}

	.focus-btn {
		flex: none;
		background: none;
		border: 1px solid var(--border);
		color: var(--brand);
		font-size: 11px;
		cursor: pointer;
	}

	.focus-btn:hover {
		background: var(--brand-soft);
		border-color: transparent;
	}

	@media (max-width: 767px) {
		.meta .pill.energy {
			display: none;
		}
	}
</style>
