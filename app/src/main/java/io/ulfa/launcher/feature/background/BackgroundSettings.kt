package io.ulfa.launcher.feature.background

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import top.yukonga.miuix.kmp.basic.TextField
import io.ulfa.launcher.feature.shared.PanelAction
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
internal fun BackgroundSettings(o: BackgroundOptions, save: (BackgroundOptions) -> Unit) {
    SuperSwitch(o.enabled, { save(o.copy(enabled = it)) }, "启用动态背景")
    if (!o.enabled) return
    SuperSwitch(o.wave, { save(o.copy(wave = it)) }, "显示背景波形")
    if (o.wave) SuperSwitch(o.waveformSmoothingEnabled,
        { save(o.copy(waveformSmoothingEnabled = it)) }, "波形平滑处理", summary = "关闭时直接显示原始 PCM 示波器波形")
    UnlimitedPercentControl("律动卡回幅度", o.gearKickbackAmplitude, 2f, 5f) { save(o.copy(gearKickbackAmplitude = it)) }
    if (o.wave) UnlimitedPercentControl("背景波形幅度", o.waveformAmplitude, .5f, 3f) { save(o.copy(waveformAmplitude = it)) }
}

@Composable
private fun UnlimitedPercentControl(title: String, gain: Float, low: Float, high: Float, save: (Float) -> Unit) {
    val input = key(gain) { rememberTextFieldState(percentLabel(gain)) }
    val focus = LocalFocusManager.current
    val value = parsePercent(input.text.toString())
    fun submit() {
        if (value != null) {
            save(value)
            focus.clearFocus()
        }
    }
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("$title · ${percentLabel(gain)}%")
        Slider(gain.coerceIn(low, high), { save((it * 10).roundToInt() / 10f) },
            valueRange = low..high, steps = ((high - low) * 10).roundToInt() - 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(state = input, modifier = Modifier.weight(1f), lineLimits = TextFieldLineLimits.SingleLine,
                label = "自定义 %（无上限）", useLabelAsPlaceholder = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                onKeyboardAction = { submit() })
            PanelAction({ submit() }, enabled = value != null) { Text("应用") }
        }
        if (value == null) Text("请输入有效的非负百分比")
    }
}
