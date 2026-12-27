import { describe, expect, it } from 'vitest';
import {
	comboLabel,
	matchShortcut,
	SHORTCUTS,
	shortcutLabel,
	type KeyLike
} from '$lib/domain/shortcuts/shortcuts';

function key(code: string, mods: Partial<KeyLike> = {}): KeyLike {
	return { code, metaKey: false, ctrlKey: false, altKey: false, shiftKey: false, ...mods };
}

describe('keyboard shortcuts', () => {
	it('matches the Mac menu combinations with ⌘ or Ctrl', () => {
		expect(matchShortcut(key('Enter', { metaKey: true }), false, true)).toBe('toggle');
		expect(matchShortcut(key('Enter', { ctrlKey: true }), false, false)).toBe('toggle');
		expect(matchShortcut(key('Digit4', { metaKey: true }), false, true)).toBe('nav.statistics');
		expect(matchShortcut(key('Digit4', { metaKey: true, altKey: true }), false, true)).toBe(
			'mode.stopwatch'
		);
	});

	it('keeps ⌃⌥ apart from ⌘⌥', () => {
		expect(matchShortcut(key('KeyX', { ctrlKey: true, altKey: true }), false, true)).toBe('end');
		expect(matchShortcut(key('KeyX', { metaKey: true, altKey: true }), false, true)).toBeNull();
	});

	it('ignores plain keys and combinations it does not own', () => {
		expect(matchShortcut(key('Enter'), false, true)).toBeNull();
		expect(matchShortcut(key('KeyN', { metaKey: true, shiftKey: true }), false, true)).toBeNull();
	});

	it('leaves AltGr characters and caret moves alone while typing', () => {
		expect(matchShortcut(key('Digit2', { ctrlKey: true, altKey: true }), true, false)).toBeNull();
		expect(matchShortcut(key('ArrowRight', { metaKey: true }), true, true)).toBeNull();
		expect(matchShortcut(key('KeyK', { metaKey: true }), true, true)).toBe('palette');
	});

	it('leaves the text keys of a Mac alone', () => {
		expect(matchShortcut(key('KeyK', { ctrlKey: true }), true, true)).toBeNull();
		expect(matchShortcut(key('KeyF', { ctrlKey: true }), true, true)).toBeNull();
		expect(matchShortcut(key('KeyK', { ctrlKey: true }), true, false)).toBe('palette');
	});

	it('never binds one combination twice', () => {
		const labels = SHORTCUTS.flatMap((s) => s.combos.map((c) => comboLabel(c, true)));
		expect(new Set(labels).size).toBe(labels.length);
	});

	it('writes labels for each keyboard', () => {
		expect(shortcutLabel('nav.help', true)).toBe('⌘?');
		expect(shortcutLabel('mode.pomodoro', true)).toBe('⌥⌘1');
		expect(shortcutLabel('mode.pomodoro', false)).toBe('Ctrl+Alt+1');
	});
});
