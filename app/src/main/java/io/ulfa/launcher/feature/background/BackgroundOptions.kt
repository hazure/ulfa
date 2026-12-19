package io.ulfa.launcher.feature.background

import android.content.Context
import androidx.compose.runtime.*

@Immutable
internal data class BackgroundOptions(
    val enabled: Boolean = true,
    val wave: Boolean = true,
    val waveformSmoothingEnabled: Boolean = false,
    val gearKickbackAmplitude: Float = 2f,
    val waveformAmplitude: Float = 1f
)

internal class BackgroundPreferences(context: Context) {
    private val store = context.getSharedPreferences("rhythm", Context.MODE_PRIVATE)
    var value by mutableStateOf(BackgroundOptions(store.getBoolean("enabled", true), store.getBoolean("wave", true),
        store.getBoolean("smooth", false), store.getFloat("beat", 2f), store.getFloat("gain", 1f)))
        private set
    fun save(next: BackgroundOptions) {
        if (!next.gearKickbackAmplitude.isFinite() || !next.waveformAmplitude.isFinite() ||
            next.gearKickbackAmplitude < 0 || next.waveformAmplitude < 0) return
        value = next
        store.edit().putBoolean("enabled", next.enabled).putBoolean("wave", next.wave)
            .putBoolean("smooth", next.waveformSmoothingEnabled).putFloat("beat", next.gearKickbackAmplitude)
            .putFloat("gain", next.waveformAmplitude).apply()
    }
}

private val percentSyntax = Regex("[0-9]+(?:[.][0-9]+)?")

fun parsePercent(text: String): Float? {
    val digits = text.trim()
    if (!percentSyntax.matches(digits)) return null
    val percent = digits.toFloatOrNull() ?: return null
    if (!percent.isFinite()) return null
    val gain = percent / 100f
    if (gain == 0f && digits.any { it in '1'..'9' }) return null
    return gain
}

fun percentLabel(gain: Float): String = gain.toString().toBigDecimal().movePointRight(2)
    .stripTrailingZeros().toPlainString()
