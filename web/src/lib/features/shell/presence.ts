/**
 * What the browser shows about a session while the tab is in the background:
 * a favicon that fills like the ring, and the badge of the installed app.
 */
const STEPS = 24;
let shown = '';

function ringSvg(color: string, fraction: number, paused: boolean): string {
	const length = 2 * Math.PI * 12;
	const center = paused
		? `<path d="M12.5 11.5v9M19.5 11.5v9" stroke="${color}" stroke-width="3.5" stroke-linecap="round"/>`
		: `<circle cx="16" cy="16" r="5" fill="${color}"/>`;
	return (
		`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32" fill="none">` +
		`<circle cx="16" cy="16" r="12" stroke="${color}" stroke-opacity=".3" stroke-width="5"/>` +
		`<circle cx="16" cy="16" r="12" stroke="${color}" stroke-width="5" transform="rotate(-90 16 16)" ` +
		`stroke-dasharray="${(length * fraction).toFixed(1)} ${length.toFixed(1)}"/>${center}</svg>`
	);
}

export function showPresence(
	session: { color: string; fraction: number; paused: boolean } | null
): void {
	const link = document.querySelector<HTMLLinkElement>('link[rel="icon"]');
	if (!link) return;
	const step = session ? Math.round(session.fraction * STEPS) / STEPS : 0;
	const key = session ? `${session.color}|${step}|${session.paused}` : '';
	if (key === shown) return;
	const wasActive = shown !== '';
	shown = key;
	link.href = session
		? `data:image/svg+xml,${encodeURIComponent(ringSvg(session.color, step, session.paused))}`
		: '/favicon.svg';
	if (wasActive === (session !== null)) return;
	const nav = navigator as { setAppBadge?(): Promise<void>; clearAppBadge?(): Promise<void> };
	const update = session ? nav.setAppBadge?.() : nav.clearAppBadge?.();
	void update?.catch(() => undefined);
}
