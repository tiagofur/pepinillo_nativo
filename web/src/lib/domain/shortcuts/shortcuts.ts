/**
 * Keyboard shortcuts — one table for the key handler and the Help page.
 * Mirrors MacCommands.swift plus the Mac global hot keys (⌃⌥…), which here
 * work while the tab is focused. `mod` is ⌘ on Apple keyboards, Ctrl elsewhere.
 */
import type { MessageKey } from '$lib/i18n/messages';

export type CommandId =
	| 'toggle'
	| 'next'
	| 'end'
	| 'zen'
	| 'mode.pomodoro'
	| 'mode.flowtime'
	| 'mode.timeblock'
	| 'mode.stopwatch'
	| 'nav.focus'
	| 'nav.plan'
	| 'nav.dashboard'
	| 'nav.statistics'
	| 'nav.calendar'
	| 'nav.help'
	| 'plan.search'
	| 'plan.new'
	| 'plan.inspector'
	| 'palette';

interface Combo {
	/** Physical key (KeyboardEvent.code): Alt changes `key` on Apple keyboards. */
	code: string;
	mod?: boolean;
	ctrl?: boolean;
	alt?: boolean;
	shift?: boolean;
	/** Also fires while the user types in a field. */
	typing?: boolean;
}

export interface Shortcut {
	id: CommandId;
	key: MessageKey;
	group: 'focus' | 'plan' | 'nav';
	combos: Combo[];
}

export const SHORTCUTS: readonly Shortcut[] = [
	{
		id: 'toggle',
		key: 'shortcut.toggle',
		group: 'focus',
		combos: [
			{ code: 'Enter', mod: true },
			{ code: 'Space', ctrl: true, alt: true }
		]
	},
	{
		id: 'next',
		key: 'shortcut.next',
		group: 'focus',
		combos: [
			{ code: 'ArrowRight', mod: true },
			{ code: 'ArrowRight', ctrl: true, alt: true }
		]
	},
	{
		id: 'end',
		key: 'shortcut.end',
		group: 'focus',
		combos: [
			{ code: 'Period', mod: true },
			{ code: 'KeyX', ctrl: true, alt: true }
		]
	},
	{
		id: 'zen',
		key: 'zen.title',
		group: 'focus',
		combos: [{ code: 'KeyZ', ctrl: true, alt: true }]
	},
	{
		id: 'mode.pomodoro',
		key: 'focus.mode.pomodoro',
		group: 'focus',
		combos: [{ code: 'Digit1', mod: true, alt: true }]
	},
	{
		id: 'mode.flowtime',
		key: 'focus.mode.flowtime',
		group: 'focus',
		combos: [{ code: 'Digit2', mod: true, alt: true }]
	},
	{
		id: 'mode.timeblock',
		key: 'focus.mode.timeblock',
		group: 'focus',
		combos: [{ code: 'Digit3', mod: true, alt: true }]
	},
	{
		id: 'mode.stopwatch',
		key: 'focus.mode.stopwatch',
		group: 'focus',
		combos: [{ code: 'Digit4', mod: true, alt: true }]
	},
	{
		id: 'palette',
		key: 'quickCapture.title',
		group: 'plan',
		combos: [
			{ code: 'KeyK', mod: true, typing: true },
			{ code: 'KeyT', ctrl: true, alt: true }
		]
	},
	{ id: 'plan.new', key: 'plan.newTask', group: 'plan', combos: [{ code: 'KeyN', mod: true }] },
	{
		id: 'plan.search',
		key: 'plan.search',
		group: 'plan',
		combos: [{ code: 'KeyF', mod: true, typing: true }]
	},
	{
		id: 'plan.inspector',
		key: 'plan.inspector',
		group: 'plan',
		combos: [{ code: 'KeyI', mod: true, alt: true }]
	},
	{ id: 'nav.focus', key: 'nav.focus', group: 'nav', combos: [{ code: 'Digit1', mod: true }] },
	{ id: 'nav.plan', key: 'nav.plan', group: 'nav', combos: [{ code: 'Digit2', mod: true }] },
	{
		id: 'nav.dashboard',
		key: 'nav.dashboard',
		group: 'nav',
		combos: [{ code: 'Digit3', mod: true }]
	},
	{
		id: 'nav.statistics',
		key: 'statistics.title',
		group: 'nav',
		combos: [{ code: 'Digit4', mod: true }]
	},
	{
		id: 'nav.calendar',
		key: 'calendar.title',
		group: 'nav',
		combos: [{ code: 'Digit5', mod: true }]
	},
	{
		id: 'nav.help',
		key: 'help.title',
		group: 'nav',
		combos: [{ code: 'Slash', mod: true, shift: true }]
	}
];

export type KeyLike = Pick<
	KeyboardEvent,
	'code' | 'metaKey' | 'ctrlKey' | 'altKey' | 'shiftKey'
>;

function matches(c: Combo, e: KeyLike, apple: boolean): boolean {
	if (c.code !== e.code) return false;
	if (!!c.alt !== e.altKey || !!c.shift !== e.shiftKey) return false;
	if (c.ctrl) return e.ctrlKey && !e.metaKey;
	// Ctrl+K, Ctrl+F… edit text on a Mac: there only ⌘ is the command key.
	const [command, other] = apple ? [e.metaKey, e.ctrlKey] : [e.ctrlKey, e.metaKey];
	return !!c.mod === command && !other;
}

/** `editing`: the focus is in a text field. There, Ctrl+Alt is AltGr on many
 * keyboards and ⌘→ moves the caret, so only the `typing` combos fire. */
export function matchShortcut(e: KeyLike, editing: boolean, apple: boolean): CommandId | null {
	for (const s of SHORTCUTS) {
		if (s.combos.some((c) => (!editing || c.typing) && matches(c, e, apple))) return s.id;
	}
	return null;
}

const KEY_LABELS: Record<string, string> = {
	Enter: '↩',
	ArrowRight: '→',
	Period: '.',
	Slash: '?'
};

export function comboLabel(c: Combo, apple: boolean): string {
	const key = KEY_LABELS[c.code] ?? c.code.replace(/^(Key|Digit)/, '');
	const shift = c.shift && c.code !== 'Slash';
	if (apple) {
		return `${c.ctrl ? '⌃' : ''}${c.alt ? '⌥' : ''}${shift ? '⇧' : ''}${c.mod ? '⌘' : ''}${key}`;
	}
	const parts = [c.ctrl || c.mod ? 'Ctrl' : '', c.alt ? 'Alt' : '', shift ? 'Shift' : '', key];
	return parts.filter(Boolean).join('+');
}

export function shortcutLabel(id: CommandId, apple: boolean): string {
	const combo = SHORTCUTS.find((s) => s.id === id)?.combos[0];
	return combo ? comboLabel(combo, apple) : '';
}
