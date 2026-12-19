package io.ulfa.launcher.feature.background

import kotlin.math.*

internal enum class Mark { Home, Play, Settings }
internal const val BASE_SPEED_DP_PER_SEC = 24f
internal const val TILT_DEG = -34f

internal class DiagonalConveyorController(initial: Mark) {
    var incomingIcon = initial
        private set
    var outgoingIcon: Mark? = null
        private set
    private var transition = .44f
    private var elapsed = 1f
    private var duration = .28f
    private var amp = 0.0
    private var density = 1f
    private var last = -1L
    var active = false
        private set
    var iconSizePx = 0f
        private set
    val iconPitchPx get() = iconSizePx * 1.68f
    val rowSpacingPx get() = iconSizePx * 1.48f
    private val phase = doubleArrayOf(0.0, .38, .74)
    fun rowDir(row: Int) = if (row == 1) -1f else 1f
    fun offset(row: Int): Float {
        val x = (phase[row] * iconPitchPx).toFloat()
        return if (x < iconPitchPx) x else 0f
    }
    fun resize(w: Int, h: Int, scale: Float) {
        iconSizePx = min(w, h) * .34f
        density = scale
    }
    fun select(mark: Mark) {
        if (incomingIcon == mark) return
        outgoingIcon = incomingIcon
        incomingIcon = mark
        transition = 0f
    }
    fun progress(row: Int) = ((transition - row * .06f) / .32f).coerceIn(0f, 1f)
    fun trigger(bpm: Float, strength: Float) {
        val tempo = if (bpm.isFinite()) bpm.coerceIn(70f, 180f) else 120f
        duration = (60f / tempo * .56f).coerceIn(.24f, .34f)
        amp = if (strength.isFinite()) strength.coerceAtLeast(0f).toDouble() else 2.0
        elapsed = 0f
    }
    val highlight get() = if (amp > 0) .02f * (1f - elapsed / duration).coerceAtLeast(0f) else 0f
    fun speed(t: Float): Double = density * (BASE_SPEED_DP_PER_SEC + amp * when {
        t < .18f -> 165.0 * (1 - t / .18f)
        t < .64f -> -26.0 * (1 - cos(2 * PI * (t - .18) / .46))
        else -> 0.0
    })

    // Exact integral of the two lobes in normalized time; retain the impulse at low FPS.
    private fun area(t: Double): Double {
        if (t < .18) return 165 * t * (1 - t / .36)
        val p = ((t - .18) / .46).coerceAtMost(1.0)
        return 14.85 - 11.96 * (p - sin(2 * PI * p) / (2 * PI))
    }
    fun gate(enabled: Boolean, resumed: Boolean, game: Boolean) {
        active = enabled && resumed && !game
        if (!active) {
            last = -1L
            elapsed = 1f
        }
    }
    fun frame(nanos: Long) {
        if (!active) return
        if (last >= 0L) advance((nanos - last) * 1e-9f)
        last = nanos
    }
    fun advance(seconds: Float) {
        val dt = if (seconds.isFinite()) seconds.coerceIn(0f, .05f) else 0f
        if (dt <= 0f || iconPitchPx <= 0f) return
        var travel = BASE_SPEED_DP_PER_SEC.toDouble() * dt
        if (elapsed < duration) {
            val start = elapsed.toDouble() / duration
            elapsed += dt
            travel += amp * duration * (area(elapsed.toDouble() / duration) - area(start))
        }
        val step = (travel * density / iconPitchPx) % 1.0
        if (step.isFinite()) for (r in 0..2) {
            val x = phase[r] + rowDir(r) * step
            phase[r] = x - floor(x)
        }
        if (outgoingIcon != null) {
            transition += dt
            if (transition >= .44f - 1e-6f) {
                transition = .44f
                outgoingIcon = null
            }
        }
    }
}
