package io.ulfa.launcher

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.os.PowerManager
import android.os.Build
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.ulfa.launcher.data.Game
import io.ulfa.launcher.display.GameDisplayActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = Launcher.get(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                snapshotFlow { model.pending }.collect { request ->
                    if (request == null || model.pending != request) return@collect
                    model.pending = null
                    if (request !== model.screen || model.stopping) return@collect
                    try {
                        startActivity(request.intent(this@MainActivity))
                    } catch (e: Exception) {
                        model.notice = e.message
                    }
                }
            }
        }
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xff73e1cd),
                onPrimary = Color(0xff03382f), primaryContainer = Color(0xff134f46), onPrimaryContainer = Color(0xffaff7e9),
                background = Color(0xff101718), surface = Color(0xff101718), surfaceVariant = Color(0xff263332),
                secondaryContainer = Color(0xff254b46), onSecondaryContainer = Color(0xffb4f2e4))
            else lightColorScheme(primary = Color(0xff006b5e), primaryContainer = Color(0xffc0f3e8),
                onPrimaryContainer = Color(0xff003a32), background = Color(0xfff6faf8), surface = Color(0xfff6faf8),
                surfaceVariant = Color(0xffe7efec), secondaryContainer = Color(0xffcdeee7), onSecondaryContainer = Color(0xff06443b))
            MaterialTheme(colorScheme = colors) { Home(model) }
        }
    }
}

@Composable
private fun Home(model: Launcher) {
    var settings by rememberSaveable { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Game?>(null) }
    var remove by remember { mutableStateOf<Game?>(null) }
    val gamePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.install(it, false) }
    }
    val runtimePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.install(it, true) }
    }
    val idle = model.busy == null
    val running = model.sessionId != null
    val snacks = remember { SnackbarHostState() }
    LaunchedEffect(model.notice) {
        model.notice?.let { text ->
            snacks.showSnackbar(text, "知道了", duration = SnackbarDuration.Long)
            if (model.notice == text) model.notice = null
        }
    }
    BackHandler(settings || running) { settings = false }
    Scaffold(snackbarHost = { SnackbarHost(snacks) }, bottomBar = {
        NavigationBar {
            NavigationBarItem(!settings, { settings = false }, icon = { Icon(Icons.Rounded.SportsEsports, null) }, label = { Text("游戏库") })
            NavigationBarItem(settings, { settings = true }, enabled = !running,
                icon = { Icon(Icons.Rounded.Settings, null) }, label = { Text("设置") })
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (settings) "设置" else "游戏库", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold)
                Text("ULFA   /   0.1.0", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            if (!idle) LaunchPanel(model)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val version = model.version
                            Text(if (version != null) "ULFAlib  $version  ·  校验通过" else "ULFAlib  ·  尚未就绪",
                                style = MaterialTheme.typography.titleMedium)
                            if (settings || version == null) {
                                Text("首次请选择完整包。更新时可选择四文件增量包，导入后自动校验。", style = MaterialTheme.typography.bodyMedium)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Button({ runtimePicker.launch(arrayOf("*/*")) }, enabled = idle) { Text("导入完整包 / 增量包") }
                                    if (settings) TextButton({ model.verify() }, enabled = idle) { Text("校验") }
                                }
                            }
                        }
                    }
                }
                if (settings) {
                    item { Settings(model, idle) }
                } else {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("本地游戏  ·  ${model.games.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            FilledTonalButton({ gamePicker.launch(arrayOf("*/*")) }, enabled = idle) {
                                Icon(Icons.Rounded.Add, null); Text(" 导入游戏")
                            }
                        }
                    }
                    if (model.games.isEmpty()) item {
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.SportsEsports, null, Modifier.size(60.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("导入第一款 Unity 游戏", style = MaterialTheme.typography.titleLarge)
                            Text("选择本地 Windows 游戏包", Modifier.padding(top = 8.dp))
                            Text("ZIP  ·  TAR.GZ  ·  TGZ  ·  TAR", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    items(model.games, key = { it.id }) { game ->
                        Card {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(game.entry.title, style = MaterialTheme.typography.titleLarge, maxLines = 2)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Tag(game.entry.arch, game.entry.arch == "x86")
                                    Tag(game.entry.backend)
                                    if (game.loader || game.entry.hasWinhttpLoader) Tag(if (game.loader) "BepInEx 开启" else "winhttp.dll")
                                }
                                if (game.entry.arch == "x86") Text("32 位程序，部分插件或图形功能可能不兼容。", color = MaterialTheme.colorScheme.error)
                                Text("${game.width} × ${game.height}   ·   ${game.api.label}   ·   ${if (game.isolated) "独立" else "共享"}前缀")
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Button({ model.play(game) }, enabled = idle && model.version != null) {
                                        Icon(Icons.Rounded.PlayArrow, null); Text("启动")
                                    }
                                    TextButton({ edit = game }, enabled = idle) { Text("配置") }
                                    Spacer(Modifier.weight(1f))
                                    IconButton({ remove = game }, enabled = idle) { Icon(Icons.Rounded.DeleteOutline, "删除游戏") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    edit?.let { GameDialog(it, model) { edit = null } }
    remove?.let { game ->
        AlertDialog({ remove = null }, title = { Text("删除 ${game.entry.title}？") },
            text = { Text("将删除游戏、配置和按键布局，保留 Wine 前缀及其中的存档。") },
            confirmButton = { TextButton({ model.remove(game); remove = null }) { Text("删除") } },
            dismissButton = { TextButton({ remove = null }) { Text("取消") } })
    }
    model.logs?.let { text ->
        AlertDialog({ model.logs = null }, title = { Text("运行日志 · 末尾片段") }, text = {
            SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace) }
        }, confirmButton = { TextButton({ model.logs = null }) { Text("关闭") } })
    }
}

@Composable
private fun Tag(label: String, warn: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.small, color = if (warn) colors.errorContainer else colors.primaryContainer) {
        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun LaunchPanel(model: Launcher) {
    val id = model.sessionId
    val phase = model.phase
    var elapsed by remember(id) { mutableLongStateOf(0L) }
    LaunchedEffect(id) {
        if (id != null) while (true) {
            elapsed = (SystemClock.elapsedRealtime() - model.started) / 1000
            delay(1000)
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(model.busy.orEmpty(), maxLines = 1, style = MaterialTheme.typography.titleMedium)
        if (phase == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            val title = if (phase.coldStart) "冷启动" else "热启动"
            Text("$title  ${phase.step}/${phase.totalSteps}  ·  ${phase.detail}")
            LinearProgressIndicator({ phase.step.toFloat() / phase.totalSteps }, Modifier.fillMaxWidth())
        }
        if (id != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (model.stopping) "正在结束会话…" else "已耗时 $elapsed 秒", Modifier.weight(1f))
            val screen = model.screen
            if (screen != null) {
                Button({ model.pending = screen }, enabled = !model.stopping) { Text("返回游戏") }
            } else TextButton({ model.stop(id) }, enabled = !model.stopping) { Text("取消启动") }
        }
    }
}

@Composable
private fun Settings(model: Launcher, idle: Boolean) {
    val context = LocalContext.current
    val lifecycle = (context as ComponentActivity).lifecycle
    val power = context.getSystemService(PowerManager::class.java)
    fun exempt() = runCatching { power.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    var allowed by remember { mutableStateOf(exempt()) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) allowed = exempt() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var value by rememberSaveable(model.global) { mutableStateOf(model.global) }
    var tuning by remember { mutableStateOf(false) }
    if (tuning) io.ulfa.launcher.display.DragDialog(model.dragSettings) { tuning = false }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton({ tuning = true }) { Text("触控长按拖动灵敏度") }
        HorizontalDivider()
        Text("后台保活（忽略电池优化）", style = MaterialTheme.typography.titleMedium)
        Text(if (allowed) "已允许" else "未允许，系统可能暂停后台游戏")
        if (!allowed) FilledTonalButton({
            runCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")))
            }.recoverCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure { model.notice = "请在系统的应用电池设置中允许后台运行" }
        }) { Text("申请后台保活") }
        if (Build.VERSION.SDK_INT >= 33) TextButton({
            runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                .onFailure { model.notice = "请在系统设置中开启通知" }
        }) { Text("会话通知设置") }
        HorizontalDivider()
        Text("启动环境", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("全局变量，每行 KEY=value") },
            placeholder = { Text("DXVK_HUD=fps") }, minLines = 3)
        FilledTonalButton({ model.saveGlobal(value) }, enabled = idle) { Text("保存环境变量") }
        HorizontalDivider()
        Text("运行日志", style = MaterialTheme.typography.titleMedium)
        Row {
            TextButton({ model.readLogs() }, enabled = idle) { Text("查看 ulfa.log") }
            TextButton({ model.clearLogs() }, enabled = idle) { Text("清空日志") }
        }
        HorizontalDivider()
        Text("本地存储", style = MaterialTheme.typography.titleMedium)
        Text(model.storage)
    }
}
