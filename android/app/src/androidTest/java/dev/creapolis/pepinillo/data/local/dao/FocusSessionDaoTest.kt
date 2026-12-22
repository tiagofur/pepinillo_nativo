package dev.creapolis.pepinillo.data.local.dao

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.creapolis.pepinillo.data.local.PepinilloDatabase
import dev.creapolis.pepinillo.data.local.entity.FocusSessionEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FocusSessionDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        PepinilloDatabase::class.java,
    ).build()

    @After
    fun tearDown() = db.close()

    @Test
    fun onlyCompletedPomodorosMoveTheCycle() = runBlocking {
        val dao = db.focusSessionDao()
        dao.insertSession(session("abandoned", wasCompleted = false))
        assertEquals(0, dao.getTodayPomodoroWorkCount(0L, 1_000L))

        dao.insertSession(session("completed", wasCompleted = true))
        assertEquals(1, dao.getTodayPomodoroWorkCount(0L, 1_000L))
    }

    private fun session(id: String, wasCompleted: Boolean) = FocusSessionEntity(
        id = id,
        mode = "Pomodoro",
        phase = "Work",
        startTime = 100L,
        endTime = 200L,
        durationMillis = 100L,
        wasCompleted = wasCompleted,
    )
}
