/** Name, icon and color of each focus mode, the same on every surface. */
import type { FocusMode } from '$lib/domain/entities/types';
import type { MessageKey } from '$lib/i18n/messages';

export const MODES: readonly FocusMode[] = ['pomodoro', 'flowtime', 'timeblock', 'stopwatch'];

export const MODE_KEY: Record<FocusMode, MessageKey> = {
	pomodoro: 'focus.mode.pomodoro',
	flowtime: 'focus.mode.flowtime',
	timeblock: 'focus.mode.timeblock',
	stopwatch: 'focus.mode.stopwatch'
};

export const MODE_ICON: Record<FocusMode, string> = {
	pomodoro: 'timer',
	flowtime: 'wind',
	timeblock: 'columns',
	stopwatch: 'stopwatch'
};

export const MODE_COLOR: Record<FocusMode, string> = {
	pomodoro: 'var(--mode-pomodoro)',
	flowtime: 'var(--mode-flowtime)',
	timeblock: 'var(--mode-timeblock)',
	stopwatch: 'var(--mode-stopwatch)'
};
