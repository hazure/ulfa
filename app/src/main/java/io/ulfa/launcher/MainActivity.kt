package io.ulfa.launcher

import io.ulfa.launcher.app.AppContainer
import io.ulfa.launcher.core.model.Appearance
import io.ulfa.launcher.core.model.LauncherOptions
import io.ulfa.launcher.feature.games.*
import io.ulfa.launcher.feature.home.Dashboard
import io.ulfa.launcher.feature.sessions.ImportTarget
import io.ulfa.launcher.feature.sessions.Launcher
import io.ulfa.launcher.feature.sessions.LaunchPanel
import io.ulfa.launcher.feature.settings.*
import io.ulfa.launcher.feature.shared.*
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.ulfa.launcher.feature.home.HomeViewModel
import io.ulfa.launcher.feature.sessions.LauncherState
import kotlinx.coroutines.flow.collectLatest
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.ulfa.launcher.controls.EmbeddedEditor
import io.ulfa.launcher.core.model.Game
import io.ulfa.launcher.feature.background.Mark
import io.ulfa.launcher.feature.background.UlfaRhythmBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {
    private companion object { val cold = ColdEntry() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = AppContainer.get(this)
        val dispatchers = AppContainer.dispatchers
        val pages = ViewModelProvider(this, viewModelFactory {
            initializer { HomeViewModel(dispatchers) }
            initializer { GamesViewModel(createSavedStateHandle(), model.state, dispatchers) }
            initializer { SettingsViewModel(model.preferences, dispatchers) }
        })
        val home = pages[HomeViewModel::class.java]
        val games = pages[GamesViewModel::class.java]
        val settings = pages[SettingsViewModel::class.java]
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.navigation.collect { request ->
                    if (request == null || !model.claimScreen(request)) return@collect
                    try {
                        startActivity(request.intent(this@MainActivity))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        model.notifyUser(e.message)
                    }
                }
            }
        }
        val play = cold.take(intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER),
            savedInstanceState != null, model.state.value.sessionId != null || model.state.value.pending != null)
        setContent {
            val state by model.state.collectAsState()
            val preferences by settings.state.collectAsState()
            val o = preferences.options
            var intro by remember { mutableStateOf(play) }
            LauncherTheme(o) {
                LauncherRoot(model, state, home, games, settings, o)
                if (intro && state.sessionId == null) CompositionLocalProvider(LocalDensity provides DeviceDensity.current) {
                    StartupMark(o.appearance == Appearance.Dark || o.appearance == Appearance.System && isSystemInDarkTheme()) { intro = false }
                }
                LaunchedEffect(state.sessionId) { if (state.sessionId != null) intro = false }
            }
        }
    }
}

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
    val zoom by animateFloatAsState(options.scale / 100f, Motion.springSpec(), label = "界面缩放")
    CompositionLocalProvider(DeviceDensity provides density, LocalOptions provides options,
        LocalDensity provides Density(density.density * zoom, density.fontScale)) {
        MiuixTheme(controller = controller) {
            val target = MiuixTheme.colorScheme
            @Composable fun tone(color: Color) = animateColorAsState(color, Motion.springSpec(), label = "主题").value
            val c = target.copy(primary = tone(target.primary), onPrimary = tone(target.onPrimary),
                primaryContainer = tone(target.primaryContainer), background = tone(target.background),
                onBackground = tone(target.onBackground), surface = tone(target.surface), onSurface = tone(target.onSurface),
                onSurfaceSecondary = tone(target.onSurfaceSecondary), surfaceContainer = tone(target.surfaceContainer),
                onSurfaceContainer = tone(target.onSurfaceContainer), onSurfaceVariantSummary = tone(target.onSurfaceVariantSummary))
            val material = if (dark) darkColorScheme() else lightColorScheme()
            MiuixTheme(colors = c) {
            MaterialTheme(material.copy(primary = c.primary, onPrimary = c.onPrimary,
                primaryContainer = c.primaryContainer, secondary = c.primary, background = c.background,
                surface = c.surface, onSurface = c.onSurface, onBackground = c.onBackground,
                secondaryContainer = c.primary.copy(alpha = .16f), onSecondaryContainer = c.primary,
                error = if (dark) Color(0xFFE89A99) else Color(0xFFB34E51)), content = content)
            }
        }
    }
}

internal enum class Page(val title: String) { Home("ULFA"), Games("游戏"), Preferences("设置"), Theme("主题设置") }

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
        }.onFailure { model.notifyUser("请在系统设置中打开 ULFA 应用详情") }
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
private fun LauncherRoot(model: Launcher, state: LauncherState, dashboard: HomeViewModel,
    games: GamesViewModel, prefs: SettingsViewModel, options: LauncherOptions) {
    val library by games.state.collectAsState()
    val (query, descending, filtered) = library
    val access = systemAccess(model)
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var edit by remember { mutableStateOf<Game?>(null) }
    var editor by remember { mutableStateOf<Game?>(null) }
    var runtimeAction by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<Game?>(null) }
    var stop by remember { mutableStateOf<String?>(null) }
    var tuning by remember { mutableStateOf(false) }
    var environment by remember { mutableStateOf(false) }
    val gamePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { games.search(""); page = Page.Games; model.install(it, ImportTarget.Game) }
    }
    val runtimePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.install(it, ImportTarget.Runtime) }
    }
    val idle = state.busy == null
    val addGame = { gamePicker.launch(arrayOf("*/*")) }
    val addRuntime = { runtimeAction = "导入运行库" }
    val snacks = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.notices.collectLatest { text ->
            if (text != null) {
                snacks.showSnackbar(text, "知道了", duration = SnackbarDuration.Long)
                model.notifyUser(null)
            }
        }
    }
    val base = if (page == Page.Theme) Page.Preferences else page
    val mark = when (base) {
        Page.Home -> Mark.Home
        Page.Games -> Mark.Play
        Page.Preferences, Page.Theme -> Mark.Settings
    }
    val root = rememberMotion(false)
    val editorParent = rememberMotion(false)
    val tab = key(base != Page.Home) { rememberMotion(false) }
    val theme = if (page == Page.Theme) rememberMotion() else null
    val overlay = edit != null || remove != null || tuning || environment || runtimeAction != null ||
        state.logs != null || stop != null || editor != null
    val home = { page = Page.Home }
    val previous = { page = Page.Preferences }
    tab.BindBack(base != Page.Home && theme == null && !overlay, pop = home)
    theme?.BindBack(!overlay, pop = previous)
    val lists = Page.entries.map { key(it) { rememberLazyListState() } }
    LaunchedEffect(query, descending) { lists[Page.Games.ordinal].scrollToItem(0) }
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { LauncherBackdrop(layer) }
    val clearance = if (options.floating) 102.dp else 80.dp
    val quick: () -> Unit = {
        val id = state.sessionId
        when {
            id != null -> stop = id
            state.version == null -> addRuntime()
            else -> addGame()
        }
    }
    val gamesList = lists[Page.Games.ordinal]
    val hideFab by remember(gamesList) { derivedStateOf { gamesList.isScrollInProgress && gamesList.lastScrolledForward } }
    @Composable fun body(current: Page) {
                    LazyColumn(Modifier.fillMaxSize(), state = lists[current.ordinal],
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 86.dp,
                            bottom = when (current) { Page.Theme -> 36.dp; Page.Games -> clearance + 80.dp; else -> clearance + 12.dp }),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (!idle && state.screen == null) item("progress") { Box(Modifier.animateItem()) { LaunchPanel(state, model::stop) } }
                        when (current) {
                            Page.Home -> item("overview") { Box(Modifier.animateItem()) { Dashboard(state, dashboard.state.collectAsState().value.gpu, model::showGame, access, addRuntime) } }
                            Page.Games -> {
                                item("search") { GameSearch(query, games::search, idle, addGame, descending, games::sort) }
                                when (filtered) {
                                    LookupState.EmptyLibrary, LookupState.NoMatch -> item("empty") {
                                        Box(Modifier.animateItem()) { Swap(filtered == LookupState.EmptyLibrary) { EmptyGames(it) } }
                                    }
                                    is LookupState.Matches -> items(filtered.games, key = { it.id }) { game ->
                                        Box(Modifier.animateItem(placementSpec = Motion.springSpec())) {
                                            GameCard(game, state, { model.play(game, ContainerSessionService::start) }, model::showGame, { edit = game }, { remove = game }) { editor = game }
                                        }
                                    }
                                }
                            }
                            Page.Preferences -> item { SettingsPage(model, prefs, options, access, addRuntime,
                                { page = Page.Theme }, { tuning = true }, { environment = true }, { runtimeAction = "校验运行库" }) }
                            Page.Theme -> item { ThemeSettings(prefs, options) }
                        }
                    }
    }
    MotionLayer(editorParent, Modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalParentMotion provides root) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
      UlfaRhythmBackground(LocalContext.current as MainActivity, mark, MiuixTheme.colorScheme.background.red < .5f,
          model.background.value, isGameSessionForeground = state.pending != null)
      Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
      MotionLayer(root, Modifier.fillMaxSize()) {
        Box(theme?.behind(Modifier.fillMaxSize())?.graphicsLayer { alpha = if (theme.reveal == 0f) 0f else 1f } ?: Modifier.fillMaxSize()) {
            val edge = tab.edge(Modifier.fillMaxSize(), options.edge && base != Page.Home && theme == null && !overlay, pop = home)
            if (tab.returning && base != Page.Home) {
                Box(tab.behind(Modifier.fillMaxSize()).background(MiuixTheme.colorScheme.background)) { body(Page.Home) }
                Box(tab.shade(Modifier.matchParentSize()))
            }
            Box(tab.front(edge).recordBackdrop(backdrop, options).background(
                if (tab.returning) MiuixTheme.colorScheme.background else Color.Transparent)) {
                AnimatedContent(base, transitionSpec = {
                    (fadeIn(Motion.springSpec()) togetherWith fadeOut(Motion.springSpec())).using(null)
                }, label = "页面") { current ->
                    val distance = transition.animateFloat(transitionSpec = { Motion.springSpec() }, label = "标签位移") {
                        when (it) { EnterExitState.PreEnter -> 1f; EnterExitState.Visible -> 0f; EnterExitState.PostExit -> -1f }
                    }
                    Box(Modifier.graphicsLayer {
                        translationX = size.width * distance.value * .09f
                        scaleX = 1f - kotlin.math.abs(distance.value) * .025f
                        scaleY = scaleX
                    }) { body(current) }
                }
            }
            Header(base, state, backdrop, options, home, quick)
            LauncherNavigation(base, { if (!tab.returning) page = it }, options, backdrop, state.games.size,
                state.sessionId != null, Modifier.align(Alignment.BottomCenter))
            AnimatedVisibility(base == Page.Games && !hideFab, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = clearance),
                enter = Motion.enter, exit = Motion.exit) {
                RoundAction(MiuixIcons.Add, "导入游戏", idle, addGame, primary = true, size = 56.dp)
            }
            SnackbarHost(snacks, Modifier.align(Alignment.BottomCenter).padding(bottom = clearance))
        }
        if (theme != null) {
            val source = rememberGraphicsLayer()
            val glass = remember(source) { LauncherBackdrop(source) }
            Box(theme.shade(Modifier.matchParentSize(), opacity = if (theme.reveal == 0f) 0f else .22f).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
            Box(theme.front(theme.edge(Modifier.fillMaxSize(), options.edge && !overlay, pop = previous))
                .background(if (theme.reveal > 0f) MiuixTheme.colorScheme.background else Color.Transparent)) {
                Box(Modifier.fillMaxSize().recordBackdrop(glass, options)) { body(Page.Theme) }
                Header(Page.Theme, state, glass, options, { theme.close(previous) }, quick)
            }
        }
      }
      Box(Modifier.fillMaxSize()) {
    edit?.let { GameDialog(it, model, { value -> editor = value }) { edit = null } }
    if (tuning) SensitivityPanel(model.dragSettings) { tuning = false }
    runtimeAction?.let { title ->
        val importing = title == "导入运行库"
        MotionDialog({ runtimeAction = null }, { Text(title) }, { Text(if (importing) "首次导入请选择完整包，已有运行库可选增量包。" else "检查全部运行库文件与 SHA-256 清单。") },
            { TextButton({ close { runtimeAction = null; if (importing) runtimePicker.launch(arrayOf("*/*")) else model.verify() } }) { Text(if (importing) "选择文件" else "开始校验") } },
            { TextButton({ close { runtimeAction = null } }) { Text("取消") } })
    }
    if (environment) {
        var value by rememberSaveable { mutableStateOf(state.global) }
        MotionDialog({ environment = false }, title = { Text("启动环境") }, text = {
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("每行 KEY=value") },
                placeholder = { Text("DXVK_HUD=fps") }, minLines = 3, maxLines = 10)
        }, confirmButton = { TextButton({ close { model.saveGlobal(value); environment = false } }, enabled = idle) { Text("保存") } },
            dismissButton = { TextButton({ close { environment = false } }) { Text("取消") } })
    }
    stop?.let { id ->
        if (id == state.sessionId) Confirm("结束会话？", "未保存的游戏进度将丢失。", "结束", { stop = null }) {
            model.stop(id)
        } else LaunchedEffect(id) { stop = null }
    }
    remove?.let { game -> Confirm("删除 ${game.entry.title}？", "将删除游戏、配置和按键布局，保留 Wine 前缀及其中的存档。",
        "删除", { remove = null }) { model.remove(game) } }
    state.logs?.let { text ->
        MotionDialog({ model.dismissLogs() }, title = { Text("运行日志 · 末尾片段") }, text = {
            SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace) }
        }, confirmButton = { TextButton({ close { model.dismissLogs() } }) { Text("关闭") } })
    }
      }
    }
    }
    }
    }
    editor?.let { game -> EmbeddedEditor(game, editorParent) { editor = null } }
}

@Composable
private fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    MotionDialog(dismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton({ close { confirm(); dismiss() } }) { Text(action, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ close(dismiss) }) { Text("取消") } })
}
