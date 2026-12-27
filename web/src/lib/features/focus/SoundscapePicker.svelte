<script lang="ts">
	/** Mac soundscape popover: volume on top, then one row per soundscape. */
	import { onDestroy } from 'svelte';
	import { app } from '$lib/stores/app.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import type { SoundscapeName } from '$lib/domain/entities/types';
	import {
		isSoundscapeFree,
		primeAudio,
		startSoundscape,
		type SoundscapeHandle
	} from '$lib/domain/audio/sounds';
	import Icon from '$lib/design/Icon.svelte';

	const NAMES: SoundscapeName[] = [
		'none',
		'rain',
		'forest',
		'cafe',
		'whiteNoise',
		'ocean',
		'fireplace',
		'binaural',
		'lofi'
	];

	const PREVIEW_MS = 6000;
	let preview: SoundscapeHandle | null = null;
	let timer: ReturnType<typeof setTimeout> | undefined;

	function stopPreview(): void {
		clearTimeout(timer);
		preview?.stop();
		preview = null;
	}

	/** During a session the change is heard right away; otherwise play a sample. */
	function pick(name: SoundscapeName): void {
		app.setSoundscape(name);
		stopPreview();
		if (focus.running) {
			focus.soundscapeChanged();
		} else if (name !== 'none') {
			primeAudio();
			preview = startSoundscape(name, app.prefs.soundscapeVolume);
			timer = setTimeout(stopPreview, PREVIEW_MS);
		}
	}

	function setVolume(value: number): void {
		app.setSoundscapeVolume(value);
		focus.soundscapeChanged();
	}

	onDestroy(stopPreview);
</script>

<label class="volume">
	<Icon name="waveform" size={15} />
	<input
		type="range"
		min="0"
		max="1"
		step="0.05"
		aria-label={t('soundscape.volume')}
		value={app.prefs.soundscapeVolume}
		onchange={(e) => setVolume(Number(e.currentTarget.value))}
	/>
</label>

{#each NAMES as name (name)}
	{@const free = isSoundscapeFree(name, app.tier)}
	{@const active = app.prefs.soundscape === name}
	<button
		class="row pressable"
		aria-pressed={active}
		disabled={!free}
		title={free ? undefined : t('common.proLocked')}
		onclick={() => pick(name)}
	>
		<span class="mark">{#if active}<Icon name="check" size={14} />{/if}</span>
		<span class="name">{t(`soundscape.${name}` as MessageKey)}</span>
		{#if !free}<Icon name="lock" size={13} />{/if}
	</button>
{/each}

<style>
	.volume {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		padding: var(--space-2) var(--space-2) var(--space-3);
		margin-bottom: var(--space-1);
		border-bottom: 1px solid var(--hairline);
		color: var(--muted);
	}

	.volume input {
		flex: 1;
		min-width: 0;
		accent-color: var(--brand);
	}

	.row {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		width: 100%;
		min-height: max(28px, var(--touch-target));
		padding: 0 var(--space-2);
		border: none;
		border-radius: 7px;
		background: none;
		color: var(--ink);
		font-size: var(--text-sm);
		text-align: start;
		cursor: pointer;
	}

	.row:not(:disabled):hover {
		background: var(--sidebar-hover);
	}

	.row:disabled {
		color: var(--faint);
		cursor: default;
	}

	.mark {
		width: 14px;
		color: var(--brand);
	}

	.name {
		flex: 1;
	}
</style>
