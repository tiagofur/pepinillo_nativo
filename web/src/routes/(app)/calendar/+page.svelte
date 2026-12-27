<script lang="ts">
	/** Month of focus and tasks with the detail of the picked day. */
	import { onMount } from 'svelte';
	import { dashboard } from '$lib/stores/dashboard.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { currentLocale, t } from '$lib/i18n/i18n.svelte';
	import { buildMonth, dayDetail } from '$lib/domain/calendar/month';
	import { FREE_ANALYTICS_DAYS } from '$lib/domain/entities/types';
	import { localDateKey } from '$lib/domain/tasks/recurrence';
	import { dayFromKey, formatDay, formatDuration } from '$lib/format/duration';
	import Icon from '$lib/design/Icon.svelte';
	import SessionList from '$lib/features/dashboard/SessionList.svelte';
	import EnergyIcon from '$lib/features/plan/EnergyIcon.svelte';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';

	onMount(() => {
		void dashboard.init();
	});

	const today = localDateKey(new Date());
	let picked = $state(today);
	let month = $state({ year: new Date().getFullYear(), index: new Date().getMonth() });

	// Weeks start on Sunday in English and Portuguese, on Monday in Spain;
	// the browser knows the region, so ask it.
	const weekStart: 0 | 1 = (() => {
		try {
			const locale = new Intl.Locale(navigator.language) as Intl.Locale & {
				getWeekInfo?(): { firstDay: number };
				weekInfo?: { firstDay: number };
			};
			const first = (locale.getWeekInfo?.() ?? locale.weekInfo)?.firstDay;
			return first === 7 ? 0 : 1;
		} catch {
			return 1;
		}
	})();

	/** Free history covers the last days only, as on the Dashboard. */
	let firstVisible = $derived.by(() => {
		if (!dashboard.periodGated(30)) return '';
		const d = new Date();
		d.setDate(d.getDate() - (FREE_ANALYTICS_DAYS - 1));
		return localDateKey(d);
	});
	let sessions = $derived(
		dashboard.history.filter(
			(s) => s.startedAt && localDateKey(new Date(s.startedAt)) >= firstVisible
		)
	);
	let days = $derived(buildMonth(month.year, month.index, sessions, dashboard.tasks, weekStart));
	let detail = $derived(dayDetail(picked, sessions, dashboard.tasks));
	let pickedSeconds = $derived(detail.sessions.reduce((sum, s) => sum + s.elapsedMs / 1000, 0));
	let monthSeconds = $derived(
		days.filter((d) => d.inMonth).reduce((sum, d) => sum + d.focusSeconds, 0)
	);
	let title = $derived(
		formatDay(new Date(month.year, month.index, 1), currentLocale(), {
			month: 'long',
			year: 'numeric'
		})
	);
	let empty = $derived(
		detail.sessions.length + detail.planned.length + detail.completed.length === 0
	);

	function move(delta: number): void {
		const d = new Date(month.year, month.index + delta, 1);
		month = { year: d.getFullYear(), index: d.getMonth() };
	}

	function goToday(): void {
		picked = today;
		month = { year: new Date().getFullYear(), index: new Date().getMonth() };
	}

	/** Arrows walk the grid day by day, and week by week. */
	function onGridKey(e: KeyboardEvent): void {
		const step = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 }[e.key];
		if (!step || e.metaKey || e.ctrlKey || e.altKey) return;
		e.preventDefault();
		const d = dayFromKey(picked);
		d.setDate(d.getDate() + step);
		picked = localDateKey(d);
		month = { year: d.getFullYear(), index: d.getMonth() };
		requestAnimationFrame(() =>
			document.querySelector<HTMLElement>(`[data-day="${picked}"]`)?.focus()
		);
	}

	// A session that ends while the calendar is open shows up on its day.
	$effect(() => {
		void focus.todayStat;
		if (dashboard.loaded) void dashboard.reload();
	});
</script>

<section class="calendar rise-in">
	<PaneToolbar title={t('calendar.title')}>
		{#snippet right()}
			<span class="pt-group">
				<button
					class="pt-btn pressable"
					aria-label={t('calendar.previous')}
					title={t('calendar.previous')}
					onclick={() => move(-1)}
				>
					<Icon name="chevron-left" size={16} />
				</button>
				<button class="pt-btn today pressable" onclick={goToday}>{t('plan.filter.today')}</button>
				<button
					class="pt-btn pressable"
					aria-label={t('calendar.next')}
					title={t('calendar.next')}
					onclick={() => move(1)}
				>
					<Icon name="chevron-right" size={16} />
				</button>
			</span>
		{/snippet}
	</PaneToolbar>

	<div class="pane-body">
		<div class="month">
			<header>
				<h2>{title}</h2>
				<span class="nums">{t('dash.focus.side', { time: formatDuration(monthSeconds) })}</span>
			</header>
			<div class="grid week" aria-hidden="true">
				{#each days.slice(0, 7) as d (d.key)}
					<span>{formatDay(dayFromKey(d.key), currentLocale(), { weekday: 'short' })}</span>
				{/each}
			</div>
			<!-- svelte-ignore a11y_no_noninteractive_element_interactions -->
			<div class="grid" role="group" aria-label={title} onkeydown={onGridKey}>
				{#each days as d (d.key)}
					<button
						class="day level-{d.level} pressable"
						class:outside={!d.inMonth}
						class:today={d.key === today}
						data-day={d.key}
						tabindex={d.key === picked ? 0 : -1}
						aria-pressed={d.key === picked}
						aria-label="{formatDay(dayFromKey(d.key), currentLocale(), {
							day: 'numeric',
							month: 'long'
						})}: {formatDuration(d.focusSeconds)}, {t('calendar.taskCount', { n: d.tasks })}"
						onclick={() => (picked = d.key)}
					>
						<span class="num nums">{Number(d.key.slice(8))}</span>
						{#if d.focusSeconds > 0}
							<span class="time nums">{formatDuration(d.focusSeconds)}</span>
						{/if}
						{#if d.tasks > 0}<span class="tasks nums">{d.tasks}</span>{/if}
					</button>
				{/each}
			</div>
			{#if firstVisible}
				<p class="gate">
					<Icon name="lock" size={14} />
					{t('statistics.gate')} <a href="/upgrade">{t('plan.upgradeCta')}</a>
				</p>
			{/if}
		</div>

		<aside aria-live="polite">
			<h3>
				{formatDay(dayFromKey(picked), currentLocale(), {
					weekday: 'long',
					day: 'numeric',
					month: 'long'
				})}
			</h3>
			{#if empty}
				<p class="muted">{t('calendar.empty')}</p>
			{/if}
			{#if detail.sessions.length > 0}
				<h4>
					{t('dash.kpi.sessions')} <span class="nums">{formatDuration(pickedSeconds)}</span>
				</h4>
				<SessionList sessions={detail.sessions} tasks={dashboard.tasks} />
			{/if}
			{#if detail.planned.length > 0}
				<h4>{t('calendar.planned')}</h4>
				<ul>
					{#each detail.planned as task (task.id)}
						<li><EnergyIcon energy={task.energy} /> {task.title}</li>
					{/each}
				</ul>
			{/if}
			{#if detail.completed.length > 0}
				<h4>{t('plan.filter.completed')}</h4>
				<ul>
					{#each detail.completed as task (task.id)}
						<li class="done">
							<Icon name="check-circle" size={15} style="flex: none; color: var(--brand)" />
							{task.title}
						</li>
					{/each}
				</ul>
			{/if}
		</aside>
	</div>
</section>

<style>
	.pane-body {
		--pane-max: 1080px;
		display: grid;
		grid-template-columns: minmax(0, 1fr) 260px;
		align-items: start;
	}

	header {
		display: flex;
		align-items: baseline;
		justify-content: space-between;
		gap: var(--space-3);
		margin-bottom: var(--space-3);
		font-size: var(--text-sm);
		color: var(--muted);
	}

	h2 {
		font-size: 1.0625rem;
		font-weight: 650;
		color: var(--ink);
	}

	.today {
		font-size: var(--text-sm);
		font-weight: 550;
	}

	.grid {
		display: grid;
		grid-template-columns: repeat(7, minmax(0, 1fr));
		gap: 4px;
	}

	.week {
		margin-bottom: var(--space-1);
		font-size: var(--text-2xs);
		font-weight: 600;
		color: var(--muted);
		text-align: center;
	}

	.day {
		position: relative;
		display: flex;
		flex-direction: column;
		justify-content: space-between;
		min-height: 74px;
		padding: 7px 8px;
		border: 1px solid transparent;
		border-radius: 10px;
		background: var(--surface-alt);
		color: var(--ink);
		text-align: start;
		cursor: pointer;
	}

	.level-1 {
		background: color-mix(in srgb, var(--brand) 12%, var(--bg));
	}
	.level-2 {
		background: color-mix(in srgb, var(--brand) 22%, var(--bg));
	}
	.level-3 {
		background: color-mix(in srgb, var(--brand) 34%, var(--bg));
	}
	.level-4 {
		background: color-mix(in srgb, var(--brand) 48%, var(--bg));
	}

	.day.outside {
		opacity: 0.4;
	}

	.day:hover {
		border-color: var(--border-strong);
	}

	.day[aria-pressed='true'] {
		border-color: var(--brand);
		box-shadow: inset 0 0 0 1px var(--brand);
	}

	.num {
		font-size: var(--text-sm);
		font-weight: 550;
	}

	.day.today .num {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		align-self: flex-start;
		min-width: 22px;
		height: 22px;
		margin: -2px 0 0 -4px;
		border-radius: 50%;
		background: var(--brand);
		color: var(--on-brand);
	}

	.time {
		font-size: var(--text-2xs);
	}

	.tasks {
		position: absolute;
		top: 7px;
		right: 7px;
		min-width: 17px;
		padding: 0 4px;
		border-radius: 9px;
		background: var(--mode-flowtime);
		color: #fff;
		font-size: 0.625rem;
		font-weight: 700;
		line-height: 17px;
		text-align: center;
	}

	.gate {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 6px;
		margin-top: var(--space-3);
		font-size: var(--text-xs);
		color: var(--muted);
	}

	h3 {
		font-size: 0.875rem;
		font-weight: 650;
		letter-spacing: 0;
	}

	h4 {
		display: flex;
		justify-content: space-between;
		margin: var(--space-4) 0 var(--space-1);
		font-size: var(--text-xs);
		letter-spacing: 0;
		color: var(--muted);
	}

	ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}

	li {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		min-height: 30px;
		font-size: var(--text-sm);
	}

	.done {
		color: var(--muted);
		text-decoration: line-through;
	}

	.muted {
		margin-top: var(--space-2);
		color: var(--muted);
		font-size: var(--text-sm);
	}

	@media (max-width: 1023px) {
		.pane-body {
			display: flex;
			align-items: stretch;
		}
	}

	@media (max-width: 767px) {
		.day {
			min-height: 52px;
			padding: 5px;
		}

		.time {
			display: none;
		}

		.tasks {
			top: auto;
			bottom: 5px;
			right: 5px;
		}
	}
</style>
