<script lang="ts">
	/** Panel anchored to its trigger on desktop (Mac popover), below it or above
	 * it, wherever there is more room; bottom sheet on phones. The parent element must be `position: relative`. */
	import type { Snippet } from 'svelte';
	import { MediaQuery } from 'svelte/reactivity';
	import { pushLayer, takesEscape } from './layers';
	import Sheet from './Sheet.svelte';

	let {
		open,
		onclose,
		title,
		width = 300,
		align = 'center',
		children
	}: {
		open: boolean;
		onclose: () => void;
		title: string;
		width?: number;
		align?: 'center' | 'end';
		children: Snippet;
	} = $props();

	const wide = new MediaQuery('min-width: 768px');
	let panel = $state<HTMLElement | null>(null);

	const GAP = 16;
	const COMFORTABLE = 380;
	let above = $state(false);
	let room = $state(COMFORTABLE);
	$effect(() => {
		const anchor = panel?.parentElement?.getBoundingClientRect();
		if (!anchor) return;
		const under = innerHeight - anchor.bottom - GAP;
		const over = anchor.top - GAP;
		above = under < COMFORTABLE && over > under;
		room = Math.min(COMFORTABLE, above ? over : under);
	});

	function outside(e: PointerEvent): void {
		if (!open || !wide.current || !panel) return;
		// The trigger lives in the same parent and toggles the panel itself.
		if (!panel.parentElement?.contains(e.target as Node)) onclose();
	}

	const layer = Symbol('popover');
	$effect(() => (open && wide.current ? pushLayer(layer) : undefined));

	function onKeydown(e: KeyboardEvent): void {
		if (!open || !wide.current || !takesEscape(layer, e)) return;
		e.preventDefault();
		onclose();
	}
</script>

<svelte:window onpointerdown={outside} onkeydowncapture={onKeydown} />

{#if wide.current}
	{#if open}
		<div
			bind:this={panel}
			class="popover material-panel {align}"
			class:above
			style="width: {width}px; max-height: {room}px"
			role="dialog"
			aria-label={title}
		>
			{@render children()}
		</div>
	{/if}
{:else}
	<Sheet {open} {onclose} {title}>{@render children()}</Sheet>
{/if}

<style>
	.popover {
		position: absolute;
		top: calc(100% + 8px);
		z-index: 45;
		overflow-y: auto;
		padding: var(--space-2);
		text-align: start;
		background: var(--popover-bg);
		box-shadow: var(--shadow-3);
	}

	.above {
		top: auto;
		bottom: calc(100% + 8px);
	}

	.center {
		left: 50%;
		translate: -50% 0;
	}

	.end {
		right: 0;
	}
</style>
