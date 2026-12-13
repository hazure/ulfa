package io.ulfa.launcher.display

import kotlin.math.min

data class DisplayViewportRect(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double
) {
    val width get() = right - left
    val height get() = bottom - top

    fun normalize(x: Double, y: Double): Pair<Double, Double>? {
        if (width <= 0 || height <= 0 || x !in left..right || y !in top..bottom) return null
        return (x - left) / width to (y - top) / height
    }
}

/** Computes the aspect-fit drawing area inside a SurfaceView. */
object DisplayViewportMapper {

    fun computeAspectFitViewport(
        surfaceWidth: Int,
        surfaceHeight: Int,
        frameWidth: Int,
        frameHeight: Int
    ): DisplayViewportRect {
        require(surfaceWidth > 0 && surfaceHeight > 0 && frameWidth > 0 && frameHeight > 0)
        val scale = min(surfaceWidth.toDouble() / frameWidth, surfaceHeight.toDouble() / frameHeight)
        val scaledW = frameWidth * scale
        val scaledH = frameHeight * scale
        val left = (surfaceWidth - scaledW) * 0.5
        val top = (surfaceHeight - scaledH) * 0.5
        return DisplayViewportRect(
            left = left,
            top = top,
            right = left + scaledW,
            bottom = top + scaledH
        )
    }
}
