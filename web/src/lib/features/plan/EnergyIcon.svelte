<script lang="ts">
	/** Mac energy glyphs: brain (deep), tray (shallow), folder (admin). */
	import type { TaskEnergy } from '$lib/domain/entities/types';
	import Icon from '$lib/design/Icon.svelte';

	let { energy, size = 15 }: { energy: TaskEnergy; size?: number } = $props();

	const LOOK: Record<TaskEnergy, { icon: string; color: string }> = {
		deep: { icon: 'brain', color: 'var(--energy-deep)' },
		shallow: { icon: 'tray', color: 'var(--energy-shallow)' },
		admin: { icon: 'folder', color: 'var(--energy-admin)' }
	};
</script>

<Icon name={LOOK[energy].icon} {size} style="flex: none; color: {LOOK[energy].color}" />
