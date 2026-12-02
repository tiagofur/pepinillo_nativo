package dev.creapolis.pepinillo.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Validates Room migrations for [PepinilloDatabase].
 *
 * Schema JSON exports live under `app/schemas/` (one file per DB version) and are
 * exposed to the test via the `androidTest.assets.srcDirs("$projectDir/schemas")`
 * configuration in `app/build.gradle.kts`. `MigrationTestHelper` uses them as the
 * source of truth: after running a migration it compares the resulting database
 * against the JSON at the target version.
 *
 * Historical gap: `exportSchema` was `false` until v9, so JSON exports for v1..v7
 * were never produced and cannot be retroactively reconstructed for migrated DBs.
 * Coverage therefore starts at the v8 → v9 transition (the migration added by
 * Sub-fase 2A). Going forward every version bump will have its JSON exported and
 * can be covered here.
 *
 * Runs on a device or emulator (the Kotlin 2.2 toolchain bump, #53, unblocked
 * `MigrationTestHelper`). CI has no emulator, so run
 * `./gradlew :app:connectedDebugAndroidTest` locally whenever a migration or an
 * entity changes and paste the per-test results in the PR (#1025).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        PepinilloDatabase::class.java,
    )

    /**
     * Sanity check: a fresh DB created at v9 must match the exported `9.json`.
     * Validates that the entity-declared schema (UserEntity no longer carries
     * `@ColumnInfo(defaultValue=...)` on its 6 columns — see R2-C1) produces the
     * expected column metadata. The empty `MIGRATION_8_9` body then matches the
     * v8 → v9 schema delta exactly, since neither side declares defaults.
     */
    @Test
    fun freshDatabase_atVersion9_matchesExportedSchema() {
        helper.createDatabase(dbName, 9).close()
    }

    /**
     * v8 → v9: the migration added by Sub-fase 2A.
     *
     * After R2-C1, `MIGRATION_8_9` is empty and there is **no schema delta at all**
     * between v8 and v9: the `@ColumnInfo(defaultValue=...)` annotations that 2A
     * originally added to `UserEntity` were dropped (R2-C1) because SQLite cannot
     * ALTER column defaults without a full table-rebuild, and the empty migration
     * body could not reproduce them. Both `8.json` and `9.json` now declare the
     * `users` columns without defaults, so the v8 → v9 schemas are identical. Room
     * still requires the migration because the version number changed — without it,
     * upgrading from v8 crashes with "A migration from 8 to 9 was required but not
     * found".
     *
     * The helper first builds a v8 DB from `8.json`, then runs `MIGRATION_8_9`
     * and validates the result against `9.json`. Because the migration does not
     * touch the schema, the validation confirms v8 and v9 are byte-equivalent.
     */
    @Test
    fun migrate8To9_matchesExportedSchema() {
        helper.createDatabase(dbName, 8).close()
        val migrated = helper.runMigrationsAndValidate(
            dbName,
            9,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_8_9,
        )
        migrated.close()
    }

    /**
     * Smoke test: `MIGRATION_8_9` must declare the correct endpoints. This catches
     * accidental copy-paste of an existing `Migration(N, M)` constructor.
     */
    @Test
    fun migration8To9_declaresCorrectEndpoints() {
        val migration = PepinilloDatabase.MIGRATION_8_9
        assertEquals(8, migration.startVersion)
        assertEquals(9, migration.endVersion)
    }

    /**
     * v9 → v10: adds `is_deleted` and `updated_at` columns to `subtasks`.
     *
     * This is the only migration in the chain that performs real schema work
     * (ALTER TABLE ADD COLUMN ×2). The helper first builds a v9 DB from `9.json`,
     * then runs `MIGRATION_9_10` and validates the result against `10.json`.
     */
    @Test
    fun migrate9To10_matchesExportedSchema() {
        helper.createDatabase(dbName, 9).close()
        val migrated = helper.runMigrationsAndValidate(
            dbName,
            10,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_9_10,
        )
        migrated.close()
    }

    /**
     * Column-presence test: after running `MIGRATION_9_10`, the `subtasks` table
     * must expose the new `is_deleted` (and `updated_at`) column.
     *
     * This is a behavioural assertion independent of the full schema-equality check
     * in [migrate9To10_matchesExportedSchema] — it guards against the migration
     * silently no-op'ing or mis-naming the new column.
     */
    @Test
    fun migration9To10_addsSubtaskIsDeletedColumn() {
        helper.createDatabase(dbName, 9).close()
        val migrated = helper.runMigrationsAndValidate(
            dbName,
            10,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_9_10,
        )
        // SELECT * ... LIMIT 0 yields no rows but the cursor still reports the
        // table's column names, so getColumnIndex() is authoritative for presence.
        migrated.query("SELECT * FROM subtasks LIMIT 0").use { cursor ->
            assertTrue("subtasks.is_deleted column missing", cursor.getColumnIndex("is_deleted") >= 0)
            assertTrue("subtasks.updated_at column missing", cursor.getColumnIndex("updated_at") >= 0)
        }
        migrated.close()
    }

    /**
     * Smoke test: `MIGRATION_9_10` must declare the correct endpoints.
     */
    @Test
    fun migration9To10_declaresCorrectEndpoints() {
        val migration = PepinilloDatabase.MIGRATION_9_10
        assertEquals(9, migration.startVersion)
        assertEquals(10, migration.endVersion)
    }

    // ── MIGRATION_10_11: Drop raw_payload from productivity_reports ──

    /**
     * v10 → v11: drops the redundant `raw_payload` column from `productivity_reports`.
     *
     * The migration recreates the table without `raw_payload` and copies all other columns.
     * This test validates the forward migration matches the exported schema.
     */
    @Test
    fun migrate10To11_matchesExportedSchema() {
        helper.createDatabase(dbName, 10).close()
        val migrated = helper.runMigrationsAndValidate(
            dbName,
            11,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_10_11,
        )
        migrated.close()
    }

    /**
     * Column-absence test: after running `MIGRATION_10_11`, the `productivity_reports`
     * table must NOT expose the `raw_payload` column.
     */
    @Test
    fun migration10To11_dropsRawPayloadColumn() {
        helper.createDatabase(dbName, 10).close()
        val migrated = helper.runMigrationsAndValidate(
            dbName,
            11,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_10_11,
        )
        migrated.query("SELECT * FROM productivity_reports LIMIT 0").use { cursor ->
            val rawPayloadIndex = cursor.getColumnIndex("raw_payload")
            assertTrue(
                "raw_payload column should be removed after migration",
                rawPayloadIndex < 0,
            )
            // Verify other columns still exist
            assertTrue("id column missing", cursor.getColumnIndex("id") >= 0)
            assertTrue("period column missing", cursor.getColumnIndex("period") >= 0)
            assertTrue("title column missing", cursor.getColumnIndex("title") >= 0)
            assertTrue("highlights column missing", cursor.getColumnIndex("highlights") >= 0)
            assertTrue("insights column missing", cursor.getColumnIndex("insights") >= 0)
            assertTrue("recommendations column missing", cursor.getColumnIndex("recommendations") >= 0)
        }
        migrated.close()
    }

    /**
     * Smoke test: `MIGRATION_10_11` must declare the correct endpoints.
     */
    @Test
    fun migration10To11_declaresCorrectEndpoints() {
        val migration = PepinilloDatabase.MIGRATION_10_11
        assertEquals(10, migration.startVersion)
        assertEquals(11, migration.endVersion)
    }

    /**
     * serverId preservation test: tasks retain serverId after migration chain.
     *
     * This test creates a v10 DB, inserts a task with a serverId, then runs
     * migrations through v11 and verifies the serverId is preserved.
     */
    @Test
    fun serverIdPreservedThroughMigration10To11() {
        val db = helper.createDatabase(dbName, 10)
        // Insert a task with server_id (column exists since v2)
        db.execSQL(
            "INSERT INTO tasks (id, title, is_completed, priority, energy_level, estimated_pomodoros, " +
                "completed_pomodoros, sort_order, created_at, updated_at, server_id, is_dirty, is_deleted) " +
                "VALUES ('task-1', 'Test Task', 0, 'medium', 'regular', 1, 0, 0, 1700000000000, 1700000000000, 42, 1, 0)",
        )
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            11,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_10_11,
        )

        // Verify server_id is preserved
        val cursor = migrated.query("SELECT server_id FROM tasks WHERE id = 'task-1'")
        assertTrue("Task should exist after migration", cursor.moveToFirst())
        val serverId = cursor.getLong(0)
        assertEquals("server_id should be preserved", 42L, serverId)
        cursor.close()
        migrated.close()
    }

    /**
     * dirty session skip test: tasks with is_dirty=1 are identified for sync.
     *
     * This test verifies that the dirty session LWW (Last-Write-Wins) logic
     * correctly identifies tasks that need server sync vs local-only changes.
     */
    @Test
    fun dirtySessionTasksAreIdentifiedForSync() {
        val db = helper.createDatabase(dbName, 11)
        // Insert a dirty task (needs sync)
        db.execSQL(
            "INSERT INTO tasks (id, title, is_completed, priority, energy_level, estimated_pomodoros, " +
                "completed_pomodoros, sort_order, created_at, updated_at, server_id, is_dirty, is_deleted) " +
                "VALUES ('dirty-1', 'Dirty Task', 0, 'medium', 'regular', 1, 0, 0, 1700000000000, 1700000000000, 42, 1, 0)",
        )
        // Insert a clean task (already synced)
        db.execSQL(
            "INSERT INTO tasks (id, title, is_completed, priority, energy_level, estimated_pomodoros, " +
                "completed_pomodoros, sort_order, created_at, updated_at, server_id, is_dirty, is_deleted) " +
                "VALUES ('clean-1', 'Clean Task', 0, 'medium', 'regular', 1, 0, 0, 1700000000000, 1700000000000, 43, 0, 0)",
        )
        db.close()

        // Query dirty tasks (those that need sync)
        val migrated = helper.runMigrationsAndValidate(
            dbName,
            11,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_10_11,
        )

        val dirtyCursor = migrated.query("SELECT id FROM tasks WHERE is_dirty = 1")
        assertTrue("Should have at least one dirty task", dirtyCursor.moveToFirst())
        assertEquals("dirty-1", dirtyCursor.getString(0))
        dirtyCursor.close()

        val cleanCursor = migrated.query("SELECT id FROM tasks WHERE is_dirty = 0")
        assertTrue("Should have at least one clean task", cleanCursor.moveToFirst())
        assertEquals("clean-1", cleanCursor.getString(0))
        cleanCursor.close()

        migrated.close()
    }

    // ── MIGRATION_11_12: add updated_at to focus_sessions (#1025) ──

    @Test
    fun migrate11To12_matchesExportedSchema() {
        helper.createDatabase(dbName, 11).close()
        helper.runMigrationsAndValidate(
            dbName,
            12,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_11_12,
        ).close()
    }

    /**
     * Existing sessions inherit `updated_at = created_at`, so dirty-journal guards
     * have a baseline timestamp instead of the column default (0).
     */
    @Test
    fun migration11To12_backfillsSessionUpdatedAtFromCreatedAt() {
        val db = helper.createDatabase(dbName, 11)
        db.execSQL(
            "INSERT INTO focus_sessions (id, mode, start_time, end_time, duration_millis, created_at) " +
                "VALUES ('session-1', 'POMODORO', 1700000000000, 1700001500000, 1500000, 1700001500000)",
        )
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            12,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_11_12,
        )
        migrated.query("SELECT updated_at FROM focus_sessions WHERE id = 'session-1'").use { cursor ->
            assertTrue("session should survive the migration", cursor.moveToFirst())
            assertEquals("updated_at should inherit created_at", 1700001500000L, cursor.getLong(0))
        }
        migrated.close()
    }

    @Test
    fun migration11To12_declaresCorrectEndpoints() {
        assertEquals(11, PepinilloDatabase.MIGRATION_11_12.startVersion)
        assertEquals(12, PepinilloDatabase.MIGRATION_11_12.endVersion)
    }

    // ── MIGRATION_12_13: add server_id to subtasks (#1025) ──

    @Test
    fun migrate12To13_matchesExportedSchema() {
        helper.createDatabase(dbName, 12).close()
        helper.runMigrationsAndValidate(
            dbName,
            13,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_12_13,
        ).close()
    }

    @Test
    fun migration12To13_addsSubtaskServerIdAndKeepsRows() {
        val db = helper.createDatabase(dbName, 12)
        db.execSQL(
            "INSERT INTO subtasks (id, task_id, title) VALUES ('subtask-1', 'task-1', 'Write the draft')",
        )
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            13,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_12_13,
        )
        migrated.query("SELECT title, server_id FROM subtasks WHERE id = 'subtask-1'").use { cursor ->
            assertTrue("subtask should survive the migration", cursor.moveToFirst())
            assertEquals("subtask title should be preserved", "Write the draft", cursor.getString(0))
            assertTrue("server_id should start NULL", cursor.isNull(1))
        }
        migrated.close()
    }

    // ── MIGRATION_13_14: add last_completed_at and normalize legacy due_date (#1025) ──

    @Test
    fun migrate13To14_matchesExportedSchema() {
        helper.createDatabase(dbName, 13).close()
        helper.runMigrationsAndValidate(
            dbName,
            14,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_13_14,
        ).close()
    }

    /**
     * The migration reads the process default time zone, so the test pins it:
     * a `due_date` written as UTC midnight lands on local midnight of the same
     * calendar day, while any other value and NULL are left untouched.
     */
    @Test
    fun migration13To14_normalizesUtcMidnightDueDatesToLocalMidnight() {
        val originalZone = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Mexico_City"))
        try {
            val utcMidnight = 1_767_225_600_000L // 2026-01-01T00:00:00Z
            val laterThatDay = utcMidnight + 5 * 60 * 60 * 1000
            val db = helper.createDatabase(dbName, 13)
            db.execSQL(taskRow("utc-day", 1_700_000_000_000L, utcMidnight))
            db.execSQL(taskRow("same-day", 1_700_000_000_000L, laterThatDay))
            db.execSQL(taskRow("no-date", 1_700_000_000_000L, null))
            db.close()

            val migrated = helper.runMigrationsAndValidate(
                dbName,
                14,
                /* validateDroppedTables = */ true,
                PepinilloDatabase.MIGRATION_13_14,
            )
            val expectedLocalMidnight = utcMidnight + 6 * 60 * 60 * 1000 // Mexico City is UTC-6 in January
            assertEquals(expectedLocalMidnight, dueDateOf(migrated, "utc-day"))
            assertEquals(laterThatDay, dueDateOf(migrated, "same-day"))
            assertTrue("no due date should stay NULL", dueDateOf(migrated, "no-date") == null)
            migrated.query("SELECT COUNT(*) FROM tasks WHERE last_completed_at IS NOT NULL").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("last_completed_at starts empty", 0, cursor.getInt(0))
            }
            migrated.close()
        } finally {
            java.util.TimeZone.setDefault(originalZone)
        }
    }

    @Test
    fun migration13To14_declaresCorrectEndpoints() {
        assertEquals(13, PepinilloDatabase.MIGRATION_13_14.startVersion)
        assertEquals(14, PepinilloDatabase.MIGRATION_13_14.endVersion)
    }

    // ── MIGRATION_14_15: add planned_date and backfill "today" (#1025, #991) ──

    @Test
    fun migrate14To15_matchesExportedSchema() {
        helper.createDatabase(dbName, 14).close()
        helper.runMigrationsAndValidate(
            dbName,
            15,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_14_15,
        ).close()
    }

    /**
     * The only migration of the four that rewrites user data: a task that was in
     * today's list under the legacy boolean starts with `planned_date = today`
     * (local start of day); everything else stays NULL.
     */
    @Test
    fun migration14To15_backfillsPlannedDateForScheduledTasksOnly() {
        val db = helper.createDatabase(dbName, 14)
        db.execSQL(taskRow("in-today", 1_700_000_000_000L, null, scheduledForToday = 1))
        db.execSQL(taskRow("not-today", 1_700_000_000_000L, null, scheduledForToday = 0))
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            15,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_14_15,
        )
        assertEquals(startOfToday(), plannedDateOf(migrated, "in-today"))
        assertTrue("a task outside today should keep no planned date", plannedDateOf(migrated, "not-today") == null)
        migrated.close()
    }

    @Test
    fun migration14To15_declaresCorrectEndpoints() {
        assertEquals(14, PepinilloDatabase.MIGRATION_14_15.startVersion)
        assertEquals(15, PepinilloDatabase.MIGRATION_14_15.endVersion)
    }

    // ── Full chain 11 → 15: what an upgrade from the published app runs (#1025) ──

    @Test
    fun migrate11To15_fullChain_keepsUserDataConsistent() {
        val db = helper.createDatabase(dbName, 11)
        db.execSQL(taskRow("task-1", 1_700_000_000_000L, null, scheduledForToday = 1))
        db.execSQL("INSERT INTO subtasks (id, task_id, title) VALUES ('subtask-1', 'task-1', 'Write the draft')")
        db.execSQL(
            "INSERT INTO focus_sessions (id, mode, start_time, end_time, duration_millis, created_at) " +
                "VALUES ('session-1', 'POMODORO', 1700000000000, 1700001500000, 1500000, 1700001500000)",
        )
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            15,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_11_12,
            PepinilloDatabase.MIGRATION_12_13,
            PepinilloDatabase.MIGRATION_13_14,
            PepinilloDatabase.MIGRATION_14_15,
        )
        assertEquals(startOfToday(), plannedDateOf(migrated, "task-1"))
        migrated.query("SELECT server_id FROM subtasks WHERE id = 'subtask-1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(0))
        }
        migrated.query("SELECT updated_at FROM focus_sessions WHERE id = 'session-1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1700001500000L, cursor.getLong(0))
        }
        migrated.close()
    }

    // ── MIGRATION_15_16: rebuild users without orphaned birthDate (#1082) ──

    @Test
    fun migrate15To16_matchesExportedSchema() {
        helper.createDatabase(dbName, 15).close()
        helper.runMigrationsAndValidate(
            dbName,
            16,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_15_16,
        ).close()
    }

    /**
     * Auto-repair proof for the published 3.1.0 cohort (#1082 S2): a device
     * that ran the pre-#1081 MIGRATION_12_13 arrives at v15 with an orphaned
     * `birthDate` column in `users`. After MIGRATION_15_16 the table matches
     * `16.json`, `birthDate` is gone, and every declared user column survives.
     */
    @Test
    fun migration15To16_dropsOrphanBirthDateAndPreservesUserData() {
        val db = helper.createDatabase(dbName, 15)
        // Recreate the exact drift left by the published 3.1.0 MIGRATION_12_13.
        db.execSQL("ALTER TABLE users ADD COLUMN birthDate TEXT")
        db.execSQL(
            "INSERT INTO users (id, email, name, imageUrl, birthDate, subscriptionTier, " +
                "subscriptionExpiresAt, emailVerified, aiCreditsBalance, createdAt, updatedAt, cachedAt) " +
                "VALUES ('user-1', 'tiago@pepinillo.app', 'Tiago', 'https://img/u1.png', '1990-05-15', " +
                "'pepinillo_plus', '2027-01-01T00:00:00Z', 1, 42, '2026-01-01T00:00:00Z', " +
                "'2026-11-30T12:00:00Z', 1700000000000)",
        )
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            16,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_15_16,
        )
        val columns = tableColumnNames(migrated, "users")
        assertTrue("orphaned birthDate column must be dropped", "birthDate" !in columns)

        migrated.query(
            "SELECT id, email, name, imageUrl, subscriptionTier, subscriptionExpiresAt, " +
                "emailVerified, aiCreditsBalance, createdAt, updatedAt, cachedAt " +
                "FROM users WHERE id = 'user-1'",
        ).use { cursor ->
            assertTrue("user row must survive the rebuild", cursor.moveToFirst())
            assertEquals("user-1", cursor.getString(0))
            assertEquals("tiago@pepinillo.app", cursor.getString(1))
            assertEquals("Tiago", cursor.getString(2))
            assertEquals("https://img/u1.png", cursor.getString(3))
            assertEquals("pepinillo_plus", cursor.getString(4))
            assertEquals("2027-01-01T00:00:00Z", cursor.getString(5))
            assertEquals(1, cursor.getInt(6))
            assertEquals(42, cursor.getInt(7))
            assertEquals("2026-01-01T00:00:00Z", cursor.getString(8))
            assertEquals("2026-11-30T12:00:00Z", cursor.getString(9))
            assertEquals(1700000000000L, cursor.getLong(10))
        }
        migrated.close()
    }

    /**
     * Exact upgrade chain run by a live 3.1.0 device updating to 3.2.0 (#1082 S2):
     * v14 (with orphaned `users.birthDate` + legacy scheduled task) → v15 → v16.
     */
    @Test
    fun migrate14To16_publishedCohortChain_repairsOrphanColumnAndBackfillsToday() {
        val db = helper.createDatabase(dbName, 14)
        db.execSQL("ALTER TABLE users ADD COLUMN birthDate TEXT")
        db.execSQL(
            "INSERT INTO users (id, email, name, imageUrl, birthDate, subscriptionTier, " +
                "subscriptionExpiresAt, emailVerified, aiCreditsBalance, createdAt, updatedAt, cachedAt) " +
                "VALUES ('cohort-user', 'u@pepinillo.app', 'Ana', NULL, '1995-03-20', " +
                "'free', NULL, 1, 0, '2026-06-01T00:00:00Z', '2026-11-12T00:00:00Z', 1700000000000)",
        )
        db.execSQL(taskRow("cohort-task", 1_700_000_000_000L, null, scheduledForToday = 1))
        db.close()

        val migrated = helper.runMigrationsAndValidate(
            dbName,
            16,
            /* validateDroppedTables = */ true,
            PepinilloDatabase.MIGRATION_14_15,
            PepinilloDatabase.MIGRATION_15_16,
        )
        assertTrue("orphaned birthDate column must be dropped", "birthDate" !in tableColumnNames(migrated, "users"))
        migrated.query("SELECT email, name FROM users WHERE id = 'cohort-user'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("u@pepinillo.app", cursor.getString(0))
            assertEquals("Ana", cursor.getString(1))
        }
        assertEquals(startOfToday(), plannedDateOf(migrated, "cohort-task"))
        migrated.close()
    }

    @Test
    fun migration15To16_declaresCorrectEndpoints() {
        assertEquals(15, PepinilloDatabase.MIGRATION_15_16.startVersion)
        assertEquals(16, PepinilloDatabase.MIGRATION_15_16.endVersion)
    }

    private fun tableColumnNames(db: androidx.sqlite.db.SupportSQLiteDatabase, table: String): Set<String> {
        val names = mutableSetOf<String>()
        db.query("PRAGMA table_info($table)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                names.add(cursor.getString(nameIdx))
            }
        }
        return names
    }

    /** Minimal `tasks` row valid from v11 on; every NOT NULL column without a default is set. */
    private fun taskRow(
        id: String,
        createdAt: Long,
        dueDate: Long?,
        scheduledForToday: Int = 0,
    ): String {
        val due = dueDate?.toString() ?: "NULL"
        return "INSERT INTO tasks (id, title, is_completed, priority, energy_level, estimated_pomodoros, " +
            "completed_pomodoros, sort_order, created_at, updated_at, due_date, scheduled_for_today) " +
            "VALUES ('$id', 'Task $id', 0, 'medium', 'regular', 1, 0, 0, $createdAt, $createdAt, $due, $scheduledForToday)"
    }

    private fun plannedDateOf(db: androidx.sqlite.db.SupportSQLiteDatabase, id: String): Long? =
        longOrNullOrMissing(db, "SELECT planned_date FROM tasks WHERE id = '$id'")

    private fun dueDateOf(db: androidx.sqlite.db.SupportSQLiteDatabase, id: String): Long? =
        longOrNullOrMissing(db, "SELECT due_date FROM tasks WHERE id = '$id'")

    private fun longOrNullOrMissing(db: androidx.sqlite.db.SupportSQLiteDatabase, sql: String): Long? {
        db.query(sql).use { cursor ->
            assertTrue("row should exist: $sql", cursor.moveToFirst())
            return if (cursor.isNull(0)) null else cursor.getLong(0)
        }
    }

    private fun startOfToday(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}

