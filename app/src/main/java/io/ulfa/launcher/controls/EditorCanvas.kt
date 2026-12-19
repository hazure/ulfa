package io.ulfa.launcher.controls

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import io.ulfa.launcher.feature.shared.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.*
import androidx.compose.foundation.layout.BoxScope
import io.ulfa.launcher.feature.shared.PanelText as Text
import top.yukonga.miuix.kmp.basic.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun BoxScope.CanvasGuides(width: Int, height: Int, snapEnabled: Boolean, layout: ControlLayout) {
    val outline = remember { Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)) }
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
                style = outline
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
}

@Composable
internal fun TestOverlay(testMode: Boolean, layout: ControlLayout, liveHeldKeys: List<Int>, onKey: (Int, Boolean) -> Unit) {
    // 2. Interactive Controls on Canvas (or live Test Mode)
    androidx.compose.animation.AnimatedVisibility(visible = testMode, enter = Motion.enter, exit = Motion.exit) {
        Box(Modifier.fillMaxSize()) {
            VirtualControlsOverlay(
                layout = layout,
                enabled = testMode,
                onKeyEvent = onKey,
                modifier = Modifier.fillMaxSize()
            )
            PanelSurface(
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
}

@Composable
internal fun EditableControl(item: ControlItem, isSelected: Boolean, opacity: Float, canvasSize: IntSize,
    select: (String) -> Unit, begin: (String) -> ControlItem?, move: (String, Float, Float) -> Unit,
    resize: (String, Float, Float) -> Unit) {
    val density = LocalDensity.current
    val latestCanvasSize by rememberUpdatedState(canvasSize)
    val bounds = computeControlBounds(item, canvasSize)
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
                    select(item.id)
                }
            }
            .pointerInput(item.id, "move") {
                var rawX = 0f
                var rawY = 0f
                detectDragGestures(
                    onDragStart = {
                        select(item.id)
                        val cur = begin(item.id)
                        if (cur != null) {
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
                        move(item.id, rawX, rawY)
                    }
                )
            }
    ) {
        ControlItemVisual(
            item = item,
            globalOpacity = opacity,
            isPressed = false,
            modifier = Modifier.fillMaxSize()
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, Color(0xFFFFE082), RoundedCornerShape(10.dp))
            )
            ResizeHandle(item.id, canvasSize, begin, resize)
        }
    }
}

@Composable
private fun BoxScope.ResizeHandle(id: String, canvasSize: IntSize, begin: (String) -> ControlItem?,
    resize: (String, Float, Float) -> Unit) {
    val latestCanvasSize by rememberUpdatedState(canvasSize)
    // Bottom-right resize handle
    Box(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .offset(x = 8.dp, y = 8.dp)
            .size(24.dp)
            .clip(CircleShape)
            .background(Color(0xFFFFE082))
            .border(2.dp, Color(0xFF11131A), CircleShape)
            .pointerInput(id, "resize") {
                var rawW = 0f
                var rawH = 0f
                detectDragGestures(
                    onDragStart = {

                        val cur = begin(id)
                        if (cur != null) {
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
                        resize(id, rawW, rawH)
                    }
                )
            }
    )
}

@Composable
internal fun BoxScope.EditorToolbar(name: String, requestExit: () -> Unit, rename: () -> Unit, addNewControl: (ControlType) -> Unit,
    snapEnabled: Boolean, snap: () -> Unit, canUndo: Boolean, undo: () -> Unit, inspecting: Boolean, inspect: () -> Unit,
    testMode: Boolean, toggleTest: () -> Unit, save: () -> Unit) {
    // 3. Top Floating Toolbar
    PanelSurface(
        color = Color(0xFF181C24).copy(alpha = 0.92f),
        shape = RoundedCornerShape(14.dp),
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
            PanelIconAction(onClick = { requestExit() }, modifier = Modifier.size(36.dp)) {
                Icon(MiuixIcons.Back, contentDescription = "退出", tint = Color.White)
            }

            PanelSurface(
                color = Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.clickable { rename() }
            ) {
                Text(
                    text = name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            PanelAction(onClick = { addNewControl(ControlType.BUTTON) }) {
                Icon(MiuixIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(2.dp))
                Text("按钮", fontSize = 12.sp)
            }
            PanelAction(onClick = { addNewControl(ControlType.DPAD) }) {
                Text("+十字键", fontSize = 12.sp)
            }
            PanelAction(onClick = { addNewControl(ControlType.JOYSTICK) }) {
                Text("+摇杆", fontSize = 12.sp)
            }

            ToolbarTools(snapEnabled, snap, canUndo, undo, inspecting, inspect)
            PanelAction(onClick = toggleTest) {
                Swap(testMode) { testing -> Icon(
                    if (testing) MiuixIcons.Close else MiuixIcons.Play,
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

            PanelAction(onClick = save, filled = true, modifier = Modifier.height(34.dp)) {
                Icon(MiuixIcons.Ok, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("保存并退出", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ToolbarTools(snapEnabled: Boolean, snap: () -> Unit, canUndo: Boolean, undo: () -> Unit,
    inspecting: Boolean, inspect: () -> Unit) {
    PanelIconAction(
        onClick = { snap() },
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            MiuixIcons.GridView,
            contentDescription = "网格吸附",
            tint = if (snapEnabled) Color(0xFFFFE082) else Color.White.copy(alpha = 0.6f)
        )
    }

    PanelIconAction(onClick = undo,
        enabled = canUndo,
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            MiuixIcons.Undo,
            contentDescription = "撤销",
            tint = if (canUndo) Color.White else Color.White.copy(alpha = 0.3f)
        )
    }
    PanelIconAction(onClick = inspect, modifier = Modifier.size(36.dp)) {
        Icon(
            MiuixIcons.Tune,
            contentDescription = "属性设置",
            tint = if (inspecting) Color(0xFF3482FF) else Color.White
        )
    }
}
