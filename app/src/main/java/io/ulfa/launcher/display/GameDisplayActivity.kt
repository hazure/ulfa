package io.ulfa.launcher.display

import android.content.Intent
import android.os.Bundle
import android.view.SurfaceView
import android.view.SurfaceHolder
import io.ulfa.launcher.app.AppContainer
import io.ulfa.launcher.feature.sessions.*
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import io.ulfa.launcher.feature.shared.*
import io.ulfa.launcher.feature.shared.PanelText as Text
import io.ulfa.launcher.feature.settings.SensitivityPanel
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.ulfa.launcher.controls.ControlLayoutRepository
import io.ulfa.launcher.controls.VirtualControlsOverlay
import io.ulfa.launcher.core.model.InputMode
import io.ulfa.launcher.core.model.Scaling

class GameDisplayActivity : ComponentActivity() {
    private lateinit var client: DacDisplayClient
    private lateinit var keys: VKeySocketClient
    private var active by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val model = AppContainer.get(this)
        val screen = model.screen
        if (screen == null || screen.display.sessionId != intent.getStringExtra("sessionId")) {
            finish()
            return
        }
        val layout = ControlLayoutRepository(filesDir, screen.game.id).load()
        keys = screen.keys
        client = screen.client
        val view = SurfaceView(this)
        var area by mutableStateOf<DisplayViewportRect?>(null)
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                client.attachSurface(holder) { rect -> runOnUiThread { if (!isDestroyed) area = rect } }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = surfaceCreated(holder)
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                client.detachSurface(holder)
                area = null
            }
        })
        setContent {
            val state by model.state.collectAsState()
            LaunchedEffect(state.screen) { if (model.screen !== screen) finish() }
            MiuixTheme(colors = darkColorScheme()) {
                var leaving by remember { mutableStateOf(false) }
                var mode by remember { mutableStateOf(screen.game.inputMode) }
                var scaling by remember { mutableStateOf(client.scaling) }
                var menu by remember { mutableStateOf(false) }
                var tuning by remember { mutableStateOf(false) }
                val dragConfig = rememberUpdatedState(model.dragSettings.value)
                BackHandler(!menu && !leaving && !tuning) { leaving = true }
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    AndroidView({ view }, Modifier.fillMaxSize())
                    val rect = area
                    if (rect != null && active && !leaving && !menu && !tuning) key(mode) {
                        val currentRect = rememberUpdatedState(rect)
                        val mouse = if (mode == InputMode.Keys) Modifier else Modifier.touchMouse(currentRect, keys.outbox, dragConfig)
                        Box(Modifier.fillMaxSize().then(mouse), contentAlignment = Alignment.Center) {
                            if (mode != InputMode.Touch) with(LocalDensity.current) {
                                VirtualControlsOverlay(layout, true, keys::sendKey,
                                    Modifier.size(rect.width.toFloat().toDp(), rect.height.toFloat().toDp()),
                                    passEmpty = mode == InputMode.Mixed)
                            }
                        }
                    }
                    Box(Modifier.align(Alignment.CenterEnd).displayCutoutPadding()) {
                        Box(Modifier.size(32.dp, 48.dp).clickable(onClickLabel = "输入与缩放") { menu = true },
                            contentAlignment = Alignment.CenterEnd) {
                            Box(Modifier.size(10.dp, 34.dp).background(Color.White.copy(alpha = 0.44f), RoundedCornerShape(6.dp)))
                        }
                    }
                    if (menu) DisplayMenu(mode, scaling, { menu = false }, { tuning = true },
                        { mode = it }, { scaling = it; client.scaling = it })
                    if (tuning) SensitivityPanel(dragConfig.value, model.dragSettings::save) { tuning = false }
                    if (leaving) MotionDialog(onDismissRequest = { leaving = false }, title = { Text("退出游戏？") },
                        text = { Text("未保存的进度将会丢失。") },
                        confirmButton = { PanelAction(onClick = { model.stop(screen.display.sessionId); finish() }) { Text("结束会话") } },
                        dismissButton = { PanelAction(onClick = { leaving = false }) { Text("继续游戏") } })
                }
            }
        }
    }

    override fun onResume() { super.onResume(); active = true }
    override fun onPause() { active = false; if (::keys.isInitialized) keys.releaseAll(); super.onPause() }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getStringExtra("sessionId") != this.intent.getStringExtra("sessionId")) {
            setIntent(intent)
            recreate()
        }
    }
}

@Composable
private fun DisplayMenu(mode: InputMode, scaling: Scaling, dismiss: () -> Unit, tune: () -> Unit,
    onMode: (InputMode) -> Unit, onScaling: (Scaling) -> Unit) {
    BackHandler(onBack = dismiss)
    Box(Modifier.fillMaxSize().displayCutoutPadding(), contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, indication = null, onClick = dismiss))
        PanelSurface(Modifier.padding(end = 32.dp).width(224.dp), RoundedCornerShape(12.dp), MiuixTheme.colorScheme.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                MenuEntry("长按拖动灵敏度") { dismiss(); tune() }
                PanelDivider()
                Text("输入模式", Modifier.padding(horizontal = 16.dp), style = MiuixTheme.textStyles.footnote1)
                for (option in InputMode.entries) MenuEntry(option.label, option == mode) { onMode(option); dismiss() }
                PanelDivider()
                Text("画面缩放滤波", Modifier.padding(horizontal = 16.dp), style = MiuixTheme.textStyles.footnote1)
                for (option in Scaling.entries) MenuEntry(option.label, option == scaling) { onScaling(option); dismiss() }
            }
        }
    }
}

@Composable
private fun MenuEntry(label: String, chosen: Boolean = false, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = select).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        if (chosen) Text("✓")
    }
}
