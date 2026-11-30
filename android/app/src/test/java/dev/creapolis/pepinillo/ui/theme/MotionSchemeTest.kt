package dev.creapolis.pepinillo.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #1065 (S7): the motion foundation's spec contract. With "Remove
 * animations" the springs must snap (high stiffness, zero bounce); without it
 * they keep the expressive tokens pinned since #517.
 */
class MotionSchemeTest {

    @Test
    fun `standard spring without reduce motion is the expressive no-bouncy spring`() {
        val spec = MotionScheme.standardSpring<Boolean>() as SpringSpec<Boolean>
        assertEquals(Spring.StiffnessMediumLow, spec.stiffness)
        assertEquals(Spring.DampingRatioNoBouncy, spec.dampingRatio, 0.001f)
    }

    @Test
    fun `standard spring with reduce motion snaps at high stiffness`() {
        val spec = MotionScheme.standardSpring<Boolean>(reduceMotion = true) as SpringSpec<Boolean>
        assertEquals(Spring.StiffnessHigh, spec.stiffness)
        assertEquals(Spring.DampingRatioNoBouncy, spec.dampingRatio, 0.001f)
    }

    @Test
    fun `effects spring without reduce motion is the satisfying bounce`() {
        val spec = MotionScheme.effectsSpring<Float>() as SpringSpec<Float>
        assertEquals(Spring.DampingRatioMediumBouncy, spec.dampingRatio, 0.001f)
        assertEquals(Spring.StiffnessMedium, spec.stiffness)
    }

    @Test
    fun `effects spring with reduce motion does not bounce`() {
        val spec = MotionScheme.effectsSpring<Float>(reduceMotion = true) as SpringSpec<Float>
        assertEquals(Spring.StiffnessHigh, spec.stiffness)
        assertEquals(Spring.DampingRatioNoBouncy, spec.dampingRatio, 0.001f)
    }

    @Test
    fun `counter fade duration is tokenized`() {
        assertEquals(150, MotionScheme.DURATION_COUNTER_FADE)
    }

    @Test
    fun `dead ring pulse token is retired`() {
        val fields = MotionScheme::class.java.declaredFields.map { it.name }
        assertFalse("DURATION_RING_PULSE should have no field", fields.contains("DURATION_RING_PULSE"))
        assertTrue("duration tokens must exist", fields.contains("DURATION_FADE"))
    }
}
