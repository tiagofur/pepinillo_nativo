/**
 * AppStore — preferences (locale, appearance, theme) and the entitlement tier.
 * The focus session lives in focus.svelte.ts.
 */
import { browser } from '$app/environment';
import {
	DEFAULT_PREFERENCES,
	type Preferences,
	type SoundscapeName,
	type ThemePreference
} from '$lib/domain/entities/types';
import type { EntitlementTier } from '$lib/domain/gates/freeLimits';
import {
	getDeviceId,
	getPreferences,
	openDb,
	isFirstRun,
	savePreferences
} from '$lib/data/local/idb';
import { readStoredLocale, setLocale } from '$lib/i18n/i18n.svelte';
import { detectLocale } from '$lib/i18n/messages';

export type ThemeName = 'classic' | 'forest' | 'ocean' | 'sunset';
export const PREMIUM_THEMES: readonly ThemeName[] = ['forest', 'ocean', 'sunset'];

const APPEARANCE_KEY = 'pepinillo.appearance';
const THEME_KEY = 'pepinillo.theme';

class AppStore {
	ready = $state(false);
	prefs = $state<Preferences>({ ...DEFAULT_PREFERENCES, locale: 'es' });
	theme = $state<ThemeName>('classic');
	tier = $state<EntitlementTier>('free');
	deviceId = $state<string | null>(null);
	/** navigator.storage.persist() outcome — surfaced on /account (S2 #942). */
	storagePersisted = $state<boolean | null>(null);

	async init(): Promise<void> {
		if (!browser || this.ready) return;
		await openDb();
		const [stored, deviceId, firstRun] = await Promise.all([
			getPreferences(),
			getDeviceId(),
			isFirstRun()
		]);
		// Nothing chosen yet: follow the browser, not the English fallback.
		if (firstRun) stored.locale = readStoredLocale() ?? detectLocale(navigator.language);
		this.prefs = stored;
		this.deviceId = deviceId;
		this.restoreThemeName();
		this.applyAppearance(stored.theme);
		setLocale(stored.locale);
		// Durability: opt out of best-effort eviction (Safari/under-pressure
		// purges). persist() is idempotent — cheap to call on every init.
		try {
			if (navigator.storage?.persist) {
				this.storagePersisted = await navigator.storage.persist();
			}
		} catch {
			this.storagePersisted = null; // API unavailable — silent fallback
		}
		this.ready = true;
	}

	// ---- Preferences ----

	setLocaleOf(locale: Preferences['locale']): void {
		this.prefs = { ...this.prefs, locale };
		setLocale(locale);
		void savePreferences($state.snapshot(this.prefs));
	}

	setAppearance(appearance: ThemePreference): void {
		this.prefs = { ...this.prefs, theme: appearance };
		this.applyAppearance(appearance);
		void savePreferences($state.snapshot(this.prefs));
	}

	setTheme(theme: ThemeName): void {
		if (theme !== 'classic' && !this.canUseTheme(theme)) return;
		this.theme = theme;
		if (browser) {
			document.documentElement.setAttribute('data-theme', theme);
			try {
				localStorage.setItem(THEME_KEY, theme);
			} catch {
				/* ignore */
			}
		}
	}

	/** Generic preference patch — persists to IndexedDB (snapshot: $state proxies are not cloneable). */
	updatePrefs(patch: Partial<Preferences>): void {
		this.prefs = { ...this.prefs, ...patch };
		void savePreferences($state.snapshot(this.prefs));
	}

	setSoundscape(name: SoundscapeName): void {
		this.updatePrefs({ soundscape: name });
	}

	/** Tier comes from the server session (W5 auth); runtime-only. */
	setTier(tier: EntitlementTier): void {
		this.tier = tier;
	}

	setSoundscapeVolume(volume: number): void {
		this.updatePrefs({ soundscapeVolume: Math.min(1, Math.max(0, volume)) });
	}

	canUseTheme(theme: ThemeName): boolean {
		if (theme === 'classic') return true;
		// Premium themes unlock with Pepinillo+ (tier wiring lands in W5).
		return this.tier !== 'free';
	}

	private restoreThemeName(): void {
		try {
			const raw = localStorage.getItem(THEME_KEY);
			if (raw === 'classic' || raw === 'forest' || raw === 'ocean' || raw === 'sunset') {
				this.theme = raw;
			}
		} catch {
			/* ignore */
		}
	}

	private applyAppearance(appearance: ThemePreference): void {
		if (!browser) return;
		if (appearance === 'system') {
			document.documentElement.removeAttribute('data-appearance');
			try {
				localStorage.removeItem(APPEARANCE_KEY);
			} catch {
				/* ignore */
			}
		} else {
			document.documentElement.setAttribute('data-appearance', appearance);
			try {
				localStorage.setItem(APPEARANCE_KEY, appearance);
			} catch {
				/* ignore */
			}
		}
	}
}

export const app = new AppStore();
