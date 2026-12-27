<script lang="ts">
	/** Mac MacTaskPickerView: search, pick, or create a task for the session. */
	import { onMount } from 'svelte';
	import { filterTasks } from '$lib/domain/tasks/plan';
	import type { Task } from '$lib/domain/entities/types';
	import { focus } from '$lib/stores/focus.svelte';
	import { plan } from '$lib/stores/plan.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import EnergyIcon from '$lib/features/plan/EnergyIcon.svelte';
	import Icon from '$lib/design/Icon.svelte';

	let { onclose }: { onclose: () => void } = $props();

	let query = $state('');
	let input = $state<HTMLInputElement | null>(null);

	onMount(() => {
		void plan.init();
		input?.focus();
	});

	let q = $derived(query.trim().toLowerCase());
	let sections = $derived.by(() => {
		const today = filterTasks(plan.tasks, 'today');
		const rest = filterTasks(plan.tasks, 'all').filter((x) => !today.includes(x));
		const match = (x: Task) => x.title.toLowerCase().includes(q);
		return [
			{ key: 'plan.filter.today' as const, tasks: today.filter(match) },
			{ key: 'plan.filter.all' as const, tasks: rest.filter(match) }
		].filter((s) => s.tasks.length > 0);
	});
	let exact = $derived(plan.tasks.some((x) => x.title.toLowerCase() === q));

	function pick(task: Task | null): void {
		focus.setActiveTask(task);
		onclose();
	}

	async function create(): Promise<void> {
		const task = await plan.addTask(query);
		if (task) pick(task);
	}

	function onEnter(): void {
		const first = sections[0]?.tasks[0];
		if (first) pick(first);
		else if (q) void create();
	}
</script>

<label class="search">
	<Icon name="search" size={14} />
	<input
		bind:this={input}
		bind:value={query}
		placeholder={t('plan.search')}
		aria-label={t('plan.search')}
		onkeydown={(e) => e.key === 'Enter' && onEnter()}
	/>
</label>

{#each sections as section (section.key)}
	<p class="section">{t(section.key)}</p>
	{#each section.tasks as task (task.id)}
		{@const linked = focus.activeTask?.id === task.id}
		<button class="row pressable" aria-pressed={linked} onclick={() => pick(linked ? null : task)}>
			<EnergyIcon energy={task.energy} />
			<span class="title">{task.title}</span>
			{#if linked}<Icon name="check" size={14} />{/if}
		</button>
	{/each}
{:else}
	{#if !q}<p class="empty">{t('taskPicker.empty')}</p>{/if}
{/each}

{#if q && !exact}
	<button class="row create pressable" onclick={() => void create()}>
		<Icon name="plus" size={14} />
		<span class="title">{t('taskPicker.create', { title: query.trim() })}</span>
	</button>
	{#if plan.capNotice}<p class="empty">{t('plan.capInline')}</p>{/if}
{/if}
{#if focus.activeTask}
	<button class="row unlink pressable" onclick={() => pick(null)}>
		<Icon name="close" size={14} />
		{t('taskPicker.unlink')}
	</button>
{/if}

<style>
	.search {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		padding: 0 var(--space-3);
		min-height: 34px;
		border-radius: 8px;
		background: var(--surface-sunken);
		color: var(--muted);
	}

	.search input {
		flex: 1;
		min-width: 0;
		border: none;
		background: none;
		color: var(--ink);
	}

	.search input:focus {
		outline: none;
		box-shadow: none;
	}

	.section {
		padding: var(--space-3) var(--space-2) var(--space-1);
		font-size: var(--text-2xs);
		font-weight: 650;
		color: var(--muted);
	}

	.row {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		width: 100%;
		min-height: max(30px, var(--touch-target));
		padding: 0 var(--space-2);
		border: none;
		border-radius: 7px;
		background: none;
		color: var(--ink);
		font-size: var(--text-sm);
		text-align: start;
		cursor: pointer;
	}

	.row:hover,
	.row:focus-visible {
		background: var(--sidebar-hover);
	}

	.row[aria-pressed='true'] {
		color: var(--brand);
		font-weight: 600;
	}

	.title {
		flex: 1;
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.create {
		color: var(--brand);
	}

	.unlink {
		margin-top: var(--space-1);
		color: var(--muted);
	}

	.empty {
		padding: var(--space-4) var(--space-2);
		color: var(--muted);
		font-size: var(--text-sm);
	}
</style>
