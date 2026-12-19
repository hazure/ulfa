package io.ulfa.launcher.feature.background

internal class VisualizerPalette(dark: Boolean) {
    val ink = if (dark) 0xffb8bdc4.toInt() else 0xff3a3e44.toInt()
    val center = if (dark) .11f else .085f
    val side = if (dark) .085f else .065f
    val wave = if (dark) .075f else .065f
}
