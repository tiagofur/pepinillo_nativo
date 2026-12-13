package dev.creapolis.pepinillo.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WearVoiceModeTest {

    @Test
    fun `spanish and portuguese mode names start the right mode`() {
        assertEquals("Chrono", WearVoiceMode.parse("Cronómetro", isPro = false))
        assertEquals("Chrono", WearVoiceMode.parse("cronômetro", isPro = false))
        assertEquals("Blocks", WearVoiceMode.parse("bloques de tiempo", isPro = true))
        assertEquals("Blocks", WearVoiceMode.parse("Blocos de tempo", isPro = true))
        assertEquals("Flow", WearVoiceMode.parse("tiempo fluido", isPro = true))
        assertEquals("Flow", WearVoiceMode.parse("fluxo", isPro = true))
    }

    @Test
    fun `english keywords still work and pro modes stay gated`() {
        assertEquals("Chrono", WearVoiceMode.parse("stopwatch", isPro = false))
        assertEquals("Pomodoro", WearVoiceMode.parse("pomodoro please", isPro = false))
        assertNull(WearVoiceMode.parse("flow", isPro = false))
        assertNull(WearVoiceMode.parse(null, isPro = true))
    }
}
