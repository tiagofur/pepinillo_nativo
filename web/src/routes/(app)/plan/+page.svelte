<script lang="ts">
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { MediaQuery } from 'svelte/reactivity';
	import { app } from '$lib/stores/app.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { plan } from '$lib/stores/plan.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import type { Task, TaskEnergy } from '$lib/domain/entities/types';
	import { suggestEnergy } from '$lib/domain/tasks/energy';
	import { groupByEnergy, quickAddDefaults, type PlanFilter } from '$lib/domain/tasks/plan';
	import Icon from '$lib/design/Icon.svelte';
	import Segmented from '$lib/design/Segmented.svelte';
	import { captureTask } from '$lib/features/plan/capture';
	import { taskMenu } from '$lib/features/plan/taskMenu';
	import TaskInspector from '$lib/features/plan/TaskInspector.svelte';
	import TaskRow from '$lib/features/plan/TaskRow.svelte';
	import TaskTable from '$lib/features/plan/TaskTable.svelte';
	import { openPalette } from '$lib/features/shell/commands';
	import ContextMenu from '$lib/features/shell/ContextMenu.svelte';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';

	const desktop = new MediaQuery('min-width: 1024px');

	onMount(() => {
		void plan.init();
		// Mac window commands raised by the shell (⌘F / ⌘N / ⌘⌥I).
		const commands: Record<string, () => void> = {
			'pepinillo:plan-search': () => searchEl?.focus(),
			'pepinillo:plan-new-task': () => composerEl?.focus(),
			'pepinillo:plan-inspector': toggleInspector
		};
		for (const [name, run] of Object.entries(commands)) window.addEventListener(name, run);
		// The shell may have parked a command raised before this page mounted.
		const w = window as { pepinilloPlanCommand?: string };
		const pending = w.pepinilloPlanCommand;
		delete w.pepinilloPlanCommand;
		if (pending) commands[pending]?.();
		return () => {
			for (const [name, run] of Object.entries(commands)) window.removeEventListener(name, run);
		};
	});

	const FILTERS: PlanFilter[] = ['all', 'today', 'upcoming', 'completed'];

	let draft = $state('');
	let blocked = $state(false);
	let selectedId = $state<string | null>(null);
	let inspecting = $state(false);
	let renameId = $state<string | null>(null);
	let query = $state('');
	let menu = $state<{ task: Task; x: number; y: number } | null>(null);
	let dragId = $state<string | null>(null);

	let searchEl = $state<HTMLInputElement | null>(null);
	let composerEl = $state<HTMLInputElement | null>(null);

	let selected = $derived(plan.tasks.find((x) => x.id === selectedId) ?? null);
	let capBlocked = $derived(blocked && plan.freeCapReached);

	/* Issue #990: the energy suggestion is an actionable Today-scoped filter
	 * (S2–S4). Not persisted; dismissal lasts the session. Hidden when the
	 * suggested level has no candidate tasks (S3). */
	const suggestion = suggestEnergy(new Date().getHours());
	let energyFilter = $state<TaskEnergy | null>(null);
	let suggestionDismissed = $state(false);
	$effect(() => {
		void plan.filter;
		energyFilter = null;
	});
	let suggestionVisible = $derived(
		plan.filter === 'today' &&
			!suggestionDismissed &&
			(energyFilter !== null || plan.visible.some((x) => x.energy === suggestion))
	);

	/** Toolbar search (Mac `.searchable`): title, notes and subtasks. */
	let q = $derived(query.trim().toLowerCase());
	let shown = $derived(
		plan.visible.filter((x) => {
			if (energyFilter && x.energy !== energyFilter) return false;
			const text = [x.title, x.notes ?? '', ...(x.subtasks ?? []).map((s) => s.title)];
			return !q || text.some((part) => part.toLowerCase().includes(q));
		})
	);
	/** Upcoming sorts by date and Completed by time: dragging would not stick. */
	let reorderable = $derived(
		!q && !energyFilter && (plan.filter === 'all' || plan.filter === 'today')
	);

	function inspect(id: string): void {
		selectedId = id;
		inspecting = true;
	}

	/** ⌘⌥I / toolbar: the inspector opens on the selection, or on the first row. */
	function toggleInspector(): void {
		if (inspecting && selected) {
			inspecting = false;
			return;
		}
		const id = selected?.id ?? shown[0]?.id;
		if (id) inspect(id);
	}

	function rename(task: Task): void {
		// Below the table the title is edited in the inspector sheet.
		if (desktop.current) renameId = task.id;
		else inspect(task.id);
	}

	/** Mac startFocusOnTask: the session starts now unless one is live. */
	function focusTask(task: Task): void {
		plan.focusOn(task);
		if (focus.idle && !focus.waiting) focus.start();
		void goto('/focus');
	}

	async function add(e: SubmitEvent): Promise<void> {
		e.preventDefault();
		if (!draft.trim()) {
			composerEl?.focus();
			return;
		}
		const created = await captureTask(draft, quickAddDefaults(plan.filter));
		blocked = created === null;
		// Blocked by the free cap: keep the text so nothing is lost.
		if (created) draft = '';
	}

	function dropOn(targetId: string): void {
		const target = plan.visible.findIndex((x) => x.id === targetId);
		if (dragId && target >= 0 && reorderable) void plan.reorder(dragId, target);
		dragId = null;
	}
</script>

<section class="plan rise-in">
	<PaneToolbar title={t('plan.title')}>
		{#snippet right()}
			<span class="pt-group">
				<button
					class="pt-btn desktop-only pressable"
					class:is-on={inspecting && !!selected}
					title={t('plan.inspector')}
					aria-label={t('plan.inspector')}
					aria-pressed={inspecting && !!selected}
					onclick={toggleInspector}
				>
					<Icon name="inspector" size={16} />
				</button>
				<button
					class="pt-btn pressable"
					title={t('quickCapture.title')}
					aria-label={t('quickCapture.title')}
					onclick={openPalette}
				>
					<Icon name="plus" size={16} />
				</button>
			</span>
			<label class="pt-search">
				<Icon name="search" size={14} />
				<input
					bind:this={searchEl}
					bind:value={query}
					type="search"
					placeholder={t('plan.search')}
					aria-label={t('plan.search')}
					onkeydown={(e) => e.key === 'Escape' && (query = '')}
				/>
			</label>
		{/snippet}
	</PaneToolbar>

	<div class="filters">
		<Segmented
			options={FILTERS.map((id) => ({ id, label: t(`plan.filter.${id}` as MessageKey) }))}
			value={plan.filter}
			onchange={(id) => plan.setFilter(id as PlanFilter)}
		/>
	</div>

	<div class="split">
		<div class="main">
			<div class="scroll">
				{#if suggestionVisible}
					<div class="suggest" role="group">
						<Icon name="sparkles" size={14} />
						{#if energyFilter}
							<span>
								{t(`plan.energy.${energyFilter}` as MessageKey)} · {t('plan.energyFilterActive')}
							</span>
							<button class="pressable" onclick={() => (energyFilter = null)}>
								{t('plan.showAll')}
							</button>
						{:else}
							<button
								class="pressable"
								onclick={() => (energyFilter = suggestion)}
								aria-label={t('plan.energyFilterAria', {
									energy: t(`plan.energy.${suggestion}` as MessageKey)
								})}
							>
								{t(`plan.energy.${suggestion}` as MessageKey)} · {t('plan.energySuggestedNow')}
							</button>
							<button
								class="dismiss pressable"
								onclick={() => (suggestionDismissed = true)}
								aria-label={t('plan.energyDismissAria')}
							>
								<Icon name="close" size={12} />
							</button>
						{/if}
					</div>
				{/if}

				{#if plan.loaded && shown.length === 0}
					<!-- Mac ContentUnavailableView -->
					<div class="empty">
						<Icon name={q ? 'search' : 'plan'} size={40} />
						<p class="empty-title">
							{t(q ? 'plan.empty.search.title' : (`plan.empty.${plan.filter}` as MessageKey))}
						</p>
						<p>
							{t(
								q ? 'plan.empty.search.desc' : (`plan.empty.${plan.filter}.desc` as MessageKey)
							)}
						</p>
						{#if q}
							<button class="btn btn-soft pressable" onclick={() => (query = '')}>
								{t('plan.empty.action.clear')}
							</button>
						{:else if plan.filter !== 'completed'}
							<button class="btn btn-primary pressable" onclick={() => composerEl?.focus()}>
								<Icon name="plus" size={15} />
								{t('plan.newTask')}
							</button>
						{/if}
					</div>
				{:else if desktop.current}
					<TaskTable
						tasks={shown}
						{selectedId}
						compact={inspecting && !!selected}
						{reorderable}
						bind:renameId
						onselect={(id) => (selectedId = id)}
						oninspect={inspect}
						oncontext={(task, x, y) => {
							selectedId = task.id;
							menu = { task, x, y };
						}}
					/>
				{:else}
					{@const groups =
						plan.filter === 'completed' ? [{ energy: null, tasks: shown }] : groupByEnergy(shown)}
					{#each groups as group (group.energy)}
						<section class="group">
							{#if group.energy}<h2>{t(`plan.energy.${group.energy}` as MessageKey)}</h2>{/if}
							<ul>
								{#each group.tasks as task (task.id)}
									<TaskRow
										{task}
										selected={selectedId === task.id}
										onselect={() => inspect(task.id)}
										ontoggle={() => void plan.toggleComplete(task.id)}
										onfocus={() => focusTask(task)}
										dragging={dragId === task.id}
										ondragstart={() => (dragId = task.id)}
										ondragover={(e) => reorderable && e.preventDefault()}
										ondrop={() => dropOn(task.id)}
										oncontext={(x, y) => (menu = { task, x, y })}
									/>
								{/each}
							</ul>
						</section>
					{/each}
				{/if}
			</div>

			<!-- Mac bottom row (Reminders style): always at the foot of the list -->
			<form class="composer" onsubmit={add}>
				<button class="plus pressable" type="submit" aria-label={t('plan.newTask')}>
					<Icon name="plus" size={13} />
				</button>
				<input
					bind:this={composerEl}
					bind:value={draft}
					placeholder={t('plan.newTask')}
					aria-label={t('plan.newTask')}
					enterkeyhint="done"
				/>
				{#if capBlocked}
					<span class="cap" role="alert">
						{t('plan.capInline')} <a href="/upgrade">{t('plan.upgradeCta')}</a>
					</span>
				{:else if app.tier === 'free'}
					<span class="count nums">{t('plan.capCounter', { n: plan.activeCount })}</span>
				{/if}
			</form>
		</div>

		<TaskInspector
			task={inspecting ? selected : null}
			onclose={() => (inspecting = false)}
			onfocus={focusTask}
		/>
	</div>

	{#if menu}
		{@const task = menu.task}
		<ContextMenu
			x={menu.x}
			y={menu.y}
			items={taskMenu(task, {
				rename: () => rename(task),
				focus: () => focusTask(task),
				inspect: () => inspect(task.id)
			})}
			onclose={() => (menu = null)}
		/>
	{/if}
</section>

<style>
	/* The list scrolls inside its column; the composer and the inspector stay. */
	.plan {
		display: flex;
		flex-direction: column;
		height: 100%;
	}

	.split {
		flex: 1;
		display: flex;
		min-height: 0;
	}

	.main {
		flex: 1;
		display: flex;
		flex-direction: column;
		min-width: 0;
	}

	.scroll {
		flex: 1;
		min-height: 0;
		overflow-y: auto;
		scrollbar-width: thin;
	}

	.filters {
		padding: 0 var(--space-4) var(--space-3);
	}

	.filters :global(.segmented) {
		display: grid;
	}

	/* Desktop: the filters live in the sidebar (Mac model) */
	@media (min-width: 1024px) {
		.filters {
			display: none;
		}
	}

	.suggest {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		padding: var(--space-1) var(--space-5) var(--space-2);
		font-size: var(--text-xs);
		color: var(--muted);
	}

	.suggest button {
		min-height: 26px;
		padding: 0 var(--space-2);
		border: none;
		border-radius: 7px;
		background: none;
		color: var(--brand);
		font-weight: 550;
		cursor: pointer;
	}

	.suggest .dismiss {
		color: var(--muted);
	}

	.empty {
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: var(--space-2);
		min-height: 60%;
		padding: var(--space-8) var(--space-6);
		text-align: center;
		color: var(--muted);
		font-size: var(--text-sm);
	}

	.empty-title {
		font-size: 1.0625rem;
		font-weight: 650;
		color: var(--ink);
	}

	.empty .btn {
		margin-top: var(--space-2);
		font-size: var(--text-sm);
	}

	.group {
		padding: 0 var(--space-4) var(--space-4);
	}

	.group h2 {
		margin: 0 0 var(--space-1) var(--space-2);
		font-size: var(--text-xs);
		letter-spacing: 0;
		color: var(--muted);
	}

	.group ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}

	.composer {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		min-height: 40px;
		padding: 0 var(--space-5);
		border-top: 1px solid var(--border);
	}

	.plus {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		width: 18px;
		height: 18px;
		flex: none;
		padding: 0;
		border: none;
		border-radius: 50%;
		background: var(--brand);
		color: var(--on-brand);
		cursor: pointer;
	}

	.composer input {
		flex: 1;
		min-width: 0;
		min-height: 38px;
		border: none;
		background: none;
	}

	.composer input:focus {
		outline: none;
		box-shadow: none;
	}

	.composer:focus-within {
		box-shadow: inset 0 1px 0 var(--brand);
	}

	.count,
	.cap {
		flex: none;
		font-size: var(--text-2xs);
		color: var(--muted);
	}

	.cap {
		flex-shrink: 1;
		color: var(--danger);
	}

	@media (max-width: 1023px) {
		.composer {
			min-height: 52px;
		}

		.plus {
			width: 28px;
			height: 28px;
		}
	}

	@media (max-width: 767px) {
		.main {
			padding-bottom: calc(var(--tabbar-h) + var(--safe-b));
		}

		.composer {
			padding: 0 var(--space-4);
		}
	}
</style>
