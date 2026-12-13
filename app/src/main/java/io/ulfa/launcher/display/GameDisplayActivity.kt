package io.ulfa.launcher.display

import android.content.Intent
import android.os.Bundle
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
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
import io.ulfa.launcher.data.InputMode
import io.ulfa.launcher.data.Scaling
import io.ulfa.launcher.runtime.Display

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
        fun field(name: String) = requireNotNull(intent.getStringExtra(name))
        val display = Display(field("sessionId"), intent.getIntExtra("width", 0), intent.getIntExtra("height", 0),
            field("socket"), field("vkey"))
        val result = Intent().putExtra("sessionId", display.sessionId)
        setResult(RESULT_OK, result)
        val layout = ControlLayoutRepository(filesDir, field("gameId")).load()
        keys = VKeySocketClient { display.vkey }
        client = DacDisplayClient(display, Scaling.valueOf(field("scaling")))
        val view = SurfaceView(this)
        var area by mutableStateOf<DisplayViewportRect?>(null)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var leaving by remember { mutableStateOf(false) }
                var mode by remember { mutableStateOf(InputMode.valueOf(field("inputMode"))) }
                var scaling by remember { mutableStateOf(client.scaling) }
                var menu by remember { mutableStateOf(false) }
                BackHandler { leaving = true }
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    AndroidView({ view }, Modifier.fillMaxSize())
                    val rect = area
                    if (rect != null && active && !leaving && !menu) key(mode) {
                        val currentRect = rememberUpdatedState(rect)
                        val mouse = if (mode == InputMode.Keys) Modifier else Modifier.touchMouse(currentRect, keys.outbox)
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
                        DropdownMenu(menu, { menu = false }) {
                            Text("输入模式", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium)
                            InputMode.entries.forEach { option ->
                                DropdownMenuItem(text = { Text(option.label) },
                                    trailingIcon = { if (option == mode) Text("✓") },
                                    onClick = { mode = option; menu = false })
                            }
                            HorizontalDivider()
                            Text("画面缩放滤波", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.labelMedium)
                            Scaling.entries.forEach { option ->
                                DropdownMenuItem(text = { Text(option.label) },
                                    trailingIcon = { if (option == scaling) Text("✓") },
                                    onClick = { scaling = option; client.scaling = option; menu = false })
                            }
                        }
                    }
                }
                if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("退出游戏？") },
                    text = { Text("未保存的进度将会丢失。") },
                    confirmButton = { TextButton(onClick = { finish() }) { Text("结束会话") } },
                    dismissButton = { TextButton(onClick = { leaving = false }) { Text("继续游戏") } })
            }
        }
        client.start(view.holder, { rect -> runOnUiThread { area = rect } }) { reason -> runOnUiThread {
            if (reason != null) setResult(RESULT_OK, result.putExtra("failure", reason))
            finish()
        } }
    }

    override fun onResume() { super.onResume(); active = true }
    override fun onPause() { active = false; keys.releaseAll(); super.onPause() }
    override fun onDestroy() {
        client.close()
        keys.close()
        super.onDestroy()
    }
}
