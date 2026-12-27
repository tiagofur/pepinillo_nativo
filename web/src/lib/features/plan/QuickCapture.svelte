<script lang="ts">
	/**
	 * Command palette (⌘K / Ctrl+K): capture a task, jump to a page, run a
	 * command or open a task on Focus. Keyboard first, mounted in the shell.
	 */
	import { onMount, tick } from 'svelte';
	import { goto } from '$app/navigation';
	import { app } from '$lib/stores/app.svelte';
	import { focus } from '$lib/stores/focus.svelte';
	import { plan } from '$lib/stores/plan.svelte';
	import { shell } from '$lib/stores/shell.svelte';
	import { toast } from '$lib/stores/toast.svelte';
	import { t } from '$lib/i18n/i18n.svelte';
	import { shortcutLabel, type CommandId } from '$lib/domain/shortcuts/shortcuts';
	import { PALETTE_EVENT, runCommand } from '$lib/features/shell/commands';
	import { isApplePlatform } from '$lib/system/platform';
	import { pushLayer, takesEscape } from '$lib/design/layers';
	import Icon from '$lib/design/Icon.svelte';
	import { captureTask } from './capture';

	interface Result {
		id: string;
		label: string;
		icon: string;
		hint?: string;
		run: () => void | Promise<void>;
	}

	const MAX_TASKS = 5;
	const apple = isApplePlatform();

	let open = $state(false);
	let value = $state('');
	let activeIndex = $state(0);
	let inputEl = $state<HTMLInputElement | null>(null);
	let listEl = $state<HTMLDivElement | null>(null);
	/** Where the focus was, to give it back on close. */
	let opener: HTMLElement | null = null;

	function command(id: CommandId, label: string, icon: string): Result {
		return { id, label, icon, hint: shortcutLabel(id, apple), run: () => runCommand(id) };
	}

	function toggleAppearance(): void {
		const root = document.documentElement;
		const dark =
			root.dataset.appearance === 'dark' ||
			(!root.dataset.appearance && matchMedia('(prefers-color-scheme: dark)').matches);
		app.setAppearance(dark ? 'light' : 'dark');
	}

	let live = $derived(!focus.idle || focus.waiting);
	let commands = $derived<Result[]>([
		{
			...command(
				'toggle',
				t(focus.running ? 'focus.pause' : focus.paused ? 'focus.resume' : 'palette.startFocus'),
				focus.running ? 'pause' : 'play'
			)
		},
		...(live ? [command('end', t('shortcut.end'), 'stop')] : []),
		command('nav.focus', t('nav.focus'), 'timer'),
		command('nav.plan', t('nav.plan'), 'plan'),
		command('nav.dashboard', t('nav.dashboard'), 'dashboard'),
		command('nav.statistics', t('statistics.title'), 'statistics'),
		command('nav.calendar', t('calendar.title'), 'calendar'),
		command('zen', t('zen.title'), 'expand'),
		...(shell.miniSupported
			? [{ id: 'mini', label: t('mini.open'), icon: 'pip', run: () => shell.toggleMini() }]
			: []),
		{ id: 'theme', label: t('palette.toggleTheme'), icon: 'sun', run: toggleAppearance },
		{ id: 'settings', label: t('account.settings'), icon: 'gear', run: () => goto('/settings') },
		{ id: 'account', label: t('nav.account'), icon: 'person-circle', run: () => goto('/account') },
		command('nav.help', t('help.title'), 'question')
	]);

	/** Accents don't matter when searching: «estadisticas» finds «Estadísticas». */
	const plain = (text: string) =>
		text
			.normalize('NFD')
			.replace(/\p{M}/gu, '')
			.toLowerCase();

	let text = $derived(value.trim());
	let results = $derived.by((): Result[] => {
		if (!text) return commands;
		const q = plain(text);
		const tasks = plan.tasks
			.filter((x) => x.status === 'active' && plain(x.title).includes(q))
			.slice(0, MAX_TASKS)
			.map((task) => ({
				id: `task-${task.id}`,
				label: task.title,
				icon: 'timer',
				hint: t('plan.focusTask'),
				run: () => {
					focus.setActiveTask(task);
					return goto('/focus');
				}
			}));
		return [
			{ id: 'capture', label: `${t('palette.addTask')}: ${text}`, icon: 'plus', run: capture },
			...tasks,
			...commands.filter((c) => plain(c.label).includes(q))
		];
	});

	$effect(() => {
		void text;
		activeIndex = 0;
	});

	async function capture(): Promise<void> {
		const created = await captureTask(text);
		if (!created) {
			open = true; // blocked by the free cap: keep the text
			void tick().then(() => inputEl?.focus());
			return;
		}
		if (!created.dated) toast.show(t('quickCapture.captured', { title: created.task.title }));
		plan.capNotice = false;
	}

	function show(): void {
		opener = document.activeElement as HTMLElement | null;
		value = '';
		plan.capNotice = false;
		open = true;
		void plan.init();
		void tick().then(() => inputEl?.focus());
	}

	function close(): void {
		open = false;
		opener?.focus();
	}

	async function run(result: Result | undefined): Promise<void> {
		if (!result) return;
		close();
		await result.run();
	}

	const layer = Symbol('palette');
	$effect(() => (open ? pushLayer(layer) : undefined));

	function onKeydown(e: KeyboardEvent): void {
		if (!open) return;
		if (takesEscape(layer, e)) {
			e.preventDefault();
			close();
		} else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
			e.preventDefault();
			const step = e.key === 'ArrowDown' ? 1 : -1;
			activeIndex = (activeIndex + step + results.length) % results.length;
			void tick().then(() =>
				listEl?.querySelector('.is-active')?.scrollIntoView({ block: 'nearest' })
			);
		} else if (e.key === 'Enter' && !e.metaKey && !e.ctrlKey && !e.isComposing) {
			e.preventDefault();
			void run(results[activeIndex]);
		}
	}

	onMount(() => {
		const toggle = () => (open ? close() : show());
		window.addEventListener(PALETTE_EVENT, toggle);
		// Capture phase: Escape closes the palette before zen hears it.
		window.addEventListener('keydown', onKeydown, true);
		return () => {
			window.removeEventListener(PALETTE_EVENT, toggle);
			window.removeEventListener('keydown', onKeydown, true);
		};
	});
</script>

{#if open}
	<!-- svelte-ignore a11y_click_events_have_key_events -->
	<!-- svelte-ignore a11y_no_static_element_interactions -->
	<div class="qc-backdrop" onclick={close}>
		<!-- Spotlight-style bar (Mac Quick Capture: material r16, top 22%) -->
		<div
			class="qc"
			role="dialog"
			aria-modal="true"
			aria-label={t('quickCapture.title')}
			tabindex="-1"
			onclick={(e) => e.stopPropagation()}
		>
			<span class="qc-icon" aria-hidden="true"><Icon name="plus" size={18} /></span>
			<input
				bind:this={inputEl}
				bind:value
				class="qc-input"
				role="combobox"
				aria-expanded="true"
				aria-controls="palette-results"
				aria-activedescendant={results[activeIndex] && `palette-${results[activeIndex].id}`}
				autocomplete="off"
				placeholder={t('palette.placeholder')}
				aria-label={t('palette.placeholder')}
			/>
			<kbd class="esc">esc</kbd>
		</div>
		<div
			id="palette-results"
			class="results"
			role="listbox"
			aria-label={t('quickCapture.title')}
			bind:this={listEl}
		>
			{#each results as result, i (result.id)}
				<button
					id="palette-{result.id}"
					role="option"
					aria-selected={i === activeIndex}
					tabindex="-1"
					class="result pressable"
					class:is-active={i === activeIndex}
					onclick={(e) => {
						e.stopPropagation();
						void run(result);
					}}
					onpointermove={() => (activeIndex = i)}
				>
					<Icon name={result.icon} size={16} style="flex: none; color: var(--brand)" />
					<span class="r-label">{result.label}</span>
					{#if result.hint}<kbd class="r-hint">{result.hint}</kbd>{/if}
				</button>
			{/each}
		</div>
		{#if app.tier === 'free'}
			<p class="qc-cap" class:is-blocked={plan.capNotice} aria-live="polite">
				{t('plan.capCounter', { n: plan.activeCount })}{#if plan.capNotice}. {t('plan.capInline')}{/if}
			</p>
		{/if}
	</div>
{/if}

<style>
	.qc-backdrop {
		position: fixed;
		inset: 0;
		z-index: 75;
		background: rgba(0, 0, 0, 0.35);
		display: flex;
		flex-direction: column;
		align-items: center;
		padding-top: min(22vh, 200px); /* Mac Quick Capture: 22% from top */
		gap: var(--space-3);
	}

	.qc {
		width: min(520px, calc(100vw - var(--space-8)));
		display: flex;
		align-items: center;
		gap: var(--space-3);
		padding: var(--space-3) var(--space-4);
		background: var(--popover-bg);
		backdrop-filter: blur(20px) saturate(1.4);
		-webkit-backdrop-filter: blur(20px) saturate(1.4);
		border: 1px solid var(--hairline);
		border-radius: 16px; /* Mac Quick Capture panel radius */
		box-shadow: var(--shadow-3);
		animation: rise-in var(--dur-base) var(--ease-out-quint) both;
	}

	.qc-icon {
		display: inline-flex;
		color: var(--brand);
	}

	.qc-input {
		flex: 1;
		border: none;
		background: transparent;
		min-height: 44px;
		font-size: var(--text-md);
	}

	.qc-input:focus {
		outline: none;
		box-shadow: none;
	}

	.esc {
		font-size: var(--text-2xs); /* 11px floor */
		color: var(--faint);
		border: 1px solid var(--border);
		border-radius: 6px;
		padding: 2px 6px;
	}

	.results {
		width: min(520px, calc(100vw - var(--space-8)));
		max-height: 320px;
		overflow-y: auto;
		padding: var(--space-2);
		background: var(--popover-bg);
		backdrop-filter: blur(20px) saturate(1.4);
		-webkit-backdrop-filter: blur(20px) saturate(1.4);
		border: 1px solid var(--hairline);
		border-radius: 16px;
		box-shadow: var(--shadow-3);
		animation: rise-in var(--dur-base) var(--ease-out-quint) both;
	}

	.result {
		width: 100%;
		display: flex;
		align-items: center;
		gap: var(--space-3);
		min-height: max(32px, var(--touch-target));
		padding: 0 var(--space-3);
		border: none;
		background: none;
		border-radius: var(--radius-md);
		cursor: pointer;
		text-align: start;
		color: var(--ink-secondary);
		font-size: var(--text-sm);
	}

	.result.is-active {
		background: var(--brand-soft);
		color: var(--ink);
	}

	.r-label {
		flex: 1;
		min-width: 0;
		overflow: hidden;
		text-overflow: ellipsis;
		white-space: nowrap;
	}

	.r-hint {
		font-size: var(--text-2xs); /* 11px floor */
		color: var(--faint);
		border: 1px solid var(--border);
		border-radius: 6px;
		padding: 1px 6px;
		flex: none;
	}

	.qc-cap {
		color: #ffd7d2;
		font-size: var(--text-sm);
		font-weight: 600;
		background: rgba(0, 0, 0, 0.45);
		border-radius: var(--radius-pill);
		padding: var(--space-2) var(--space-4);
	}

	.qc-cap.is-blocked {
		color: var(--mode-pomodoro);
		font-weight: 600;
	}
</style>
