<script lang="ts">
	/** Mac stage controls: the primary capsule between the ±5 steppers, and
	 * Skip + End Session under it while something is live. */
	import { focus } from '$lib/stores/focus.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import Icon from '$lib/design/Icon.svelte';
	import { isBreakPhase } from '$lib/domain/focus/phases';

	// Mac parity: End Session is destructive and confirms before completing.
	let confirmEnd = $state(false);
	let confirmTimer: ReturnType<typeof setTimeout> | undefined;

	// The armed state never crosses a session boundary. The key is not the
	// session object: the ticker replaces it four times a second.
	let sessionKey = $derived(
		`${focus.session?.id}|${focus.session?.status}|${focus.waiting}`
	);
	$effect(() => {
		void sessionKey;
		return () => {
			confirmEnd = false;
			clearTimeout(confirmTimer);
		};
	});

	function onEnd(): void {
		clearTimeout(confirmTimer);
		if (confirmEnd) {
			focus.end();
			return;
		}
		confirmEnd = true;
		confirmTimer = setTimeout(() => (confirmEnd = false), 3000);
	}

	let primary = $derived.by(() => {
		if (focus.running) return { icon: 'pause', label: t('focus.pause') };
		if (focus.paused) return { icon: 'play', label: t('focus.resume') };
		if (focus.waiting) return { icon: 'play', label: t('focus.startNext') };
		return { icon: 'play', label: t('focus.start') };
	});

	let live = $derived(!focus.idle || focus.waiting);
	let flowWork = $derived(focus.mode === 'flowtime' && focus.phase === 'work');
	/** Mac showsSkip: an active flow, or any break. */
	let canSkip = $derived(!focus.idle && (flowWork || isBreakPhase(focus.phase)));
	let canExtend = $derived(focus.waiting && focus.nextAfterHold === 'work');
</script>

<div class="controls" style="--mode-hex: {focus.phaseColor}">
	{#if focus.canAdjustDuration}
		<button
			class="stepper glass-chip pressable"
			aria-label="−5 min"
			onclick={() => focus.adjustDuration(-5)}
		>
			<Icon name="minus" size={15} />
		</button>
	{/if}
	<button class="primary-cta pressable" onclick={() => focus.toggle()}>
		<Icon name={primary.icon} size={16} />
		{primary.label}
	</button>
	{#if focus.canAdjustDuration}
		<button
			class="stepper glass-chip pressable"
			aria-label="+5 min"
			onclick={() => focus.adjustDuration(5)}
		>
			<Icon name="plus" size={15} />
		</button>
	{/if}
</div>

{#if live}
	<div class="secondary">
		{#if canExtend}
			<button class="quiet pressable" onclick={() => focus.extendHold(5)}>+5 min</button>
		{/if}
		{#if canSkip}
			<button class="quiet pressable" onclick={() => focus.skip()}>
				<Icon name={flowWork ? 'cup' : 'skip'} size={14} />
				{t('focus.skip')}
			</button>
		{/if}
		<button class="quiet end pressable" class:armed={confirmEnd} aria-live="polite" onclick={onEnd}>
			<Icon name="stop" size={14} />
			{confirmEnd ? t('focus.endConfirm') : t('focus.complete')}
		</button>
	</div>
{/if}

<style>
	.controls,
	.secondary {
		display: flex;
		flex-wrap: wrap;
		align-items: center;
		justify-content: center;
		gap: var(--space-3);
	}

	.controls {
		gap: var(--space-4);
	}

	/* Glass tinted with the mode color at 0.72, white label and a specular
	 * stroke (primaryFocusActionGlass). 34pt on the Mac, 44px on touch. */
	.primary-cta {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		gap: var(--space-2);
		min-width: 200px;
		min-height: max(34px, var(--touch-target));
		padding: 0 var(--space-6);
		border: none;
		border-radius: var(--radius-pill);
		background: color-mix(in srgb, var(--mode-hex) 78%, transparent);
		box-shadow:
			inset 0 0 0 1px rgba(255, 255, 255, 0.22),
			0 7px 14px color-mix(in srgb, var(--mode-hex) 25%, transparent);
		color: #fff;
		font-weight: 650;
		font-size: var(--text-base);
		cursor: pointer;
		transition:
			transform var(--dur-fast) var(--spring-snappy),
			filter var(--dur-fast) var(--spring-snappy);
	}

	.primary-cta:hover {
		filter: brightness(1.05);
	}

	.primary-cta:active,
	.stepper:active {
		transform: scale(0.97);
	}

	.stepper {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		width: 44px;
		height: 44px;
		border: none;
		border-radius: 50%;
		color: var(--ink);
		cursor: pointer;
		transition: transform var(--dur-fast) var(--spring-snappy);
	}

	.quiet {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		min-height: max(28px, var(--touch-target));
		padding: 0 var(--space-3);
		border: none;
		border-radius: 8px;
		background: color-mix(in srgb, var(--ink) 6%, transparent);
		color: var(--ink);
		font-size: var(--text-sm);
		font-weight: 550;
		cursor: pointer;
	}

	.quiet:hover {
		background: color-mix(in srgb, var(--ink) 10%, transparent);
	}

	.end {
		color: var(--danger);
	}

	.end.armed {
		background: var(--danger);
		color: #fff;
	}

	@media (min-width: 1024px) and (pointer: fine) {
		.quiet {
			min-height: 28px;
		}
	}
</style>
