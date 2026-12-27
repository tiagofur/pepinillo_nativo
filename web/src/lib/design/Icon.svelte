<script lang="ts">
	/**
	 * Inline stroke icons for navigation and controls.
	 * SF-Symbols-like weight: 1.8 stroke, round caps — reads native on
	 * Apple and Android alike. 24×24 grid.
	 */
	let {
		name,
		size = 24,
		style = ''
	}: { name: string; size?: number; style?: string } = $props();
</script>

<svg
	width={size}
	height={size}
	viewBox="0 0 24 24"
	{style}
	fill="none"
	stroke="currentColor"
	stroke-width="1.8"
	stroke-linecap="round"
	stroke-linejoin="round"
	aria-hidden="true"
>
	{#if name === 'focus'}
		<circle cx="12" cy="13" r="7.5" />
		<circle cx="12" cy="13" r="3" />
		<path d="M12 2.5v3" />
		<path d="M5.4 6.4l1.8 1.8" />
		<path d="M18.6 6.4l-1.8 1.8" />
	{:else if name === 'plan'}
		<path d="M4 6.5l1.4 1.4L8 5.3" />
		<path d="M4 12.5l1.4 1.4L8 11.3" />
		<path d="M4 18.5l1.4 1.4L8 17.3" />
		<path d="M11 6.5h9" />
		<path d="M11 12.5h9" />
		<path d="M11 18.5h9" />
	{:else if name === 'dashboard'}
		<path d="M4 20V10" />
		<path d="M10 20V4" />
		<path d="M16 20v-7" />
		<path d="M22 20H2" />
	{:else if name === 'account'}
		<circle cx="12" cy="8" r="3.6" />
		<path d="M5 20c.8-3.6 3.6-5.4 7-5.4s6.2 1.8 7 5.4" />
	{:else if name === 'lock'}
		<rect x="5.5" y="10.5" width="13" height="9" rx="2.5" />
		<path d="M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5" />
	{:else if name === 'play'}
		<path d="M8 5.5v13l10-6.5z" fill="currentColor" stroke="none" />
	{:else if name === 'pause'}
		<rect x="7" y="5.5" width="3.4" height="13" rx="1.4" fill="currentColor" stroke="none" />
		<rect x="13.6" y="5.5" width="3.4" height="13" rx="1.4" fill="currentColor" stroke="none" />
	{:else if name === 'stop'}
		<rect x="6.5" y="6.5" width="11" height="11" rx="2.4" fill="currentColor" stroke="none" />
	{:else if name === 'skip'}
		<path d="M6 5.5v13l9-6.5z" fill="currentColor" stroke="none" />
		<rect x="16" y="5.5" width="2.6" height="13" rx="1.2" fill="currentColor" stroke="none" />
	{:else if name === 'tray'}
		<path d="M3.5 13h4.5l2 3h4l2-3h4.5" />
		<path d="M3.5 13v4a2 2 0 0 0 2 2h13a2 2 0 0 0 2-2v-4" />
		<path d="M6.2 13 8 5.5h8l1.8 7.5" />
	{:else if name === 'sun'}
		<circle cx="12" cy="12" r="4" />
		<path d="M12 2.5V5" />
		<path d="M12 19v2.5" />
		<path d="M2.5 12H5" />
		<path d="M19 12h2.5" />
		<path d="M4.9 4.9l1.8 1.8" />
		<path d="M17.3 17.3l1.8 1.8" />
		<path d="M19.1 4.9l-1.8 1.8" />
		<path d="M6.7 17.3l-1.8 1.8" />
	{:else if name === 'calendar'}
		<rect x="3.5" y="5" width="17" height="15.5" rx="2.5" />
		<path d="M3.5 9.5h17" />
		<path d="M8 2.5V6" />
		<path d="M16 2.5V6" />
	{:else if name === 'check-circle'}
		<circle cx="12" cy="12" r="8.5" />
		<path d="M8 12.4l2.7 2.7L16 9.5" />
	{:else if name === 'gear'}
		<circle cx="12" cy="12" r="3" />
		<path
			d="M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z"
		/>
	{:else if name === 'plus'}
		<path d="M12 5v14" />
		<path d="M5 12h14" />
	{:else if name === 'search'}
		<circle cx="11" cy="11" r="7" />
		<path d="M16.5 16.5 21 21" />
	{:else if name === 'inspector'}
		<rect x="3.5" y="4.5" width="17" height="15" rx="2.5" />
		<path d="M14.5 4.5v15" />
	{:else if name === 'refresh'}
		<path d="M20.5 12a8.5 8.5 0 1 1-2.5-6" />
		<path d="M18.5 2.5v4h-4" />
	{:else if name === 'chevron'}
		<path d="M6 9l6 6 6-6" />
	{:else if name === 'waveform'}
		<path d="M3 12h2" />
		<path d="M8 8v8" />
		<path d="M12 5v14" />
		<path d="M16 8v8" />
		<path d="M19 12h2" />
	{:else if name === 'cup'}
		<path d="M5 8h12v5a5 5 0 01-5 5h-2a5 5 0 01-5-5V8z" />
		<path d="M17 9h1.5a2.5 2.5 0 010 5H17" />
		<path d="M7 21h8" />
	{:else if name === 'clock'}
		<circle cx="12" cy="12" r="8.5" />
		<path d="M12 7.5V12l3 2" />
	{:else if name === 'flame'}
		<path d="M12 3c1 3-2 4.5-2 7a4 4 0 008 0c0-1.5-.6-2.6-1.4-3.6C15.4 8 14 8.6 14 10" />
		<path d="M8 13.5A6.5 6.5 0 0012 21a6.5 6.5 0 004-7.5" />
	{:else if name === 'checklist'}
		<path d="M4 6.5l1.4 1.4L8 5.3" />
		<path d="M4 12.5l1.4 1.4L8 11.3" />
		<path d="M4 18.5l1.4 1.4L8 17.3" />
		<path d="M11 6.5h9" />
		<path d="M11 12.5h9" />
		<path d="M11 18.5h9" />
	{:else if name === 'timer'}
		<path d="M12 4.2A8.3 8.3 0 1 1 5.6 7.2" />
		<path d="M12 13 8 8.6" />
		<path d="M12 4.2v2.6" />
	{:else if name === 'person-circle'}
		<circle cx="12" cy="12" r="9" />
		<circle cx="12" cy="10" r="3" />
		<path d="M6.3 18.4c1-2.6 3.1-3.9 5.7-3.9s4.7 1.3 5.7 3.9" />
	{:else if name === 'statistics'}
		<rect x="3" y="12" width="4.4" height="8" rx="1" />
		<rect x="9.8" y="8" width="4.4" height="12" rx="1" />
		<rect x="16.6" y="4" width="4.4" height="16" rx="1" />
	{:else if name === 'wind'}
		<path d="M3 9h11a2.8 2.8 0 1 0-2.6-3.8" />
		<path d="M3 12.5h15.2a2.8 2.8 0 1 1-2.6 3.8" />
		<path d="M3 16h7.4a2.2 2.2 0 1 1-2 3" />
	{:else if name === 'columns'}
		<rect x="3.5" y="5" width="17" height="14" rx="2" />
		<path d="M9.2 5v14" />
		<path d="M14.8 5v14" />
	{:else if name === 'stopwatch'}
		<circle cx="12" cy="13.5" r="7.5" />
		<path d="M12 13.5V9.5" />
		<path d="M10 2.8h4" />
		<path d="M12 2.8V6" />
		<path d="m18 7.2 1.2-1.2" />
	{:else if name === 'brain'}
		<path d="M8.5 20v-3.2A7 7 0 1 1 18.8 11l1.2 2.6h-1.5v2.6a1.6 1.6 0 0 1-1.6 1.6H15V20" />
		<path d="M9.5 9.5a2 2 0 0 1 3.2-1.6 2 2 0 0 1 2.6 2.8 1.8 1.8 0 0 1-2.4 2.1 1.9 1.9 0 0 1-3-.9" />
	{:else if name === 'folder'}
		<path d="M3.5 18V6.5A1.5 1.5 0 0 1 5 5h4.2l2 2.3H19a1.5 1.5 0 0 1 1.5 1.5V18a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 18z" />
		<path d="M3.5 10.5h17" />
	{:else if name === 'history'}
		<path d="M4.2 8.5A8.5 8.5 0 1 1 3.5 12" />
		<path d="M3.8 4.5v4.2H8" />
		<path d="M12 7.5V12l3 2" />
	{:else if name === 'play-circle'}
		<circle cx="12" cy="12" r="8.5" />
		<path d="M10.2 8.8v6.4l5-3.2z" fill="currentColor" />
	{:else if name === 'star'}
		<path d="m12 3.8 2.5 5.2 5.7.8-4.1 4 1 5.6-5.1-2.7-5.1 2.7 1-5.6-4.1-4 5.7-.8z" />
	{:else if name === 'sparkles'}
		<path d="M10 5.5 11.6 10l4.4 1.6-4.4 1.6L10 17.7l-1.6-4.5L4 11.6 8.4 10z" />
		<path d="M18 3.5v4" />
		<path d="M16 5.5h4" />
		<path d="M18.5 16.5v4" />
		<path d="M16.5 18.5h4" />
	{:else if name === 'pip'}
		<rect x="3" y="5" width="18" height="14" rx="2.5" />
		<rect x="12.2" y="11.5" width="6" height="4.6" rx="1" fill="currentColor" />
	{:else if name === 'expand'}
		<path d="M14.5 4H20v5.5" />
		<path d="M20 4l-6 6" />
		<path d="M9.5 20H4v-5.5" />
		<path d="M4 20l6-6" />
	{:else if name === 'question'}
		<circle cx="12" cy="12" r="8.8" />
		<path d="M9.6 9.6a2.5 2.5 0 1 1 3.6 2.2c-.8.4-1.2.9-1.2 1.8" />
		<path d="M12 16.6h.01" />
	{:else if name === 'bell'}
		<path d="M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15z" />
		<path d="M10 21h4" />
	{:else if name === 'palette'}
		<path d="M12 3.5a8.5 8.5 0 0 0 0 17c1.4 0 2-.9 2-1.9 0-1.5 .6-2.1 2-2.1h1.5a3 3 0 0 0 3-3c0-5.5-3.8-10-8.5-10z" />
		<path d="M7.5 12h.01" />
		<path d="M9.5 8h.01" />
		<path d="M14 7.5h.01" />
		<path d="M17 11h.01" />
	{:else if name === 'chevron-left'}
		<path d="M15 5.5 8.5 12l6.5 6.5" />
	{:else if name === 'chevron-right'}
		<path d="M9 5.5 15.5 12 9 18.5" />
	{:else if name === 'close'}
		<path d="M6.5 6.5l11 11" />
		<path d="M17.5 6.5l-11 11" />
	{:else if name === 'check'}
		<path d="M5 12.8l4.6 4.6L19 7.5" />
	{:else if name === 'minus'}
		<path d="M5 12h14" />
	{:else if name === 'trash'}
		<path d="M4.5 6.5h15" />
		<path d="M9 6.5V4h6v2.5" />
		<path d="M6.5 6.5 7.3 20h9.4l.8-13.5" />
	{:else if name === 'repeat'}
		<path d="M17 3l3 3-3 3" />
		<path d="M4 11V9.5A3.5 3.5 0 0 1 7.5 6H20" />
		<path d="M7 21l-3-3 3-3" />
		<path d="M20 13v1.5a3.5 3.5 0 0 1-3.5 3.5H4" />
	{:else if name === 'download'}
		<path d="M12 4v11" />
		<path d="M7.5 10.5 12 15l4.5-4.5" />
		<path d="M5 19.5h14" />
	{:else if name === 'info'}
		<circle cx="12" cy="12" r="8.8" />
		<path d="M12 11v5" />
		<path d="M12 8h.01" />
	{/if}
</svg>
