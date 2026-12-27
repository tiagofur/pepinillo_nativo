<script lang="ts">
	import { app } from '$lib/stores/app.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import { canUseMode } from '$lib/domain/gates/freeLimits';
	import type { Preferences } from '$lib/domain/entities/types';
	import { MODES, MODE_KEY } from '$lib/features/focus/modes';
	import NumberRow from './NumberRow.svelte';
	import SelectRow from './SelectRow.svelte';
	import SwitchRow from './SwitchRow.svelte';

	const set = (patch: Partial<Preferences>) => app.updatePrefs(patch);
</script>

<section>
	<div class="form-group">
		<SelectRow
			label={t('settings.defaultMode')}
			value={app.prefs.defaultMode}
			options={MODES.map((id) => ({
				id,
				label: t(MODE_KEY[id]),
				disabled: !canUseMode(id, app.tier)
			}))}
			onchange={(defaultMode) => set({ defaultMode })}
		/>
	</div>
</section>

<section>
	<h2 class="form-title">{t('focus.mode.pomodoro')}</h2>
	<div class="form-group">
		<NumberRow
			label={t('settings.pomodoro.work')}
			value={app.prefs.pomodoroWorkMinutes}
			min={5}
			max={120}
			step={5}
			onchange={(pomodoroWorkMinutes) => set({ pomodoroWorkMinutes })}
		/>
		<NumberRow
			label={t('settings.pomodoro.break')}
			value={app.prefs.pomodoroBreakMinutes}
			min={1}
			max={30}
			onchange={(pomodoroBreakMinutes) => set({ pomodoroBreakMinutes })}
		/>
		<NumberRow
			label={t('settings.pomodoro.longBreak')}
			value={app.prefs.pomodoroLongBreakMinutes}
			min={5}
			max={60}
			step={5}
			onchange={(pomodoroLongBreakMinutes) => set({ pomodoroLongBreakMinutes })}
		/>
		<NumberRow
			label={t('settings.pomodoro.sessions')}
			value={app.prefs.pomodoroSessionsBeforeLongBreak}
			min={2}
			max={8}
			unit=""
			onchange={(pomodoroSessionsBeforeLongBreak) => set({ pomodoroSessionsBeforeLongBreak })}
		/>
		<SwitchRow
			label={t('settings.autoStartBreaks')}
			checked={app.prefs.autoStartBreaks}
			onchange={(autoStartBreaks) => set({ autoStartBreaks })}
		/>
		<SwitchRow
			label={t('settings.autoStartWork')}
			checked={app.prefs.autoStartWork}
			onchange={(autoStartWork) => set({ autoStartWork })}
		/>
	</div>
</section>

<section>
	<h2 class="form-title">{t('focus.mode.flowtime')}</h2>
	<div class="form-group">
		<NumberRow
			label={t('settings.flowtime.min')}
			value={app.prefs.flowtimeMinSessionMinutes}
			min={1}
			max={60}
			onchange={(flowtimeMinSessionMinutes) => set({ flowtimeMinSessionMinutes })}
		/>
	</div>
</section>

<section>
	<h2 class="form-title">{t('focus.mode.timeblock')}</h2>
	<div class="form-group">
		<NumberRow
			label={t('settings.timeblock.minutes')}
			value={app.prefs.timeBlockMinutes}
			min={5}
			max={480}
			step={5}
			onchange={(timeBlockMinutes) => set({ timeBlockMinutes })}
		/>
		<SwitchRow
			label={t('settings.timeblock.midpoint')}
			checked={app.prefs.timeBlockMidpointCheckIn}
			onchange={(timeBlockMidpointCheckIn) => set({ timeBlockMidpointCheckIn })}
		/>
	</div>
</section>

<section>
	<h2 class="form-title">{t('settings.afterSession')}</h2>
	<div class="form-group">
		<SwitchRow
			label={t('settings.journal')}
			checked={app.prefs.showJournalAfterSession}
			onchange={(showJournalAfterSession) => set({ showJournalAfterSession })}
		/>
		<SwitchRow
			label={t('settings.celebrateRecords')}
			checked={app.prefs.celebrateRecordsEnabled}
			onchange={(celebrateRecordsEnabled) => set({ celebrateRecordsEnabled })}
		/>
		<SwitchRow
			label={t('settings.adhd')}
			checked={app.prefs.adhdFriendlyEnabled}
			onchange={(adhdFriendlyEnabled) => set({ adhdFriendlyEnabled })}
		/>
	</div>
</section>
