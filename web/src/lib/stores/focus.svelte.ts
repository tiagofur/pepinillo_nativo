/**
 * FocusController — full native-parity focus flow (W2).
 * Owns: phase machine per mode, wall-clock ticker, records persistence,
 * celebrations, journal prompt, notifications, WakeLock, haptics, audio.
 *
 * Timing stays wall-clock honest (recovered engine): recompute on
 * visibilitychange; a persisted running session offers a ghost resume
 * after a tab close.
 */
import { browser } from '$app/environment';
import {
	completeSession,
	createIdleSession,
	liveElapsedMs,
	pauseSession,
	remainingMs,
	resumeSession,
	skipSession,
	startSession,
	tickSession,
	recomputeOnVisible
} from '$lib/domain/focus/engine';
import {
	advanceAfterBreak,
	advanceAfterCompletedWork,
	adjustBlockMinutes as adjustBlock,
	isBreakPhase,
	midpointReached,
	pomodoroConfigFrom,
	rollPomodoroNumber,
	type PomodoroCycleState
} from '$lib/domain/focus/phases';
import {
	adjustPomodoroMinutes,
	ghostElapsedMs,
	manualStopStatus,
	phaseTargetMs
} from '$lib/domain/focus/session-end';
import {
	buildDailyStats,
	computeBestStreak,
	computeStreak,
	dateKey,
	type DailyStat
} from '$lib/domain/stats/daily';
import { breakVariant, CLASSIC_MODE_HEX } from '$lib/domain/focus/phaseColors';
import {
	evaluateMilestone,
	FRESH_LATCHES,
	isStreakRecord,
	type Milestone,
	type MilestoneLatches
} from '$lib/domain/celebrations/milestones';
import { haptic, primeAudio } from '$lib/domain/audio/sounds';
import { formatMs } from '$lib/format/time';
import {
	getMetaValue,
	listAllTasks,
	listSessions,
	removeSession,
	saveSession,
	setMetaValue,
	upsertTask
} from '$lib/data/local/idb';
import { canUseMode } from '$lib/domain/gates/freeLimits';
import { app } from '$lib/stores/app.svelte';
import { FocusAmbient } from '$lib/stores/focus-ambient';
import { TabLock } from '$lib/system/tab-lock';
import type { FocusMode, FocusPhase, FocusSession, Task } from '$lib/domain/entities/types';

const CYCLE_META_ID = 'focus.cycle';
const LATCHES_META_ID = 'focus.milestones';
const BEST_STREAK_META_ID = 'focus.bestStreak';

interface PersistedCycle extends PomodoroCycleState {
	lastActivityDateKey: string;
}

const JOURNAL_MIN_MS = 60_000;
const GHOST_MAX_AGE_MS = 12 * 3600_000;
/** How often a running session saves its mark, for a tab that closes mid-run. */
const HEARTBEAT_MS = 15_000;

/** Mirror of the plan store's hook — fires the auth store's debounced push. */
function notifyMutation(): void {
	if (browser && typeof window !== 'undefined')
		window.dispatchEvent(new Event('pepinillo:local-mutation'));
}

class FocusController {
	mode = $state<FocusMode>('pomodoro');
	session = $state<FocusSession | null>(null);
	displayTime = $state('25:00');
	cycle = $state<PomodoroCycleState>({ pomodoroNumber: 1, completedInCycle: 0 });

	waiting = $state(false);
	breakSuggested = $state(false);
	midpointNotified = $state(false);

	journalPrompt = $state<{ sessionId: string } | null>(null);
	milestone = $state<Milestone | null>(null);
	streakRecord = $state(false);

	todayStat = $state<DailyStat | null>(null);
	streak = $state(0);
	bestStreak = $state(0);
	ghost = $state<FocusSession | null>(null);
	activeTask = $state<Task | null>(null);

	blockMinutes = $state(60);
	/** Pomodoro length picked with ±5 for the next session; null = Settings. */
	pomodoroMinutes = $state<number | null>(null);

	private ticker: ReturnType<typeof setInterval> | null = null;
	private pausedAt: string | null = null;
	private lastHeartbeat = 0;
	private ambient = new FocusAmbient();
	private tabLock = new TabLock();
	private ready: Promise<void> | null = null;
	/** The user picked a mode: the default one no longer applies. */
	private modePicked = false;
	private latches: MilestoneLatches = FRESH_LATCHES;
	nextAfterHold = $state<FocusPhase>('work');

	/** The shell and the Focus page both call it: they share one run. */
	init(): Promise<void> {
		if (!browser) return Promise.resolve();
		this.ready ??= this.load().catch((error) => {
			this.ready = null; // the next page can try again
			throw error;
		});
		return this.ready;
	}

	private async load(): Promise<void> {
		await app.init();
		const [cycle, latches, bestStreak, sessions] = await Promise.all([
			getMetaValue<PersistedCycle>(CYCLE_META_ID),
			getMetaValue<MilestoneLatches>(LATCHES_META_ID),
			getMetaValue<number>(BEST_STREAK_META_ID),
			listSessions()
		]);
		if (cycle) {
			this.cycle = rollPomodoroNumber(cycle, cycle.lastActivityDateKey, dateKey(new Date()));
		}
		this.latches = latches ?? FRESH_LATCHES;
		this.bestStreak = bestStreak ?? 0;
		this.reevaluateStats(sessions);
		// A session running in another tab is not an abandoned one.
		if (!(await this.tabLock.heldElsewhere())) this.detectGhost(sessions);
		this.blockMinutes = app.prefs.timeBlockMinutes;
		// A session started from another surface (Plan "Start Focus") must
		// survive this late init — only reset when nothing is live.
		if (this.idle && !this.waiting) this.resetIdle();
		this.applyDefaultMode();
		this.startTicker();
	}

	/** Mode chosen in Settings. The shell calls it again once the account is
	 * known: paid modes are not available before that. */
	applyDefaultMode(): void {
		const mode = app.prefs.defaultMode;
		if (this.modePicked || !this.idle || this.waiting || !canUseMode(mode, app.tier)) return;
		this.mode = mode;
		this.resetIdle();
	}

	// ---------- Derived ----------

	phase = $derived<FocusPhase>(this.session?.phase ?? 'work');
	running = $derived(this.session?.status === 'running');
	paused = $derived(this.session?.status === 'paused');
	idle = $derived(!this.session || this.session.status === 'idle');
	/** Mac parity (PhaseColors.swift): break phases derive a calmer variant of
	 * the CURRENT mode color — they never borrow another mode's color.
	 * `app.theme` is read so the derivation re-runs on theme switches
	 * (getComputedStyle is not reactive on its own). */
	phaseColor = $derived.by(() => {
		void app.theme; // tracked dependency: re-derive when the theme changes
		let base = CLASSIC_MODE_HEX[this.mode] ?? '#2eb870';
		if (browser) {
			const v = getComputedStyle(document.documentElement)
				.getPropertyValue(`--mode-${this.mode}`)
				.trim();
			if (/^#[0-9a-fA-F]{3}$|^#[0-9a-fA-F]{6}$/.test(v)) base = v;
		}
		if (this.phase === 'shortBreak') return breakVariant(base, 'short');
		if (this.phase === 'longBreak') return breakVariant(base, 'long');
		return base;
	});
	progress = $derived.by(() => {
		const s = this.session;
		if (!s || s.status === 'idle') return 0;
		const elapsed = liveElapsedMs(s, new Date());
		if (s.targetMs != null && s.targetMs > 0) return Math.min(1, Math.max(0, elapsed / s.targetMs));
		return Math.min(1, elapsed / (25 * 60_000));
	});
	/** Display arc for the ring — Mac TimerCircleView.timerRingProgress
	 * (FocusView.swift:1021): countdown rings start FULL and deplete
	 * (idle/hold show the full ring of the pending phase); count-up rings
	 * fill one 60-minute cycle while running (floor 4%) and show no arc
	 * otherwise — the dashed overlay covers idle/hold/paused. `null` = no
	 * arc layer. */
	ringProgress = $derived.by(() => {
		const s = this.session;
		if (this.mode === 'flowtime' || this.mode === 'stopwatch') {
			// Native keeps the session "running" through pause/hold
			// (FocusFeature:424-427): the arc freezes at the last position.
			// holdFor preserves the ended phase's elapsedMs so the frozen
			// arc survives the hold; liveElapsedMs already freezes paused.
			const frozen = s && (s.status === 'paused' || (this.waiting && s.status === 'idle'));
			if (s && (s.status === 'running' || frozen)) {
				const cycleSeconds = 60 * 60;
				const position = (liveElapsedMs(s, new Date()) / 1000) % cycleSeconds;
				return Math.max(Math.min(position / cycleSeconds, 1), 0.04);
			}
			return null;
		}
		if (!s || s.status === 'idle') return 1;
		return Math.min(Math.max(1 - this.progress, 0), 1);
	});
	beforeLongBreak = $derived(pomodoroConfigFrom(app.prefs).beforeLongBreak);

	// ---------- Mode / phase transitions ----------

	selectMode(mode: FocusMode): void {
		if (this.session && !this.idle) return;
		this.modePicked = true;
		this.mode = mode;
		this.blockMinutes = app.prefs.timeBlockMinutes;
		this.pomodoroMinutes = null;
		this.resetIdle();
	}

	/** ±5 on the stage (Mac parity): changes the next session, not Settings. */
	canAdjustDuration = $derived(
		this.idle && !this.waiting && (this.mode === 'pomodoro' || this.mode === 'timeblock')
	);

	adjustDuration(delta: number): void {
		if (!this.canAdjustDuration) return;
		if (this.mode === 'timeblock') this.blockMinutes = adjustBlock(this.blockMinutes, delta);
		else {
			const current = this.pomodoroMinutes ?? app.prefs.pomodoroWorkMinutes;
			this.pomodoroMinutes = adjustPomodoroMinutes(current, delta);
		}
		this.resetIdle();
	}

	/** Settings may have changed while the stage was idle: show the new length. */
	settingsChanged(): void {
		this.blockMinutes = app.prefs.timeBlockMinutes;
		this.pomodoroMinutes = null;
		this.refreshIdle();
	}

	refreshIdle(): void {
		if (this.idle && !this.waiting) this.resetIdle();
	}

	/** Native parity (iOS extendWorkPhase): +5 minutes to the upcoming work phase. */
	extendHold(minutes = 5): void {
		if (!this.waiting || this.nextAfterHold !== 'work') return;
		// Native parity: extends the PENDING phase cumulatively (iOS
		// extendWorkPhase), capped at 3 hours like TimeBlock.
		const base = this.session?.targetMs ?? this.targetFor('work') ?? 0;
		this.session = {
			...this.session!,
			targetMs: Math.min(180 * 60_000, base + minutes * 60_000)
		};
		this.refreshDisplay();
	}

	start(): void {
		// The session left open comes first: resume it or discard it.
		if (this.ghost) return;
		primeAudio();
		if (this.waiting) {
			// The hold already shows the length of the next phase, +5 min included.
			const target = this.session?.targetMs ?? null;
			this.waiting = false;
			this.beginPhase(this.nextAfterHold, { targetMs: target });
			return;
		}
		if (!this.idle) return;
		this.beginPhase('work');
	}

	private targetFor(phase: FocusPhase, flowWorkMs = 0): number | null {
		return phaseTargetMs(this.mode, phase, {
			prefs: app.prefs,
			blockMinutes: this.blockMinutes,
			pomodoroMinutes: this.pomodoroMinutes,
			flowWorkMs
		});
	}

	private beginPhase(
		phase: FocusPhase,
		opts: { flowWorkMs?: number; targetMs?: number | null } = {}
	): void {
		const targetMs = opts.targetMs ?? this.targetFor(phase, opts.flowWorkMs);
		this.session = {
			...createIdleSession(this.mode, {}),
			targetMs,
			phase,
			taskId: this.activeTask?.id ?? null
		};
		this.session = startSession(this.session, new Date());
		this.breakSuggested = false;
		this.midpointNotified = false;
		this.persistSession(); // ghost anchor: persisted at phase start
		this.ambient.enter();
		this.refreshDisplay();
	}

	pause(): void {
		if (!this.session || this.session.status !== 'running') return;
		this.session = pauseSession(this.session, new Date());
		this.pausedAt = new Date().toISOString();
		this.persistSession();
		this.ambient.leave();
		this.refreshDisplay();
	}

	resume(): void {
		if (!this.session || this.session.status !== 'paused') return;
		if (this.pausedAt) {
			const gap = Date.now() - new Date(this.pausedAt).getTime();
			this.session = {
				...this.session,
				totalPauseMs: (this.session.totalPauseMs ?? 0) + gap,
				pauseCount: (this.session.pauseCount ?? 0) + 1
			};
			this.pausedAt = null;
		}
		this.session = resumeSession(this.session, new Date());
		this.persistSession();
		this.ambient.enter();
		this.refreshDisplay();
	}

	/** Skip: work → partial-credit record + advance; break → next work phase. */
	skip(): void {
		if (!this.session || this.idle) return;
		if (isBreakPhase(this.phase)) {
			this.afterBreakEnds();
			return;
		}
		if (this.mode === 'flowtime') {
			this.takeFlowBreak();
			return;
		}
		if (this.mode !== 'pomodoro') {
			this.end();
			return;
		}
		this.recordWork(liveElapsedMs(this.session, new Date()), 'skipped');
		this.afterWorkEnds(false);
	}

	/** ⌃⌥→ on the Mac: skip a running phase, or start the one that is waiting. */
	nextPhase(): void {
		if (this.waiting) this.start();
		else this.skip();
	}

	/** The one Start / Pause / Resume switch behind every button and shortcut. */
	toggle(): void {
		if (this.running) this.pause();
		else if (this.paused) this.resume();
		else this.start();
	}

	/**
	 * End Session (native stopTapped): records what was done and returns to
	 * idle — it never rolls into a break. Ending a break or a hold adds nothing:
	 * the focus before it is already saved.
	 */
	end(): void {
		if (this.waiting) {
			this.resetIdle();
			return;
		}
		const s = this.session;
		if (!s || this.idle) return;
		if (isBreakPhase(this.phase)) {
			this.dropBreakRecord();
			this.cycle = advanceAfterBreak(this.cycle, this.phase);
			this.persistCycle();
		} else {
			const elapsed = liveElapsedMs(s, new Date());
			const status = manualStopStatus(this.mode, elapsed);
			this.recordWork(elapsed, status);
			if (status === 'completed') this.celebrateWork(elapsed);
			this.reevaluateStatsSoon();
		}
		this.ambient.leave();
		this.resetIdle();
	}

	private onTick(fromVisible = false): void {
		this.tabLock.hold(!this.idle);
		const s = this.session;
		// Only a running clock moves. A finished session must never re-enter the
		// completion path: it would save itself again on every tick.
		if (!s || s.status !== 'running') return;
		const now = new Date();
		this.session = fromVisible ? recomputeOnVisible(s, now) : tickSession(s, now);

		const elapsed = liveElapsedMs(this.session, new Date());
		if (this.mode === 'flowtime' && this.phase === 'work') {
			const minMs = app.prefs.flowtimeMinSessionMinutes * 60_000;
			if (!this.breakSuggested && elapsed >= minMs) this.breakSuggested = true;
		}
		if (
			this.mode === 'timeblock' &&
			this.phase === 'work' &&
			app.prefs.timeBlockMidpointCheckIn &&
			!this.midpointNotified &&
			this.session.targetMs != null &&
			midpointReached(elapsed, this.session.targetMs)
		) {
			this.midpointNotified = true;
			this.ambient.notify('midpoint');
		}

		if (this.session.status === 'completed') {
			this.onPhaseAutoCompleted();
			return;
		}
		this.heartbeat(now);
		this.refreshDisplay();
	}

	/** Silent mark (no sync push): only a tab that dies mid-session reads it. */
	private heartbeat(now: Date): void {
		if (now.getTime() - this.lastHeartbeat < HEARTBEAT_MS || !this.session) return;
		this.lastHeartbeat = now.getTime();
		void saveSession($state.snapshot(this.session));
	}

	private onPhaseAutoCompleted(): void {
		if (isBreakPhase(this.phase)) {
			this.afterBreakEnds();
			return;
		}
		this.recordWork(this.session?.targetMs ?? 0, 'completed');
		this.afterWorkEnds(true);
	}

	/** A countdown work phase ended (on its own, or skipped in Pomodoro). */
	private afterWorkEnds(completed: boolean): void {
		const elapsed = this.session?.elapsedMs ?? 0;
		this.ambient.leave();
		this.ambient.phaseEnded();
		if (completed) this.celebrateWork(elapsed);
		this.reevaluateStatsSoon();

		if (this.mode !== 'pomodoro') {
			this.resetIdle();
			return;
		}

		// Pomodoro: advance the cycle, then hold or auto-start the break.
		const adv = advanceAfterCompletedWork(this.cycle, app.prefs);
		this.cycle = adv.cycle;
		this.persistCycle();
		if (app.prefs.autoStartBreaks) this.beginPhase(adv.nextPhase);
		else this.holdFor(adv.nextPhase);
	}

	/** Milestones and the journal sheet, for the work session just recorded. */
	private celebrateWork(elapsedMs: number): void {
		this.evaluateCelebrations(elapsedMs);
		if (this.session && app.prefs.showJournalAfterSession && elapsedMs >= JOURNAL_MIN_MS) {
			this.journalPrompt = { sessionId: this.session.id };
		}
	}

	private afterBreakEnds(): void {
		this.dropBreakRecord();
		this.ambient.leave();
		this.ambient.phaseEnded();
		this.cycle = advanceAfterBreak(this.cycle, this.phase);
		this.persistCycle();

		if (this.mode === 'flowtime' || app.prefs.autoStartWork) {
			// Native parity: a Flowtime break always returns to flow.
			this.beginPhase('work');
		} else {
			this.holdFor('work');
		}
	}

	/** Breaks are saved only so a closed tab can offer to resume them. Left
	 * behind, the row stays "running" and comes back as a ghost on every load. */
	private dropBreakRecord(): void {
		if (this.session) void removeSession(this.session.id);
	}

	private holdFor(next: FocusPhase): void {
		this.nextAfterHold = next;
		this.waiting = true;
		// Keep the ended phase's elapsed: idle display reads targetMs only,
		// but the count-up ring freezes at this position during the hold
		// (native isRunning stays true through the hold).
		const frozenMs = this.session ? liveElapsedMs(this.session, new Date()) : 0;
		this.session = {
			...createIdleSession(this.mode, {}),
			targetMs: this.targetFor(next),
			phase: next,
			elapsedMs: frozenMs
		};
		this.refreshDisplay();
	}

	/** Flowtime: user accepts the break suggestion mid-flow. */
	takeFlowBreak(): void {
		const s = this.session;
		if (!s || s.status === 'idle' || this.phase !== 'work') return;
		const elapsed = liveElapsedMs(s, new Date());
		const status = manualStopStatus('flowtime', elapsed);
		this.recordWork(elapsed, status);
		if (status === 'completed') this.evaluateCelebrations(elapsed);
		this.reevaluateStatsSoon();
		this.beginPhase('shortBreak', { flowWorkMs: elapsed });
	}

	private resetIdle(): void {
		this.session = {
			...createIdleSession(this.mode, {}),
			targetMs: this.targetFor('work'),
			phase: 'work'
		};
		this.waiting = false;
		this.refreshDisplay();
	}

	// ---------- Records / stats / celebrations ----------

	private recordWork(elapsedMs: number, status: 'completed' | 'skipped'): void {
		if (!this.session) return;
		const now = new Date();
		const ended =
			status === 'completed' ? completeSession(this.session, now) : skipSession(this.session, now);
		// The session keeps its own link: after a reload the task is not loaded yet.
		this.session = { ...ended, elapsedMs };
		void saveSession($state.snapshot(this.session));
		notifyMutation();
		if (status === 'completed' && this.mode === 'pomodoro' && this.session.taskId) {
			void this.bumpLinkedTask(this.session.taskId);
		}
	}

	/** Native parity: a completed work session bumps 🍅 on the linked task. */
	private async bumpLinkedTask(taskId: string): Promise<void> {
		try {
			const tasks = await listAllTasks();
			const t = tasks.find((x) => x.id === taskId);
			if (!t) return;
			await upsertTask({
				...t,
				completedPomodoros: (t.completedPomodoros ?? 0) + 1,
				updatedAt: new Date().toISOString()
			});
			// Plan keeps tasks in memory and would write the old count back.
			window.dispatchEvent(new Event('pepinillo:tasks-changed'));
		} catch {
			/* non-fatal */
		}
	}

	private reevaluateStatsSoon(): void {
		void listSessions().then((sessions) => this.reevaluateStats(sessions));
	}

	private reevaluateStats(sessions: FocusSession[]): void {
		const stats = buildDailyStats(sessions);
		this.todayStat = stats.find((d) => d.date === dateKey(new Date())) ?? null;
		this.streak = computeStreak(stats);
		const best = computeBestStreak(stats);
		if (best > this.bestStreak) {
			this.bestStreak = best;
			void setMetaValue(BEST_STREAK_META_ID, best);
		}
	}

	private evaluateCelebrations(latestSessionMs: number): void {
		void listSessions().then((sessions) => {
			const previousBest = this.bestStreak;
			this.reevaluateStats(sessions);
			const total = sessions.filter(
				(s) => s.status === 'completed' && !isBreakPhase(s.phase ?? 'work')
			).length;
			const result = evaluateMilestone(
				{
					totalCompletedSessions: total,
					currentStreakDays: this.streak,
					latestSessionMs
				},
				this.latches
			);
			this.latches = result.latches;
			void setMetaValue(LATCHES_META_ID, result.latches);
			if (result.milestone) {
				this.milestone = result.milestone;
				if (app.prefs.hapticsEnabled) haptic('celebrate');
			} else {
				this.streakRecord =
					app.prefs.celebrateRecordsEnabled && isStreakRecord(this.streak, previousBest);
			}
		});
	}

	// ---------- Ghost session (tab closed mid-run) ----------

	private detectGhost(sessions: FocusSession[]): void {
		const live = sessions.filter((s) => s.status === 'running' || s.status === 'paused');
		for (const s of live) {
			const isBreak = isBreakPhase(s.phase ?? 'work');
			const age = Date.now() - new Date(s.startedAt ?? 0).getTime();
			const breakOver = isBreak && ghostElapsedMs(s, new Date()) >= (s.targetMs ?? 0);
			// Newest first: only the latest one can be the session left open.
			if (!this.ghost && this.idle && s.id !== this.session?.id && age <= GHOST_MAX_AGE_MS && !breakOver) {
				this.ghost = s;
			} else if (s.id !== this.session?.id) {
				if (isBreak) void removeSession(s.id);
				else void saveSession(skipSession({ ...s, segmentStartedAt: null }, new Date()));
			}
		}
	}

	/** What the resume dialog shows: time left, or time done when counting up. */
	ghostTime = $derived.by(() => {
		const g = this.ghost;
		if (!g) return '';
		const elapsed = ghostElapsedMs(g, new Date());
		return formatMs(g.targetMs != null ? g.targetMs - elapsed : elapsed);
	});

	resumeGhost(): void {
		const g = this.ghost;
		if (!g) return;
		this.ghost = null;
		this.mode = g.mode;
		this.waiting = false;
		const now = new Date();
		const elapsedMs = ghostElapsedMs(g, now);
		this.session = { ...g, status: 'running', elapsedMs, segmentStartedAt: now.toISOString() };
		void this.restoreLinkedTask(g.taskId);
		if (g.targetMs != null && elapsedMs >= g.targetMs) {
			// Finished while away: credit it honestly.
			this.onPhaseAutoCompleted();
			return;
		}
		this.persistSession();
		this.ambient.enter();
		this.refreshDisplay();
	}

	private async restoreLinkedTask(taskId: string | null): Promise<void> {
		// The session decides, also when it has no task.
		this.activeTask = null;
		if (!taskId) return;
		this.activeTask = (await listAllTasks()).find((x) => x.id === taskId) ?? null;
	}

	discardGhost(): void {
		const g = this.ghost;
		if (!g) return;
		this.ghost = null;
		if (isBreakPhase(g.phase ?? 'work')) {
			void removeSession(g.id);
			return;
		}
		const now = new Date();
		void saveSession({ ...skipSession(g, now), elapsedMs: ghostElapsedMs(g, now) });
		notifyMutation();
		this.reevaluateStatsSoon();
	}

	// ---------- Task linking ----------

	setActiveTask(task: Task | null): void {
		this.activeTask = task;
		if (this.session && (this.session.status === 'running' || this.session.status === 'paused')) {
			this.session = { ...this.session, taskId: task?.id ?? null };
			this.persistSession();
		}
	}

	// ---------- Journal ----------

	saveJournal(rating: 1 | 2 | 3 | 4 | 5, note: string): void {
		const p = this.journalPrompt;
		if (!p) return;
		this.journalPrompt = null;
		void listSessions().then(async (sessions) => {
			const rec = sessions.find((s) => s.id === p.sessionId);
			if (!rec) return;
			// Newer than the copy already synced, or the cloud would win over the note.
			const updatedAt = new Date().toISOString();
			await saveSession({ ...rec, journal: note, satisfactionRating: rating, updatedAt });
			notifyMutation();
		});
	}

	dismissJournal(): void {
		this.journalPrompt = null;
	}

	dismissMilestone(): void {
		this.milestone = null;
	}

	dismissStreakRecord(): void {
		this.streakRecord = false;
	}

	// ---------- Notifications ----------

	async requestNotifications(): Promise<boolean> {
		if (!browser || !('Notification' in window)) return false;
		if (Notification.permission === 'granted') return true;
		const result = await Notification.requestPermission();
		return result === 'granted';
	}

	soundscapeChanged(): void {
		this.ambient.soundscapeChanged();
	}

	// ---------- Ticker / display ----------

	private startTicker(): void {
		this.stopTicker();
		this.ticker = setInterval(() => this.onTick(), 250);
		document.addEventListener('visibilitychange', () => {
			if (document.visibilityState !== 'visible') return;
			this.ambient.onVisible();
			this.onTick(true);
		});
	}

	private stopTicker(): void {
		if (this.ticker) clearInterval(this.ticker);
		this.ticker = null;
	}

	private persistSession(): void {
		if (!this.session) return;
		notifyMutation();
		void saveSession($state.snapshot(this.session));
	}

	private persistCycle(): void {
		const persisted: PersistedCycle = $state.snapshot({
			...this.cycle,
			lastActivityDateKey: dateKey(new Date())
		});
		void setMetaValue(CYCLE_META_ID, persisted);
	}

	private refreshDisplay(): void {
		const s = this.session;
		if (!s || s.status === 'idle') {
			this.displayTime = formatMs(s?.targetMs ?? 0);
		} else if (s.targetMs != null) {
			this.displayTime = formatMs(remainingMs(s, new Date()) ?? 0);
		} else {
			this.displayTime = formatMs(liveElapsedMs(s, new Date()));
		}
	}
}

export const focus = new FocusController();
