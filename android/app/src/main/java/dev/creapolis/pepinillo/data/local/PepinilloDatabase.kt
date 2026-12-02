package dev.creapolis.pepinillo.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.creapolis.pepinillo.data.local.dao.DailyStatsDao
import dev.creapolis.pepinillo.data.local.dao.FocusSessionDao
import dev.creapolis.pepinillo.data.local.dao.PreferenceSyncDao
import dev.creapolis.pepinillo.data.local.dao.ProductivityReportDao
import dev.creapolis.pepinillo.data.local.dao.SubtaskDao
import dev.creapolis.pepinillo.data.local.dao.TaskDao
import dev.creapolis.pepinillo.data.local.dao.UserDao
import dev.creapolis.pepinillo.data.local.entity.DailyStatsEntity
import dev.creapolis.pepinillo.data.local.entity.FocusSessionEntity
import dev.creapolis.pepinillo.data.local.entity.PreferenceSyncEntity
import dev.creapolis.pepinillo.data.local.entity.ProductivityReportEntity
import dev.creapolis.pepinillo.data.local.entity.SubtaskEntity
import dev.creapolis.pepinillo.data.local.entity.TaskEntity
import dev.creapolis.pepinillo.data.local.entity.UserEntity

@Database(
    entities = [
        TaskEntity::class,
        FocusSessionEntity::class,
        DailyStatsEntity::class,
        SubtaskEntity::class,
        ProductivityReportEntity::class,
        UserEntity::class,
        PreferenceSyncEntity::class,
    ],
    version = 16,
    exportSchema = true,
)

abstract class PepinilloDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun focusSessionDao(): FocusSessionDao
    abstract fun dailyStatsDao(): DailyStatsDao
    abstract fun subtaskDao(): SubtaskDao
    abstract fun productivityReportDao(): ProductivityReportDao
    abstract fun userDao(): UserDao
    abstract fun preferenceSyncDao(): PreferenceSyncDao

    /**
     * Atomically record a focus session and its daily-stats update.
     *
     * Both writes succeed or fail together — partial state (session without stats,
     * or stats without session) is impossible. Pass null for [updatedStats] when
     * the session is a break phase that should not affect daily totals; in that
     * case only the session row is inserted (still inside its own transaction for
     * consistency with the work-session path).
     */
    @Transaction
    suspend fun recordSessionAtomic(
        session: FocusSessionEntity,
        updatedStats: DailyStatsEntity?,
    ) {
        focusSessionDao().insertSession(session)
        updatedStats?.let { dailyStatsDao().upsert(it) }
    }

    /**
     * Atomically replace the sync-managed snapshot: wipe tasks, subtasks, sessions,
     * daily stats, and preference-sync metadata, then upsert the fetched server data.
     * All deletes and inserts succeed or fail together — a crash mid-apply cannot
     * leave an empty or partial database.
     */
    @Transaction
    suspend fun replaceSyncSnapshot(
        tasks: List<TaskEntity>,
        subtasks: List<SubtaskEntity>,
        sessions: List<FocusSessionEntity>,
    ) {
        taskDao().deleteAll()
        subtaskDao().deleteAll()
        focusSessionDao().deleteAll()
        dailyStatsDao().deleteAll()
        preferenceSyncDao().deleteAll()

        if (tasks.isNotEmpty()) {
            taskDao().upsertAll(tasks)
        }
        if (subtasks.isNotEmpty()) {
            subtaskDao().insertAll(subtasks)
        }
        if (sessions.isNotEmpty()) {
            focusSessionDao().upsertSessions(sessions)
        }

        // A1: the wipe above deleted every daily_stats row. Rebuild them from the
        // snapshot so free-tier users (whose stats pull is entitlement-gated) keep
        // streaks/history, and tasksCompleted/longestSessionMinutes survive (the
        // server stats DTO does not carry them). Server-derived rows are clean.
        val recomputed = recomputeDailyStats(sessions, tasks, System.currentTimeMillis())
        for (row in recomputed) {
            dailyStatsDao().upsert(row)
        }
    }

    /**
     * Atomically wipe ALL user-owned data from every table.
     *
     * Called on logout and account-delete to prevent cross-account data leaks: the next
     * login would otherwise run [SyncEngine.initialUpload] and push the previous user's
     * local rows into the new account. All deletes succeed or fail together — a crash
     * mid-wipe cannot leave a partial database that mixes accounts.
     */
    @Transaction
    suspend fun clearAllUserData() {
        taskDao().deleteAll()
        subtaskDao().deleteAll()
        focusSessionDao().deleteAll()
        dailyStatsDao().deleteAll()
        productivityReportDao().deleteAll()
        preferenceSyncDao().deleteAll()
        userDao().deleteAll()
    }

    companion object {
        /**
         * v14 → v15: add `planned_date` to `tasks` (issue #991 S1) and backfill
         * the upgrade cohort: rows that were "in today's list" under the legacy
         * boolean start with plannedDate = today (local start of day). The
         * boolean is left in place for sync compat; the unified «Hoy» rule
         * lives in domain/tasks/TaskPlanning.kt.
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE tasks ADD COLUMN planned_date INTEGER DEFAULT NULL",
                )
                val todayStart = java.util.Calendar.getInstance().let { cal ->
                    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                    cal.set(java.util.Calendar.MINUTE, 0)
                    cal.set(java.util.Calendar.SECOND, 0)
                    cal.set(java.util.Calendar.MILLISECOND, 0)
                    cal.timeInMillis
                }
                db.execSQL(
                    "UPDATE tasks SET planned_date = ? WHERE scheduled_for_today = 1 AND planned_date IS NULL",
                    arrayOf<Any>(todayStart),
                )
            }
        }

        /**
         * 15 → 16 (#1082): rebuild `users` without the orphaned `birthDate`
         * column. The published 3.1.0 cohort (versionCodes 30/31, pre-#1081
         * amendment) carries the original `MIGRATION_12_13`, which created the
         * table WITH `birthDate`; Room never revalidates tables in production,
         * so every device that updates lands on v15 with the physical schema
         * diverging from the declared one forever. Same rebuild pattern as the
         * amended 12 → 13: the INSERT names its columns explicitly, so the
         * orphan `birthDate` (if present) is simply not copied.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS users_new (
                        id TEXT NOT NULL,
                        email TEXT NOT NULL,
                        name TEXT NOT NULL,
                        imageUrl TEXT,
                        subscriptionTier TEXT NOT NULL,
                        subscriptionExpiresAt TEXT,
                        emailVerified INTEGER NOT NULL,
                        aiCreditsBalance INTEGER NOT NULL,
                        createdAt TEXT NOT NULL,
                        updatedAt TEXT NOT NULL,
                        cachedAt INTEGER NOT NULL,
                        PRIMARY KEY(id)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO users_new
                        (id, email, name, imageUrl, subscriptionTier, subscriptionExpiresAt,
                         emailVerified, aiCreditsBalance, createdAt, updatedAt, cachedAt)
                    SELECT
                        id, email, name, imageUrl, subscriptionTier, subscriptionExpiresAt,
                         emailVerified, aiCreditsBalance, createdAt, updatedAt, cachedAt
                    FROM users
                """.trimIndent())
                db.execSQL("DROP TABLE users")
                db.execSQL("ALTER TABLE users_new RENAME TO users")
            }
        }

        // No-op migration: schema change is metadata-only (added @ColumnInfo(defaultValue=...)
        // on UserEntity columns that already existed via MIGRATION_5_6 and MIGRATION_7_8).
        // Room still detects the schema-hash change, so this empty migration is the contract
        // that acknowledges it. Without it, upgrading from v8 crashes with
        // "A migration from 8 to 9 was required but not found".
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Intentionally empty — no SQL needed.
            }
        }

        /**
         * v9 → v10: add `is_deleted` and `updated_at` columns to `subtasks`.
         *
         * Required for subtask soft-delete support: offline subtask deletes and
         * completion toggles must be tracked as dirty so the next sync push can
         * propagate them, instead of being silently lost.
         */
        /**
         * v13 → v14: add `last_completed_at` to `tasks` (C2: recurring occurrences
         * count toward daily completions) and normalize legacy `due_date` values
         * written as UTC-midnight-of-local-date (C1) to canonical local midnight.
         */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE tasks ADD COLUMN last_completed_at INTEGER DEFAULT NULL",
                )
                val zone = java.util.TimeZone.getDefault()
                val cursor = db.query(
                    "SELECT id, due_date FROM tasks WHERE due_date IS NOT NULL AND due_date % 86400000 = 0",
                )
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val raw = cursor.getLong(1)
                    val fixed = normalizeLegacyDueDate(raw, zone)
                    if (fixed != raw) {
                        db.execSQL(
                            "UPDATE tasks SET due_date = ? WHERE id = ?",
                            arrayOf<Any>(fixed, id),
                        )
                    }
                }
                cursor.close()
            }
        }

        /**
         * v12 → v13: add `server_id` column to `subtasks` and rebuild `users`
         * without the dropped `birthDate` column. The entity dropped the field
         * at v13 but the original migration left it in the table, so strict
         * schema validation (MigrationTest, #1025) failed against 13.json.
         * Amending a merged migration is normally forbidden, but no release
         * ever shipped Room v13 (3.1.0 is unpublished; the published 3.0.x
         * predates v13), so no device has already run this migration.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE subtasks ADD COLUMN server_id INTEGER DEFAULT NULL",
                )
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS users_new (
                        id TEXT NOT NULL,
                        email TEXT NOT NULL,
                        name TEXT NOT NULL,
                        imageUrl TEXT,
                        subscriptionTier TEXT NOT NULL,
                        subscriptionExpiresAt TEXT,
                        emailVerified INTEGER NOT NULL,
                        aiCreditsBalance INTEGER NOT NULL,
                        createdAt TEXT NOT NULL,
                        updatedAt TEXT NOT NULL,
                        cachedAt INTEGER NOT NULL,
                        PRIMARY KEY(id)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO users_new
                        (id, email, name, imageUrl, subscriptionTier, subscriptionExpiresAt,
                         emailVerified, aiCreditsBalance, createdAt, updatedAt, cachedAt)
                    SELECT
                        id, email, name, imageUrl, subscriptionTier, subscriptionExpiresAt,
                         emailVerified, aiCreditsBalance, createdAt, updatedAt, cachedAt
                    FROM users
                """.trimIndent())
                db.execSQL("DROP TABLE users")
                db.execSQL("ALTER TABLE users_new RENAME TO users")
            }
        }

        /**
         * v11 → v12: add `updated_at` to `focus_sessions` for LWW session sync.
         * Existing rows inherit `created_at` so dirty-journal guards have a baseline timestamp.
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE focus_sessions ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "UPDATE focus_sessions SET updated_at = created_at WHERE updated_at = 0",
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Drop the redundant raw_payload column: it stored the entire AI report JSON alongside
                // the already-parsed columns (highlights/insights/recommendations) and was never read back.
                // Recreate the table (SQLite < 3.35 lacks ALTER TABLE DROP COLUMN).
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS productivity_reports_new (
                        id TEXT NOT NULL PRIMARY KEY,
                        period TEXT NOT NULL,
                        period_start INTEGER NOT NULL,
                        period_end INTEGER NOT NULL,
                        generated_at INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        highlights TEXT NOT NULL,
                        insights TEXT NOT NULL,
                        recommendations TEXT NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO productivity_reports_new
                        (id, period, period_start, period_end, generated_at, title, highlights, insights, recommendations)
                    SELECT
                        id, period, period_start, period_end, generated_at, title, highlights, insights, recommendations
                    FROM productivity_reports
                """.trimIndent())
                db.execSQL("DROP TABLE productivity_reports")
                db.execSQL("ALTER TABLE productivity_reports_new RENAME TO productivity_reports")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE subtasks ADD COLUMN is_deleted INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    "ALTER TABLE subtasks ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE users ADD COLUMN aiCreditsBalance INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS users (
                        id TEXT NOT NULL PRIMARY KEY,
                        email TEXT NOT NULL,
                        name TEXT NOT NULL,
                        imageUrl TEXT,
                        birthDate TEXT,
                        subscriptionTier TEXT NOT NULL DEFAULT 'free',
                        subscriptionExpiresAt TEXT,
                        emailVerified INTEGER NOT NULL DEFAULT 0,
                        createdAt TEXT NOT NULL DEFAULT '',
                        updatedAt TEXT NOT NULL DEFAULT '',
                        cachedAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS preference_sync_metadata (
                        key TEXT NOT NULL PRIMARY KEY,
                        updated_at INTEGER NOT NULL,
                        is_dirty INTEGER NOT NULL DEFAULT 1
                    )
                """.trimIndent())
                db.execSQL("ALTER TABLE daily_stats ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE daily_stats ADD COLUMN synced_at INTEGER")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS productivity_reports (
                        id TEXT NOT NULL PRIMARY KEY,
                        period TEXT NOT NULL,
                        period_start INTEGER NOT NULL,
                        period_end INTEGER NOT NULL,
                        generated_at INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        highlights TEXT NOT NULL,
                        insights TEXT NOT NULL,
                        recommendations TEXT NOT NULL,
                        raw_payload TEXT NOT NULL
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN was_completed INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN interruptions INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN pause_count INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN total_pause_millis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN pomodoro_number INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN journal_note TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN satisfaction_rating INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN target_duration_millis INTEGER DEFAULT NULL")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN due_date INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN scheduled_for_today INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN recurrence_rule TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN next_occurrence INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN is_recurring_template INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN recurring_template_id TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Add sync columns to tasks
                db.execSQL("ALTER TABLE tasks ADD COLUMN server_id INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE tasks ADD COLUMN is_deleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN synced_at INTEGER DEFAULT NULL")

                // Add sync columns to focus_sessions
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN is_dirty INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN synced_at INTEGER DEFAULT NULL")

                // Create subtasks table
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS subtasks (
                        id TEXT NOT NULL PRIMARY KEY,
                        task_id TEXT NOT NULL,
                        title TEXT NOT NULL,
                        is_completed INTEGER NOT NULL DEFAULT 0,
                        sort_order INTEGER NOT NULL DEFAULT 0,
                        is_dirty INTEGER NOT NULL DEFAULT 1,
                        FOREIGN KEY (task_id) REFERENCES tasks(id) ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_subtasks_task_id ON subtasks(task_id)")
            }
        }
    }
}

internal const val MILLIS_PER_DAY = 86_400_000L

/**
 * Rebuilds per-day [DailyStatsEntity] rows from a full snapshot of sessions + tasks.
 *
 * Used by [PepinilloDatabase.replaceSyncSnapshot] after a wipe: the wipe deletes every
 * daily_stats row and the server stats DTO does not carry tasksCompleted or
 * longestSessionMinutes, so without this free-tier users would permanently lose
 * streaks/history and entitled users would lose those two counters on every wipe.
 *
 * Semantics deliberately mirror [SessionRepository.recordSession]: sessions are bucketed
 * by local start-of-day, minutes are rounded (not truncated), break phases are skipped,
 * only completed work sessions count toward sessionsCompleted, and mode minutes go to
 * the matching bucket. Task occurrences count once per row per day.
 *
 * Produced rows are server-derived: clean (isDirty=false) with syncedAt=now.
 */
internal fun recomputeDailyStats(
    sessions: List<FocusSessionEntity>,
    tasks: List<TaskEntity>,
    now: Long,
): List<DailyStatsEntity> {
    val byDay = LinkedHashMap<Long, DailyStatsEntity>()
    for (s in sessions.sortedBy { it.startTime }) {
        if (s.phase == "ShortBreak" || s.phase == "LongBreak") continue
        if (s.durationMillis <= 0L || s.startTime <= 0L) continue
        val day = dbStartOfDay(s.startTime)
        val minutes = ((s.durationMillis + 30_000L) / 60_000L).toInt()
        val e = byDay[day] ?: DailyStatsEntity(date = day)
        byDay[day] = e.copy(
            totalMinutes = e.totalMinutes + minutes,
            sessionsCompleted = e.sessionsCompleted + if (s.wasCompleted) 1 else 0,
            longestSessionMinutes = maxOf(e.longestSessionMinutes, minutes),
            pomodoroMinutes = e.pomodoroMinutes + if (s.mode == "Pomodoro") minutes else 0,
            flowMinutes = e.flowMinutes + if (s.mode == "Flow") minutes else 0,
            blocksMinutes = e.blocksMinutes + if (s.mode == "Blocks") minutes else 0,
            stopwatchMinutes = e.stopwatchMinutes + if (s.mode == "Chrono") minutes else 0,
            isDirty = false,
            syncedAt = now,
        )
    }
    for (t in tasks) {
        val doneAt = t.completedAt ?: t.lastCompletedAt ?: continue
        if (!t.isCompleted && t.lastCompletedAt == null) continue
        val day = dbStartOfDay(doneAt)
        val e = byDay[day] ?: DailyStatsEntity(date = day)
        byDay[day] = e.copy(
            tasksCompleted = e.tasksCompleted + 1,
            isDirty = false,
            syncedAt = now,
        )
    }
    return byDay.values.toList()
}

/**
 * Converts a legacy `due_date` stored as UTC-midnight-of-local-date (C1) to the
 * canonical local-midnight encoding. Values that are not exact UTC midnights are
 * already canonical and pass through untouched.
 */
internal fun normalizeLegacyDueDate(utcMidnightMillis: Long, zone: java.util.TimeZone): Long {
    if (utcMidnightMillis % MILLIS_PER_DAY != 0L) return utcMidnightMillis
    val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
    utc.timeInMillis = utcMidnightMillis
    val local = java.util.Calendar.getInstance(zone)
    local.clear()
    local.set(
        utc.get(java.util.Calendar.YEAR),
        utc.get(java.util.Calendar.MONTH),
        utc.get(java.util.Calendar.DAY_OF_MONTH),
        0, 0, 0,
    )
    return local.timeInMillis
}

/**
 * Local start-of-day truncation. Intentional 3-line mirror of
 * SessionRepository.startOfDay (the canonical helper): this file must not depend
 * on the repository layer, so the truncation lives here too with identical semantics.
 */
private fun dbStartOfDay(millis: Long): Long {
    val cal = java.util.Calendar.getInstance(java.util.TimeZone.getDefault())
    cal.timeInMillis = millis
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}
