<script lang="ts">
	import { app } from '$lib/stores/app.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import { LOCALES } from '$lib/i18n/messages';
	import type { LocaleCode } from '$lib/domain/entities/types';
	import { shortcutLabel, type CommandId } from '$lib/domain/shortcuts/shortcuts';
	import type { MessageKey } from '$lib/i18n/messages';
	import { isApplePlatform } from '$lib/system/platform';
	import SelectRow from './SelectRow.svelte';
	import SwitchRow from './SwitchRow.svelte';

	const LOCALE_LABELS: Record<LocaleCode, string> = {
		es: 'Español',
		en: 'English',
		pt: 'Português'
	};
	const apple = isApplePlatform();
	const SHOWN: { id: CommandId; key: MessageKey }[] = [
		{ id: 'toggle', key: 'shortcut.toggle' },
		{ id: 'palette', key: 'quickCapture.title' },
		{ id: 'next', key: 'shortcut.next' },
		{ id: 'end', key: 'shortcut.end' }
	];
</script>

<section>
	<div class="form-group">
		<SelectRow
			label={t('account.locale')}
			value={app.prefs.locale}
			options={LOCALES.map((id) => ({ id, label: LOCALE_LABELS[id] }))}
			onchange={(id) => app.setLocaleOf(id)}
		/>
		<SelectRow
			label={t('settings.startup.title')}
			value={app.prefs.defaultSection}
			options={[
				{ id: 'focus' as const, label: t('nav.focus') },
				{ id: 'plan' as const, label: t('nav.plan') },
				{ id: 'dashboard' as const, label: t('nav.dashboard') }
			]}
			onchange={(defaultSection) => app.updatePrefs({ defaultSection })}
		/>
	</div>
	<p class="form-note">{t('settings.startup.hint')}</p>
</section>

<section>
	<div class="form-group">
		<SwitchRow
			label={t('settings.keepScreenOn')}
			checked={app.prefs.keepScreenOn}
			onchange={(keepScreenOn) => app.updatePrefs({ keepScreenOn })}
		/>
	</div>
	<p class="form-note">{t('settings.keepScreenOn.hint')}</p>
</section>

<section>
	<div class="form-group">
		{#each SHOWN as s (s.id)}
			<div class="form-row">
				<span>{t(s.key)}</span>
				<kbd class="form-value">{shortcutLabel(s.id, apple)}</kbd>
			</div>
		{/each}
	</div>
	<p class="form-note"><a href="/help">{t('help.allShortcuts')}</a></p>
</section>

<section>
	<div class="form-group">
		<SwitchRow
			label={t('settings.analytics')}
			checked={app.prefs.analyticsOptIn}
			onchange={(analyticsOptIn) => app.updatePrefs({ analyticsOptIn })}
		/>
	</div>
	<p class="form-note">{t('settings.analytics.hint')}</p>
</section>

<style>
	kbd {
		font-family: inherit;
	}
</style>
