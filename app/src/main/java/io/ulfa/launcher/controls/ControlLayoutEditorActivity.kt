package io.ulfa.launcher.controls

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Toast
import androidx.activity.ComponentActivity
import android.content.pm.ActivityInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.ulfa.launcher.feature.shared.*
import io.ulfa.launcher.core.model.Game
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import io.ulfa.launcher.feature.shared.PanelText as Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlin.math.roundToInt

class ControlLayoutEditorActivity : ComponentActivity() {

    private lateinit var repository: ControlLayoutRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = requireNotNull(intent.getStringExtra("gameId"))
        repository = ControlLayoutRepository(filesDir, id)
        val initialLayout = repository.load()
        val width = intent.getIntExtra("width", 0)
        val height = intent.getIntExtra("height", 0)
        require(width > 0 && height > 0)

        setContent {
            MiuixTheme(
                colors = darkColorScheme(
                    primary = Color(0xFF3482FF),
                    onPrimary = Color.White,
                    primaryContainer = Color(0xFF3482FF),
                    onPrimaryContainer = Color.White,
                    surface = Color(0xFF212226),
                    background = Color(0xFF141518)
                )
            ) {
                ControlLayoutEditorScreen(
                    initialLayout = initialLayout,
                    width = width, height = height,
                    onSaveAndExit = { edited ->
                        runCatching { repository.save(edited) }.onFailure {
                            Toast.makeText(this, it.message, Toast.LENGTH_LONG).show()
                        }.onSuccess {
                            Toast.makeText(this, "已保存布局：${edited.name}", Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    },
                    onDiscardAndExit = {
                        finish()
                    }
                )
            }
        }
        window.decorView.post { enableImmersive() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersive()
    }

    @Suppress("DEPRECATION")
    private fun enableImmersive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }


}

@Composable
internal fun EmbeddedEditor(game: Game, parent: BackMotion, dismiss: () -> Unit) {
    val activity = LocalContext.current as ComponentActivity
    val repo = remember(game.id) { ControlLayoutRepository(activity.filesDir, game.id) }
    var loaded by remember(repo) { mutableStateOf<ControlLayout?>(null) }
    LaunchedEffect(repo) { loaded = repo.load() }
    val motion = rememberMotion()
    DisposableEffect(motion) {
        val original = activity.requestedOrientation
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        val behavior = bars.systemBarsBehavior
        parent.child = motion
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            parent.child = null
            bars.show(WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior = behavior
            activity.requestedOrientation = original
        }
    }
    CompositionLocalProvider(LocalDensity provides DeviceDensity.current, LocalParentMotion provides motion) {
        MiuixTheme(colors = darkColorScheme(primary = Color(0xFF3482FF), onPrimary = Color.White,
            surface = Color(0xFF212226), background = Color(0xFF141518))) {
            Box(motion.shade(Modifier.fillMaxSize()).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
            val initial = loaded ?: return@MiuixTheme
            ControlLayoutEditorScreen(initial, game.width, game.height, { value ->
                runCatching { repo.save(value) }.onFailure {
                    Toast.makeText(activity, it.message, Toast.LENGTH_LONG).show()
                }.onSuccess {
                    Toast.makeText(activity, "已保存布局：${value.name}", Toast.LENGTH_SHORT).show()
                    motion.close(dismiss)
                }
            }, dismiss, motion)
        }
    }
}

internal enum class KeyPickerTarget {
    BUTTON_KEYS,
    DIR_UP,
    DIR_DOWN,
    DIR_LEFT,
    DIR_RIGHT
}

private class EditorSession(initialLayout: ControlLayout) {
    var layout by mutableStateOf(initialLayout)
    val undoStack = mutableStateListOf<ControlLayout>()
    var hasChanges by mutableStateOf(false)
    var selectedId by mutableStateOf<String?>(null)
    var showInspector by mutableStateOf(false)
    var showGlobalSettings by mutableStateOf(false)
    var showMetaDialog by mutableStateOf(false)
    var showExitConfirm by mutableStateOf(false)
    var snapEnabled by mutableStateOf(initialLayout.settings.snapGrid > 0f)
    var keyPickerTarget by mutableStateOf<KeyPickerTarget?>(null)
    var canvasSize by mutableStateOf(IntSize.Zero)
    var testMode by mutableStateOf(false)
    val liveHeldKeys = mutableStateListOf<Int>()

    fun pushUndoSnapshot(snapshot: ControlLayout) {
        if (undoStack.size >= 30) undoStack.removeAt(0)
        undoStack.add(snapshot)
    }

    fun mutateLayout(recordUndo: Boolean = true, transform: (ControlLayout) -> ControlLayout) {
        val cur = layout
        if (recordUndo) pushUndoSnapshot(cur)
        layout = transform(cur)
        hasChanges = true
    }

    fun updateControl(id: String, recordUndo: Boolean = false, transform: (ControlItem) -> ControlItem) {
        mutateLayout(recordUndo = recordUndo) { cur ->
            cur.copy(controls = List(cur.controls.size) { index ->
                val item = cur.controls[index]
                if (item.id == id) transform(item) else item
            })
        }
    }

    fun snapValue(v: Float, minVal: Float, maxVal: Float): Float {
        val step = if (snapEnabled) layout.settings.snapGrid.coerceAtLeast(0.02f) else 0f
        val snapped = if (step > 0f) (v / step).roundToInt() * step else v
        return snapped.coerceIn(minVal, maxVal)
    }

    fun addNewControl(type: ControlType) {
        if (layout.controls.size >= ControlLayoutConstants.MAX_CONTROLS) return
        val newItem = when (type) {
            ControlType.BUTTON -> ControlItem(
                id = "btn_${UUID.randomUUID().toString().take(6)}",
                type = ControlType.BUTTON,
                label = "Z",
                x = 0.50f,
                y = 0.55f,
                width = 0.085f,
                height = 0.155f,
                style = ControlStyle(shape = ControlShape.CIRCLE, opacity = 0.80f),
                button = ButtonBinding(keys = listOf(44))
            )
            ControlType.DPAD -> ControlItem(
                id = "dpad_${UUID.randomUUID().toString().take(6)}",
                type = ControlType.DPAD,
                label = "",
                x = 0.20f,
                y = 0.65f,
                width = 0.21f,
                height = 0.38f,
                style = ControlStyle(shape = ControlShape.CROSS, opacity = 0.78f),
                directional = DirectionalBinding()
            )
            ControlType.JOYSTICK -> ControlItem(
                id = "joy_${UUID.randomUUID().toString().take(6)}",
                type = ControlType.JOYSTICK,
                label = "",
                x = 0.20f,
                y = 0.65f,
                width = 0.20f,
                height = 0.36f,
                style = ControlStyle(shape = ControlShape.CIRCLE, opacity = 0.78f),
                directional = DirectionalBinding()
            )
        }
        mutateLayout(recordUndo = true) { it.copy(controls = it.controls + newItem) }
        selectedId = newItem.id
        showInspector = true
    }

    fun allowExit(): Boolean {
        if (hasChanges) showExitConfirm = true
        return !hasChanges
    }

    fun undo() {
        if (undoStack.isNotEmpty()) layout = undoStack.removeAt(undoStack.lastIndex)
    }

    fun toggleTest() {
        testMode = !testMode
        liveHeldKeys.clear()
        if (testMode) {
            selectedId = null
            showInspector = false
        }
    }

    fun held(evdev: Int, pressed: Boolean) {
        if (pressed) {
            if (evdev !in liveHeldKeys) liveHeldKeys.add(evdev)
        } else {
            liveHeldKeys.remove(evdev)
        }
    }

    fun beginDrag(id: String): ControlItem? {
        val items = layout.controls
        for (index in items.indices) {
            if (items[index].id == id) {
                pushUndoSnapshot(layout)
                return items[index]
            }
        }
        return null
    }

    fun move(id: String, x: Float, y: Float) {
        val nx = snapValue(x, 0.03f, 0.97f)
        val ny = snapValue(y, 0.05f, 0.95f)
        updateControl(id) { it.copy(x = nx, y = ny) }
    }

    fun resize(id: String, width: Float, height: Float) {
        updateControl(id) { it.copy(width = width, height = height) }
    }

    fun duplicate(selectedControl: ControlItem) {
        if (layout.controls.size < ControlLayoutConstants.MAX_CONTROLS) {
            val copy = selectedControl.copy(
                id = "ctrl_${UUID.randomUUID().toString().take(6)}",
                x = (selectedControl.x + 0.05f).coerceAtMost(0.95f),
                y = (selectedControl.y + 0.05f).coerceAtMost(0.92f)
            )
            mutateLayout(recordUndo = true) { it.copy(controls = it.controls + copy) }
            selectedId = copy.id
        }
    }

    fun delete(selectedControl: ControlItem) {
        val delId = selectedControl.id
        mutateLayout(recordUndo = true) { cur ->
            cur.copy(controls = cur.controls.filterNot { it.id == delId })
        }
        selectedId = null
        showInspector = false
    }
}

internal fun interface ControlUpdate {
    fun apply(id: String, recordUndo: Boolean, transform: (ControlItem) -> ControlItem)
    operator fun invoke(id: String, recordUndo: Boolean = false, transform: (ControlItem) -> ControlItem) =
        apply(id, recordUndo, transform)
}

internal fun interface LayoutUpdate {
    operator fun invoke(recordUndo: Boolean, transform: (ControlLayout) -> ControlLayout)
}

@Composable
private fun ControlLayoutEditorScreen(
    initialLayout: ControlLayout,
    width: Int, height: Int,
    onSaveAndExit: (ControlLayout) -> Unit,
    onDiscardAndExit: () -> Unit,
    motion: BackMotion = rememberMotion()
) {
    val session = remember { EditorSession(initialLayout) }
    val update = remember(session) { ControlUpdate(session::updateControl) }
    val mutate = remember(session) { LayoutUpdate(session::mutateLayout) }
    with(session) {
        fun requestExit() {
            if (allowExit()) motion.close(onDiscardAndExit)
        }
        val modal = showGlobalSettings || showExitConfirm || showMetaDialog || keyPickerTarget != null
        motion.BindBack(!modal, session::allowExit, onDiscardAndExit)

        val selectedControl = layout.controls.firstOrNull { it.id == selectedId }

        MotionLayer(motion, Modifier.fillMaxSize()) {
            Box(
                modifier = motion.front(motion.edge(Modifier, LocalOptions.current.edge && !modal, session::allowExit, onDiscardAndExit))
                    .fillMaxSize()
                    .background(Color(0xFF0E1117))
                    .wrapContentSize(Alignment.Center)
                    .aspectRatio(width.toFloat() / height)
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(Unit) {
                        detectTapGestures {
                            selectedId = null
                            showInspector = false
                        }
                    }
            ) {
                CanvasGuides(width, height, snapEnabled, layout)
                TestOverlay(testMode, layout, liveHeldKeys.toList(), session::held)
                if (!testMode && canvasSize.width > 0 && canvasSize.height > 0) {
                    for (index in layout.controls.indices) {
                        val item = layout.controls[index]
                        EditableControl(item, item.id == selectedId, layout.settings.globalOpacity, canvasSize,
                            { selectedId = it }, session::beginDrag, session::move, session::resize)
                    }
                }
                EditorToolbar(layout.name, ::requestExit, { showMetaDialog = true }, session::addNewControl,
                    snapEnabled, { snapEnabled = !snapEnabled }, undoStack.isNotEmpty(), session::undo,
                    showInspector || selectedControl != null, {
                        if (selectedControl != null) showInspector = !showInspector else showGlobalSettings = true
                    }, testMode, session::toggleTest, { onSaveAndExit(layout) })
                Inspector(if (showInspector) selectedControl?.id else null, layout, update,
                    { showInspector = false }, { keyPickerTarget = it }, session::duplicate, session::delete)
            }
        }
        CompositionLocalProvider(LocalParentMotion provides motion) {
            val target = keyPickerTarget
            if (target != null && selectedControl != null) {
                BindingPicker(target, selectedControl, update) { keyPickerTarget = null }
            }
            if (showGlobalSettings) GlobalSettings(layout, mutate) { showGlobalSettings = false }
            if (showMetaDialog) LayoutInfo(layout, mutate) { showMetaDialog = false }
            // Unsaved Exit Confirmation
            if (showExitConfirm) {
                MotionDialog(
                    onDismissRequest = { showExitConfirm = false },
                    title = { Text("保存更改？") },
                    text = { Text("当前画布有尚未保存的修改，是否保存并退出？") },
                    confirmButton = {
                        PanelAction(filled = true, onClick = {
                            close { motion.child = null; showExitConfirm = false; onSaveAndExit(layout) }
                        }) { Text("保存并退出") }
                    },
                    dismissButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PanelAction(onClick = {
                                close { motion.child = null; showExitConfirm = false; motion.close(onDiscardAndExit) }
                            }) { Text("放弃修改", color = Color(0xFFFF8A80)) }
                            PanelAction(onClick = { close { showExitConfirm = false } }) { Text("继续编辑") }
                        }
                    }
                )
            }
        }
    }
}
