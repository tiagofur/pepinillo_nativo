<script lang="ts">
	import { onMount } from 'svelte';
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { app } from '$lib/stores/app.svelte';
	import { auth } from '$lib/stores/auth.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { shell } from '$lib/stores/shell.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import type { MessageKey } from '$lib/i18n/messages';
	import { isBreakPhase } from '$lib/domain/focus/phases';
	import { msUntilNextFire } from '$lib/domain/notifications/reminder';
	import { matchShortcut } from '$lib/domain/shortcuts/shortcuts';
	import { isApplePlatform, isEditable } from '$lib/system/platform';
	import { runCommand } from '$lib/features/shell/commands';
	import { showPresence } from '$lib/features/shell/presence';
	import Icon from '$lib/design/Icon.svelte';
	import Toasts from '$lib/design/Toasts.svelte';
	import Ambient from '$lib/features/focus/Ambient.svelte';
	import FocusOverlays from '$lib/features/focus/Overlays.svelte';
	import FocusSheets from '$lib/features/focus/Sheets.svelte';
	import QuickCapture from '$lib/features/plan/QuickCapture.svelte';
	import Sidebar from '$lib/features/shell/Sidebar.svelte';

	let { children } = $props();

	let path = $derived(page.url.pathname);
	let onFocus = $derived(path.startsWith('/focus'));
	let zen = $derived(shell.zen && onFocus);

	onMount(() => {
		window.addEventListener('keydown', onKeydown);
		document.addEventListener('fullscreenchange', onFullscreen);
		void start();
		return () => {
			window.removeEventListener('keydown', onKeydown);
			document.removeEventListener('fullscreenchange', onFullscreen);
		};
	});

	async function start(): Promise<void> {
		await app.init();
		// Restore the server session (tier → premium gates) on every route.
		await auth.init();
		// The clock belongs to the app, not to the Focus page: a session left
		// open is offered, and keeps running, whatever page is opened first.
		await focus.init();
		focus.applyDefaultMode();
		await runLaunchAction();
		scheduleDailyReminder();
	}

	/** Installed-app shortcuts open /focus?action=… (manifest). Without one,
	 * the app opens on the section chosen in Settings (Mac parity). */
	async function runLaunchAction(): Promise<void> {
		if (page.url.pathname !== '/focus') return;
		const action = page.url.searchParams.get('action');
		if (action) await goto('/focus', { replaceState: true, keepFocus: true });
		if (action === 'start') {
			if (focus.idle && !focus.waiting) focus.start();
		} else if (action === 'new-task') {
			await runCommand('plan.new');
		} else if (app.prefs.defaultSection !== 'focus') {
			await goto(`/${app.prefs.defaultSection}`);
		}
	}

	function onKeydown(e: KeyboardEvent): void {
		if (e.key === 'Escape' && zen && !e.defaultPrevented) return shell.exitZen();
		const id = matchShortcut(e, isEditable(e.target), isApplePlatform());
		if (!id) return;
		e.preventDefault();
		if (!e.repeat) void runCommand(id);
	}

	/** Esc in full screen is taken by the browser: leave zen with it. */
	function onFullscreen(): void {
		if (!document.fullscreenElement) shell.exitZen();
	}

	// Daily reminder (native parity): one notification a day while the app is open.
	function scheduleDailyReminder(): void {
		if (!app.prefs.notificationsEnabled || !app.prefs.dailyReminderEnabled) return;
		if (!('Notification' in window) || Notification.permission !== 'granted') return;
		const ms = msUntilNextFire(app.prefs.dailyReminderHour, app.prefs.dailyReminderMinute);
		setTimeout(() => {
			try {
				new Notification('Pepinillo', { body: t('notify.dailyReminder') });
			} catch {
				/* non-fatal */
			}
			scheduleDailyReminder();
		}, ms);
	}

	const TABS: { path: string; key: MessageKey; icon: string }[] = [
		{ path: '/focus', key: 'nav.focus', icon: 'timer' },
		{ path: '/plan', key: 'nav.plan', icon: 'plan' },
		{ path: '/dashboard', key: 'nav.dashboard', icon: 'statistics' },
		{ path: '/account', key: 'nav.account', icon: 'person-circle' }
	];

	const TITLES: Record<string, MessageKey> = {
		'/focus': 'nav.focus',
		'/plan': 'nav.plan',
		'/dashboard': 'nav.dashboard',
		'/statistics': 'statistics.title',
		'/calendar': 'calendar.title',
		'/account': 'nav.account',
		'/settings': 'account.settings',
		'/help': 'help.title'
	};

	// One title for the whole app: the clock wins while a session is live.
	let title = $derived.by(() => {
		if (focus.running || focus.paused) {
			const phase = t(isBreakPhase(focus.phase) ? 'title.break' : 'title.focus');
			return `${focus.paused ? '❚❚ ' : ''}${focus.displayTime} · ${phase}`;
		}
		const key = Object.entries(TITLES).find(([prefix]) => path.startsWith(prefix))?.[1];
		return key ? `${t(key)} · Pepinillo` : 'Pepinillo';
	});

	$effect(() => {
		const live = focus.running || focus.paused;
		showPresence(
			live
				? { color: focus.phaseColor, fraction: focus.progress, paused: focus.paused }
				: null
		);
	});
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

<div class="shell" class:on-focus={onFocus} class:zen>
	{#if onFocus}<Ambient />{/if}
	{#if !zen}<Sidebar />{/if}
	<main class="content">
		{@render children?.()}
	</main>
</div>

<FocusOverlays />
<FocusSheets />
<QuickCapture />
<Toasts />

<!-- Mobile bottom tab bar -->
{#if !zen}
	<nav class="tabbar tabbar-fixed" aria-label={t('app.name')}>
		{#each TABS as item (item.path)}
			{@const active = path.startsWith(item.path)}
			<a
				class="tabbar-item pressable"
				href={item.path}
				aria-current={active ? 'page' : undefined}
				class:is-active={active}
			>
				<Icon name={item.icon} size={24} />
				<span>{t(item.key)}</span>
			</a>
		{/each}
	</nav>
{/if}

<style>
	/* Mac window model: the shell is viewport-height and NEVER scrolls as a
	 * document — the sidebar (menu + account footer) stays fully visible and
	 * only the content column scrolls. */
	.shell {
		position: relative;
		display: grid;
		grid-template-columns: var(--sidebar-w) minmax(0, 1fr);
		grid-template-rows: 100dvh;
		height: 100dvh;
		overflow: hidden;
	}

	/* The Mac sidebar is translucent: on Focus the ambient tints it. */
	.shell.on-focus :global(.app-sidebar) {
		position: relative;
		z-index: 1;
		background: color-mix(in srgb, var(--sidebar-bg) 62%, transparent);
		border-right-color: transparent;
	}

	/* No z-index: it would trap the sheets of a page under the tab bar. */
	.content {
		position: relative;
		min-width: 0;
		height: 100%;
		overflow-y: auto;
		scrollbar-width: thin;
		-webkit-overflow-scrolling: touch;
	}

	@media (max-width: 1023px) {
		.shell {
			grid-template-columns: var(--rail-w) minmax(0, 1fr);
		}
	}

	/* Mobile: no sidebar, fixed bottom tab bar */
	@media (max-width: 767px) {
		.shell {
			grid-template-columns: minmax(0, 1fr);
		}

		.shell :global(.app-sidebar) {
			display: none;
		}
	}

	.shell.zen {
		grid-template-columns: minmax(0, 1fr);
	}

	.tabbar-fixed {
		position: fixed;
		inset: auto 0 0 0;
		z-index: 50;
	}

	@media (min-width: 768px) {
		.tabbar-fixed {
			display: none;
		}
	}
</style>
