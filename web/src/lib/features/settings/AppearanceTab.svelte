<script lang="ts">
	import { app, PREMIUM_THEMES, type ThemeName } from '$lib/stores/app.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import type { ThemePreference } from '$lib/domain/entities/types';
	import Icon from '$lib/design/Icon.svelte';
	import Segmented from '$lib/design/Segmented.svelte';

	const APPEARANCES: ThemePreference[] = ['system', 'light', 'dark'];
	/** Mode colors of each theme (tokens.css), for the swatches. */
	const THEMES: { id: ThemeName; key: MessageKey; colors: string[] }[] = [
		{
			id: 'classic',
			key: 'account.theme.classic',
			colors: ['#e84d3d', '#3387eb', '#8f45de', '#2eb870']
		},
		{
			id: 'forest',
			key: 'account.theme.forest',
			colors: ['#2e8c3b', '#21694a', '#578f33', '#85b54d']
		},
		{
			id: 'ocean',
			key: 'account.theme.ocean',
			colors: ['#0082c9', '#0dabcc', '#1f5cb5', '#00bdd4']
		},
		{
			id: 'sunset',
			key: 'account.theme.sunset',
			colors: ['#ed5c26', '#f5a11a', '#cc407a', '#f5c238']
		}
	];
	let anyLocked = $derived(THEMES.some((x) => locked(x.id)));

	function locked(id: ThemeName): boolean {
		return PREMIUM_THEMES.includes(id) && !app.canUseTheme(id);
	}
</script>

<section>
	<h2 class="form-title">{t('account.appearance')}</h2>
	<Segmented
		options={APPEARANCES.map((id) => ({ id, label: t(`account.theme.${id}` as MessageKey) }))}
		value={app.prefs.theme}
		onchange={(id) => app.setAppearance(id as ThemePreference)}
	/>
</section>

<section>
	<h2 class="form-title">{t('account.theme')}</h2>
	<div class="themes">
		{#each THEMES as theme (theme.id)}
			<button
				class="theme pressable"
				aria-pressed={app.theme === theme.id}
				disabled={locked(theme.id)}
				onclick={() => app.setTheme(theme.id)}
			>
				<span class="swatch" aria-hidden="true">
					{#each theme.colors as color (color)}<span style="background: {color}"></span>{/each}
				</span>
				<span class="name">
					{#if locked(theme.id)}<Icon name="lock" size={12} />{/if}
					{t(theme.key)}
				</span>
			</button>
		{/each}
	</div>
	{#if anyLocked}
		<p class="form-note">
			{t('settings.themes.gate')} <a href="/upgrade">{t('plan.upgradeCta')}</a>
		</p>
	{/if}
</section>

<style>
	.themes {
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
		gap: var(--space-3);
	}

	.theme {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: var(--space-2);
		padding: var(--space-4) var(--space-3) var(--space-3);
		border: 1px solid var(--hairline);
		border-radius: var(--radius-tile);
		background: var(--surface-alt);
		cursor: pointer;
	}

	.theme[aria-pressed='true'] {
		border-color: var(--brand);
		box-shadow: inset 0 0 0 1px var(--brand);
	}

	.theme:disabled {
		cursor: default;
	}

	.theme:disabled .swatch {
		opacity: 0.45;
	}

	.swatch {
		display: flex;
	}

	.swatch span {
		width: 24px;
		height: 24px;
		margin-inline: -3px;
		border: 2px solid var(--surface-alt);
		border-radius: 50%;
	}

	.name {
		display: inline-flex;
		align-items: center;
		gap: 5px;
		font-size: var(--text-sm);
	}
</style>
