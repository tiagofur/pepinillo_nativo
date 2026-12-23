<script lang="ts">
	/** Asks before any focus data goes to the cloud AI (#618). */
	import { ai } from '$lib/stores/ai.svelte';
	import { t } from '$lib/i18n/i18n.svelte';

	let { onanswer }: { onanswer?: () => void } = $props();

	function answer(granted: boolean): void {
		ai.setConsent(granted);
		onanswer?.();
	}
</script>

<div class="consent">
	{#if ai.consent === 'declined'}
		<p>{t('ai.consent.off')}</p>
		<button class="btn btn-soft pressable" type="button" onclick={() => answer(true)}>
			{t('ai.consent.allow')}
		</button>
	{:else}
		<p class="title">{t('ai.consent.title')}</p>
		<p>{t('ai.consent.sent')}</p>
		<p>{t('ai.consent.notSent')}</p>
		<div class="actions">
			<button class="btn btn-primary pressable" type="button" onclick={() => answer(true)}>
				{t('ai.consent.allow')}
			</button>
			<button class="btn btn-soft pressable" type="button" onclick={() => answer(false)}>
				{t('ai.consent.decline')}
			</button>
		</div>
	{/if}
	<a href="https://creapolis.dev/privacy-policy/" target="_blank" rel="noopener">{t('legal.privacy')}</a>
</div>

<style>
	.consent {
		display: flex;
		flex-direction: column;
		gap: var(--space-3);
		align-items: flex-start;
		color: var(--ink-secondary);
		font-size: var(--text-sm);
	}

	.title {
		color: var(--ink);
		font-size: var(--text-base);
		font-weight: 650;
	}

	.actions {
		display: flex;
		flex-wrap: wrap;
		gap: var(--space-2);
	}
</style>
