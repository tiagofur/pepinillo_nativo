package dev.creapolis.pepinillo.service

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class BootStepsTest {

    @Test
    fun `a failing boot step neither escapes nor skips the later steps`() = runTest {
        val ran = mutableListOf<String>()

        val failed = runBootSteps(
            "reminder" to { ran += "reminder"; error("DataStore unreadable") },
            "recovery" to { ran += "recovery" },
            "midnight" to { ran += "midnight" },
        )

        assertEquals(listOf("reminder", "recovery", "midnight"), ran)
        assertEquals(listOf("reminder"), failed)
    }
}
