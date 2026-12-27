/** ShellStore — window-level state: zen mode and the floating mini timer. */
import { browser } from '$app/environment';
import { mount, unmount } from 'svelte';
import MiniTimer from '$lib/features/shell/MiniTimer.svelte';

interface DocumentPictureInPicture {
	requestWindow(options: { width: number; height: number }): Promise<Window>;
}

function pipApi(): DocumentPictureInPicture | null {
	if (!browser) return null;
	const w = window as { documentPictureInPicture?: DocumentPictureInPicture };
	return w.documentPictureInPicture ?? null;
}

class ShellStore {
	zen = $state(false);
	miniOpen = $state(false);
	private mini: Window | null = null;
	private opening = false;

	/** Chrome and Edge only; the button is hidden elsewhere. */
	get miniSupported(): boolean {
		return pipApi() !== null;
	}

	enterZen(): void {
		this.zen = true;
		void document.documentElement.requestFullscreen?.().catch(() => undefined);
	}

	exitZen(): void {
		this.zen = false;
		if (document.fullscreenElement) void document.exitFullscreen().catch(() => undefined);
	}

	/** Always-on-top timer, the web's version of the Mac menu bar panel. */
	async toggleMini(): Promise<void> {
		if (this.mini) {
			this.mini.close();
			return;
		}
		const api = pipApi();
		if (!api || this.opening) return;
		this.opening = true;
		let win: Window;
		try {
			win = await api.requestWindow({ width: 280, height: 190 });
		} catch {
			return; // needs a click, or the browser refused
		} finally {
			this.opening = false;
		}
		this.mini = win;
		this.miniOpen = true;
		for (const node of document.querySelectorAll('style, link[rel="stylesheet"]')) {
			win.document.head.append(node.cloneNode(true));
		}
		const root = document.documentElement;
		for (const name of ['lang', 'data-appearance', 'data-theme']) {
			const value = root.getAttribute(name);
			if (value) win.document.documentElement.setAttribute(name, value);
		}
		win.document.title = 'Pepinillo';
		const view = mount(MiniTimer, { target: win.document.body, props: { floating: true } });
		win.addEventListener('pagehide', () => {
			void unmount(view);
			this.mini = null;
			this.miniOpen = false;
		});
	}
}

export const shell = new ShellStore();
