<script lang="ts">
	import { app } from '$lib/stores/app.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import { playCompletionSound, primeAudio } from '$lib/domain/audio/sounds';
	import type { CompletionSoundName, Preferences } from '$lib/domain/entities/types';
	import SelectRow from './SelectRow.svelte';
	import SwitchRow from './SwitchRow.svelte';

	const SOUNDS: CompletionSoundName[] = ['classic', 'chime', 'bell', 'digital', 'woodblock'];
	const set = (patch: Partial<Preferences>) => app.updatePrefs(patch);

	let denied = $state(false);
	let time = $derived(
		[app.prefs.dailyReminderHour, app.prefs.dailyReminderMinute]
			.map((n) => String(n).padStart(2, '0'))
			.join(':')
	);

	async function setNotifications(on: boolean): Promise<void> {
		const granted = on && (await focus.requestNotifications());
		denied = on && !granted;
		set({ notificationsEnabled: granted });
	}

	function setTime(value: string): void {
		const [dailyReminderHour, dailyReminderMinute] = value.split(':').map(Number);
		if (Number.isFinite(dailyReminderHour) && Number.isFinite(dailyReminderMinute)) {
			set({ dailyReminderHour, dailyReminderMinute });
		}
	}

	function pickSound(completionSound: CompletionSoundName): void {
		set({ completionSound });
		primeAudio();
		playCompletionSound(completionSound, 1);
	}
</script>

<section>
	<div class="form-group">
		<SwitchRow
			label={t('settings.notifications')}
			checked={app.prefs.notificationsEnabled}
			onchange={(on) => void setNotifications(on)}
		/>
		{#if app.prefs.notificationsEnabled}
			<SwitchRow
				label={t('settings.dailyReminder')}
				checked={app.prefs.dailyReminderEnabled}
				onchange={(dailyReminderEnabled) => set({ dailyReminderEnabled })}
			/>
			{#if app.prefs.dailyReminderEnabled}
				<label class="form-row">
					<span>{t('settings.reminderTime')}</span>
					<input type="time" value={time} onchange={(e) => setTime(e.currentTarget.value)} />
				</label>
			{/if}
		{/if}
	</div>
	<p class="form-note" role={denied ? 'alert' : undefined}>
		{t(denied ? 'settings.notifications.denied' : 'settings.notifications.openTab')}
	</p>
</section>

<section>
	<h2 class="form-title">{t('settings.sound.title')}</h2>
	<div class="form-group">
		<SwitchRow
			label={t('settings.sound.enabled')}
			checked={app.prefs.soundEnabled}
			onchange={(soundEnabled) => set({ soundEnabled })}
		/>
		{#if app.prefs.soundEnabled}
			<SelectRow
				label={t('settings.sound.pick')}
				value={app.prefs.completionSound}
				options={SOUNDS.map((id) => ({ id, label: t(`sound.${id}` as MessageKey) }))}
				onchange={pickSound}
			/>
		{/if}
		{#if 'vibrate' in navigator}
			<SwitchRow
				label={t('settings.haptics')}
				checked={app.prefs.hapticsEnabled}
				onchange={(hapticsEnabled) => set({ hapticsEnabled })}
			/>
		{/if}
	</div>
</section>

<style>
	input {
		border: 1px solid var(--border);
		border-radius: 7px;
		background: var(--surface);
		padding: 2px 6px;
	}
</style>
