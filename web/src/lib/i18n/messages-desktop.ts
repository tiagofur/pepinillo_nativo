/**
 * Strings of the desktop-parity surfaces (statistics, calendar, help, zen,
 * mini timer, notifications). Kept apart so messages.ts stops growing.
 */
const en = {
	'notify.midpoint': 'Halfway through your block. How is it going?',
	'notify.phaseDone': 'Phase complete',
	'notify.dailyReminder': 'Time to focus',
	'title.break': 'Break',
	'title.focus': 'Focus',
	'plan.completedToast': 'Completed: {title}'
};

export type DesktopMessageKey = keyof typeof en;
type DesktopDict = Record<DesktopMessageKey, string>;

const es: DesktopDict = {
	'notify.midpoint': 'Vas a la mitad del bloque. ¿Cómo va?',
	'notify.phaseDone': 'Fase completada',
	'notify.dailyReminder': 'Es hora de enfocarte',
	'title.break': 'Descanso',
	'title.focus': 'Enfoque',
	'plan.completedToast': 'Completada: {title}'
};

const pt: DesktopDict = {
	'notify.midpoint': 'Metade do bloco. Como está indo?',
	'notify.phaseDone': 'Fase concluída',
	'notify.dailyReminder': 'Hora de focar',
	'title.break': 'Pausa',
	'title.focus': 'Foco',
	'plan.completedToast': 'Concluída: {title}'
};

export const desktopCatalogs = { en, es, pt } satisfies Record<string, DesktopDict>;
