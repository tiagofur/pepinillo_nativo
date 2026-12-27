/**
 * One browser tab owns the live focus session. The Web Lock disappears with
 * the tab, so a second tab can tell a running session from an abandoned one.
 */
const NAME = 'pepinillo-live-session';

export class TabLock {
	private release: (() => void) | null = null;

	/** Take or give back the lock; cheap to call on every tick. */
	hold(live: boolean): void {
		if (live === (this.release !== null) || !globalThis.navigator?.locks) return;
		if (!live) {
			this.release?.();
			this.release = null;
			return;
		}
		const done = new Promise<void>((resolve) => (this.release = resolve));
		// Queued on purpose: if another tab holds it, this one takes over later.
		void navigator.locks.request(NAME, () => done).catch(() => undefined);
	}

	/** Another tab is running a session right now. */
	async heldElsewhere(): Promise<boolean> {
		if (this.release || !globalThis.navigator?.locks) return false;
		try {
			const { held } = await navigator.locks.query();
			return held?.some((lock) => lock.name === NAME) ?? false;
		} catch {
			return false; // storage blocked: behave as a single tab
		}
	}
}
