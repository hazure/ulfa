package io.ulfa.launcher.feature.background

import androidx.compose.ui.geometry.Offset
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class IconControllersTest {
    @Test fun anchors() {
        for (mode in IconAnchorMode.entries) {
            val m = calibration(30f, 40f, 800f, 600f, 1200f, mode)
            val point = when (mode) {
                IconAnchorMode.BOTTOM_CENTER -> Offset(430f, 640f)
                IconAnchorMode.OPTICAL_TRIANGLE_CENTER -> Offset(366f, 340f)
                else -> Offset(430f, 340f)
            }
            assertTrue(m.map(point).getDistance() < .01f)
            assertEquals(1200f, m.map(Offset(830f, 40f)).x - m.map(Offset(30f, 40f)).x, .01f)
        }
    }
}
