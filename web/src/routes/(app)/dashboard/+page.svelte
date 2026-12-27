<script lang="ts">
	/** Mac Today: date header, KPIs, last 7 days, recent sessions + next focus. */
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { dashboard } from '$lib/stores/dashboard.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { currentLocale, t } from '$lib/i18n/i18n.svelte';
	import type { Task } from '$lib/domain/entities/types';
	import { dayBars } from '$lib/domain/stats/chart';
	import { dayFromKey, formatDay, formatDuration } from '$lib/format/duration';
	import Icon from '$lib/design/Icon.svelte';
	import AiCard from '$lib/features/dashboard/AiCard.svelte';
	import FocusChart from '$lib/features/dashboard/FocusChart.svelte';
	import NextFocus from '$lib/features/dashboard/NextFocus.svelte';
	import ReviewSheet from '$lib/features/dashboard/ReviewSheet.svelte';
	import SessionList from '$lib/features/dashboard/SessionList.svelte';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';

	const RECENT = 5;

	onMount(() => {
		void dashboard.init();
	});

	/** Mac onStartFocus: link the task (or a free session) and start now. */
	function startNext(task: Task | null): void {
		if (task) focus.setActiveTask(task);
		if (focus.idle && !focus.waiting) focus.start();
		void goto('/focus');
	}

	let stats = $derived(dashboard.week);
	let bars = $derived(dayBars(stats?.weekly ?? []));
	let best = $derived.by(() => {
		const top = bars.reduce((a, b) => (b.seconds > a.seconds ? b : a), bars[0]);
		if (!top || top.seconds === 0) return null;
		return formatDay(dayFromKey(top.date), currentLocale(), { weekday: 'long' });
	});
	let streak = $derived(stats?.streak ?? 0);
	let streakLabel = $derived(
		streak === 1 ? t('dash.streak.one') : t('dash.streak.many', { n: streak })
	);

	let kpis = $derived(
		stats
			? [
					{
						key: 'dash.kpi.focusTime' as const,
						icon: 'timer',
						color: 'var(--mode-pomodoro)',
						value: formatDuration(stats.todayFocusSeconds)
					},
					{
						key: 'dash.kpi.sessions' as const,
						icon: 'check-circle',
						color: 'var(--mode-flowtime)',
						value: String(stats.todaySessions)
					},
					{
						key: 'dash.kpi.streak' as const,
						icon: 'flame',
						color: 'var(--streak)',
						value: String(streak)
					},
					{
						key: 'dash.kpi.tasksCompleted' as const,
						icon: 'checklist',
						color: 'var(--mode-timeblock)',
						value: String(dashboard.tasksCompletedToday)
					}
				]
			: []
	);
</script>

<section class="rise-in">
	<PaneToolbar title={t('dashboard.title')}>
		{#snippet right()}
			<span class="pt-group">
				<button
					class="pt-btn pressable"
					title={t('dashboard.refresh')}
					aria-label={t('dashboard.refresh')}
					onclick={() => void dashboard.reload()}
				>
					<Icon name="refresh" size={16} />
				</button>
				<a
					class="pt-btn pressable"
					href="/calendar"
					title={t('calendar.title')}
					aria-label={t('calendar.title')}
				>
					<Icon name="calendar" size={16} />
				</a>
				<a
					class="pt-btn pressable"
					href="/statistics"
					title={t('statistics.title')}
					aria-label={t('statistics.title')}
				>
					<Icon name="statistics" size={16} />
				</a>
			</span>
		{/snippet}
	</PaneToolbar>

	{#if stats}
		<div class="pane-body">
			<header class="date-head">
				<div>
					<h2>
						{formatDay(new Date(), currentLocale(), {
							weekday: 'long',
							day: 'numeric',
							month: 'long',
							year: 'numeric'
						})}
					</h2>
					<p class="sub">{t('dashboard.subtitle')}</p>
				</div>
				<p class="side nums">
					<Icon name="flame" size={14} style="color: var(--streak)" />
					{streakLabel}
					<span class="sep" aria-hidden="true"></span>
					{t('dash.focus.side', { time: formatDuration(stats.todayFocusSeconds) })}
				</p>
			</header>

			<dl class="kpis">
				{#each kpis as kpi (kpi.key)}
					<div>
						<dt>
							<Icon name={kpi.icon} size={14} style="flex: none; color: {kpi.color}" />
							{t(kpi.key)}
						</dt>
						<dd class="nums">{kpi.value}</dd>
					</div>
				{/each}
			</dl>

			<section>
				<header class="section-head">
					<h3><Icon name="statistics" size={16} /> {t('chart.last7')}</h3>
					<span class="nums">
						{stats.periodSessions}
						{t(stats.periodSessions === 1 ? 'companion.stat.session' : 'companion.stat.sessions')}
					</span>
				</header>
				<FocusChart {bars} height={120} highlightLast />
				<footer class="section-foot">
					<span><strong class="nums">{formatDuration(stats.periodFocusSeconds)}</strong> {t('chart.thisWeek')}</span>
					{#if best}<span>{t('dash.bestDay')}: {best}</span>{/if}
				</footer>
			</section>

			<div class="columns">
				<section>
					<header class="section-head">
						<h3><Icon name="history" size={16} /> {t('sessions.recent')}</h3>
						{#if dashboard.sessions.length > 0}<span>{t('sessions.last5')}</span>{/if}
					</header>
					{#if dashboard.sessions.length > 0}
						<SessionList sessions={dashboard.sessions.slice(0, RECENT)} tasks={dashboard.tasks} />
					{:else}
						<p class="empty"><strong>{t('sessions.empty')}</strong>{t('sessions.empty.desc')}</p>
					{/if}
				</section>
				<section>
					<header class="section-head">
						<h3><Icon name="play-circle" size={16} /> {t('dash.nextFocus.title')}</h3>
					</header>
					<NextFocus task={dashboard.nextTask} onstart={startNext} />
				</section>
			</div>

			<AiCard />
		</div>
		<ReviewSheet />
	{/if}
</section>

<style>
	.pane-body {
		gap: var(--space-8);
	}

	.date-head {
		display: flex;
		align-items: flex-start;
		justify-content: space-between;
		flex-wrap: wrap;
		gap: var(--space-2) var(--space-4);
	}

	h2 {
		font-size: 1.0625rem; /* 17 — Mac title3 */
		font-weight: 650;
		letter-spacing: -0.01em;
	}

	.sub {
		margin-top: 2px;
		font-size: var(--text-xs);
		color: var(--muted);
	}

	.side {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: var(--text-xs);
		font-weight: 550;
		color: var(--muted);
	}

	.sep {
		width: 1px;
		height: 14px;
		margin: 0 var(--space-1);
		background: var(--border-strong);
	}

	.kpis {
		display: grid;
		grid-template-columns: repeat(4, minmax(0, 1fr));
		gap: var(--space-4);
		margin: 0;
	}

	dt {
		display: flex;
		align-items: center;
		gap: 6px;
		font-size: var(--text-xs);
		font-weight: 550;
		color: var(--muted);
	}

	dd {
		margin: 2px 0 0;
		font-size: 1.1875rem;
		font-weight: 600;
	}

	.section-head,
	.section-foot {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: var(--space-3);
		font-size: var(--text-xs);
		color: var(--muted);
	}

	.section-head {
		margin-bottom: var(--space-3);
	}

	.section-foot {
		margin-top: var(--space-2);
	}

	.section-foot strong {
		color: var(--ink);
	}

	h3 {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		font-size: 0.875rem;
		font-weight: 650;
		letter-spacing: 0;
		color: var(--ink);
	}

	.columns {
		display: grid;
		grid-template-columns: repeat(auto-fit, minmax(min(300px, 100%), 1fr));
		gap: var(--space-8) var(--space-10);
		align-items: start;
	}

	.empty {
		font-size: var(--text-sm);
		color: var(--muted);
	}

	.empty strong {
		display: block;
		color: var(--ink);
		font-weight: 600;
	}

	@media (max-width: 767px) {
		.kpis {
			grid-template-columns: repeat(2, minmax(0, 1fr));
		}
	}
</style>
