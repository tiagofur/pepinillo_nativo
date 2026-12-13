package dev.creapolis.pepinillo.service

import android.content.Context
import android.content.Intent
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 12+ refuses a background foreground-service start with an
 * IllegalStateException; a timer «start» sent from the watch used to crash the phone app.
 */
class ForegroundServiceStarterTest {

    private val refusing = mockk<Context>(relaxed = true) {
        every { startForegroundService(any()) } throws IllegalStateException("startForegroundService() not allowed")
        every { startService(any()) } throws IllegalStateException("Not allowed to start service")
    }

    @Test
    fun `FocusTimerService start survives a refused background start`() {
        FocusTimerService.start(refusing) // threw before
    }

    @Test
    fun `a refused start reports false instead of throwing`() {
        assertFalse(ForegroundServiceStarter.startForeground(refusing, Intent()))
        assertFalse(ForegroundServiceStarter.startBackground(refusing, Intent()))
    }

    @Test
    fun `an allowed start reports true`() {
        assertTrue(ForegroundServiceStarter.startForeground(mockk(relaxed = true), Intent()))
    }
}
