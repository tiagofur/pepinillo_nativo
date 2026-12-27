<script lang="ts">
	import type { Snippet } from 'svelte';
	/**
	 * Mac-style per-pane window toolbar: title at the left, optional centered
	 * content (Focus mode segmented), optional right actions. Sticks to the
	 * top of the content column, edge to edge, like the Mac window chrome. On phones it collapses to a compact top bar (title + actions).
	 */
	let {
		title,
		center,
		right,
		clear = false
	}: {
		title: string;
		center?: Snippet;
		right?: Snippet;
		/** Focus stage: no fill, the ambient shows through (Mac). */
		clear?: boolean;
	} = $props();
</script>

<header class="pane-toolbar" class:clear>
	<div class="pt-side pt-left">
		<h1 class="pt-title">{title}</h1>
	</div>
	<div class="pt-center">
		{#if center}{@render center()}{/if}
	</div>
	<div class="pt-side pt-right">
		{#if right}{@render right()}{/if}
	</div>
</header>

<style>
	.pane-toolbar {
		position: sticky;
		top: 0; /* the scroll container has NO top padding — flush anchor */
		z-index: 30;
		flex: none;
		display: grid;
		grid-template-columns: 1fr auto 1fr;
		align-items: center;
		gap: var(--space-3);
		min-height: 52px;
		padding: 0 var(--space-5);
		background: color-mix(in srgb, var(--bg) 92%, transparent);
		backdrop-filter: blur(16px);
		-webkit-backdrop-filter: blur(16px);
	}

	.pane-toolbar.clear {
		background: none;
		backdrop-filter: none;
		-webkit-backdrop-filter: none;
	}

	.pt-side {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		min-width: 0;
	}

	.pt-right {
		justify-content: flex-end;
	}

	.pt-title {
		font-size: 0.9375rem; /* 15 — Mac window title */
		font-weight: 650;
		letter-spacing: 0;
		margin: 0;
		white-space: nowrap;
	}

	/* Mac toolbar picker: floating capsule, grey selection */
	.pt-center :global(.segmented) {
		border-radius: var(--radius-pill);
		background: var(--toolbar-control);
		box-shadow: var(--shadow-1);
	}

	.pt-center :global(.segmented .thumb) {
		border-radius: var(--radius-pill);
		background: var(--surface-sunken);
		box-shadow: none;
	}

	.pt-right :global(.pt-btn) {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		gap: var(--space-1);
		min-width: 30px;
		min-height: 30px;
		padding: 0 var(--space-2);
		border: none;
		border-radius: var(--radius-sm);
		background: transparent;
		color: var(--ink-secondary);
		cursor: pointer;
		transition:
			background-color var(--dur-fast) var(--ease-out-quint),
			color var(--dur-fast) var(--ease-out-quint);
	}

	.pt-right :global(.pt-btn:hover) {
		background: var(--surface-alt);
		color: var(--ink);
	}

	.pt-right :global(.pt-btn.is-on) {
		background: var(--brand-soft);
		color: var(--brand);
	}

	.pt-right :global(.pt-group) {
		display: inline-flex;
		align-items: center;
		background: var(--toolbar-control);
		border: 1px solid var(--hairline);
		border-radius: var(--radius-pill);
		box-shadow: var(--shadow-1);
		overflow: hidden;
	}

	.pt-right :global(.pt-group .pt-btn) {
		border-radius: 0;
	}

	.pt-right :global(.pt-search) {
		display: flex;
		align-items: center;
		gap: var(--space-2);
		min-width: 180px;
		max-width: 260px;
		min-height: 30px;
		padding: 0 var(--space-3);
		border: 1px solid var(--hairline);
		border-radius: var(--radius-pill);
		background: var(--toolbar-control);
		box-shadow: var(--shadow-1);
		color: var(--muted);
	}

	.pt-right :global(.pt-search:focus-within) {
		border-color: var(--brand);
		box-shadow: 0 0 0 3px var(--brand-softer);
	}

	.pt-right :global(.pt-search input) {
		flex: 1;
		min-width: 0;
		border: none;
		background: transparent;
		color: var(--ink);
		font-size: var(--text-sm);
	}

	.pt-right :global(.pt-search input:focus) {
		outline: none;
		box-shadow: none;
	}

	/* Phones: compact top bar — title + one secondary action; the search
	 * field flexes so narrow viewports never squeeze or overflow */
	@media (max-width: 767px) {
		.pane-toolbar {
			grid-template-columns: auto 1fr;
			min-height: 44px;
			padding: 0 var(--space-4);
		}

		.pt-title {
			font-size: var(--text-base);
		}

		.pt-center {
			display: none;
		}

		.pt-right :global(.pt-group .desktop-only) {
			display: none;
		}

		.pt-right :global(.pt-btn) {
			min-width: 40px;
			min-height: 40px;
		}

		.pt-right :global(.pt-search) {
			min-width: 0;
			max-width: none;
			flex: 1;
		}
	}
</style>
