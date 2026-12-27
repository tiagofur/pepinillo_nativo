<script lang="ts">
	/** Session rows shared by the Dashboard and the calendar day. */
	import type { FocusSession, Task } from '$lib/domain/entities/types';
	import { MODE_COLOR, MODE_ICON, MODE_KEY } from '$lib/features/focus/modes';
	import { formatDuration, formatTime } from '$lib/format/duration';
	import { currentLocale, t } from '$lib/i18n/i18n.svelte';
	import Icon from '$lib/design/Icon.svelte';

	let { sessions, tasks }: { sessions: FocusSession[]; tasks: Task[] } = $props();
	let titles = $derived(new Map(tasks.map((x) => [x.id, x.title])));
</script>

<ul>
	{#each sessions as s (s.id)}
		<li>
			<Icon name={MODE_ICON[s.mode]} size={18} style="flex: none; color: {MODE_COLOR[s.mode]}" />
			<div class="meta">
				<p class="main">
					<strong>{t(MODE_KEY[s.mode])}</strong>
					<span class="nums">· {formatDuration(s.elapsedMs / 1000)}</span>
				</p>
				<p class="sub">
					<span class="nums">{s.startedAt ? formatTime(s.startedAt, currentLocale()) : ''}</span>
					{#if titles.get(s.taskId ?? '')}· {titles.get(s.taskId ?? '')}{/if}
				</p>
				{#if s.journal}<p class="sub note">“{s.journal}”</p>{/if}
			</div>
			{#if s.status !== 'completed'}<span class="stopped">{t('sessions.stopped')}</span>{/if}
		</li>
	{/each}
</ul>

<style>
	ul {
		list-style: none;
		margin: 0;
		padding: 0;
	}

	li {
		display: flex;
		align-items: center;
		gap: var(--space-3);
		padding: 7px 0;
	}

	li + li {
		border-top: 1px solid var(--border);
	}

	.meta {
		flex: 1;
		min-width: 0;
		line-height: 1.35;
	}

	.main {
		font-size: var(--text-sm);
	}

	.main .nums,
	.sub,
	.stopped {
		color: var(--muted);
	}

	.sub,
	.stopped {
		font-size: var(--text-2xs);
	}

	.sub {
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.note {
		white-space: normal;
		font-style: italic;
	}
</style>
