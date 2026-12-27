<script lang="ts">
	import { onMount } from 'svelte';
	import { app } from '$lib/stores/app.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { shell } from '$lib/stores/shell.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { FocusMode } from '$lib/domain/entities/types';
	import { canUseMode } from '$lib/domain/gates/freeLimits';
	import { isEditable } from '$lib/system/platform';
	import Icon from '$lib/design/Icon.svelte';
	import Segmented from '$lib/design/Segmented.svelte';
	import AdhdBreak from '$lib/features/focus/AdhdBreak.svelte';
	import CompanionCards from '$lib/features/focus/CompanionCards.svelte';
	import FocusChips from '$lib/features/focus/FocusChips.svelte';
	import FocusRing from '$lib/features/focus/FocusRing.svelte';
	import SessionControls from '$lib/features/focus/SessionControls.svelte';
	import { MODES, MODE_COLOR, MODE_KEY } from '$lib/features/focus/modes';
	import { pickMode } from '$lib/features/shell/commands';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';

	onMount(() => {
		void focus.init().then(() => focus.refreshIdle());

		// Mac parity: Space starts and pauses. On a button it presses that button.
		function onKeydown(e: KeyboardEvent): void {
			if (e.code !== 'Space' || e.ctrlKey || e.altKey || e.metaKey || e.repeat) return;
			const target = e.target as HTMLElement | null;
			if (isEditable(target) || target?.closest('button, a, [role="button"], [role="dialog"]')) return;
			e.preventDefault();
			focus.toggle();
		}
		window.addEventListener('keydown', onKeydown);
		return () => window.removeEventListener('keydown', onKeydown);
	});
</script>

<section class="focus rise-in">
	{#if shell.zen}
		<button
			class="exit-zen pressable"
			title={t('zen.exit')}
			aria-label={t('zen.exit')}
			onclick={() => shell.exitZen()}
		>
			<Icon name="close" size={16} />
		</button>
	{:else}
		<!-- Mac window toolbar: the mode picker shows unless a session is RUNNING -->
		<PaneToolbar title={t('focus.title')} clear>
			{#snippet center()}
				{#if !focus.running}
					<Segmented
						options={MODES.map((id) => ({ id, label: t(MODE_KEY[id]) }))}
						value={focus.mode}
						onchange={(id) => pickMode(id as FocusMode)}
					/>
				{/if}
			{/snippet}
			{#snippet right()}
				<span class="pt-group">
					{#if shell.miniSupported}
						<button
							class="pt-btn pressable"
							class:is-on={shell.miniOpen}
							aria-pressed={shell.miniOpen}
							title={t('mini.open')}
							aria-label={t('mini.open')}
							onclick={() => void shell.toggleMini()}
						>
							<Icon name="pip" size={16} />
						</button>
					{/if}
					<button
						class="pt-btn pressable"
						title={t('zen.title')}
						aria-label={t('zen.title')}
						onclick={() => shell.enterZen()}
					>
						<Icon name="expand" size={16} />
					</button>
					<a class="pt-btn pressable" href="/help" title={t('help.title')} aria-label={t('help.title')}>
						<Icon name="question" size={16} />
					</a>
				</span>
			{/snippet}
		</PaneToolbar>
	{/if}

	<div class="scene">
		{#if !shell.zen && !focus.running}
			<!-- Below 768px the toolbar has no room: touch-friendly mode chips -->
			<div class="modes" role="toolbar" aria-label={t('focus.title')}>
				{#each MODES as id (id)}
					<button
						class="chip pressable"
						aria-pressed={focus.mode === id}
						class:is-active={focus.mode === id}
						onclick={() => pickMode(id)}
					>
						{#if canUseMode(id, app.tier)}
							<span class="chip-dot" style="--chip-dot-color: {MODE_COLOR[id]}"></span>
						{:else}
							<Icon name="lock" size={13} />
						{/if}
						{t(MODE_KEY[id])}
					</button>
				{/each}
			</div>
		{/if}

		<FocusRing />

		{#if focus.waiting}
			<p class="waiting">
				{t(focus.nextAfterHold === 'work' ? 'focus.waitingWork' : 'focus.waitingBreak')}
			</p>
		{/if}

		{#if !shell.zen}<FocusChips />{/if}
		<SessionControls />
		<AdhdBreak />
		{#if !shell.zen}<CompanionCards />{/if}
	</div>
</section>

<style>
	.focus {
		position: relative;
		display: flex;
		flex-direction: column;
		min-height: 100%;
	}

	.scene {
		flex: 1;
		display: flex;
		flex-direction: column;
		align-items: center;
		justify-content: center;
		gap: 18px;
		padding: var(--space-2) var(--space-5) var(--space-10);
	}

	.exit-zen {
		position: absolute;
		top: var(--space-4);
		right: var(--space-4);
		display: inline-flex;
		align-items: center;
		justify-content: center;
		width: 36px;
		height: 36px;
		border: none;
		border-radius: 50%;
		background: var(--glass-bg);
		color: var(--ink);
		cursor: pointer;
		opacity: 0.5;
		transition: opacity var(--dur-fast);
	}

	.exit-zen:hover,
	.exit-zen:focus-visible {
		opacity: 1;
	}

	.modes {
		display: flex;
		flex-wrap: wrap;
		justify-content: center;
		gap: var(--space-2);
	}

	.waiting {
		color: var(--muted);
		font-weight: 550;
		font-size: var(--text-sm);
		text-align: center;
	}

	@media (min-width: 768px) {
		.modes {
			display: none;
		}
	}

	@media (max-width: 767px) {
		.scene {
			justify-content: flex-start;
			gap: var(--space-5);
			padding: var(--space-2) var(--space-4)
				calc(var(--tabbar-h) + var(--safe-b) + var(--space-8));
		}
	}
</style>
