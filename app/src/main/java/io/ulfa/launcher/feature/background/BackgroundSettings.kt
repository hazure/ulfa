package io.ulfa.launcher.feature.background

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch
import kotlin.math.roundToInt

@Composable
internal fun BackgroundSettings(prefs: BackgroundPreferences) {
    val o = prefs.value
    SuperSwitch(o.enabled, { prefs.save(o.copy(enabled = it)) }, "启用动态背景")
    if (!o.enabled) return
    SuperSwitch(o.wave, { prefs.save(o.copy(wave = it)) }, "显示背景波形")
    if (o.wave) SuperSwitch(o.waveformSmoothingEnabled,
        { prefs.save(o.copy(waveformSmoothingEnabled = it)) }, "波形平滑处理")
    Percent("律动卡回幅度", o.gearKickbackAmplitude, 2f, 5f) { prefs.save(o.copy(gearKickbackAmplitude = it)) }
    if (o.wave) Percent("背景波形幅度", o.waveformAmplitude, .5f, 3f) { prefs.save(o.copy(waveformAmplitude = it)) }
}

@Composable
private fun Percent(title: String, gain: Float, low: Float, high: Float, save: (Float) -> Unit) {
    var input by remember(gain) { mutableStateOf(percentLabel(gain)) }
    val focus = LocalFocusManager.current
    val value = parsePercent(input)
    fun submit() {
        if (value != null) {
            save(value)
            focus.clearFocus()
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("$title · ${percentLabel(gain)}%")
        Slider(gain.coerceIn(low, high), { save((it * 10).roundToInt() / 10f) },
            valueRange = low..high, steps = ((high - low) * 10).roundToInt() - 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), singleLine = true,
                label = { Text("自定义 %（无上限）") }, isError = value == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }))
            TextButton({ submit() }, enabled = value != null) { Text("应用") }
        }
    }
}
