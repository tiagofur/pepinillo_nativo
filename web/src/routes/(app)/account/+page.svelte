<script lang="ts">
	import { onMount } from 'svelte';
	import { replaceState } from '$app/navigation';
	import { page } from '$app/state';
	import { ai } from '$lib/stores/ai.svelte';
	import { app } from '$lib/stores/app.svelte';
	import { auth } from '$lib/stores/auth.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import Icon from '$lib/design/Icon.svelte';
	import AccountServer from '$lib/features/auth/AccountServer.svelte';
	import AuthPanel from '$lib/features/auth/AuthPanel.svelte';
	import SwitchRow from '$lib/features/settings/SwitchRow.svelte';
	import PaneToolbar from '$lib/features/shell/PaneToolbar.svelte';

	const LINKS: { href: string; key: MessageKey; icon: string }[] = [
		{ href: '/settings', key: 'account.settings', icon: 'gear' },
		{ href: '/statistics', key: 'statistics.title', icon: 'statistics' },
		{ href: '/calendar', key: 'calendar.title', icon: 'calendar' },
		{ href: '/help', key: 'help.title', icon: 'question' }
	];

	onMount(async () => {
		// Returning from Stripe Checkout: refresh the tier without re-login
		// (S4 #942) and clean the query param. init() must complete first —
		// refreshEntitlement() no-ops until api/user exist (cold load from
		// the Stripe redirect is the real-world path).
		await auth.init();
		if (page.url.searchParams.get('checkout') === 'success') {
			await auth.refreshEntitlement();
			replaceState(page.url.pathname, {});
		}
	});
</script>

<section class="rise-in">
	<PaneToolbar title={t('account.title')} />
	<div class="pane-body">
		{#if auth.configured}
			{#if auth.user}
				<AccountServer />
				{#if ai.isPremium}
					<section>
						<div class="form-group">
							<SwitchRow
								label={t('ai.consent.setting')}
								checked={ai.consent === 'granted'}
								onchange={(next) => ai.setConsent(next)}
							/>
						</div>
						<p class="form-note">{t('ai.consent.sent')} {t('ai.consent.notSent')}</p>
					</section>
				{/if}
			{:else}
				<AuthPanel />
			{/if}
		{:else}
			<p class="form-note">{t('auth.apiMissing')}</p>
		{/if}

		<nav class="form-group" aria-label={t('account.title')}>
			{#each LINKS as link (link.href)}
				<a class="form-row pressable" href={link.href}>
					<Icon name={link.icon} size={17} style="flex: none; color: var(--brand)" />
					<span class="grow">{t(link.key)}</span>
					<Icon name="chevron-right" size={14} style="flex: none; color: var(--faint)" />
				</a>
			{/each}
		</nav>

		<section>
			<h2 class="form-title">{t('account.thisBrowser')}</h2>
			<div class="form-group">
				<div class="form-row">
					<span>{t('account.storage')}</span>
					<span class="form-value">
						{app.storagePersisted
							? t('account.storage.persisted')
							: t('account.storage.bestEffort')}
					</span>
				</div>
				<div class="form-row">
					<span>{t('account.deviceId')}</span>
					<code class="form-value">{app.deviceId ?? '—'}</code>
				</div>
			</div>
		</section>
	</div>
</section>

<style>
	.pane-body {
		--pane-max: 640px;
	}

	a.form-row:hover {
		text-decoration: none;
		color: var(--brand);
	}

	.grow {
		flex: 1;
	}

	.form-value {
		text-align: end;
		overflow-wrap: anywhere;
	}

	code {
		font-size: var(--text-2xs);
	}
</style>
