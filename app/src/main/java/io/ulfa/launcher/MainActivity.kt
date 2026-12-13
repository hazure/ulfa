package io.ulfa.launcher

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.ulfa.launcher.controls.ControlLayoutEditorActivity
import io.ulfa.launcher.data.Game
import io.ulfa.launcher.display.DragDialog
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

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
        setContent { LauncherTheme(model.preferences.value) { LauncherRoot(model) } }
    }
}

internal val DeviceDensity = staticCompositionLocalOf { Density(1f) }

@Composable
private fun LauncherTheme(options: LauncherOptions, content: @Composable () -> Unit) {
    val system = isSystemInDarkTheme()
    val dark = options.appearance == Appearance.Dark || (options.appearance == Appearance.System && system)
    val mode = when (options.appearance) {
        Appearance.Light -> if (options.monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        Appearance.Dark -> if (options.monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
        Appearance.System -> if (options.monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    }
    val controller = remember(mode) { ThemeController(mode) }
    val density = LocalDensity.current
    val view = LocalView.current
    val window = (LocalContext.current as MainActivity).window
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(DeviceDensity provides density,
        LocalDensity provides Density(density.density * options.scale / 100f, density.fontScale)) {
        MiuixTheme(controller = controller) {
            val c = MiuixTheme.colorScheme
            val material = if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(material.copy(primary = c.primary, onPrimary = c.onPrimary,
                primaryContainer = c.primaryContainer, secondary = c.primary, background = c.background,
                surface = c.surface, onSurface = c.onSurface, onBackground = c.onBackground,
                secondaryContainer = c.primary.copy(alpha = .16f), onSecondaryContainer = c.primary,
                error = if (dark) Color(0xFFE89A99) else Color(0xFFB34E51)), content = content)
        }
    }
}

internal enum class Page(val title: String) { Home("ULFA"), Games("游戏"), Preferences("设置"), Theme("主题设置") }

internal class SystemAccess(val exempt: Boolean, val notified: Boolean, val battery: () -> Unit, val notifications: () -> Unit)

@Composable
private fun systemAccess(model: Launcher): SystemAccess {
    val activity = LocalContext.current as MainActivity
    val pkg = activity.packageName
    val uri = Uri.parse("package:$pkg")
    fun exempt() = activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(pkg)
    fun notified() = activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    var allowed by remember { mutableStateOf(exempt()) }
    var notifications by remember { mutableStateOf(notified()) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allowed = exempt()
                notifications = notified()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    fun open(intent: Intent) {
        runCatching { activity.startActivity(intent) }.recoverCatching {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
        }.onFailure { model.notice = "请在系统设置中打开 ULFA 应用详情" }
    }
    return SystemAccess(allowed, notifications, {
        open(if (allowed) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri))
    }, {
        open(if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, pkg) else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
    })
}

@Composable
private fun LauncherRoot(model: Launcher) {
    val context = LocalContext.current
    val prefs = model.preferences
    val options = prefs.value
    val access = systemAccess(model)
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var query by rememberSaveable { mutableStateOf("") }
    var descending by rememberSaveable { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Game?>(null) }
    var remove by remember { mutableStateOf<Game?>(null) }
    var stop by remember { mutableStateOf<String?>(null) }
    var tuning by remember { mutableStateOf(false) }
    var environment by remember { mutableStateOf(false) }
    val gamePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { query = ""; page = Page.Games; model.install(it, false) }
    }
    val runtimePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.install(it, true) }
    }
    val idle = model.busy == null
    val addGame = { gamePicker.launch(arrayOf("*/*")) }
    val addRuntime = { runtimePicker.launch(arrayOf("*/*")) }
    val snacks = remember { SnackbarHostState() }
    LaunchedEffect(model.notice) {
        model.notice?.let { text ->
            snacks.showSnackbar(text, "知道了", duration = SnackbarDuration.Long)
            if (model.notice == text) model.notice = null
        }
    }
    val back = { page = if (page == Page.Theme) Page.Preferences else Page.Home }
    val canGoBack = page != Page.Home
    var progress by remember { mutableFloatStateOf(0f) }
    val predictive = options.predictive && Build.VERSION.SDK_INT >= 33
    BackHandler(canGoBack && !predictive, back)
    PredictiveBackHandler(enabled = canGoBack && predictive) { events ->
        try {
            events.collect { progress = it.progress }
            back()
        } finally { progress = 0f }
    }
    val motion by animateFloatAsState(progress, label = "返回进度")
    val edge = if (canGoBack && options.edge && !predictive) Modifier.pointerInput(page) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.position.x > 24.dp.toPx()) return@awaitEachGesture
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { event, dx ->
                if (dx > 0) event.consume()
            } ?: return@awaitEachGesture
            var dx = start.position.x - down.position.x
            val finished = horizontalDrag(start.id) {
                dx += it.positionChange().x
                progress = (dx / size.width).coerceIn(0f, 1f)
                it.consume()
            }
            progress = 0f
            if (finished && dx > size.width * .23f) back()
        }
    } else Modifier
    LaunchedEffect(page, options.edge, predictive) { progress = 0f }
    val filtered = remember(model.games, query, descending) { visibleGames(model.games, query, descending) }
    val lists = Page.entries.map { key(it) { rememberLazyListState() } }
    LaunchedEffect(query, descending) { lists[Page.Games.ordinal].scrollToItem(0) }
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { LauncherBackdrop(layer) }
    val showNav = page != Page.Theme
    val clearance = if (!showNav) 16.dp else if (options.floating) 102.dp else 80.dp
    val quick: () -> Unit = {
        val id = model.sessionId
        when {
            id != null -> stop = id
            model.version == null -> addRuntime()
            else -> addGame()
        }
    }
    top.yukonga.miuix.kmp.basic.Scaffold { insets ->
        Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background).padding(insets).imePadding().then(edge)) {
            Box(Modifier.fillMaxSize().recordBackdrop(backdrop, options).graphicsLayer {
                translationX = size.width * motion * .65f
                alpha = 1f - motion * .4f
            }) {
                AnimatedContent(page, transitionSpec = {
                    if (!options.push) fadeIn() togetherWith fadeOut() else {
                        val sign = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        slideInHorizontally { it * sign } togetherWith slideOutHorizontally { -it * sign }
                    }
                }, label = "页面") { current ->
                    LazyColumn(Modifier.fillMaxSize(), state = lists[current.ordinal],
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 86.dp,
                            bottom = clearance + if (current == Page.Games) 80.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!idle && model.screen == null) item { LaunchPanel(model) }
                        when (current) {
                            Page.Home -> item { Dashboard(model, access, addRuntime) }
                            Page.Games -> {
                                item { GameSearch(query, { query = it }, idle, addGame, descending) { descending = !descending } }
                                if (filtered.isEmpty()) item { EmptyGames(model.games.isEmpty()) }
                                items(filtered, key = { it.id }) { game ->
                                    GameCard(game, model, { edit = game }, { remove = game }) {
                                        context.startActivity(Intent(context, ControlLayoutEditorActivity::class.java)
                                            .putExtra("gameId", game.id).putExtra("width", game.width).putExtra("height", game.height))
                                    }
                                }
                            }
                            Page.Preferences -> item { SettingsPage(model, access, addRuntime,
                                { page = Page.Theme }, { tuning = true }, { environment = true }) }
                            Page.Theme -> item { ThemeSettings(prefs) }
                        }
                    }
                }
            }
            Header(page, model, backdrop, options, back, quick)
            if (showNav) LauncherNavigation(page, { page = it }, options, backdrop, model.games.size,
                model.sessionId != null, Modifier.align(Alignment.BottomCenter))
            if (page == Page.Games) RoundAction(MiuixIcons.Add, "导入游戏", idle, addGame,
                Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = clearance), primary = true, size = 56.dp)
            SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter).padding(bottom = clearance))
        }
    }
    edit?.let { GameDialog(it, model) { edit = null } }
    if (tuning) DragDialog(model.dragSettings) { tuning = false }
    if (environment) {
        var value by rememberSaveable { mutableStateOf(model.global) }
        AlertDialog({ environment = false }, title = { Text("启动环境") }, text = {
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("每行 KEY=value") },
                placeholder = { Text("DXVK_HUD=fps") }, minLines = 3, maxLines = 10)
        }, confirmButton = { TextButton({ model.saveGlobal(value); environment = false }, enabled = idle) { Text("保存") } },
            dismissButton = { TextButton({ environment = false }) { Text("取消") } })
    }
    stop?.let { id ->
        if (id == model.sessionId) Confirm("结束会话？", "未保存的游戏进度将丢失。", "结束", { stop = null }) {
            model.stop(id)
        } else LaunchedEffect(id) { stop = null }
    }
    remove?.let { game -> Confirm("删除 ${game.entry.title}？", "将删除游戏、配置和按键布局，保留 Wine 前缀及其中的存档。",
        "删除", { remove = null }) { model.remove(game) } }
    model.logs?.let { text ->
        AlertDialog({ model.logs = null }, title = { Text("运行日志 · 末尾片段") }, text = {
            SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace) }
        }, confirmButton = { TextButton({ model.logs = null }) { Text("关闭") } })
    }
}

@Composable
private fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(dismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton({ confirm(); dismiss() }) { Text(action, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(dismiss) { Text("取消") } })
}
