<script lang="ts">
	/** Mac stepper row: the value with − and + beside it. Typing works too. */
	import Icon from '$lib/design/Icon.svelte';

	let {
		label,
		value,
		min,
		max,
		step = 1,
		unit = 'min',
		onchange
	}: {
		label: string;
		value: number;
		min: number;
		max: number;
		step?: number;
		unit?: string;
		onchange: (next: number) => void;
	} = $props();

	function set(next: number): void {
		if (Number.isFinite(next)) onchange(Math.min(max, Math.max(min, Math.round(next))));
	}

	function onInput(e: Event & { currentTarget: HTMLInputElement }): void {
		if (e.currentTarget.value !== '') set(e.currentTarget.valueAsNumber);
		// An out-of-range entry that clamps to the same value would stay on screen.
		e.currentTarget.value = String(value);
	}
</script>

<div class="form-row">
	<span>{label}</span>
	<span class="control">
		<button
			class="pressable"
			aria-label="{label}: −{step}"
			disabled={value <= min}
			onclick={() => set(value - step)}
		>
			<Icon name="minus" size={13} />
		</button>
		<input
			class="nums"
			type="number"
			inputmode="numeric"
			{min}
			{max}
			{value}
			aria-label={label}
			onchange={onInput}
		/>
		{#if unit}<span class="form-value">{unit}</span>{/if}
		<button
			class="pressable"
			aria-label="{label}: +{step}"
			disabled={value >= max}
			onclick={() => set(value + step)}
		>
			<Icon name="plus" size={13} />
		</button>
	</span>
</div>

<style>
	.control {
		display: inline-flex;
		align-items: center;
		gap: 6px;
		flex: none;
	}

	button {
		display: inline-flex;
		align-items: center;
		justify-content: center;
		width: 26px;
		height: 26px;
		border: none;
		border-radius: 7px;
		background: var(--surface-sunken);
		color: var(--ink);
		cursor: pointer;
	}

	button:disabled {
		opacity: 0.4;
		cursor: default;
	}

	input {
		width: 4ch;
		padding: 2px 0;
		border: none;
		border-radius: 6px;
		background: none;
		text-align: end;
		appearance: textfield;
	}

	input::-webkit-inner-spin-button {
		display: none;
	}

	@media (pointer: coarse) {
		button {
			width: 40px;
			height: 36px;
		}
	}
</style>
