<script lang="ts">
	import type { Achievement, AchievementId } from '$lib/domain/achievements/achievements';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';

	let { achievements }: { achievements: Achievement[] } = $props();

	const EMOJI: Record<AchievementId, string> = {
		firstFocus: '🌱',
		weekWarrior: '🗓️',
		pomodoroMaster: '🍅',
		deepDiver: '🤿',
		centuryClub: '💯',
		earlyBird: '🌅'
	};
</script>

<ul>
	{#each achievements as a (a.id)}
		{@const pct = Math.round(a.progress * 100)}
		<li class:unlocked={a.unlocked}>
			<span class="emoji" aria-hidden="true">{EMOJI[a.id]}</span>
			<span class="name">{t(`achievements.${a.id}.title` as MessageKey)}</span>
			<span class="need">{t(`achievements.${a.id}.need`)}</span>
			<progress max="100" value={pct} aria-label={t(`achievements.${a.id}.title` as MessageKey)}
			></progress>
		</li>
	{/each}
</ul>

<style>
	ul {
		list-style: none;
		margin: 0;
		padding: 0;
		display: grid;
		grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
		gap: var(--space-3);
	}

	li {
		display: flex;
		flex-direction: column;
		align-items: center;
		gap: 2px;
		padding: var(--space-3);
		border-radius: var(--radius-tile);
		background: var(--surface-alt);
		text-align: center;
	}

	.emoji {
		font-size: 26px;
		filter: grayscale(1);
		opacity: 0.5;
	}

	.unlocked .emoji {
		filter: none;
		opacity: 1;
	}

	.name {
		font-size: var(--text-sm);
		font-weight: 600;
	}

	.need {
		flex: 1;
		font-size: var(--text-2xs);
		color: var(--muted);
	}

	progress {
		appearance: none;
		width: 100%;
		height: 4px;
		margin-top: 6px;
		border: none;
		border-radius: 4px;
		background: var(--surface-sunken);
		overflow: hidden;
	}

	progress::-webkit-progress-bar {
		background: var(--surface-sunken);
	}

	progress::-webkit-progress-value {
		background: var(--brand);
	}

	progress::-moz-progress-bar {
		background: var(--brand);
	}
</style>
