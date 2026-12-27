<script lang="ts">
	/**
	 * PepinilloLiquidBackground on the web: the four mode colors as drifting
	 * blobs behind the whole Focus window, sidebar included. A 60 s ping-pong
	 * stepped every 2 s; still under reduced motion.
	 */
</script>

<div class="ambient" aria-hidden="true">
	<div class="blob p"></div>
	<div class="blob f"></div>
	<div class="blob t"></div>
	<div class="blob s"></div>
</div>

<style>
	.ambient {
		position: absolute;
		inset: 0;
		overflow: hidden;
		pointer-events: none;
		z-index: 0;
		opacity: 0.14;
	}

	.blob {
		position: absolute;
		width: 52vmax;
		aspect-ratio: 1;
		border-radius: 50%;
		filter: blur(90px);
		will-change: transform;
	}

	.p {
		background: radial-gradient(circle, var(--mode-pomodoro) 0%, transparent 70%);
		top: -22%;
		left: -10%;
		animation: drift 60s steps(30, end) infinite alternate;
		--to: translate(9vw, 7vh) scale(1.18);
	}

	.f {
		background: radial-gradient(circle, var(--mode-flowtime) 0%, transparent 70%);
		top: 10%;
		right: -20%;
		animation: drift 60s steps(30, end) infinite alternate;
		--to: translate(-7vw, -5vh) scale(0.95);
	}

	.t {
		background: radial-gradient(circle, var(--mode-timeblock) 0%, transparent 70%);
		bottom: -30%;
		left: -8%;
		animation: drift 60s steps(30, end) infinite alternate;
		--to: translate(6vw, -6vh) scale(1.15);
	}

	.s {
		background: radial-gradient(circle, var(--streak) 0%, transparent 70%);
		bottom: -34%;
		right: -6%;
		animation: drift 60s steps(30, end) infinite alternate;
		--to: translate(-8vw, 4vh) scale(1.12);
	}

	@keyframes drift {
		to {
			transform: var(--to);
		}
	}

	:global([data-appearance='dark']) .ambient {
		opacity: 0.2;
	}

	@media (prefers-color-scheme: dark) {
		:global(:root:not([data-appearance='light'])) .ambient {
			opacity: 0.2;
		}
	}
</style>
