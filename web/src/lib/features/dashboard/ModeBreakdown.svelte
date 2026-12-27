<script lang="ts">
	import type { ModeBreakdown } from '$lib/domain/dashboard/stats';
	import { MODE_COLOR, MODE_ICON, MODE_KEY } from '$lib/features/focus/modes';
	import { formatDuration } from '$lib/format/duration';
	import { t } from '$lib/i18n/i18n.svelte';
	import Icon from '$lib/design/Icon.svelte';

	let { modes }: { modes: ModeBreakdown[] } = $props();
	let total = $derived(Math.max(1, modes.reduce((sum, m) => sum + m.seconds, 0)));
</script>

<ul>
	{#each modes as m (m.mode)}
		<li style="--c: {MODE_COLOR[m.mode]}">
			<Icon name={MODE_ICON[m.mode]} size={16} style="flex: none; color: var(--c)" />
			<span class="name">{t(MODE_KEY[m.mode])}</span>
			<span class="track"><span style="width: {(m.seconds / total) * 100}%"></span></span>
			<span class="value nums">{formatDuration(m.seconds)}</span>
			<span class="pct nums">{Math.round((m.seconds / total) * 100)}%</span>
		</li>
	{/each}
</ul>

<style>
	ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}

	li {
		display: flex;
		align-items: center;
		gap: var(--space-3);
		min-height: 34px;
		font-size: var(--text-sm);
	}

	.name {
		width: 116px;
		flex: none;
	}

	.track {
		flex: 1;
		min-width: 24px;
		height: 6px;
		border-radius: 6px;
		background: var(--surface-sunken);
		overflow: hidden;
	}

	.track span {
		display: block;
		height: 100%;
		border-radius: inherit;
		background: var(--c);
	}

	.value,
	.pct {
		flex: none;
		text-align: end;
		color: var(--muted);
	}

	.value {
		width: 84px;
	}

	.pct {
		width: 38px;
	}
</style>
