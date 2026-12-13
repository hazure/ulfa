package io.ulfa.launcher

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.ulfa.launcher.controls.ControlLayoutEditorActivity
import io.ulfa.launcher.data.Api
import io.ulfa.launcher.data.Game
import io.ulfa.launcher.data.InputMode
import io.ulfa.launcher.data.Scaling
import io.ulfa.launcher.runtime.Session

@Composable
internal fun GameDialog(initial: Game, model: Launcher, close: () -> Unit) {
    val context = LocalContext.current
    var game by remember { mutableStateOf(initial) }
    var width by remember { mutableStateOf(initial.width.toString()) }
    var height by remember { mutableStateOf(initial.height.toString()) }
    var message by remember { mutableStateOf("") }
    fun validated(action: (Game) -> Unit) {
        try {
            val value = game.copy(width = width.toIntOrNull() ?: 0, height = height.toIntOrNull() ?: 0)
            Session.json(context.filesDir, value, "validation", model.global)
            message = ""
            action(value)
        } catch (e: Exception) {
            message = e.message ?: "配置无效"
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text(game.entry.title, maxLines = 1) }, text = {
        Column {
            if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("主程序 · ${game.entry.arch} · ${game.entry.backend}")
                Options(game.entries.map { it.exe }, game.selected) { game = game.copy(selected = it) }
                SelectionContainer { Text("存档 · prefixes/${game.prefix}\n${game.entry.savePath}") }
                Text("渲染 API")
                Options(Api.entries.map { it.label }, game.api.ordinal) { game = game.copy(api = Api.entries[it]) }
                Text("显示分辨率")
                val presets = listOf(1280 to 720, 1600 to 900, 1920 to 1080, 540 to 960, 720 to 1280)
                Options(presets.map { "${it.first}×${it.second}" }, presets.indexOf(width.toIntOrNull() to height.toIntOrNull())) {
                    width = presets[it].first.toString()
                    height = presets[it].second.toString()
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(width, { width = it }, Modifier.weight(1f), label = { Text("宽") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    OutlinedTextField(height, { height = it }, Modifier.weight(1f), label = { Text("高") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                }
                Text("偶数 · 256–3840 × 256–2160", style = MaterialTheme.typography.labelMedium)
                Text("默认输入模式")
                Options(InputMode.entries.map { it.label }, game.inputMode.ordinal) { game = game.copy(inputMode = InputMode.entries[it]) }
                Text("画面缩放滤波")
                Options(Scaling.entries.map { it.label }, game.scaling.ordinal) { game = game.copy(scaling = Scaling.entries[it]) }
                Toggle("自动注入 Unity 窗口参数", game.window) { game = game.copy(window = it) }
                Toggle("独立 Wine 前缀", game.isolated) { game = game.copy(isolated = it) }
                Toggle("BepInEx / Doorstop", game.loader) { game = game.copy(loader = it) }
                if (game.entry.hasWinhttpLoader) Text("已发现 winhttp.dll，开启后使用 winhttp=n,b")
                OutlinedTextField(game.args, { game = game.copy(args = it) }, Modifier.fillMaxWidth(), label = { Text("额外参数（支持引号）") })
                OutlinedTextField(game.dll, { game = game.copy(dll = it) }, Modifier.fillMaxWidth(), label = { Text("DLL 覆盖（分号分组）") })
                OutlinedTextField(game.env, { game = game.copy(env = it) }, Modifier.fillMaxWidth(), label = { Text("环境变量，每行 KEY=value") })
                OutlinedButton({ validated {
                    context.startActivity(Intent(context, ControlLayoutEditorActivity::class.java)
                        .putExtra("gameId", it.id).putExtra("width", it.width).putExtra("height", it.height))
                } }) { Text("编辑虚拟按键布局") }
            }
        }
    }, confirmButton = { TextButton({ validated { model.save(it); close() } }) { Text("保存") } },
        dismissButton = { TextButton(close) { Text("取消") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(values: List<String>, selected: Int, select: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEachIndexed { i, text -> FilterChip(i == selected, { select(i) }, { Text(text) }) }
    }
}

@Composable
private fun Toggle(label: String, enabled: Boolean, update: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(enabled, update)
    }
}
