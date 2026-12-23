/**
 * Permission to send focus data to the cloud AI (#618). Stored per account in
 * this browser, so another account is asked again.
 */
export type AiConsent = 'undecided' | 'granted' | 'declined';

function key(userId: string): string {
	return `pepinillo.aiConsent.${userId}`;
}

export function readAiConsent(userId: string): AiConsent {
	try {
		const raw = localStorage.getItem(key(userId));
		if (raw === 'granted' || raw === 'declined') return raw;
	} catch {
		/* storage blocked: ask again */
	}
	return 'undecided';
}

export function writeAiConsent(userId: string, granted: boolean): void {
	try {
		localStorage.setItem(key(userId), granted ? 'granted' : 'declined');
	} catch {
		/* storage blocked: the answer lasts until the page reloads */
	}
}
