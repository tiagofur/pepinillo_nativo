package dev.creapolis.pepinillo.data.local.dao

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.creapolis.pepinillo.data.local.PepinilloDatabase
import dev.creapolis.pepinillo.data.local.entity.TaskEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        PepinilloDatabase::class.java,
    ).build()

    @After
    fun tearDown() = db.close()

    /** #1189: Plan saves `planned_date`, not `due_date`. */
    @Test
    fun plannedAndDueTasksAppearOnceOnTheirDay() = runBlocking {
        val dao = db.taskDao()
        dao.upsertAll(
            listOf(
                TaskEntity(id = "planned", title = "planned", plannedDate = DAY),
                TaskEntity(id = "due", title = "due", dueDate = DAY),
                TaskEntity(id = "both", title = "both", plannedDate = DAY, dueDate = DAY),
                TaskEntity(id = "dayBefore", title = "dayBefore", plannedDate = DAY - 1),
                TaskEntity(id = "dayAfter", title = "dayAfter", plannedDate = NEXT_DAY),
                TaskEntity(id = "deleted", title = "deleted", plannedDate = DAY, isDeleted = true),
                TaskEntity(id = "inbox", title = "inbox"),
            ),
        )

        val ids = dao.getTasksForDate(DAY, NEXT_DAY).map { it.id }.sorted()

        assertEquals(listOf("both", "due", "planned"), ids)
    }

    private companion object {
        const val DAY = 1_000_000L
        const val NEXT_DAY = 2_000_000L
    }
}
