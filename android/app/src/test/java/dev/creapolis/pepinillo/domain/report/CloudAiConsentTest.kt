package dev.creapolis.pepinillo.domain.report

import android.content.SharedPreferences
import dev.creapolis.pepinillo.core.auth.AuthStore
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.core.network.AIReportResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudAiConsentTest {
    private val saved = mutableMapOf<String, Boolean>()
    private var userId: String? = "ana"
    private val authStore = mockk<AuthStore> {
        every { isLoggedIn } returns flowOf(true)
        every { getUserId() } answers { userId }
    }
    private val store = AiConsentStore(fakePrefs(), authStore)
    private val featureGate = mockk<FeatureGate> { every { canUseAI() } returns true }
    private val payload = mockk<ReportPayload>()
    private val cloudReport = mockk<AIReportResponse>()
    private val localReport = mockk<AIReportResponse>()
    private val remote = mockk<RemoteReportGenerator> { coEvery { generate(any()) } returns cloudReport }
    private val generator = ReportGeneratorImpl(
        remoteGenerator = remote,
        onDeviceGenerator = mockk { coEvery { isAvailable() } returns false },
        templateGenerator = mockk { every { generate(any()) } returns localReport },
        featureGate = featureGate,
        aiConsent = store,
    )

    @Test
    fun `nothing is sent before the user answers`() = runTest {
        assertTrue(generator.needsConsent())
        assertEquals(localReport, generator.generate(payload))
        coVerify(exactly = 0) { remote.generate(any()) }
    }

    @Test
    fun `granting uses the cloud and declining stays on the device`() = runTest {
        store.set(true)
        assertFalse(generator.needsConsent())
        assertEquals(cloudReport, generator.generate(payload))

        store.set(false)
        assertFalse(generator.needsConsent())
        assertEquals(localReport, generator.generate(payload))
        coVerify(exactly = 1) { remote.generate(any()) }
    }

    @Test
    fun `another account is asked again and signed out is never granted`() {
        store.set(true)
        userId = "luis"
        assertEquals(AiConsent.Undecided, store.current())
        userId = null
        store.set(true)
        assertEquals(AiConsent.Undecided, store.current())
        userId = "ana"
        assertEquals(AiConsent.Granted, store.current())
    }

    @Test
    fun `without the AI plan there is no question and nothing is sent`() = runTest {
        every { featureGate.canUseAI() } returns false
        assertFalse(generator.needsConsent())
        store.set(true)
        assertEquals(localReport, generator.generate(payload))
        coVerify(exactly = 0) { remote.generate(any()) }
    }

    private fun fakePrefs(): SharedPreferences {
        val editor = mockk<SharedPreferences.Editor>(relaxUnitFun = true)
        every { editor.putBoolean(any(), any()) } answers {
            saved[firstArg()] = secondArg()
            editor
        }
        return mockk {
            every { edit() } returns editor
            every { contains(any()) } answers { firstArg<String>() in saved }
            every { getBoolean(any(), any()) } answers { saved[firstArg()] ?: secondArg() }
        }
    }
}
