<script lang="ts">
	/** Mac nextFocusCard: today's first task, or a free session. */
	import type { Task } from '$lib/domain/entities/types';
	import EnergyIcon from '$lib/features/plan/EnergyIcon.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import Icon from '$lib/design/Icon.svelte';

	let { task, onstart }: { task: Task | null; onstart: (task: Task | null) => void } = $props();
</script>

<div class="next">
	{#if task}<EnergyIcon energy={task.energy} size={18} />{/if}
	<div class="meta">
		<p class="title">{task ? task.title : t('dash.nextFocus.empty.title')}</p>
		<p class="sub nums">
			{task
				? t('dash.nextFocus.pomodoros', { n: task.estimatedPomodoros })
				: t('dash.nextFocus.empty.body')}
		</p>
	</div>
</div>
<button class="start pressable" onclick={() => onstart(task)}>
	<Icon name="play" size={14} />
	{t('dash.nextFocus.start')}
</button>
{#if !task}<a class="plan" href="/plan">{t('dash.nextFocus.openPlan')}</a>{/if}

<style>
	.next {
		display: flex;
		gap: var(--space-3);
		padding: 7px 0;
	}

	.meta {
		min-width: 0;
		line-height: 1.35;
	}

	.title {
		font-size: var(--text-sm);
		font-weight: 600;
	}

	.sub {
		font-size: var(--text-2xs);
		color: var(--muted);
	}

	.start {
		display: flex;
		align-items: center;
		justify-content: center;
		gap: var(--space-2);
		width: 100%;
		min-height: max(28px, var(--touch-target));
		margin-top: var(--space-1);
		border: none;
		border-radius: var(--radius-pill);
		background: var(--brand);
		color: var(--on-brand);
		font-size: var(--text-sm);
		font-weight: 600;
		cursor: pointer;
	}

	.start:hover {
		background: var(--brand-strong);
	}

	.plan {
		display: inline-block;
		margin-top: var(--space-3);
		font-size: var(--text-sm);
		font-weight: 550;
	}
</style>
