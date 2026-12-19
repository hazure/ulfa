package io.ulfa.launcher

import io.ulfa.launcher.app.AppContainer
import io.ulfa.launcher.core.model.Appearance
import io.ulfa.launcher.core.model.LauncherOptions
import io.ulfa.launcher.feature.games.*
import io.ulfa.launcher.feature.home.Dashboard
import io.ulfa.launcher.feature.sessions.ImportTarget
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
import io.ulfa.launcher.feature.shared.PanelText as Text
import io.ulfa.launcher.feature.background.BackgroundOptions
import io.ulfa.launcher.feature.sessions.GameScreen
import io.ulfa.launcher.feature.sessions.TouchDragConfig
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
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
import kotlinx.coroutines.delay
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
                val library by games.state.collectAsState()
                val overview by home.state.collectAsState()
                val actions = remember(model, games, settings) {
                    LauncherActions(games::search, games::sort, model::install, model::stop, model::showGame,
                        { model.play(it, ContainerSessionService::start) }, settings::save, model.background::save,
                        model::readLogs, model::clearLogs, model::save, model.dragSettings::save, model::verify,
                        model::saveGlobal, model::remove, model::dismissLogs, model::notifyUser)
                }
                val notice by model.notices.collectAsState(null)
                LauncherRoot(state, overview.gpu, library, o, model.background.value, model.dragSettings.value, notice, actions)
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
            MiuixTheme(colors = c, content = content)
        }
    }
}

internal enum class Page(val title: String) { Home("ULFA"), Games("游戏"), Preferences("设置"), Theme("主题设置") }

@Composable
private fun systemAccess(notifyUser: (String?) -> Unit): SystemAccess {
    val activity = LocalContext.current as MainActivity
    val pkg = activity.packageName
    val uri = remember(pkg) { Uri.parse("package:$pkg") }
    fun exempt() = activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(pkg)
    fun notified() = activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    var allowed by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(false) }
    DisposableEffect(activity) {
        allowed = exempt()
        notifications = notified()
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
        }.onFailure { notifyUser("请在系统设置中打开 ULFA 应用详情") }
    }
    return remember(activity, notifyUser, allowed, notifications) {
        SystemAccess(allowed, notifications, {
            open(if (allowed) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri))
        }, {
            open(if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, pkg) else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
        })
    }
}

@Stable
private class LauncherActions(
    val search: (String) -> Unit, val sort: () -> Unit, val install: (Uri, ImportTarget) -> Unit,
    val stop: (String) -> Unit, val showGame: (GameScreen) -> Unit, val play: (Game) -> Unit,
    val preferences: (LauncherOptions) -> Unit, val background: (BackgroundOptions) -> Unit,
    val readLogs: () -> Unit, val clearLogs: () -> Unit, val save: (Game) -> Unit,
    val drag: (TouchDragConfig) -> Unit, val verify: () -> Unit, val saveGlobal: (String) -> Unit,
    val remove: (Game) -> Unit, val dismissLogs: () -> Unit, val notifyUser: (String?) -> Unit
)

@Composable
private fun LauncherRoot(state: LauncherState, gpu: String, library: GamesState, options: LauncherOptions,
    background: BackgroundOptions, drag: TouchDragConfig, notice: String?, actions: LauncherActions) {
    val access = systemAccess(actions.notifyUser)
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var edit by remember { mutableStateOf<Game?>(null) }
    var editor by remember { mutableStateOf<Game?>(null) }
    var runtimeAction by remember { mutableStateOf<String?>(null) }
    var remove by remember { mutableStateOf<Game?>(null) }
    var stop by remember { mutableStateOf<String?>(null) }
    var tuning by remember { mutableStateOf(false) }
    var environment by remember { mutableStateOf(false) }
    val gamePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { actions.search(""); page = Page.Games; actions.install(it, ImportTarget.Game) }
    }
    val runtimePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { actions.install(it, ImportTarget.Runtime) }
    }
    val addGame = { gamePicker.launch(arrayOf("*/*")) }
    val addRuntime = { runtimeAction = "导入运行库" }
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
    val homeList = rememberLazyListState()
    val gamesList = rememberLazyListState()
    val settingsList = rememberLazyListState()
    val themeList = rememberLazyListState()
    LaunchedEffect(library.query, library.descending) { gamesList.scrollToItem(0) }
    val clearance = if (options.floating) 102.dp else 80.dp
    val quick: () -> Unit = {
        val id = state.sessionId
        when {
            id != null -> stop = id
            state.version == null -> addRuntime()
            else -> addGame()
        }
    }
    val body: @Composable (Page) -> Unit = { current ->
        val list = when (current) {
            Page.Home -> homeList
            Page.Games -> gamesList
            Page.Preferences -> settingsList
            Page.Theme -> themeList
        }
        LauncherPage(current, list, clearance, state, library, gpu, options, background,
            access, actions, addRuntime, addGame, { edit = it }, { remove = it }, { editor = it },
            { page = Page.Theme }, { tuning = true }, { environment = true }, { runtimeAction = "校验运行库" })
    }
    MotionLayer(editorParent, Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalParentMotion provides root) {
            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background)) {
                UlfaRhythmBackground(LocalContext.current as MainActivity, mark, MiuixTheme.colorScheme.background.red < .5f,
                    background, isGameSessionForeground = state.pending != null)
                Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                    MotionLayer(root, Modifier.fillMaxSize()) {
                        LauncherTabs(base, tab, theme, overlay, home, previous, quick, options, state, clearance,
                            gamesList, { page = it }, addGame, notice, { actions.notifyUser(null) }, body)
                    }
                    Box(Modifier.fillMaxSize()) {
                        edit?.let { GameDialog(it, state.global, actions.save, { editor = it }) { edit = null } }
                        if (tuning) SensitivityPanel(drag, actions.drag) { tuning = false }
                        LauncherDialogs(state, actions, runtimeAction, { runtimeAction = null },
                            { runtimePicker.launch(arrayOf("*/*")) }, environment, { environment = false },
                            stop, { stop = null }, remove, { remove = null })
                    }
                }
            }
        }
    }
    editor?.let { game -> EmbeddedEditor(game, editorParent) { editor = null } }
}

@Composable
private fun LauncherPage(current: Page, list: LazyListState, clearance: Dp, state: LauncherState,
    library: GamesState, gpu: String, options: LauncherOptions, background: BackgroundOptions,
    access: SystemAccess, actions: LauncherActions, addRuntime: () -> Unit, addGame: () -> Unit,
    edit: (Game) -> Unit, remove: (Game) -> Unit, editor: (Game) -> Unit, theme: () -> Unit,
    tune: () -> Unit, environment: () -> Unit, verify: () -> Unit) {
    val (query, descending, filtered) = library
    val idle = state.busy == null
    LazyColumn(Modifier.fillMaxSize(), state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 86.dp,
            bottom = when (current) { Page.Theme -> 36.dp; Page.Games -> clearance + 80.dp; else -> clearance + 12.dp }),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!idle && state.screen == null) item(key = "progress", contentType = "progress") { Box(Modifier.animateItem()) { LaunchPanel(state, actions.stop) } }
        when (current) {
            Page.Home -> item(key = "overview", contentType = "overview") { Box(Modifier.animateItem()) { Dashboard(state, gpu, actions.showGame, access, addRuntime) } }
            Page.Games -> {
                item(key = "search", contentType = "search") { GameSearch(query, actions.search, idle, addGame, descending, actions.sort) }
                when (filtered) {
                    LookupState.EmptyLibrary, LookupState.NoMatch -> item(key = "empty", contentType = "empty") {
                        Box(Modifier.animateItem()) { Swap(filtered == LookupState.EmptyLibrary) { EmptyGames(it) } }
                    }
                    is LookupState.Matches -> items(filtered.games, key = { it.id }, contentType = { "game" }) { game ->
                        Box(Modifier.animateItem(placementSpec = Motion.springSpec())) {
                            GameCard(game, state, { actions.play(game) }, actions.showGame, { edit(game) }, { remove(game) }) { editor(game) }
                        }
                    }
                }
            }
            Page.Preferences -> item(key = "settings", contentType = "settings") {
                SettingsPage(state, background, actions.background, actions.readLogs, actions.clearLogs,
                    actions.preferences, options, access, addRuntime, theme, tune, environment, verify)
            }
            Page.Theme -> item(key = "theme", contentType = "theme") { ThemeSettings(actions.preferences, options) }
        }
    }
}

@Composable
private fun LauncherTabs(base: Page, tab: BackMotion, theme: BackMotion?, overlay: Boolean,
    home: () -> Unit, previous: () -> Unit, quick: () -> Unit, options: LauncherOptions, state: LauncherState,
    clearance: Dp, gamesList: LazyListState, select: (Page) -> Unit, addGame: () -> Unit,
    notice: String?, dismiss: () -> Unit, body: @Composable (Page) -> Unit) {
    val idle = state.busy == null
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { LauncherBackdrop(layer) }
    val hideFab by remember(gamesList) { derivedStateOf { gamesList.isScrollInProgress && gamesList.lastScrolledForward } }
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
        LauncherNavigation(base, { if (!tab.returning) select(it) }, options, backdrop, state.games.size,
            state.sessionId != null, Modifier.align(Alignment.BottomCenter))
        AnimatedVisibility(base == Page.Games && !hideFab, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = clearance),
            enter = Motion.enter, exit = Motion.exit) {
            RoundAction(MiuixIcons.Add, "导入游戏", idle, addGame, primary = true, size = 56.dp)
        }
        notice?.let { Notice(it, dismiss, Modifier.align(Alignment.BottomCenter).padding(bottom = clearance)) }
    }
    if (theme != null) Box(Modifier.fillMaxSize()) {
        val source = rememberGraphicsLayer()
        val glass = remember(source) { LauncherBackdrop(source) }
        val background = MiuixTheme.colorScheme.background
        Box(Modifier.matchParentSize().drawBehind {
            val p = theme.reveal
            if (p > 0f) drawRect(Color.Black, alpha = .22f * (1f - p))
        }.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
        Box(theme.front(theme.edge(Modifier.fillMaxSize(), options.edge && !overlay, pop = previous))
            .drawBehind { if (theme.reveal > 0f) drawRect(background) }) {
            Box(Modifier.fillMaxSize().recordBackdrop(glass, options)) { body(Page.Theme) }
            Header(Page.Theme, state, glass, options, { theme.close(previous) }, quick)
        }
    }
}

@Composable
private fun Notice(message: String, dismiss: () -> Unit, modifier: Modifier) {
    val manager = LocalAccessibilityManager.current
    val latest by rememberUpdatedState(dismiss)
    LaunchedEffect(message) {
        delay(manager?.calculateRecommendedTimeoutMillis(10000L, containsText = true, containsControls = true) ?: 10000L)
        latest()
    }
    val c = MiuixTheme.colorScheme
    Row(modifier.padding(12.dp).background(c.onSurface, RoundedCornerShape(8.dp))
        .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), color = c.surface)
        PanelAction(dismiss, color = c.surface) { Text("知道了") }
    }
}

@Composable
private fun LauncherDialogs(state: LauncherState, actions: LauncherActions, runtimeAction: String?,
    dismissRuntime: () -> Unit, pick: () -> Unit, environment: Boolean, dismissEnvironment: () -> Unit,
    stop: String?, dismissStop: () -> Unit, remove: Game?, dismissRemove: () -> Unit) {
    val idle = state.busy == null
    runtimeAction?.let { title ->
        val importing = title == "导入运行库"
        MotionDialog({ dismissRuntime() }, { Text(title) }, { Text(if (importing) "首次导入请选择完整包，已有运行库可选增量包。" else "检查全部运行库文件与 SHA-256 清单。") },
            { PanelAction({ close { dismissRuntime(); if (importing) pick() else actions.verify() } }) { Text(if (importing) "选择文件" else "开始校验") } },
            { PanelAction({ close { dismissRuntime() } }) { Text("取消") } })
    }
    if (environment) {
        var value by rememberSaveable { mutableStateOf(state.global) }
        MotionDialog({ dismissEnvironment() }, title = { Text("启动环境") }, text = {
            PanelField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("每行 KEY=value") },
                placeholder = { Text("DXVK_HUD=fps") }, minLines = 3, maxLines = 10)
        }, confirmButton = { PanelAction({ close { actions.saveGlobal(value); dismissEnvironment() } }, enabled = idle) { Text("保存") } },
            dismissButton = { PanelAction({ close { dismissEnvironment() } }) { Text("取消") } })
    }
    stop?.let { id ->
        if (id == state.sessionId) Confirm("结束会话？", "未保存的游戏进度将丢失。", "结束", { dismissStop() }) {
            actions.stop(id)
        } else LaunchedEffect(id) { dismissStop() }
    }
    remove?.let { game -> Confirm("删除 ${game.entry.title}？", "将删除游戏、配置和按键布局，保留 Wine 前缀及其中的存档。",
        "删除", { dismissRemove() }) { actions.remove(game) } }
    state.logs?.let { text ->
        MotionDialog({ actions.dismissLogs() }, title = { Text("运行日志 · 末尾片段") }, text = {
            SelectionContainer { Text(text, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace) }
        }, confirmButton = { PanelAction({ close { actions.dismissLogs() } }) { Text("关闭") } })
    }
}

@Composable
private fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    MotionDialog(dismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { PanelAction({ close { confirm(); dismiss() } }) { Text(action, color = errorTone) } },
        dismissButton = { PanelAction({ close(dismiss) }) { Text("取消") } })
}
