/** Durations and dates in the user's language (Mac Duration.UnitsFormatStyle). */
import type { LocaleCode } from '$lib/domain/entities/types';

/** "4 h 54 min", "12 min", "18 s". */
export function formatDuration(seconds: number): string {
	const total = Math.max(0, Math.round(seconds));
	if (total > 0 && total < 60) return `${total} s`;
	const minutes = Math.round(total / 60);
	const h = Math.floor(minutes / 60);
	const m = minutes % 60;
	if (h === 0) return `${m} min`;
	return m === 0 ? `${h} h` : `${h} h ${m} min`;
}

/** Noon keeps a day key on its own day in every time zone. */
export function dayFromKey(key: string): Date {
	return new Date(`${key}T12:00:00`);
}

export function formatDay(
	date: Date,
	locale: LocaleCode,
	options: Intl.DateTimeFormatOptions
): string {
	const text = new Intl.DateTimeFormat(locale, options).format(date);
	return text.charAt(0).toUpperCase() + text.slice(1);
}

export function formatTime(iso: string, locale: LocaleCode): string {
	return new Date(iso).toLocaleTimeString(locale, { hour: 'numeric', minute: '2-digit' });
}
