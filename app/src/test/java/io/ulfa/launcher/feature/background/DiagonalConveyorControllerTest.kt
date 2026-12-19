package io.ulfa.launcher.feature.background

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class DiagonalConveyorControllerTest {
    private val c = DiagonalConveyorController(Mark.Home).apply { resize(1000, 2000, 1f) }
    @Test fun geometryAndIdle() {
        assertEquals(340f, c.iconSizePx, .001f)
        assertEquals(571.2f, c.iconPitchPx, .001f)
        assertEquals(503.2f, c.rowSpacingPx, .001f)
        val initial = FloatArray(3) { c.offset(it) }
        repeat(20) { c.advance(.05f) }
        c.trigger(120f, 0f)
        repeat(20) { c.advance(.05f) }
        for (r in 0..2) assertEquals(if (r == 1) -48f else 48f, c.offset(r) - initial[r], .001f)
    }
    @Test fun pulseAndIntegral() {
        for (gain in listOf(2f, 5f, 15f, 1000f)) {
            c.trigger(120f, gain)
            assertTrue(c.speed(.001f) > 24)
            assertEquals(24.0 - 52 * gain, c.speed(.41f), .001)
            val start = c.offset(0)
            repeat(10) { c.advance(.05f) }
            val expected = 12 + 2.89 * gain * .28
            assertTrue(expected > 0)
            assertEquals((start + expected) % c.iconPitchPx, c.offset(0).toDouble(), .001)
        }
    }
    @Test fun actualMotionReversesAndRecoversAcrossFrameRates() {
        for (hz in listOf(30, 60, 120)) {
            val belt = DiagonalConveyorController(Mark.Play).apply { resize(1080, 2400, 2f) }
            belt.trigger(120f, 2f)
            var reversed = false
            repeat(hz / 2) { frame ->
                val before = belt.offset(0)
                belt.advance(1f / hz)
                val dx = belt.offset(0) - before
                if (frame == 0) assertTrue(dx > 48f / hz)
                if (dx < 0f) reversed = true
            }
            assertTrue(reversed)
            assertEquals(27.2368f, belt.offset(0), .001f)
        }
    }
    @Test fun invalidAndExtreme() {
        for (gain in listOf(Float.NaN, Float.POSITIVE_INFINITY, 1000f, Float.MAX_VALUE)) {
            c.trigger(Float.NaN, gain)
            repeat(40) {
                c.advance(Float.NaN)
                c.advance(10f)
                for (r in 0..2) assertTrue(c.offset(r) >= 0 && c.offset(r) < c.iconPitchPx)
            }
        }
    }
    @Test fun staggerAndRetarget() {
        c.select(Mark.Play)
        repeat(2) { c.advance(.04f) }
        assertTrue(c.progress(0) > c.progress(1) && c.progress(1) > 0 && c.progress(2) == 0f)
        c.select(Mark.Settings)
        assertEquals(Mark.Play, c.outgoingIcon)
        assertEquals(0f, c.progress(0), 0f)
        repeat(11) { c.advance(.04f) }
        assertNull(c.outgoingIcon)
        assertEquals(Mark.Settings, c.incomingIcon)
    }
    @Test fun suspendAndResume() {
        c.gate(true, true, false)
        c.frame(0); c.frame(10000000)
        val before = c.offset(0)
        assertTrue(before > 0)
        c.gate(true, false, false); c.frame(1000000000)
        c.gate(true, true, true); c.frame(2000000000)
        c.gate(false, true, false); c.frame(3000000000)
        c.gate(true, true, false); c.frame(4000000000)
        assertEquals(before, c.offset(0), 0f)
        c.frame(14000000000)
        assertEquals(before + 1.2f, c.offset(0), .001f)
    }
}
