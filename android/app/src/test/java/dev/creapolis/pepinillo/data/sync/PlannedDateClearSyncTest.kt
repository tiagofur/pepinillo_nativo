package dev.creapolis.pepinillo.data.sync

import dev.creapolis.pepinillo.core.auth.AuthStore
import dev.creapolis.pepinillo.core.billing.SubscriptionManager
import dev.creapolis.pepinillo.core.billing.SubscriptionState
import dev.creapolis.pepinillo.core.billing.SubscriptionTier
import dev.creapolis.pepinillo.core.network.InitialUploadResponse
import dev.creapolis.pepinillo.core.network.NetworkModule
import dev.creapolis.pepinillo.core.network.NetworkResult
import dev.creapolis.pepinillo.core.network.PepinilloApiClient
import dev.creapolis.pepinillo.core.network.TaskDto
import dev.creapolis.pepinillo.core.network.TaskSyncRequest
import dev.creapolis.pepinillo.core.network.TaskSyncResponse
import dev.creapolis.pepinillo.data.local.dao.DailyStatsDao
import dev.creapolis.pepinillo.data.local.dao.FocusSessionDao
import dev.creapolis.pepinillo.data.local.dao.PreferenceSyncDao
import dev.creapolis.pepinillo.data.local.dao.SubtaskDao
import dev.creapolis.pepinillo.data.local.dao.TaskDao
import dev.creapolis.pepinillo.data.local.entity.TaskEntity
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Paths
import java.time.Instant

/**
 * Issue #1023 (S1/S4): «Quitar fecha» travels between devices. Android leg of
 * the shared case table (contracts/fixtures/planned-date-clear-cases-1023.json).
 * The pull merge applies the server plan as is — null clears it — instead of
 * keeping the local plan whenever the server sends none, and every upload
 * carries the plannedDate key, right after the user removed the plan.
 */
class PlannedDateClearSyncTest {

    private data class Case(
        val name: String,
        val kind: String,
        val local: String?,
        val wire: String?,
        val wireAbsent: Boolean,
        val expected: String?,
    )

    private fun buildEngine(
        taskDao: TaskDao,
        apiClient: PepinilloApiClient,
        subtaskDao: SubtaskDao = mockk(relaxed = true),
    ): SyncEngine {
        val preferences = mockk<UserPreferencesRepository>(relaxed = true)
        every { preferences.preferences } returns flowOf(UserPreferences())
        val authStore = mockk<AuthStore>(relaxed = true)
        every { authStore.getAccessToken() } returns "valid-token"
        val subscriptions = mockk<SubscriptionManager>(relaxed = true)
        every { subscriptions.subscriptionState } returns MutableStateFlow(
            SubscriptionState(tier = SubscriptionTier.EVERYWHERE_MONTHLY),
        )
        return SyncEngine(
            context = mockk(relaxed = true),
            taskDao = taskDao,
            subtaskDao = subtaskDao,
            sessionDao = mockk(relaxed = true),
            dailyStatsDao = mockk(relaxed = true),
            preferenceSyncDao = mockk(relaxed = true),
            userPreferencesRepository = preferences,
            apiClient = apiClient,
            authStore = authStore,
            settingsSyncEngine = mockk(relaxed = true),
            syncMetadataStore = mockk(relaxed = true),
            syncStatusManager = mockk(relaxed = true),
            subscriptionManager = subscriptions,
            syncLock = SyncLock(),
        )
    }

    /** Runs one push+pull cycle and returns the row the merge wrote back. */
    private suspend fun pullMerge(local: TaskEntity, server: TaskDto): TaskEntity {
        val taskDao = mockk<TaskDao>(relaxed = true)
        val apiClient = mockk<PepinilloApiClient>(relaxed = true)
        coEvery { taskDao.getDirtyTasks() } returns emptyList()
        coEvery { taskDao.getTaskById(local.id) } returns null
        coEvery { taskDao.getTaskByServerId(local.serverId!!) } returns local
        coEvery { apiClient.syncTasks(any()) } returns NetworkResult.Success(TaskSyncResponse(tasks = emptyList()))
        coEvery { apiClient.getTasks() } returns NetworkResult.Success(listOf(server))
        val written = slot<TaskEntity>()
        coEvery { taskDao.updateTask(capture(written)) } returns Unit

        buildEngine(taskDao, apiClient).syncTasks()

        coVerify(exactly = 1) { taskDao.updateTask(any()) }
        return written.captured
    }

    @Test
    fun `pull merge follows the shared planned-date table`() = runTest {
        val cases = loadCases().filter { it.kind == "download" }
        assertTrue("the table must carry download cases", cases.isNotEmpty())

        for (case in cases) {
            val serverId = 30
            val merged = pullMerge(
                local = TaskEntity(
                    id = "task-${case.name.hashCode()}", title = "Local", createdAt = 1000L, updatedAt = 1000L,
                    isDirty = false, serverId = serverId, scheduledForToday = false, sortOrder = 0,
                    plannedDate = case.local?.let(::noonUtc),
                ),
                server = TaskDto(
                    id = serverId, syncId = "task-${case.name.hashCode()}", title = "Server",
                    updatedAt = "2026-11-25T08:00:00Z", scheduledForToday = false, sortOrder = 1,
                    plannedDate = case.wire?.let { "${it}T12:00:00Z" },
                ),
            )
            assertEquals("case: ${case.name}", case.expected?.let(::noonUtc), merged.plannedDate)
        }
    }

    @Test
    fun `upload sends the plannedDate key even when the plan was removed`() = runTest {
        val taskDao = mockk<TaskDao>(relaxed = true)
        val subtaskDao = mockk<SubtaskDao>(relaxed = true)
        val apiClient = mockk<PepinilloApiClient>(relaxed = true)
        coEvery { taskDao.getDirtyTasks() } returns listOf(
            TaskEntity(id = "t-cleared", title = "Cleared", createdAt = 1000L, updatedAt = 2000L, isDirty = true, plannedDate = null),
        )
        coEvery { subtaskDao.getSubtasksForTaskSync(any()) } returns emptyList()
        val request = slot<TaskSyncRequest>()
        coEvery { apiClient.syncTasks(capture(request)) } returns NetworkResult.Success(TaskSyncResponse(tasks = emptyList()))

        buildEngine(taskDao, apiClient, subtaskDao).syncTasks()

        // The production Json is the one ContentNegotiation serializes the body with.
        val wire = NetworkModule.provideJson().encodeToString(TaskDto.serializer(), request.captured.tasks.single())
        assertTrue("the key must travel even as null: $wire", wire.contains("\"plannedDate\":null"))
    }

    @Test
    fun `initial upload converge applies the server plan instead of re-attaching the local one`() = runTest {
        val friday = noonUtc("2026-11-20")
        val local = TaskEntity(
            id = "task-c", title = "Local", createdAt = 1000L, updatedAt = 1000L,
            isDirty = false, scheduledForToday = false, sortOrder = 0, plannedDate = friday,
        )
        val taskDao = mockk<TaskDao>(relaxed = true)
        val apiClient = mockk<PepinilloApiClient>(relaxed = true)
        coEvery { taskDao.getAllTasksSync() } returns listOf(local)
        coEvery { taskDao.getDirtyTasks() } returns emptyList()
        coEvery { taskDao.getTaskById("task-c") } returns null
        coEvery { apiClient.initialUpload(any()) } returns NetworkResult.Success(
            InitialUploadResponse(
                tasks = listOf(
                    TaskDto(
                        id = 44, syncId = "task-c", title = "Local", updatedAt = "2026-11-25T08:00:00Z",
                        scheduledForToday = false, sortOrder = 0, plannedDate = null,
                    ),
                ),
                sessions = emptyList(),
                settings = emptyList(),
                serverTimestamp = "2026-11-25T08:00:00Z",
                hasExistingData = true,
            ),
        )
        val converged = slot<List<TaskEntity>>()
        coEvery { taskDao.upsertAll(capture(converged)) } returns Unit

        buildEngine(taskDao, apiClient).initialUpload()

        assertNull("the echo carries the server plan: none", converged.captured.single().plannedDate)
    }

    /** iOS #1104 parity: the server echoes ms (Android/web) and ns (server stamps). */
    @Test
    fun `pull merge applies a plan sent with fractional seconds`() = runTest {
        for (wire in listOf("2026-11-28T12:00:00.123Z", "2026-11-28T12:00:00.123456789Z", "2026-11-28T06:00:00.5-06:00")) {
            val merged = pullMerge(
                local = TaskEntity(
                    id = "task-frac", title = "Local", createdAt = 1000L, updatedAt = 1000L,
                    isDirty = false, serverId = 31, plannedDate = noonUtc("2026-11-20"),
                ),
                server = TaskDto(
                    id = 31, syncId = "task-frac", title = "Server",
                    updatedAt = "2026-11-25T08:00:00.987654Z", plannedDate = wire,
                ),
            )
            assertEquals("wire: $wire", Instant.parse("2026-11-28T12:00:00Z").toEpochMilli(), merged.plannedDate!! / 1000 * 1000)
        }
    }

    /** A present but unreadable date is not «Quitar fecha»: it must never wipe the local plan or due date. */
    @Test
    fun `pull merge keeps the local plan and due date when the server value is unreadable`() = runTest {
        val merged = pullMerge(
            local = TaskEntity(
                id = "task-bad", title = "Local", createdAt = 1000L, updatedAt = 1000L,
                isDirty = false, serverId = 32, plannedDate = noonUtc("2026-11-20"), dueDate = noonUtc("2026-11-21"),
            ),
            server = TaskDto(
                id = 32, syncId = "task-bad", title = "Server",
                updatedAt = "2026-11-25T08:00:00Z", plannedDate = "not-a-date", dueDate = "28/11/2026",
            ),
        )
        assertEquals(noonUtc("2026-11-20"), merged.plannedDate)
        assertEquals(noonUtc("2026-11-21"), merged.dueDate)
    }

    private fun noonUtc(day: String): Long = Instant.parse("${day}T12:00:00Z").toEpochMilli()

    private fun loadCases(): List<Case> {
        val repoRoot = Paths.get(System.getProperty("user.dir"), "..", "..").normalize()
        val fixture = repoRoot.resolve("contracts").resolve("fixtures").resolve("planned-date-clear-cases-1023.json")
        assertTrue("fixture must exist in the repo: $fixture", Files.exists(fixture))
        val cases = Json.parseToJsonElement(Files.readString(fixture)).jsonObject.getValue("cases").jsonArray
        return cases.map { element ->
            val obj = element.jsonObject
            val wire = obj.getValue("wire")
            val wireText = (wire as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
            val wireAbsent = wireText == "absent"
            Case(
                name = obj.getValue("name").jsonPrimitive.content,
                kind = obj.getValue("kind").jsonPrimitive.content,
                local = obj["local"]?.jsonPrimitive?.contentOrNull,
                wire = if (wireAbsent) null else wireText,
                wireAbsent = wireAbsent,
                expected = obj["expected"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }
}
