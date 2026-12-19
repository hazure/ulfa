package io.ulfa.launcher.feature.background

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

internal class BackgroundWaveformLayer {
    private val c = BackgroundWaveformController()
    private val curve = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    fun draw(nativeCanvas: Canvas, audio: BackgroundAudioFeed, config: BackgroundOptions,
             palette: VisualizerPalette, width: Float, height: Float, density: Float) {
        paint.color = (palette.ink and 0x00ffffff) or ((palette.wave * 255 + .5f).toInt() shl 24)
        paint.strokeWidth = density * 1.4f
        val smooth = config.waveformSmoothingEnabled
        val changed = c.prepare(audio, width, height, minOf(height * .11f, 72f * density),
            config.waveformAmplitude, smooth)
        if (!smooth) {
            nativeCanvas.drawLines(c.lineBuffer, paint)
        } else {
            if (changed || curve.isEmpty) {
                val y = c.smoothY
                val dx = width / y.lastIndex
                curve.rewind()
                curve.moveTo(0f, y[0])
                for (i in 1 until y.lastIndex) {
                    curve.quadTo(i * dx, y[i], (i + .5f) * dx, (y[i] + y[i + 1]) * .5f)
                }
                curve.lineTo(width, y[y.lastIndex])
            }
            nativeCanvas.drawPath(curve, paint)
        }
    }
}
