package io.ulfa.launcher.feature.background

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*

enum class IconAnchorMode { GEOMETRIC_CENTER, BOTTOM_CENTER, OPTICAL_TRIANGLE_CENTER }

internal fun calibration(left: Float, top: Float, width: Float, height: Float, diameter: Float, mode: IconAnchorMode): Matrix {
    val x = left + width * if (mode == IconAnchorMode.OPTICAL_TRIANGLE_CENTER) .42f else .5f
    val y = top + height * if (mode == IconAnchorMode.BOTTOM_CENTER) 1f else .5f
    val scale = diameter / maxOf(width, height)
    return Matrix().apply {
        scale(scale, scale)
        translate(-x, -y)
    }
}

internal fun extract(vector: ImageVector, diameter: Float, mode: IconAnchorMode): Path {
    fun collect(group: VectorGroup): Path {
        val result = Path()
        for (node in group) when (node) {
            is VectorPath -> result.addPath(PathParser().addPathNodes(node.pathData).toPath())
            is VectorGroup -> result.addPath(collect(node))
        }
        result.transform(Matrix().apply {
            translate(group.translationX + group.pivotX, group.translationY + group.pivotY)
            rotateZ(group.rotation)
            scale(group.scaleX, group.scaleY)
            translate(-group.pivotX, -group.pivotY)
        })
        return result
    }
    val path = collect(vector.root)
    val bounds = path.getBounds()
    path.transform(calibration(bounds.left, bounds.top, bounds.width, bounds.height, diameter, mode))
    return path
}
