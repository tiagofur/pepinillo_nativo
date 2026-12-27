<script lang="ts">
	/** Mac sidebar model: Focus → Plan filters (MacPlanFilter) → Dashboard,
	 * the account footer, and the running timer while Focus is off screen. */
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { auth } from '$lib/stores/auth.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { plan } from '$lib/stores/plan.svelte';
	import { canUseSync } from '$lib/domain/gates/freeLimits';
	import { app } from '$lib/stores/app.svelte';
	import { currentLocale, t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import type { PlanFilter } from '$lib/domain/tasks/plan';
	import Icon from '$lib/design/Icon.svelte';
	import MiniTimer from './MiniTimer.svelte';
	import logoUrl from '$lib/assets/logo.svg';

	const PLAN_ROWS: { id: PlanFilter; key: MessageKey; icon: string }[] = [
		{ id: 'all', key: 'plan.filter.all', icon: 'tray' },
		{ id: 'today', key: 'plan.filter.today', icon: 'sun' },
		{ id: 'upcoming', key: 'plan.filter.upcoming', icon: 'calendar' },
		{ id: 'completed', key: 'plan.filter.completed', icon: 'check-circle' }
	];

	let path = $derived(page.url.pathname);
	let onFocus = $derived(path.startsWith('/focus'));
	let onPlan = $derived(path.startsWith('/plan'));
	let onDashboard = $derived(/^\/(dashboard|statistics|calendar)/.test(path));
	let live = $derived(!focus.idle || focus.waiting);

	let displayName = $derived(auth.user?.name || auth.user?.email || t('nav.account'));
	let initial = $derived(displayName.trim().charAt(0).toUpperCase());

	let syncedAt = $derived(
		auth.lastSyncAt
			? new Date(auth.lastSyncAt).toLocaleTimeString(currentLocale(), {
					hour: '2-digit',
					minute: '2-digit'
				})
			: ''
	);
	let sync = $derived.by((): { key: MessageKey; tone: string; time?: string } => {
		if (!auth.user) return { key: 'sync.local', tone: 'off' };
		if (auth.syncing) return { key: 'sync.running', tone: 'busy' };
		if (!canUseSync(app.tier)) return { key: 'sync.local', tone: 'off' };
		if (auth.lastSyncError) return { key: 'sync.error', tone: 'error' };
		if (!syncedAt) return { key: 'sync.pending', tone: 'off' };
		return { key: 'sync.done', tone: 'on', time: syncedAt };
	});

	// Drop a task on Focus to start it (Mac sidebar drop target).
	let dropping = $state(false);

	function dragOver(e: DragEvent): void {
		if (!e.dataTransfer?.types.includes('text/pepinillo-task')) return;
		e.preventDefault();
		dropping = true;
	}

	function drop(e: DragEvent): void {
		dropping = false;
		const id = e.dataTransfer?.getData('text/pepinillo-task');
		const task = plan.tasks.find((x) => x.id === id);
		if (!task || task.status === 'completed') return;
		e.preventDefault();
		plan.focusOn(task);
		if (focus.idle && !focus.waiting) focus.start();
		void goto('/focus');
	}
</script>

<aside class="app-sidebar">
	<a class="brand pressable" href="/focus" aria-label="Pepinillo">
		<img src={logoUrl} alt="" width="26" height="26" />
		<span class="brand-name">Pepinillo</span>
	</a>

	<nav class="nav" aria-label={t('app.name')}>
		<a
			class="nav-row pressable"
			href="/focus"
			title={t('nav.focus')}
			aria-current={onFocus ? 'page' : undefined}
			class:is-active={onFocus || dropping}
			ondragover={dragOver}
			ondragleave={() => (dropping = false)}
			ondrop={drop}
		>
			<Icon name="timer" size={16} />
			<span class="nav-label">{t('nav.focus')}</span>
		</a>

		<span class="nav-section nav-label" aria-hidden="true">{t('nav.plan')}</span>
		{#each PLAN_ROWS as row (row.id)}
			{@const active = onPlan && plan.filter === row.id}
			<a
				class="nav-row pressable"
				href="/plan"
				title={t(row.key)}
				aria-current={active ? 'page' : undefined}
				class:is-active={active}
				onclick={() => plan.setFilter(row.id)}
			>
				<Icon name={row.icon} size={16} />
				<span class="nav-label">{t(row.key)}</span>
			</a>
		{/each}

		<a
			class="nav-row apart pressable"
			href="/dashboard"
			title={t('nav.dashboard')}
			aria-current={onDashboard ? 'page' : undefined}
			class:is-active={onDashboard}
		>
			<Icon name="statistics" size={16} />
			<span class="nav-label">{t('nav.dashboard')}</span>
		</a>
	</nav>

	<div class="spacer"></div>

	{#if live && !onFocus}
		<div class="mini-slot"><MiniTimer /></div>
	{/if}

	<footer class="sidebar-footer">
		<a
			class="account-row pressable"
			href="/account"
			title={displayName}
			aria-current={path.startsWith('/account') ? 'page' : undefined}
			class:is-active={path.startsWith('/account')}
		>
			{#if auth.user}
				<span class="avatar" aria-hidden="true">{initial}</span>
			{:else}
				<span class="no-avatar"><Icon name="person-circle" size={18} /></span>
			{/if}
			<span class="account-meta">
				<span class="account-name">{displayName}</span>
				<span class="sync {sync.tone}">{t(sync.key)} {sync.time ?? ''}</span>
			</span>
		</a>
		<a
			class="gear-btn pressable"
			href="/settings"
			title={t('account.settings')}
			aria-label={t('account.settings')}
		>
			<Icon name="gear" size={16} />
		</a>
	</footer>
</aside>

<style>
	.brand {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		min-height: var(--touch-target);
		padding: 0 var(--space-2) var(--space-1);
		color: var(--ink);
		font-weight: 700;
		font-size: var(--text-sm);
	}

	.brand:hover {
		text-decoration: none;
	}

	.nav {
		display: flex;
		flex-direction: column;
		gap: 1px;
	}

	.apart {
		margin-top: var(--space-3);
	}

	.spacer {
		flex: 1;
	}

	.mini-slot {
		padding: 0 var(--space-1);
	}

	.no-avatar {
		display: inline-flex;
		flex: none;
		color: var(--ink-secondary);
	}

	.sync {
		display: flex;
		align-items: center;
		gap: 5px;
		font-size: var(--text-2xs);
		color: var(--muted);
		white-space: nowrap;
	}

	.sync::before {
		content: '';
		width: 6px;
		height: 6px;
		border-radius: 50%;
		background: var(--faint);
	}

	.sync.on::before {
		background: var(--mode-stopwatch);
	}

	.sync.busy::before {
		width: 9px;
		height: 9px;
		border: 1.5px solid var(--mode-flowtime);
		border-top-color: transparent;
		background: none;
		animation: sync-spin 1s linear infinite;
	}

	@keyframes sync-spin {
		to {
			rotate: 1turn;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.sync.busy::before {
			animation: none;
		}
	}

	.sync.error::before {
		background: var(--danger);
	}

	/* Tablet: rail with icons only */
	@media (max-width: 1023px) {
		.brand-name,
		.nav-label,
		.account-meta,
		.mini-slot {
			display: none;
		}

		.nav-row {
			justify-content: center;
			padding: 0;
		}

		.brand {
			justify-content: center;
			padding-inline: 0;
		}

		.sidebar-footer {
			flex-direction: column;
		}

		.account-row {
			justify-content: center;
		}
	}
</style>
