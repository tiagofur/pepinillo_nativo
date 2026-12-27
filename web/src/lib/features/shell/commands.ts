/** Runs a command from the keyboard, the palette or a launch link. */
import { goto } from '$app/navigation';
import { page } from '$app/state';
import type { FocusMode } from '$lib/domain/entities/types';
import { canUseMode } from '$lib/domain/gates/freeLimits';
import type { CommandId } from '$lib/domain/shortcuts/shortcuts';
import { app } from '$lib/stores/app.svelte';
import { focus } from '$lib/stores/focus.svelte';
import { shell } from '$lib/stores/shell.svelte';

export type PlanCommand =
	| 'pepinillo:plan-search'
	| 'pepinillo:plan-new-task'
	| 'pepinillo:plan-inspector';

type PlanWindow = Window & { pepinilloPlanCommand?: PlanCommand };

export const PALETTE_EVENT = 'pepinillo:palette';

/** The palette is mounted in the shell and listens for this event. */
export function openPalette(): void {
	window.dispatchEvent(new CustomEvent(PALETTE_EVENT));
}

/**
 * Raise a Plan command, navigating there first if needed. Across routes the
 * command is parked on window: Plan takes it on mount, and the event below
 * only fires if it was not taken, so it never runs twice.
 */
async function planCommand(command: PlanCommand): Promise<void> {
	const w = window as PlanWindow;
	if (!page.url.pathname.startsWith('/plan')) {
		w.pepinilloPlanCommand = command;
		await goto('/plan');
		if (w.pepinilloPlanCommand !== command) return;
		delete w.pepinilloPlanCommand;
	}
	window.dispatchEvent(new CustomEvent(command));
}

/** Locked modes open the upgrade page, like the Mac paywall. */
export function pickMode(mode: FocusMode): void {
	if (!canUseMode(mode, app.tier)) {
		void goto('/upgrade');
		return;
	}
	focus.selectMode(mode);
}

export async function runCommand(id: CommandId): Promise<void> {
	switch (id) {
		case 'toggle':
			return focus.toggle();
		case 'next':
			return focus.nextPhase();
		case 'end':
			return focus.end();
		case 'zen':
			if (shell.zen) return shell.exitZen();
			shell.enterZen();
			return goto('/focus');
		case 'mode.pomodoro':
		case 'mode.flowtime':
		case 'mode.timeblock':
		case 'mode.stopwatch':
			await goto('/focus');
			return pickMode(id.slice('mode.'.length) as FocusMode);
		case 'nav.focus':
		case 'nav.plan':
		case 'nav.dashboard':
		case 'nav.statistics':
		case 'nav.calendar':
		case 'nav.help':
			return goto(`/${id.slice('nav.'.length)}`);
		case 'plan.search':
			return planCommand('pepinillo:plan-search');
		case 'plan.new':
			return planCommand('pepinillo:plan-new-task');
		case 'plan.inspector':
			return planCommand('pepinillo:plan-inspector');
		case 'palette':
			return openPalette();
	}
}
