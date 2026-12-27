/** Open overlays, bottom to top: Escape closes only the one on top. */
const layers: symbol[] = [];

/** Call when an overlay opens; the returned function runs when it closes. */
export function pushLayer(layer: symbol): () => void {
	layers.push(layer);
	return () => {
		const at = layers.lastIndexOf(layer);
		if (at >= 0) layers.splice(at, 1);
	};
}

/** Whether this Escape is for `layer`; a key another layer used is not. */
export function takesEscape(layer: symbol, e: KeyboardEvent): boolean {
	return e.key === 'Escape' && !e.defaultPrevented && layers.at(-1) === layer;
}
