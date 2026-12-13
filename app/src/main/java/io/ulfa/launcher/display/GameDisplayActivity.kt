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
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.ulfa.launcher.controls.ControlLayoutRepository
import io.ulfa.launcher.controls.VirtualControlsOverlay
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
        client = DacDisplayClient(display)
        val view = SurfaceView(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var leaving by remember { mutableStateOf(false) }
                BackHandler { leaving = true }
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Box(Modifier.aspectRatio(display.width.toFloat() / display.height)) {
                        AndroidView({ view }, Modifier.fillMaxSize())
                        VirtualControlsOverlay(layout, active && !leaving, keys::sendKey, Modifier.fillMaxSize())
                    }
                }
                if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("退出游戏？") },
                    text = { Text("未保存的进度将会丢失。") },
                    confirmButton = { TextButton(onClick = { finish() }) { Text("结束会话") } },
                    dismissButton = { TextButton(onClick = { leaving = false }) { Text("继续游戏") } })
            }
        }
        client.start(view.holder) { reason -> runOnUiThread {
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
