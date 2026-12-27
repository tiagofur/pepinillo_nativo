<script lang="ts">
	/** Mac stage chips row: linked task, complete task and soundscape capsules
	 * between the ring and the primary button. */
	import { app } from '$lib/stores/app.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { plan } from '$lib/stores/plan.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import Icon from '$lib/design/Icon.svelte';
	import Popover from '$lib/design/Popover.svelte';
	import EnergyIcon from '$lib/features/plan/EnergyIcon.svelte';
	import SoundscapePicker from './SoundscapePicker.svelte';
	import TaskPicker from './TaskPicker.svelte';

	let open = $state<'task' | 'sound' | null>(null);
	let sound = $derived(app.prefs.soundscape);

	function toggle(which: 'task' | 'sound'): void {
		open = open === which ? null : which;
	}

	async function completeTask(): Promise<void> {
		const task = focus.activeTask;
		if (!task) return;
		await plan.init();
		await plan.toggleComplete(task.id);
		focus.setActiveTask(null);
	}
</script>

<div class="extras" style="--mode-hex: {focus.phaseColor}">
	<div class="slot">
		<button
			class="chip glass-chip pressable"
			aria-expanded={open === 'task'}
			onclick={() => toggle('task')}
			title={t('focus.chip.taskHelp')}
		>
			{#if focus.activeTask}
				<EnergyIcon energy={focus.activeTask.energy} />
				<span class="chip-label">{focus.activeTask.title}</span>
				<Icon name="chevron" size={12} style="flex: none; color: var(--muted)" />
			{:else}
				<Icon name="plus" size={14} style="flex: none; color: var(--muted)" />
				{t('focus.noTask')}
			{/if}
		</button>
		<Popover open={open === 'task'} onclose={() => (open = null)} title={t('taskPicker.title')}>
			<TaskPicker onclose={() => (open = null)} />
		</Popover>
	</div>

	{#if focus.activeTask && !focus.idle}
		<button
			class="chip round glass-chip pressable"
			onclick={() => void completeTask()}
			title={t('focus.completeTask', { title: focus.activeTask.title })}
			aria-label={t('focus.completeTask', { title: focus.activeTask.title })}
		>
			<Icon name="check" size={14} style="color: var(--brand)" />
		</button>
	{/if}

	<div class="slot">
		<button
			class="chip glass-chip pressable"
			aria-expanded={open === 'sound'}
			onclick={() => toggle('sound')}
			title={t('focus.chip.soundHelp')}
		>
			<Icon
				name="waveform"
				size={14}
				style="flex: none; color: {sound === 'none' ? 'var(--muted)' : 'var(--mode-hex)'}"
			/>
			<span class="chip-label">
				{sound === 'none' ? t('focus.chip.soundscape') : t(`soundscape.${sound}` as MessageKey)}
			</span>
		</button>
		<Popover
			open={open === 'sound'}
			onclose={() => (open = null)}
			title={t('soundscape.title')}
			width={230}
		>
			<SoundscapePicker />
		</Popover>
	</div>
</div>

<style>
	.extras {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: 10px;
		max-width: 560px;
		position: relative;
	}

	.slot {
		position: relative;
	}

	.chip {
		max-width: 260px;
		border-color: transparent;
		color: var(--ink);
	}

	.chip.round {
		padding: 0;
		min-width: 40px;
		justify-content: center;
	}

	.chip-label {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	@media (min-width: 1024px) {
		.chip.round {
			min-width: 28px;
		}
	}
	/* Above the controls for the popovers; on phones they are sheets, and a
	 * z-index here would trap them under the tab bar. */
	@media (min-width: 768px) {
		.extras {
			z-index: 2;
		}
	}
</style>
