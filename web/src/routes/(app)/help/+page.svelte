<script lang="ts">
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import { comboLabel, SHORTCUTS } from '$lib/domain/shortcuts/shortcuts';
	import { MODES, MODE_COLOR, MODE_ICON, MODE_KEY } from '$lib/features/focus/modes';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';
	import { isApplePlatform } from '$lib/system/platform';
	import Icon from '$lib/design/Icon.svelte';

	const apple = isApplePlatform();
	const GROUPS = [
		{ id: 'focus', key: 'nav.focus' },
		{ id: 'plan', key: 'nav.plan' },
		{ id: 'nav', key: 'help.navigation' }
	] as const;
	const FAQ: { q: MessageKey; a: MessageKey }[] = [
		{ q: 'help.background.q', a: 'help.background.a' },
		{ q: 'help.data.q', a: 'help.data.a' },
		{ q: 'help.dates.q', a: 'help.dates.a' },
		{ q: 'help.mini.q', a: 'help.mini.a' },
		{ q: 'help.install.q', a: 'help.install.a' }
	];
</script>

<section class="rise-in">
	<PaneToolbar title={t('help.title')} />
	<div class="pane-body">
		<section>
			<h2 class="form-title">{t('help.modes')}</h2>
			<div class="form-group">
				{#each MODES as id (id)}
					<div class="form-row mode">
						<Icon name={MODE_ICON[id]} size={18} style="flex: none; color: {MODE_COLOR[id]}" />
						<p><strong>{t(MODE_KEY[id])}</strong> {t(`help.mode.${id}`)}</p>
					</div>
				{/each}
			</div>
		</section>

		{#each GROUPS as group (group.id)}
			<section>
				<h2 class="form-title">{t('help.shortcuts')}: {t(group.key)}</h2>
				<div class="form-group">
					{#if group.id === 'focus'}
						<div class="form-row">
							<span>{t('shortcut.space')}</span>
							<kbd>{t('shortcut.spaceKey')}</kbd>
						</div>
					{/if}
					{#each SHORTCUTS.filter((s) => s.group === group.id) as s (s.id)}
						<div class="form-row">
							<span>{t(s.key)}</span>
							<span class="keys">
								{#each s.combos as combo (combo)}<kbd>{comboLabel(combo, apple)}</kbd>{/each}
							</span>
						</div>
					{/each}
				</div>
			</section>
		{/each}

		<section>
			<h2 class="form-title">{t('help.faq')}</h2>
			<div class="form-group">
				{#each FAQ as item (item.q)}
					<details>
						<summary>{t(item.q)}</summary>
						<p>{t(item.a)}</p>
					</details>
				{/each}
			</div>
			<p class="form-note"><a href="/guides">{t('help.guides')}</a></p>
		</section>
	</div>
</section>

<style>
	.pane-body {
		--pane-max: 640px;
	}

	.mode {
		justify-content: flex-start;
		padding-block: var(--space-2);
	}

	.mode p {
		color: var(--muted);
	}

	.mode strong {
		display: block;
		color: var(--ink);
		font-weight: 600;
	}

	.keys {
		display: inline-flex;
		flex-wrap: wrap;
		justify-content: flex-end;
		gap: 6px;
	}

	kbd {
		padding: 1px 7px;
		border: 1px solid var(--border);
		border-radius: 6px;
		background: var(--surface);
		font-family: inherit;
		font-size: var(--text-xs);
		white-space: nowrap;
	}

	details + details {
		border-top: 1px solid var(--border);
	}

	summary {
		padding: var(--space-3) 0;
		font-size: var(--text-sm);
		cursor: pointer;
	}

	details p {
		padding-bottom: var(--space-3);
		font-size: var(--text-sm);
		color: var(--muted);
	}
</style>
