<script lang="ts">
	/** Mac Statistics window: one period, its chart, patterns and reports. */
	import { onMount } from 'svelte';
	import { dashboard } from '$lib/stores/dashboard.svelte';
	import { app } from '$lib/stores/app.svelte';
	import { currentLocale, t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import type { AnalyticsPeriod, DashboardStats } from '$lib/domain/dashboard/stats';
	import { canExport } from '$lib/domain/gates/freeLimits';
	import { dayBars, weekBars } from '$lib/domain/stats/chart';
	import { dayFromKey, formatDay, formatDuration } from '$lib/format/duration';
	import Icon from '$lib/design/Icon.svelte';
	import Segmented from '$lib/design/Segmented.svelte';
	import Achievements from '$lib/features/dashboard/Achievements.svelte';
	import FocusChart from '$lib/features/dashboard/FocusChart.svelte';
	import ModeBreakdown from '$lib/features/dashboard/ModeBreakdown.svelte';
	import ReviewSheet from '$lib/features/dashboard/ReviewSheet.svelte';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';

	onMount(() => {
		void dashboard.init();
	});

	const PERIODS: { days: AnalyticsPeriod; key: MessageKey }[] = [
		{ days: 7, key: 'statistics.7' },
		{ days: 30, key: 'statistics.30' },
		{ days: 365, key: 'statistics.365' }
	];

	const QUALIFIER: Record<DashboardStats['focusScoreQualifier'], MessageKey> = {
		exceptional: 'score.exceptional',
		strong: 'score.strong',
		steady: 'score.steady',
		warming: 'score.warming',
		rest: 'score.rest'
	};

	let stats = $derived(dashboard.stats);
	let bars = $derived(
		dashboard.period === 365 ? weekBars(stats?.weekly ?? []) : dayBars(stats?.weekly ?? [])
	);
	let best = $derived.by(() => {
		const top = bars.reduce((a, b) => (b.seconds > a.seconds ? b : a), bars[0]);
		if (!top || top.seconds === 0) return null;
		const date = dayFromKey(top.date);
		const day = { day: 'numeric', month: 'short' } as const;
		if (dashboard.period === 7) return formatDay(date, currentLocale(), { weekday: 'long' });
		return formatDay(date, currentLocale(), day);
	});
	let gated = $derived(dashboard.periodGated(30));

	function hour(h: number | null): string {
		if (h === null) return '—';
		return new Date(2026, 0, 1, h).toLocaleTimeString(currentLocale(), {
			hour: 'numeric',
			minute: '2-digit'
		});
	}

	let facts = $derived(
		stats
			? [
					{ key: 'dash.focusScore' as const, value: String(stats.focusScore) },
					{ key: 'dash.peakHour' as const, value: hour(stats.peakHour) },
					{
						key: 'dash.completion' as const,
						value: `${Math.round(stats.completionRate * 100)}%`
					},
					{
						key: 'dash.longest' as const,
						value: formatDuration(stats.longestSessionMs / 1000)
					}
				]
			: []
	);
</script>

<section class="rise-in">
	<PaneToolbar title={t('statistics.title')}>
		{#snippet center()}
			<Segmented
				compact
				options={PERIODS.map((p) => ({
					id: String(p.days),
					label: t(p.key),
					disabled: dashboard.periodGated(p.days),
					title: dashboard.periodGated(p.days) ? t('common.proLocked') : undefined
				}))}
				value={String(dashboard.period)}
				onchange={(id) => dashboard.setPeriod(Number(id) as AnalyticsPeriod)}
			/>
		{/snippet}
		{#snippet right()}
			<span class="pt-group">
				<button class="pt-btn text pressable" onclick={() => dashboard.openReview(7)}>
					<Icon name="sparkles" size={15} />
					<span class="wide">{t('review.weekly')}</span>
				</button>
				{#if canExport(app.tier)}
					<button
						class="pt-btn pressable"
						title={t('statistics.export')}
						aria-label={t('statistics.export')}
						onclick={() => dashboard.exportCsv()}
					>
						<Icon name="download" size={16} />
					</button>
				{/if}
			</span>
		{/snippet}
	</PaneToolbar>

	{#if stats}
		<div class="pane-body">
			<div class="phone-period">
				<Segmented
					options={PERIODS.map((p) => ({
						id: String(p.days),
						label: t(p.key),
						disabled: dashboard.periodGated(p.days)
					}))}
					value={String(dashboard.period)}
					onchange={(id) => dashboard.setPeriod(Number(id) as AnalyticsPeriod)}
				/>
			</div>

			<header>
				<p class="total">
					<strong class="nums">{formatDuration(stats.periodFocusSeconds)}</strong>
					<span>{t(PERIODS.find((p) => p.days === dashboard.period)?.key ?? 'statistics.7')}</span>
				</p>
				<p class="meta nums">
					<span>
						<Icon name="check-circle" size={15} style="color: var(--mode-flowtime)" />
						{stats.periodSessions}
						{t(stats.periodSessions === 1 ? 'companion.stat.session' : 'companion.stat.sessions')}
					</span>
					{#if best}
						<span>
							<Icon name="star" size={15} style="color: var(--streak)" />
							{t(dashboard.period === 365 ? 'statistics.bestWeek' : 'dash.bestDay')}: {best}
						</span>
					{/if}
					<span>
						<Icon name="flame" size={15} style="color: var(--streak)" />
						{stats.streak === 1
							? t('dash.streak.one')
							: t('dash.streak.many', { n: stats.streak })}
					</span>
				</p>
			</header>

			<FocusChart {bars} height={220} />

			{#if gated}
				<p class="gate">
					<Icon name="lock" size={14} />
					{t('statistics.gate')} <a href="/upgrade">{t('plan.upgradeCta')}</a>
				</p>
			{/if}

			<dl class="facts">
				{#each facts as fact (fact.key)}
					<div>
						<dt>{t(fact.key)}</dt>
						<dd class="nums">{fact.value}</dd>
					</div>
				{/each}
			</dl>
			<p class="qualifier">{t(QUALIFIER[stats.focusScoreQualifier])}. {t('statistics.scoreNote')}</p>

			{#if stats.modeBreakdown.length > 0}
				<section>
					<h3>{t('chart.modes')}</h3>
					<ModeBreakdown modes={stats.modeBreakdown} />
				</section>
			{/if}

			<section>
				<h3>{t('achievements.title')} <span class="nums">{dashboard.unlockedCount}/6</span></h3>
				<Achievements achievements={dashboard.achievements} />
			</section>
		</div>
		<ReviewSheet />
	{/if}
</section>

<style>
	.pane-body {
		--pane-max: var(--content-stats-max);
	}

	.text {
		font-size: var(--text-sm);
		font-weight: 550;
	}

	.total {
		display: flex;
		align-items: baseline;
		gap: var(--space-3);
		color: var(--muted);
	}

	.total strong {
		font-size: 1.75rem;
		font-weight: 650;
		line-height: 1.2;
		color: var(--ink);
	}

	.meta {
		display: flex;
		flex-wrap: wrap;
		gap: var(--space-1) var(--space-5);
		margin-top: var(--space-1);
		font-size: var(--text-sm);
		color: var(--muted);
	}

	.meta span {
		display: inline-flex;
		align-items: center;
		gap: 6px;
	}

	.gate {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		gap: 6px;
		font-size: var(--text-xs);
		color: var(--muted);
	}

	.facts {
		display: grid;
		grid-template-columns: repeat(auto-fit, minmax(140px, 1fr));
		gap: var(--space-4);
		margin: 0;
		padding: var(--space-4);
		border-radius: var(--radius-tile);
		background: var(--surface-alt);
	}

	dt {
		font-size: var(--text-xs);
		color: var(--muted);
	}

	dd {
		margin: 2px 0 0;
		font-size: 1.125rem;
		font-weight: 600;
	}

	.qualifier {
		margin-top: calc(-1 * var(--space-4));
		font-size: var(--text-xs);
		color: var(--muted);
	}

	h3 {
		margin-bottom: var(--space-3);
		font-size: 0.875rem;
		font-weight: 650;
		letter-spacing: 0;
	}

	h3 span {
		color: var(--muted);
		font-weight: 500;
	}

	.phone-period {
		display: none;
	}

	@media (max-width: 767px) {
		.phone-period {
			display: block;
		}

		.phone-period :global(.segmented) {
			display: grid;
		}

		.wide {
			display: none;
		}
	}
</style>
