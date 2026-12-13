package io.ulfa.launcher.display

import kotlin.math.min

data class DisplayViewportRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

/** Computes the aspect-fit drawing area inside a SurfaceView. */
object DisplayViewportMapper {

    fun computeAspectFitViewport(
        surfaceWidth: Float,
        surfaceHeight: Float,
        frameWidth: Float,
        frameHeight: Float
    ): DisplayViewportRect {
        if (surfaceWidth <= 0f || surfaceHeight <= 0f || frameWidth <= 0f || frameHeight <= 0f) {
            return DisplayViewportRect(0f, 0f, surfaceWidth.coerceAtLeast(0f), surfaceHeight.coerceAtLeast(0f))
        }
        val scale = min(surfaceWidth.toDouble() / frameWidth, surfaceHeight.toDouble() / frameHeight)
        val scaledW = (frameWidth * scale).toFloat()
        val scaledH = (frameHeight * scale).toFloat()
        val left = (surfaceWidth - scaledW) * 0.5f
        val top = (surfaceHeight - scaledH) * 0.5f
        return DisplayViewportRect(
            left = left,
            top = top,
            right = left + scaledW,
            bottom = top + scaledH
        )
    }
}
