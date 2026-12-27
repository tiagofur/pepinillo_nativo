/** Bars for the focus charts: one per day, or one per week over a year. */
import type { DailyStat } from './daily';

export interface ChartBar {
	/** First day of the bar (YYYY-MM-DD). */
	date: string;
	/** Last day of the bar; same as `date` for a single day. */
	end: string;
	seconds: number;
	sessions: number;
}

export function dayBars(days: DailyStat[]): ChartBar[] {
	return days.map((d) => ({
		date: d.date,
		end: d.date,
		seconds: d.totalFocusSeconds,
		sessions: d.sessionsCompleted
	}));
}

/** Seven-day buckets that end on the last day, so the current week is whole. */
export function weekBars(days: DailyStat[]): ChartBar[] {
	const bars: ChartBar[] = [];
	for (let end = days.length; end > 0; end -= 7) {
		const week = days.slice(Math.max(0, end - 7), end);
		bars.unshift({
			date: week[0].date,
			end: week[week.length - 1].date,
			seconds: week.reduce((sum, d) => sum + d.totalFocusSeconds, 0),
			sessions: week.reduce((sum, d) => sum + d.sessionsCompleted, 0)
		});
	}
	return bars;
}

const STEPS = [5, 10, 15, 30, 60, 120, 180, 240, 300, 600, 1200, 1800, 2400, 3000, 6000];

/** Round axis in minutes: at most four steps above zero. */
export function axisTicks(maxSeconds: number): number[] {
	const max = Math.max(10, maxSeconds / 60);
	const step = STEPS.find((s) => max / s <= 4) ?? Math.ceil(max / 4 / 1000) * 1000;
	const count = Math.max(2, Math.ceil(max / step));
	return Array.from({ length: count + 1 }, (_, i) => i * step);
}
