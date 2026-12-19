package io.ulfa.launcher.feature.background

import kotlin.math.abs

const val DISPLAY_POINTS = 512

object OscilloscopeTrigger {
    fun findRisingEdgeStart(samples: FloatArray, displayCount: Int = DISPLAY_POINTS): Int {
        if (displayCount <= 0 || displayCount >= samples.size) return 0
        val limit = samples.size - displayCount
        var peak = 0f
        for (i in 0 until limit) {
            val magnitude = abs(samples[i])
            if (magnitude > peak) peak = magnitude
        }
        if (peak < .005f) return 0
        val threshold = -(peak * .15f).coerceAtLeast(.01f)
        var armed = false
        for (i in 1 until limit) {
            val previous = samples[i - 1]
            if (previous <= threshold) armed = true
            if (armed && previous < 0f && samples[i] >= 0f) return i
        }
        return 0
    }
}
