<script lang="ts" generics="T extends string">
	/** Mac pop-up button row. */
	let {
		label,
		value,
		options,
		onchange
	}: {
		label: string;
		value: T;
		options: { id: T; label: string; disabled?: boolean }[];
		onchange: (id: T) => void;
	} = $props();
</script>

<label class="form-row">
	<span>{label}</span>
	<select {value} onchange={(e) => onchange(e.currentTarget.value as T)}>
		{#each options as o (o.id)}
			<option value={o.id} disabled={o.disabled}>{o.label}</option>
		{/each}
	</select>
</label>

<style>
	select {
		max-width: 60%;
		min-height: 28px;
		padding: 2px 6px;
		border: 1px solid var(--border);
		border-radius: 7px;
		background: var(--surface);
		font-size: max(var(--text-sm), var(--select-min, 0px));
		cursor: pointer;
	}
	/* iOS zooms the page into any field under 16px */
	@media (pointer: coarse) {
		select {
			--select-min: 16px;
		}
	}
</style>
