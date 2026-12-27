<script lang="ts">
	/** Mac focus chart: rounded bars, dotted grid, minutes axis on the right
	 * and a callout for the bar under the pointer. */
	import { axisTicks, type ChartBar } from '$lib/domain/stats/chart';
	import { dayFromKey, formatDay, formatDuration } from '$lib/format/duration';
	import { currentLocale, t } from '$lib/i18n/i18n.svelte';

	let {
		bars,
		height = 160,
		highlightLast = false
	}: {
		bars: ChartBar[];
		height?: number;
		/** Today (the last bar) at full color, the rest faded. */
		highlightLast?: boolean;
	} = $props();

	let ticks = $derived(axisTicks(Math.max(0, ...bars.map((b) => b.seconds))));
	let top = $derived(ticks[ticks.length - 1]);
	let active = $state<number | null>(null);
	let picked = $derived(active === null ? null : (bars[active] ?? null));

	/** Every bar when they fit; otherwise about six labels, the last included. */
	let every = $derived(bars.length <= 7 ? 1 : Math.ceil(bars.length / 6));

	function axisLabel(bar: ChartBar): string {
		const date = dayFromKey(bar.date);
		const locale = currentLocale();
		if (bars.length <= 7) return formatDay(date, locale, { weekday: 'narrow' });
		if (bar.date !== bar.end) return formatDay(date, locale, { month: 'short' });
		return formatDay(date, locale, { day: 'numeric', month: 'short' });
	}

	function fullLabel(bar: ChartBar): string {
		const locale = currentLocale();
		const day = { day: 'numeric', month: 'short' } as const;
		if (bar.date === bar.end) {
			return formatDay(dayFromKey(bar.date), locale, { weekday: 'long', ...day });
		}
		const from = formatDay(dayFromKey(bar.date), locale, day);
		return `${from} – ${formatDay(dayFromKey(bar.end), locale, day)}`;
	}

	function sessionsLabel(n: number): string {
		return `${n} ${t(n === 1 ? 'companion.stat.session' : 'companion.stat.sessions')}`;
	}
</script>

<div class="chart" style="--h: {height}px; --n: {bars.length}">
	<div class="plot" role="list" onpointerleave={() => (active = null)}>
		{#each ticks as tick (tick)}
			<span class="grid-line" style="bottom: {(tick / top) * 100}%" aria-hidden="true"></span>
		{/each}
		{#each bars as bar, i (bar.date)}
			<div
				class="slot"
				class:is-active={active === i}
				role="listitem"
				aria-label="{fullLabel(bar)}: {formatDuration(bar.seconds)}, {sessionsLabel(bar.sessions)}"
				onpointerenter={() => (active = i)}
				onpointerdown={() => (active = i)}
			>
				{#if bar.seconds > 0}
					<span
						class="bar"
						class:faded={highlightLast && i !== bars.length - 1}
						style="height: {(bar.seconds / 60 / top) * 100}%"
					></span>
				{/if}
			</div>
		{/each}
		{#if picked && active !== null}
			<div class="callout" style="--at: {(active + 0.5) / bars.length}" aria-hidden="true">
				<strong class="nums">{formatDuration(picked.seconds)}</strong>
				<span>{fullLabel(picked)}</span>
				<span>{sessionsLabel(picked.sessions)}</span>
			</div>
		{/if}
	</div>
	<div class="y-axis nums" aria-hidden="true">
		{#each ticks as tick (tick)}
			<span style="bottom: {(tick / top) * 100}%">{tick} min</span>
		{/each}
	</div>
	<div class="x-axis" aria-hidden="true">
		{#each bars as bar, i (bar.date)}
			<span>{(bars.length - 1 - i) % every === 0 ? axisLabel(bar) : ''}</span>
		{/each}
	</div>
</div>

<style>
	.chart {
		display: grid;
		grid-template-columns: minmax(0, 1fr) auto;
		column-gap: var(--space-2);
		font-size: var(--text-2xs);
		color: var(--muted);
	}

	.plot {
		position: relative;
		display: grid;
		grid-template-columns: repeat(var(--n), minmax(0, 1fr));
		height: var(--h);
	}

	.grid-line {
		position: absolute;
		inset-inline: 0;
		border-top: 1px solid var(--border);
		pointer-events: none;
	}

	.slot {
		position: relative;
		z-index: 1;
		height: 100%;
	}

	.slot.is-active {
		background: var(--hairline);
	}

	.bar {
		position: absolute;
		inset: auto 15% 0;
		min-height: 2px;
		border-radius: 4px 4px 0 0;
		background: var(--mode-pomodoro);
		transition: height var(--dur-slow) var(--ease-out-quint);
	}

	.bar.faded {
		background: color-mix(in srgb, var(--mode-pomodoro) 35%, transparent);
	}

	.y-axis {
		position: relative;
		width: 52px;
	}

	.y-axis span {
		position: absolute;
		left: 0;
		translate: 0 50%;
		white-space: nowrap;
	}

	.x-axis {
		display: grid;
		grid-template-columns: repeat(var(--n), minmax(0, 1fr));
		padding-top: 6px;
		min-height: 22px;
	}

	.x-axis span {
		display: flex;
		justify-content: center;
		white-space: nowrap;
	}

	.callout {
		position: absolute;
		z-index: 3;
		bottom: calc(100% - 28px);
		left: clamp(70px, calc(var(--at) * 100%), calc(100% - 70px));
		translate: -50% 0;
		display: flex;
		flex-direction: column;
		align-items: center;
		padding: 6px 10px;
		border-radius: 8px;
		background: var(--popover-bg);
		border: 1px solid var(--hairline);
		box-shadow: var(--shadow-2);
		white-space: nowrap;
		pointer-events: none;
	}

	.callout strong {
		color: var(--ink);
		font-size: var(--text-sm);
	}
</style>
