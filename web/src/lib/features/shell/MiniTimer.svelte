<script lang="ts">
	/**
	 * Compact timer: a sidebar card while the user is outside Focus, and the
	 * body of the always-on-top window (Mac menu bar panel).
	 */
	import { focus } from '$lib/stores/focus.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import { MODE_ICON, MODE_KEY } from '$lib/features/focus/modes';
	import { isBreakPhase } from '$lib/domain/focus/phases';
	import Icon from '$lib/design/Icon.svelte';

	let { floating = false }: { floating?: boolean } = $props();

	let status = $derived.by(() => {
		if (focus.paused) return t('focus.phase.paused');
		if (focus.waiting) {
			return t(focus.nextAfterHold === 'work' ? 'focus.waitingWork' : 'focus.waitingBreak');
		}
		if (focus.idle) return t('focus.phase.idle');
		return t(isBreakPhase(focus.phase) ? 'title.break' : 'title.focus');
	});
	let action = $derived(
		t(focus.running ? 'focus.pause' : focus.paused ? 'focus.resume' : 'focus.start')
	);
	let fill = $derived(focus.idle ? 0 : focus.progress);
</script>

<div
	class="mini"
	class:floating
	style="--mode-hex: {focus.phaseColor}; --fill: {fill}"
	role="group"
	aria-label={t('mini.title')}
>
	<div class="top">
		<Icon name={MODE_ICON[focus.mode]} size={14} />
		<span class="mode">{t(MODE_KEY[focus.mode])}</span>
		<span class="status">{status}</span>
	</div>
	<div class="row">
		<span class="time nums">{focus.displayTime}</span>
		<span class="actions">
			<button
				class="round main pressable"
				aria-label={action}
				title={action}
				onclick={() => focus.toggle()}
			>
				<Icon name={focus.running ? 'pause' : 'play'} size={15} />
			</button>
			{#if !focus.idle || focus.waiting}
				<button
					class="round pressable"
					aria-label={t('focus.complete')}
					title={t('focus.complete')}
					onclick={() => focus.end()}
				>
					<Icon name="stop" size={14} />
				</button>
			{/if}
		</span>
	</div>
	{#if focus.activeTask}
		<p class="task">{focus.activeTask.title}</p>
	{/if}
	{#if !floating}<div class="bar" aria-hidden="true"><span></span></div>{/if}
</div>

<style>
	.mini {
		display: flex;
		flex-direction: column;
		gap: var(--space-1);
		padding: var(--space-3);
		border-radius: var(--radius-tile);
		background: var(--surface);
		border: 1px solid var(--hairline);
		box-shadow: var(--shadow-1);
	}

	.top {
		display: flex;
		align-items: center;
		gap: 6px;
		color: var(--mode-hex);
		font-size: var(--text-2xs);
		min-width: 0;
	}

	.mode {
		color: var(--ink);
		font-weight: 650;
		white-space: nowrap;
	}

	.status {
		margin-left: auto;
		color: var(--muted);
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.row,
	.actions {
		display: flex;
		align-items: center;
		justify-content: space-between;
		gap: var(--space-2);
	}

	.time {
		font-size: 1.375rem;
		font-weight: 600;
		line-height: 1.3;
	}

	.round {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		width: 28px;
		height: 28px;
		border: none;
		border-radius: 50%;
		background: var(--surface-sunken);
		color: var(--ink);
		cursor: pointer;
	}

	.round.main {
		background: var(--mode-hex);
		color: #fff;
	}

	.task {
		font-size: var(--text-2xs);
		color: var(--muted);
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.bar {
		height: 3px;
		border-radius: 3px;
		background: color-mix(in srgb, var(--mode-hex) 18%, transparent);
		overflow: hidden;
	}

	.bar span {
		display: block;
		height: 100%;
		width: calc(var(--fill) * 100%);
		border-radius: inherit;
		background: var(--mode-hex);
	}

	.floating {
		min-height: 100vh;
		justify-content: center;
		gap: var(--space-2);
		padding: var(--space-4);
		border: none;
		border-radius: 0;
		box-shadow: none;
		background: var(--bg);
	}

	.floating .top {
		font-size: var(--text-sm);
	}

	.floating .time {
		font-size: 3rem;
		line-height: 1.1;
	}

	.floating .round {
		width: 40px;
		height: 40px;
	}

	.floating .task {
		font-size: var(--text-sm);
	}
	/* Floating window: the Focus ring, drawn around the main button */
	.floating .main {
		position: relative;
		margin: 6px;
	}

	.floating .main::before {
		content: '';
		position: absolute;
		inset: -7px;
		border-radius: 50%;
		background: conic-gradient(
			var(--mode-hex) calc(var(--fill) * 1turn),
			color-mix(in srgb, var(--mode-hex) 22%, transparent) 0
		);
		mask: radial-gradient(farthest-side, transparent calc(100% - 4px), #000 calc(100% - 3px));
	}
</style>
