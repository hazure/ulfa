package io.ulfa.launcher.controls

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Toast
import androidx.activity.ComponentActivity
import android.content.pm.ActivityInfo
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.ulfa.launcher.feature.shared.*
import io.ulfa.launcher.core.model.Game
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import kotlin.math.min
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
            MaterialTheme(
                colorScheme = darkColorScheme(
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
    val initial = remember(repo) { repo.load() }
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
        MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF3482FF), onPrimary = Color.White,
            surface = Color(0xFF212226), background = Color(0xFF141518))) {
            Box(motion.shade(Modifier.fillMaxSize()).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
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

private enum class KeyPickerTarget {
    BUTTON_KEYS,
    DIR_UP,
    DIR_DOWN,
    DIR_LEFT,
    DIR_RIGHT
}

private val AccentPalette = listOf(
    "#3482FF",
    "#90CAF9",
    "#A5D6A7",
    "#FFE082",
    "#CE93D8",
    "#FFAB91"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ControlLayoutEditorScreen(
    initialLayout: ControlLayout,
    width: Int, height: Int,
    onSaveAndExit: (ControlLayout) -> Unit,
    onDiscardAndExit: () -> Unit,
    motion: BackMotion = rememberMotion()
) {
    val density = LocalDensity.current
    var layout by remember { mutableStateOf(initialLayout) }
    val undoStack = remember { mutableStateListOf<ControlLayout>() }
    var hasChanges by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showInspector by remember { mutableStateOf(false) }
    var showGlobalSettings by remember { mutableStateOf(false) }
    var showMetaDialog by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var snapEnabled by remember { mutableStateOf(initialLayout.settings.snapGrid > 0f) }
    var keyPickerTarget by remember { mutableStateOf<KeyPickerTarget?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var testMode by remember { mutableStateOf(false) }
    val liveHeldKeys = remember { mutableStateListOf<Int>() }

    val latestLayout by rememberUpdatedState(layout)
    val latestCanvasSize by rememberUpdatedState(canvasSize)
    val latestSnap by rememberUpdatedState(snapEnabled)

    fun pushUndoSnapshot(snapshot: ControlLayout) {
        if (undoStack.size >= 30) undoStack.removeAt(0)
        undoStack.add(snapshot)
    }

    fun mutateLayout(recordUndo: Boolean = true, transform: (ControlLayout) -> ControlLayout) {
        val cur = latestLayout
        if (recordUndo) pushUndoSnapshot(cur)
        layout = transform(cur)
        hasChanges = true
    }

    fun updateControl(id: String, recordUndo: Boolean = false, transform: (ControlItem) -> ControlItem) {
        mutateLayout(recordUndo = recordUndo) { cur ->
            cur.copy(controls = cur.controls.map { if (it.id == id) transform(it) else it })
        }
    }

    fun snapValue(v: Float, minVal: Float, maxVal: Float): Float {
        val step = if (latestSnap) latestLayout.settings.snapGrid.coerceAtLeast(0.02f) else 0f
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

    fun requestExit() {
        if (allowExit()) motion.close(onDiscardAndExit)
    }
    val modal = showGlobalSettings || showExitConfirm || showMetaDialog || keyPickerTarget != null
    motion.BindBack(!modal, ::allowExit, onDiscardAndExit)

    val selectedControl = layout.controls.firstOrNull { it.id == selectedId }

    MotionLayer(motion, Modifier.fillMaxSize()) {
    Box(
        modifier = motion.front(motion.edge(Modifier, LocalOptions.current.edge && !modal, ::allowExit, onDiscardAndExit))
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
        // 1. Background Grid & Game Safe Area Reference
        val grid = animateFloatAsState(if (snapEnabled) 1f else 0f, Motion.springSpec(), label = "网格")
        val guide = animateFloatAsState(if (layout.settings.showSafeAreaGuide) 1f else 0f, Motion.springSpec(), label = "参考线")
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (grid.value > 0f) {
                val step = layout.settings.snapGrid.coerceAtLeast(0.02f)
                val gridColor = Color.White.copy(alpha = 0.06f * grid.value)
                var gx = step
                while (gx < 1f) {
                    drawLine(gridColor, Offset(gx * w, 0f), Offset(gx * w, h), strokeWidth = 1f)
                    gx += step
                }
                var gy = step
                while (gy < 1f) {
                    drawLine(gridColor, Offset(0f, gy * h), Offset(w, gy * h), strokeWidth = 1f)
                    gy += step
                }
            }

            if (guide.value > 0f) {
                val scale = min(w / width, h / height)
                val gameW = width * scale
                val gameH = height * scale
                val left = (w - gameW) * 0.5f
                val top = (h - gameH) * 0.5f
                drawRect(
                    color = Color(0xFF1A2232).copy(alpha = 0.45f * guide.value),
                    topLeft = Offset(left, top),
                    size = Size(gameW, gameH)
                )
                drawRect(
                    color = Color(0xFF80DEEA).copy(alpha = 0.45f * guide.value),
                    topLeft = Offset(left, top),
                    size = Size(gameW, gameH),
                    style = Stroke(
                        width = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                    )
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(visible = layout.settings.showSafeAreaGuide, modifier = Modifier.align(Alignment.BottomCenter),
            enter = Motion.enter, exit = Motion.exit) {
            Text(
                text = "${width} × ${height} 游戏画面区",
                color = Color(0xFF80DEEA).copy(alpha = 0.65f),
                fontSize = 11.sp,
                modifier = Modifier
                    .padding(bottom = 8.dp)
            )
        }

        // 2. Interactive Controls on Canvas (or live Test Mode)
        androidx.compose.animation.AnimatedVisibility(visible = testMode, enter = Motion.enter, exit = Motion.exit) {
            Box(Modifier.fillMaxSize()) {
            VirtualControlsOverlay(
                layout = layout,
                enabled = testMode,
                onKeyEvent = { evdev, pressed ->
                    if (pressed) {
                        if (evdev !in liveHeldKeys) liveHeldKeys.add(evdev)
                    } else {
                        liveHeldKeys.remove(evdev)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            Surface(
                color = Color(0xFF18191C).copy(alpha = 0.88f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
            ) {
                val heldText = if (liveHeldKeys.isEmpty()) "未按键（可测试单次长按或滑指连招）"
                else "当前持续按住: " + liveHeldKeys.joinToString(" + ") { EvdevKeyCatalog.labelFor(it) }
                Text(
                    text = heldText,
                    color = Color(0xFF90BFFF),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
            }
        }
        if (!testMode && canvasSize.width > 0 && canvasSize.height > 0) {
            layout.controls.forEach { item ->
                val bounds = computeControlBounds(item, canvasSize)
                val isSelected = item.id == selectedId
                val wDp = with(density) { bounds.width.toDp() }
                val hDp = with(density) { bounds.height.toDp() }

                val emphasis = animateFloatAsState(if (isSelected) 1.025f else 1f, Motion.springSpec(), label = "控件选中")
                Box(
                    modifier = Modifier
                        .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                        .graphicsLayer { scaleX = emphasis.value; scaleY = emphasis.value }
                        .size(wDp, hDp)
                        .pointerInput(item.id) {
                            detectTapGestures {
                                selectedId = item.id
                            }
                        }
                        .pointerInput(item.id, "move") {
                            var rawX = 0f
                            var rawY = 0f
                            detectDragGestures(
                                onDragStart = {
                                    selectedId = item.id
                                    val cur = latestLayout.controls.firstOrNull { it.id == item.id }
                                    if (cur != null) {
                                        pushUndoSnapshot(latestLayout)
                                        rawX = cur.x
                                        rawY = cur.y
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val cw = latestCanvasSize.width.toFloat().coerceAtLeast(1f)
                                    val ch = latestCanvasSize.height.toFloat().coerceAtLeast(1f)
                                    rawX = (rawX + dragAmount.x / cw).coerceIn(0.03f, 0.97f)
                                    rawY = (rawY + dragAmount.y / ch).coerceIn(0.05f, 0.95f)
                                    val nx = snapValue(rawX, 0.03f, 0.97f)
                                    val ny = snapValue(rawY, 0.05f, 0.95f)
                                    updateControl(item.id, recordUndo = false) {
                                        it.copy(x = nx, y = ny)
                                    }
                                }
                            )
                        }
                ) {
                    ControlItemVisual(
                        item = item,
                        globalOpacity = layout.settings.globalOpacity,
                        isPressed = false,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .border(2.dp, Color(0xFFFFE082), RoundedCornerShape(10.dp))
                        )
                        // Bottom-right resize handle
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = 8.dp, y = 8.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFFE082))
                                .border(2.dp, Color(0xFF11131A), CircleShape)
                                .pointerInput(item.id, "resize") {
                                    var rawW = 0f
                                    var rawH = 0f
                                    detectDragGestures(
                                        onDragStart = {
                                            val cur = latestLayout.controls.firstOrNull { it.id == item.id }
                                            if (cur != null) {
                                                pushUndoSnapshot(latestLayout)
                                                rawW = cur.width
                                                rawH = cur.height
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val cw = latestCanvasSize.width.toFloat().coerceAtLeast(1f)
                                            val ch = latestCanvasSize.height.toFloat().coerceAtLeast(1f)
                                            rawW = (rawW + dragAmount.x / cw).coerceIn(0.04f, 0.45f)
                                            rawH = (rawH + dragAmount.y / ch).coerceIn(0.06f, 0.60f)
                                            updateControl(item.id, recordUndo = false) {
                                                it.copy(width = rawW, height = rawH)
                                            }
                                        }
                                    )
                                }
                        )
                    }
                }
            }
        }

        // 3. Top Floating Toolbar
        Surface(
            color = Color(0xFF181C24).copy(alpha = 0.92f),
            shape = RoundedCornerShape(14.dp),
            tonalElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp, start = 12.dp, end = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = { requestExit() }, modifier = Modifier.size(36.dp)) {
                    Icon(MiuixIcons.Back, contentDescription = "退出", tint = Color.White)
                }

                Surface(
                    color = Color.White.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.clickable { showMetaDialog = true }
                ) {
                    Text(
                        text = layout.name,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                TextButton(onClick = { addNewControl(ControlType.BUTTON) }) {
                    Icon(MiuixIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("按钮", fontSize = 12.sp)
                }
                TextButton(onClick = { addNewControl(ControlType.DPAD) }) {
                    Text("+十字键", fontSize = 12.sp)
                }
                TextButton(onClick = { addNewControl(ControlType.JOYSTICK) }) {
                    Text("+摇杆", fontSize = 12.sp)
                }

                IconButton(
                    onClick = { snapEnabled = !snapEnabled },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = MiuixIcons.GridView,
                        contentDescription = "网格吸附",
                        tint = if (snapEnabled) Color(0xFFFFE082) else Color.White.copy(alpha = 0.6f)
                    )
                }

                IconButton(
                    onClick = {
                        if (undoStack.isNotEmpty()) {
                            layout = undoStack.removeAt(undoStack.lastIndex)
                        }
                    },
                    enabled = undoStack.isNotEmpty(),
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        MiuixIcons.Undo,
                        contentDescription = "撤销",
                        tint = if (undoStack.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.3f)
                    )
                }

                IconButton(
                    onClick = {
                        if (selectedControl != null) {
                            showInspector = !showInspector
                        } else {
                            showGlobalSettings = true
                        }
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        MiuixIcons.Tune,
                        contentDescription = "属性设置",
                        tint = if (showInspector || selectedControl != null) Color(0xFF3482FF) else Color.White
                    )
                }

                TextButton(
                    onClick = {
                        testMode = !testMode
                        liveHeldKeys.clear()
                        if (testMode) {
                            selectedId = null
                            showInspector = false
                        }
                    }
                ) {
                    Swap(testMode) { testing -> Icon(
                        imageVector = if (testing) MiuixIcons.Close else MiuixIcons.Play,
                        contentDescription = null,
                        tint = if (testMode) Color(0xFFFFE082) else Color(0xFF90BFFF),
                        modifier = Modifier.size(16.dp)
                    ) }
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = if (testMode) "退出试手" else "试手",
                        color = if (testMode) Color(0xFFFFE082) else Color(0xFF90BFFF),
                        fontSize = 12.sp
                    )
                }

                Button(
                    onClick = { onSaveAndExit(layout) },
                    contentPadding = ButtonDefaults.ContentPadding,
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(MiuixIcons.Ok, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("保存并退出", fontSize = 12.sp)
                }
            }
        }

        // 4. Smart-Docked Inspector Panel (docks opposite to selected control so it never covers it)
        AnimatedContent(if (showInspector) selectedControl?.id else null, modifier = Modifier.fillMaxSize(),
            transitionSpec = { (Motion.enter togetherWith Motion.exit).using(null) }, label = "属性面板") { id ->
            if (id != null) {
            val selectedControl = layout.controls.firstOrNull { it.id == id } ?: return@AnimatedContent
            Box(Modifier.fillMaxSize()) {
            val dockEnd = selectedControl.x < 0.5f
            Surface(
                color = Color(0xFF181C24).copy(alpha = 0.94f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(if (dockEnd) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(top = 56.dp, bottom = 12.dp, start = 10.dp, end = 10.dp)
                    .width(270.dp)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (selectedControl.type) {
                                ControlType.BUTTON -> "按钮属性"
                                ControlType.DPAD -> "十字键属性"
                                ControlType.JOYSTICK -> "摇杆属性"
                            },
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        IconButton(onClick = { showInspector = false }, modifier = Modifier.size(28.dp)) {
                            Icon(MiuixIcons.Close, contentDescription = "关闭", tint = Color.White)
                        }
                    }

                    if (selectedControl.type == ControlType.BUTTON) {
                        OutlinedTextField(
                            value = selectedControl.label,
                            onValueChange = { txt ->
                                updateControl(selectedControl.id) { it.copy(label = txt.take(16)) }
                            },
                            label = { Text("显示文字", fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Key bindings
                        val keys = selectedControl.button?.keys.orEmpty()
                        Text("绑定按键 (${keys.size}/4)", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            keys.forEach { k ->
                                Surface(
                                    color = Color(0xFF3482FF).copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = EvdevKeyCatalog.labelFor(k),
                                        color = Color(0xFF90BFFF),
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { keyPickerTarget = KeyPickerTarget.BUTTON_KEYS },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("选择绑定键码", fontSize = 12.sp)
                        }

                        // Trigger mode
                        Text("触发模式", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ButtonTriggerMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = selectedControl.button?.triggerMode == mode,
                                    onClick = {
                                        updateControl(selectedControl.id, recordUndo = true) {
                                            it.copy(button = (it.button ?: ButtonBinding(listOf(44))).copy(triggerMode = mode))
                                        }
                                    },
                                    label = { Text(mode.displayName, fontSize = 11.sp) }
                                )
                            }
                        }

                        // Shape
                        Text("外观形状", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(ControlShape.CIRCLE, ControlShape.ROUNDED_RECT, ControlShape.PILL).forEach { sh ->
                                FilterChip(
                                    selected = selectedControl.style.shape == sh,
                                    onClick = {
                                        updateControl(selectedControl.id, recordUndo = true) {
                                            it.copy(style = it.style.copy(shape = sh))
                                        }
                                    },
                                    label = { Text(sh.displayName, fontSize = 11.sp) }
                                )
                            }
                        }
                    } else {
                        val dir = selectedControl.directional ?: DirectionalBinding()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("八向斜角输出", color = Color.White, fontSize = 12.sp)
                            Switch(
                                checked = dir.eightWay,
                                onCheckedChange = { checked ->
                                    updateControl(selectedControl.id, recordUndo = true) {
                                        it.copy(directional = dir.copy(eightWay = checked))
                                    }
                                }
                            )
                        }
                        Text("方向键映射", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                Triple("上", dir.up, KeyPickerTarget.DIR_UP),
                                Triple("下", dir.down, KeyPickerTarget.DIR_DOWN),
                                Triple("左", dir.left, KeyPickerTarget.DIR_LEFT),
                                Triple("右", dir.right, KeyPickerTarget.DIR_RIGHT)
                            ).forEach { (dirName, code, target) ->
                                OutlinedButton(
                                    onClick = { keyPickerTarget = target },
                                    contentPadding = ButtonDefaults.TextButtonContentPadding,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("$dirName:${EvdevKeyCatalog.labelFor(code)}", fontSize = 10.sp, maxLines = 1)
                                }
                            }
                        }
                        Text("死区 ${(dir.deadzone * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        Slider(
                            value = dir.deadzone,
                            onValueChange = { v ->
                                updateControl(selectedControl.id) {
                                    it.copy(directional = dir.copy(deadzone = v))
                                }
                            },
                            valueRange = 0.08f..0.55f
                        )
                    }

                    // Common sliders: opacity, width, height, accent color
                    Text("透明度 ${(selectedControl.style.opacity * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Slider(
                        value = selectedControl.style.opacity,
                        onValueChange = { v ->
                            updateControl(selectedControl.id) { it.copy(style = it.style.copy(opacity = v)) }
                        },
                        valueRange = 0.2f..1.0f
                    )

                    Text("宽度 ${(selectedControl.width * 100).roundToInt()}%  高度 ${(selectedControl.height * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Slider(
                        value = selectedControl.width,
                        onValueChange = { v -> updateControl(selectedControl.id) { it.copy(width = v) } },
                        valueRange = 0.04f..0.40f
                    )
                    Slider(
                        value = selectedControl.height,
                        onValueChange = { v -> updateControl(selectedControl.id) { it.copy(height = v) } },
                        valueRange = 0.06f..0.55f
                    )

                    Text("强调色", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AccentPalette.forEach { hex ->
                            val c = parseHexColorSafe(hex, Color.White)
                            val active = selectedControl.style.accentColorHex.equals(hex, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(if (active) 2.5.dp else 1.dp, if (active) Color.White else Color.Transparent, CircleShape)
                                    .clickable {
                                        updateControl(selectedControl.id, recordUndo = true) {
                                            it.copy(style = it.style.copy(accentColorHex = hex))
                                        }
                                    }
                            )
                        }
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (layout.controls.size < ControlLayoutConstants.MAX_CONTROLS) {
                                    val copy = selectedControl.copy(
                                        id = "ctrl_${UUID.randomUUID().toString().take(6)}",
                                        x = (selectedControl.x + 0.05f).coerceAtMost(0.95f),
                                        y = (selectedControl.y + 0.05f).coerceAtMost(0.92f)
                                    )
                                    mutateLayout(recordUndo = true) { it.copy(controls = it.controls + copy) }
                                    selectedId = copy.id
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(MiuixIcons.Copy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("复制", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val delId = selectedControl.id
                                mutateLayout(recordUndo = true) { cur ->
                                    cur.copy(controls = cur.controls.filterNot { it.id == delId })
                                }
                                selectedId = null
                                showInspector = false
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A80)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(MiuixIcons.Delete, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("删除", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    }
    }
    }
    CompositionLocalProvider(LocalParentMotion provides motion) {
    // Key Picker Dialog
    val activePickerTarget = keyPickerTarget
    if (activePickerTarget != null && selectedControl != null) {
        val multi = activePickerTarget == KeyPickerTarget.BUTTON_KEYS
        val initialSelection = when (activePickerTarget) {
            KeyPickerTarget.BUTTON_KEYS -> selectedControl.button?.keys.orEmpty()
            KeyPickerTarget.DIR_UP -> listOf(selectedControl.directional?.up ?: 103)
            KeyPickerTarget.DIR_DOWN -> listOf(selectedControl.directional?.down ?: 108)
            KeyPickerTarget.DIR_LEFT -> listOf(selectedControl.directional?.left ?: 105)
            KeyPickerTarget.DIR_RIGHT -> listOf(selectedControl.directional?.right ?: 106)
        }
        EvdevKeyPickerDialog(
            initialKeys = initialSelection,
            multiSelect = multi,
            onDismiss = { keyPickerTarget = null },
            onConfirm = { chosen ->
                if (chosen.isNotEmpty()) {
                    when (activePickerTarget) {
                        KeyPickerTarget.BUTTON_KEYS -> {
                            updateControl(selectedControl.id, recordUndo = true) { ctrl ->
                                val prevAutoLabel = ctrl.button?.keys?.joinToString("+") { EvdevKeyCatalog.labelFor(it) }
                                val nextLabel = if (ctrl.label.isBlank() || ctrl.label == prevAutoLabel) {
                                    chosen.joinToString("+") { EvdevKeyCatalog.labelFor(it) }.take(16)
                                } else ctrl.label
                                ctrl.copy(
                                    label = nextLabel,
                                    button = (ctrl.button ?: ButtonBinding(chosen)).copy(keys = chosen)
                                )
                            }
                        }
                        KeyPickerTarget.DIR_UP -> updateControl(selectedControl.id, true) {
                            it.copy(directional = (it.directional ?: DirectionalBinding()).copy(up = chosen.first()))
                        }
                        KeyPickerTarget.DIR_DOWN -> updateControl(selectedControl.id, true) {
                            it.copy(directional = (it.directional ?: DirectionalBinding()).copy(down = chosen.first()))
                        }
                        KeyPickerTarget.DIR_LEFT -> updateControl(selectedControl.id, true) {
                            it.copy(directional = (it.directional ?: DirectionalBinding()).copy(left = chosen.first()))
                        }
                        KeyPickerTarget.DIR_RIGHT -> updateControl(selectedControl.id, true) {
                            it.copy(directional = (it.directional ?: DirectionalBinding()).copy(right = chosen.first()))
                        }
                    }
                }
                keyPickerTarget = null
            }
        )
    }

    // Global Settings Dialog
    if (showGlobalSettings) {
        MotionDialog(
            onDismissRequest = { showGlobalSettings = false },
            title = { Text("画布与全局设置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("全局透明度 ${(layout.settings.globalOpacity * 100).roundToInt()}%")
                    Slider(
                        value = layout.settings.globalOpacity,
                        onValueChange = { v ->
                            mutateLayout(recordUndo = false) { it.copy(settings = it.settings.copy(globalOpacity = v)) }
                        },
                        valueRange = 0.2f..1.0f
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("按键震动反馈")
                        Switch(
                            checked = layout.settings.hapticFeedback,
                            onCheckedChange = { c ->
                                mutateLayout(recordUndo = false) { it.copy(settings = it.settings.copy(hapticFeedback = c)) }
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("显示 画面参考线")
                        Switch(
                            checked = layout.settings.showSafeAreaGuide,
                            onCheckedChange = { c ->
                                mutateLayout(recordUndo = false) { it.copy(settings = it.settings.copy(showSafeAreaGuide = c)) }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { close { showGlobalSettings = false } }) { Text("完成") }
            }
        )
    }

    // Rename & Description Dialog
    if (showMetaDialog) {
        var nameInput by remember(showMetaDialog) { mutableStateOf(layout.name) }
        var descInput by remember(showMetaDialog) { mutableStateOf(layout.description) }
        MotionDialog(
            onDismissRequest = { showMetaDialog = false },
            title = { Text("布局信息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it.take(48) },
                        label = { Text("布局名称") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = descInput,
                        onValueChange = { descInput = it.take(180) },
                        label = { Text("简介（分享时可见）") },
                        maxLines = 3
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cleaned = nameInput.trim().ifEmpty { "未命名布局" }
                    mutateLayout(recordUndo = true) { it.copy(name = cleaned, description = descInput.trim()) }
                    close { showMetaDialog = false }
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { close { showMetaDialog = false } }) { Text("取消") }
            }
        )
    }

    // Unsaved Exit Confirmation
    if (showExitConfirm) {
        MotionDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text("保存更改？") },
            text = { Text("当前画布有尚未保存的修改，是否保存并退出？") },
            confirmButton = {
                Button(onClick = {
                    close { motion.child = null; showExitConfirm = false; onSaveAndExit(layout) }
                }) { Text("保存并退出") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        close { motion.child = null; showExitConfirm = false; motion.close(onDiscardAndExit) }
                    }) { Text("放弃修改", color = Color(0xFFFF8A80)) }
                    TextButton(onClick = { close { showExitConfirm = false } }) { Text("继续编辑") }
                }
            }
        )
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EvdevKeyPickerDialog(
    initialKeys: List<Int>,
    multiSelect: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit
) {
    var selectedCategory by remember { mutableStateOf(KeyCategory.ACTION) }
    val chosen = remember { mutableStateListOf<Int>().apply { addAll(initialKeys) } }

    MotionDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (multiSelect) "选择按键（可多选组合，最多 4 键）" else "选择单个方向按键", fontSize = 15.sp)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KeyCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.title, fontSize = 11.sp) }
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Swap(selectedCategory) { category ->
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        EvdevKeyCatalog.allKeys.filter { it.category == category }.forEach { spec ->
                            val active = spec.evdev in chosen
                            FilterChip(
                                selected = active,
                                onClick = {
                                    if (multiSelect) {
                                        if (active) {
                                            if (chosen.size > 1) chosen.remove(spec.evdev)
                                        } else if (chosen.size < 4) {
                                            chosen.add(spec.evdev)
                                        }
                                    } else {
                                        chosen.clear()
                                        chosen.add(spec.evdev)
                                    }
                                },
                                leadingIcon = if (active) {
                                    { Icon(MiuixIcons.Ok, contentDescription = null, modifier = Modifier.size(14.dp)) }
                                } else null,
                                label = { Text("${spec.displayLabel} (${spec.evdev})", fontSize = 11.sp) }
                            )
                        }
                    }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { close { onConfirm(chosen.toList()) } }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = { close(onDismiss) }) { Text("取消") }
        }
    )
}
