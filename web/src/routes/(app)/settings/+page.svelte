<script lang="ts">
	/** Mac Settings window: icon tabs on top, grouped rows below. */
	import { onDestroy } from 'svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import Icon from '$lib/design/Icon.svelte';
	import AppearanceTab from '$lib/features/settings/AppearanceTab.svelte';
	import FocusTab from '$lib/features/settings/FocusTab.svelte';
	import GeneralTab from '$lib/features/settings/GeneralTab.svelte';
	import NotificationsTab from '$lib/features/settings/NotificationsTab.svelte';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';

	const TABS = [
		{ id: 'general', key: 'settings.tab.general', icon: 'gear', view: GeneralTab },
		{ id: 'focus', key: 'nav.focus', icon: 'timer', view: FocusTab },
		{ id: 'notifications', key: 'settings.tab.notifications', icon: 'bell', view: NotificationsTab },
		{ id: 'appearance', key: 'account.appearance', icon: 'palette', view: AppearanceTab }
	] satisfies { id: string; key: MessageKey; icon: string; view: unknown }[];

	let tab = $state('general');
	let View = $derived(TABS.find((x) => x.id === tab)?.view ?? GeneralTab);

	function onKeydown(e: KeyboardEvent): void {
		const step = { ArrowLeft: -1, ArrowRight: 1 }[e.key];
		if (!step) return;
		e.preventDefault();
		const at = TABS.findIndex((x) => x.id === tab);
		tab = TABS[(at + step + TABS.length) % TABS.length].id;
		document.getElementById(`tab-${tab}`)?.focus();
	}

	// New lengths show on the stage as soon as the user goes back to it.
	onDestroy(() => focus.settingsChanged());
</script>

<section class="rise-in">
	<PaneToolbar title={t('account.settings')} />
	<div class="tabs" role="tablist" aria-label={t('account.settings')} tabindex="-1" onkeydown={onKeydown}>
		{#each TABS as item (item.id)}
			<button
				id="tab-{item.id}"
				class="pressable"
				role="tab"
				aria-selected={tab === item.id}
				aria-controls="settings-panel"
				tabindex={tab === item.id ? 0 : -1}
				onclick={() => (tab = item.id)}
			>
				<Icon name={item.icon} size={22} />
				{t(item.key)}
			</button>
		{/each}
	</div>
	<div id="settings-panel" class="pane-body" role="tabpanel" aria-labelledby="tab-{tab}">
		<View />
	</div>
</section>

<style>
	.tabs {
		display: flex;
		justify-content: center;
		gap: var(--space-2);
		padding: var(--space-2) var(--space-4) var(--space-3);
		border-bottom: 1px solid var(--border);
	}

	.tabs button {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: var(--space-1);
		min-width: 76px;
		padding: var(--space-2) var(--space-3);
		border: 1px solid transparent;
		border-radius: 10px;
		background: none;
		color: var(--muted);
		font-size: var(--text-xs);
		font-weight: 550;
		cursor: pointer;
	}

	.tabs button[aria-selected='true'] {
		border-color: var(--hairline);
		background: var(--surface-alt);
		color: var(--brand);
	}

	.pane-body {
		--pane-max: 640px;
		padding-top: var(--space-6);
	}

	@media (max-width: 767px) {
		.tabs {
			gap: 0;
			justify-content: space-between;
			padding-inline: var(--space-2);
		}

		.tabs button {
			min-width: 0;
			padding-inline: var(--space-2);
			font-size: var(--text-2xs);
		}
	}
</style>
