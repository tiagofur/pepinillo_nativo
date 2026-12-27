/**
 * What surrounds a running session on the device: soundscape, end-of-phase
 * sound, screen wake lock and system notifications. No session state here.
 */
import { browser } from '$app/environment';
import {
	haptic,
	playCompletionSound,
	startSoundscape,
	type SoundscapeHandle
} from '$lib/domain/audio/sounds';
import { t } from '$lib/i18n/i18n.svelte';
import { app } from '$lib/stores/app.svelte';

interface WakeLockSentinelLike {
	release(): Promise<void>;
}

export class FocusAmbient {
	private soundscape: SoundscapeHandle | null = null;
	private wakeLock: WakeLockSentinelLike | null = null;
	private wanted = false;

	/** Call when the clock starts or resumes. */
	enter(): void {
		this.wanted = true;
		this.playSoundscape();
		void this.acquireWakeLock();
	}

	/** Call when the clock pauses or stops. */
	leave(): void {
		this.wanted = false;
		this.stopSoundscape();
		void this.releaseWakeLock();
	}

	/** Browsers drop the wake lock whenever the tab is hidden: ask again. */
	onVisible(): void {
		if (this.wanted) void this.acquireWakeLock();
	}

	soundscapeChanged(): void {
		if (this.wanted) this.playSoundscape();
	}

	phaseEnded(): void {
		if (app.prefs.soundEnabled) {
			playCompletionSound(app.prefs.completionSound, 1);
			if (app.prefs.hapticsEnabled) haptic('success');
		}
		this.notify('phase');
	}

	notify(kind: 'phase' | 'midpoint'): void {
		if (!browser || !app.prefs.notificationsEnabled || !('Notification' in window)) return;
		if (Notification.permission !== 'granted') return;
		const body = t(kind === 'midpoint' ? 'notify.midpoint' : 'notify.phaseDone');
		try {
			new Notification('Pepinillo', { body, tag: 'pepinillo-focus' });
		} catch {
			/* notification failures are non-fatal */
		}
	}

	private playSoundscape(): void {
		this.stopSoundscape();
		const name = app.prefs.soundscape;
		if (name !== 'none') this.soundscape = startSoundscape(name, app.prefs.soundscapeVolume);
	}

	private stopSoundscape(): void {
		this.soundscape?.stop();
		this.soundscape = null;
	}

	private async acquireWakeLock(): Promise<void> {
		if (!browser || !app.prefs.keepScreenOn) return;
		await this.releaseWakeLock();
		try {
			const api = (
				navigator as { wakeLock?: { request(type: 'screen'): Promise<WakeLockSentinelLike> } }
			).wakeLock;
			const lock = (await api?.request('screen')) ?? null;
			if (this.wanted) this.wakeLock = lock;
			else await lock?.release();
		} catch {
			/* wake lock is best-effort */
		}
	}

	private async releaseWakeLock(): Promise<void> {
		const lock = this.wakeLock;
		this.wakeLock = null;
		try {
			await lock?.release();
		} catch {
			/* already released */
		}
	}
}
