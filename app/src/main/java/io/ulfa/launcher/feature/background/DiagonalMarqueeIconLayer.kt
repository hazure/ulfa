package io.ulfa.launcher.feature.background

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.icon.extended.Settings
import kotlin.math.*

internal class DiagonalMarqueeIconLayer(private val c: DiagonalConveyorController) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var paths: Array<Path>
    private var cachedDiameter = -1f
    private var span = 0f
    fun resize(w: Int, h: Int) {
        span = hypot(w.toFloat(), h.toFloat()) * .5f + c.iconPitchPx
        val d = c.iconSizePx
        if (d == cachedDiameter) return
        paths = arrayOf(
            extract(MiuixIcons.Home, d, IconAnchorMode.GEOMETRIC_CENTER).asAndroidPath(),
            extract(MiuixIcons.Play, d, IconAnchorMode.OPTICAL_TRIANGLE_CENTER).asAndroidPath(),
            extract(MiuixIcons.Settings, d, IconAnchorMode.GEOMETRIC_CENTER).asAndroidPath()
        )
        cachedDiameter = d
    }
    fun draw(canvas: Canvas, palette: VisualizerPalette, w: Int, h: Int) {
        if (c.iconPitchPx <= 0f) return
        canvas.save()
        canvas.translate(w * .5f, h * .5f)
        canvas.rotate(TILT_DEG)
        paint.color = palette.ink
        for (r in 0..2) {
            val alpha = (if (r == 1) palette.center else palette.side) + c.highlight
            val old = c.outgoingIcon
            val p = if (old == null) 1f else c.progress(r)
            val pitch = c.rowDir(r) * c.iconPitchPx
            if (old != null && p < .72f) row(canvas, old, r, pitch * .90f * p * p * p,
                1f - .14f * p, alpha * (1 - p / .72f))
            val q = 1 - p
            if (p > .16f) row(canvas, c.incomingIcon, r, -pitch * .80f * q * q * q,
                1f - .14f * q * q * q, alpha * ((p - .16f) / .84f).coerceAtMost(1f))
        }
        canvas.restore()
    }
    @Suppress("DEPRECATION") // EdgeType overload supports API 24.
    private fun row(canvas: Canvas, icon: Mark, r: Int, shift: Float, scale: Float, alpha: Float) {
        paint.alpha = (alpha * 255).roundToInt()
        if (paint.alpha == 0) return
        val pitch = c.iconPitchPx
        val origin = c.offset(r) + shift
        val y = (r - 1) * c.rowSpacingPx
        val radius = c.iconSizePx * .6f
        var x = origin + ceil((-span - origin) / pitch) * pitch
        while (x <= span) {
            if (!canvas.quickReject(x - radius, y - radius, x + radius, y + radius, Canvas.EdgeType.AA)) {
                canvas.save()
                canvas.translate(x, y)
                canvas.scale(scale, scale)
                canvas.drawPath(paths[icon.ordinal], paint)
                canvas.restore()
            }
            x += pitch
        }
    }
}
