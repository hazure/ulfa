package io.ulfa.launcher.feature.sessions

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import org.json.JSONObject
import kotlin.math.roundToInt

internal data class TouchDragConfig(
    val dragSpeed: Float = 1f,
    val leftHoldMs: Int = 85,
    val rightHoldMs: Int = 220,
    val dragSlopScale: Float = 1f
) {
    fun bounded() = TouchDragConfig(
        ((if (dragSpeed.isFinite()) dragSpeed else 1f).coerceIn(.5f, 2.5f) * 10).roundToInt() / 10f,
        (leftHoldMs.coerceIn(40, 250) / 5f).roundToInt() * 5,
        (rightHoldMs.coerceIn(120, 450) / 10f).roundToInt() * 10,
        ((if (dragSlopScale.isFinite()) dragSlopScale else 1f).coerceIn(.5f, 2f) * 10).roundToInt() / 10f
    )

    fun encode() = with(bounded()) {
        JSONObject().put("dragSpeed", dragSpeed.toDouble()).put("leftHoldMs", leftHoldMs)
            .put("rightHoldMs", rightHoldMs).put("dragSlopScale", dragSlopScale.toDouble()).toString()
    }

    companion object {
        fun decode(text: String?): TouchDragConfig {
            val j = runCatching { JSONObject(text ?: "{}") }.getOrNull() ?: return TouchDragConfig()
            fun number(key: String, default: Double) = j.optDouble(key, default).takeIf { it.isFinite() } ?: default
            return TouchDragConfig(number("dragSpeed", 1.0).coerceIn(.5, 2.5).toFloat(),
                number("leftHoldMs", 85.0).roundToInt(), number("rightHoldMs", 220.0).roundToInt(),
                number("dragSlopScale", 1.0).coerceIn(.5, 2.0).toFloat()).bounded()
        }
    }
}

internal class DragSettings(context: Context) {
    private val prefs = context.getSharedPreferences("touch", Context.MODE_PRIVATE)
    var value by mutableStateOf(TouchDragConfig.decode(prefs.getString("drag", null)))
        private set

    fun save(next: TouchDragConfig) {
        value = next.bounded()
        prefs.edit().putString("drag", value.encode()).apply()
    }
}

@Composable
internal fun DragDialog(settings: DragSettings, dismiss: () -> Unit) {
    val c = settings.value
    AlertDialog(onDismissRequest = dismiss, title = { Text("长按拖动灵敏度") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("拖动行程倍率  ${c.dragSpeed}×")
            Slider(c.dragSpeed, { settings.save(c.copy(dragSpeed = it)) }, valueRange = .5f..2.5f, steps = 19)
            Text("单指长按时间  ${c.leftHoldMs} ms")
            Slider(c.leftHoldMs.toFloat(), { settings.save(c.copy(leftHoldMs = it.roundToInt())) }, valueRange = 40f..250f, steps = 41)
            Text("双指右键长按时间  ${c.rightHoldMs} ms")
            Slider(c.rightHoldMs.toFloat(), { settings.save(c.copy(rightHoldMs = it.roundToInt())) }, valueRange = 120f..450f, steps = 32)
            Text("起手防抖阈值  ${c.dragSlopScale}×")
            Slider(c.dragSlopScale, { settings.save(c.copy(dragSlopScale = it)) }, valueRange = .5f..2f, steps = 14)
        }
    }, confirmButton = { TextButton(dismiss) { Text("完成") } },
        dismissButton = { TextButton({ settings.save(TouchDragConfig()) }) { Text("恢复默认") } })
}
