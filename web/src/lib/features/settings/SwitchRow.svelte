<script lang="ts">
	import Switch from '$lib/design/Switch.svelte';

	let {
		label,
		checked,
		onchange
	}: { label: string; checked: boolean; onchange: (next: boolean) => void } = $props();
</script>

<div class="form-row">
	<span>{label}</span>
	<Switch {checked} {onchange} {label} />
</div>
