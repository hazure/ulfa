package io.ulfa.launcher.controls

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

internal fun parseHexColorSafe(hex: String, fallback: Color): Color = runCatching {
    Color(android.graphics.Color.parseColor(hex))
}.getOrDefault(fallback)

internal data class ControlPixelBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val centerX: Float get() = left + width * 0.5f
    val centerY: Float get() = top + height * 0.5f

    fun contains(pos: Offset, padPx: Float = 0f): Boolean =
        pos.x >= left - padPx && pos.x <= right + padPx &&
            pos.y >= top - padPx && pos.y <= bottom + padPx
}

internal fun computeControlBounds(item: ControlItem, canvasSize: IntSize): ControlPixelBounds {
    val cw = canvasSize.width.toFloat().coerceAtLeast(1f)
    val ch = canvasSize.height.toFloat().coerceAtLeast(1f)
    val rawW = (item.width * cw).coerceAtLeast(40f)
    val rawH = (item.height * ch).coerceAtLeast(40f)
    val lockSquare = item.type == ControlType.DPAD ||
        item.type == ControlType.JOYSTICK ||
        (item.type == ControlType.BUTTON && item.style.shape == ControlShape.CIRCLE)
    val w = if (lockSquare) min(rawW, rawH) else rawW
    val h = if (lockSquare) min(rawW, rawH) else rawH
    val left = (item.x * cw - w * 0.5f).coerceIn(0f, (cw - w).coerceAtLeast(0f))
    val top = (item.y * ch - h * 0.5f).coerceIn(0f, (ch - h).coerceAtLeast(0f))
    return ControlPixelBounds(left, top, w, h)
}

/**
 * Polar sector resolver with deadzone & boundary hysteresis so holding a direction
 * produces a clean, steady single-hold key set without rapid edge jitter.
 */
internal fun computeDirectionalKeys(
    binding: DirectionalBinding,
    bounds: ControlPixelBounds,
    pos: Offset,
    prevKeys: Set<Int> = emptySet()
): Pair<Set<Int>, Offset> {
    val halfW = (bounds.width * 0.5f).coerceAtLeast(1f)
    val halfH = (bounds.height * 0.5f).coerceAtLeast(1f)
    val nx = ((pos.x - bounds.centerX) / halfW).coerceIn(-1f, 1f)
    val ny = ((pos.y - bounds.centerY) / halfH).coerceIn(-1f, 1f)
    val mag = hypot(nx.toDouble(), ny.toDouble()).toFloat()
    val clampedThumb = if (mag > 1f) Offset(nx / mag, ny / mag) else Offset(nx, ny)

    val effectiveDeadzone = if (prevKeys.isNotEmpty()) binding.deadzone * 0.72f else binding.deadzone
    if (mag < effectiveDeadzone) {
        return emptySet<Int>() to clampedThumb
    }

    val deg = Math.toDegrees(atan2(ny.toDouble(), nx.toDouble())).toFloat()

    // Keep previous direction if still within +/-5 deg hysteresis band to prevent boundary jitter
    if (prevKeys.isNotEmpty() && isWithinHysteresis(deg, prevKeys, binding, 5f)) {
        return prevKeys to clampedThumb
    }

    val keys = linkedSetOf<Int>()
    if (binding.eightWay) {
        // Horizontal gets a comfortable +/-32 deg band for 2D side-scrolling movement
        when {
            abs(deg) <= 32f -> keys.add(binding.right)
            abs(deg) >= 148f -> keys.add(binding.left)
            deg in 62f..118f -> keys.add(binding.down)
            deg in -118f..-62f -> keys.add(binding.up)
            deg in 32f..62f -> { keys.add(binding.right); keys.add(binding.down) }
            deg in 118f..148f -> { keys.add(binding.left); keys.add(binding.down) }
            deg in -62f..-32f -> { keys.add(binding.right); keys.add(binding.up) }
            else -> { keys.add(binding.left); keys.add(binding.up) }
        }
    } else {
        when {
            abs(deg) <= 45f -> keys.add(binding.right)
            abs(deg) >= 135f -> keys.add(binding.left)
            deg > 0f -> keys.add(binding.down)
            else -> keys.add(binding.up)
        }
    }
    return keys to clampedThumb
}

private fun isWithinHysteresis(
    deg: Float,
    prev: Set<Int>,
    b: DirectionalBinding,
    pad: Float
): Boolean {
    val u = b.up in prev
    val d = b.down in prev
    val l = b.left in prev
    val r = b.right in prev
    return if (b.eightWay) {
        when {
            r && !u && !d -> abs(deg) <= 32f + pad
            l && !u && !d -> abs(deg) >= 148f - pad
            d && !l && !r -> deg in (62f - pad)..(118f + pad)
            u && !l && !r -> deg in (-118f - pad)..(-62f + pad)
            r && d -> deg in (32f - pad)..(62f + pad)
            l && d -> deg in (118f - pad)..(148f + pad)
            r && u -> deg in (-62f - pad)..(-32f + pad)
            l && u -> deg in (-148f - pad)..(-118f + pad)
            else -> false
        }
    } else {
        when {
            r -> abs(deg) <= 45f + pad
            l -> abs(deg) >= 135f - pad
            d -> deg in (45f - pad)..(135f + pad)
            u -> deg in (-135f - pad)..(-45f + pad)
            else -> false
        }
    }
}

@Composable
internal fun ControlItemVisual(
    item: ControlItem,
    globalOpacity: Float,
    isPressed: Boolean,
    isToggled: Boolean = false,
    activeDirKeys: Set<Int> = emptySet(),
    joystickThumbOffset: Offset = Offset.Zero,
    modifier: Modifier = Modifier
) {
    val alpha = (item.style.opacity * globalOpacity).coerceIn(0.14f, 1f)
    val baseBg = parseHexColorSafe(item.style.backgroundColorHex, Color(0xFF1A1C22))
    val accent = parseHexColorSafe(item.style.accentColorHex, Color(0xFFF2B6C1))
    val textCol = parseHexColorSafe(item.style.textColorHex, Color.White)
    val highlighted = isPressed || isToggled
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && item.type == ControlType.BUTTON) 0.92f else 1f,
        animationSpec = tween(durationMillis = 65),
        label = "ctrl_press_scale"
    )

    when (item.type) {
        ControlType.BUTTON -> {
            val shape: Shape = when (item.style.shape) {
                ControlShape.CIRCLE -> CircleShape
                ControlShape.PILL -> RoundedCornerShape(50)
                ControlShape.ROUNDED_RECT, ControlShape.CROSS -> RoundedCornerShape(14.dp)
            }
            val fillBrush = if (highlighted) {
                Brush.radialGradient(
                    colors = listOf(
                        accent.copy(alpha = (alpha + 0.24f).coerceAtMost(0.95f)),
                        accent.copy(alpha = (alpha + 0.08f).coerceAtMost(0.82f))
                    )
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(
                        baseBg.copy(alpha = (alpha * 0.88f).coerceIn(0.18f, 0.86f)),
                        Color(0xFF0E1015).copy(alpha = (alpha * 0.96f).coerceIn(0.22f, 0.90f))
                    )
                )
            }
            val borderColor = if (highlighted) {
                Color.White.copy(alpha = 0.92f)
            } else {
                accent.copy(alpha = (alpha * 0.78f).coerceIn(0.25f, 0.85f))
            }
            Box(
                modifier = modifier
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .clip(shape)
                    .background(fillBrush)
                    .border(
                        width = if (highlighted) 2.dp else 1.25.dp,
                        color = borderColor,
                        shape = shape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.label.ifBlank {
                        item.button?.keys?.joinToString("+") { EvdevKeyCatalog.labelFor(it) }.orEmpty()
                    },
                    color = if (highlighted) Color(0xFF14151A) else textCol.copy(alpha = (alpha + 0.22f).coerceAtMost(0.96f)),
                    fontSize = item.style.fontSizeSp.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        ControlType.DPAD -> {
            val dir = item.directional ?: DirectionalBinding()
            val upOn = dir.up in activeDirKeys
            val downOn = dir.down in activeDirKeys
            val leftOn = dir.left in activeDirKeys
            val rightOn = dir.right in activeDirKeys
            Box(modifier = modifier) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val cx = w * 0.5f
                    val cy = h * 0.5f
                    val arm = min(w, h) * 0.34f
                    val ha = arm * 0.5f
                    val p = 2.dp.toPx()

                    // Single continuous closed cross outline (no overlapping inner border lines)
                    val crossPath = Path().apply {
                        moveTo(cx - ha, p)
                        lineTo(cx + ha, p)
                        lineTo(cx + ha, cy - ha)
                        lineTo(w - p, cy - ha)
                        lineTo(w - p, cy + ha)
                        lineTo(cx + ha, cy + ha)
                        lineTo(cx + ha, h - p)
                        lineTo(cx - ha, h - p)
                        lineTo(cx - ha, cy + ha)
                        lineTo(p, cy + ha)
                        lineTo(p, cy - ha)
                        lineTo(cx - ha, cy - ha)
                        close()
                    }
                    drawPath(crossPath, color = baseBg.copy(alpha = (alpha * 0.86f).coerceIn(0.18f, 0.88f)))

                    // Active arm highlights
                    val hi = accent.copy(alpha = (alpha + 0.20f).coerceAtMost(0.92f))
                    if (upOn) drawRect(hi, Offset(cx - ha + p, p), Size(arm - p * 2, cy - ha - p))
                    if (downOn) drawRect(hi, Offset(cx - ha + p, cy + ha), Size(arm - p * 2, cy - ha - p))
                    if (leftOn) drawRect(hi, Offset(p, cy - ha + p), Size(cx - ha - p, arm - p * 2))
                    if (rightOn) drawRect(hi, Offset(cx + ha, cy - ha + p), Size(cx - ha - p, arm - p * 2))

                    // Clean outer border
                    drawPath(
                        path = crossPath,
                        color = accent.copy(alpha = (alpha * 0.85f).coerceIn(0.28f, 0.90f)),
                        style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round)
                    )

                    // Minimalist directional arrows inside each arm
                    val arrowSize = arm * 0.24f
                    fun drawTri(p1: Offset, p2: Offset, p3: Offset, active: Boolean) {
                        val tri = Path().apply { moveTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); close() }
                        drawPath(tri, color = if (active) Color(0xFF14151A) else textCol.copy(alpha = alpha * 0.72f))
                    }
                    val upY = (cy - ha) * 0.5f
                    drawTri(Offset(cx, upY - arrowSize * 0.6f), Offset(cx - arrowSize, upY + arrowSize * 0.6f), Offset(cx + arrowSize, upY + arrowSize * 0.6f), upOn)
                    val dnY = cy + ha + (h - cy - ha) * 0.5f
                    drawTri(Offset(cx, dnY + arrowSize * 0.6f), Offset(cx - arrowSize, dnY - arrowSize * 0.6f), Offset(cx + arrowSize, dnY - arrowSize * 0.6f), downOn)
                    val ltX = (cx - ha) * 0.5f
                    drawTri(Offset(ltX - arrowSize * 0.6f, cy), Offset(ltX + arrowSize * 0.6f, cy - arrowSize), Offset(ltX + arrowSize * 0.6f, cy + arrowSize), leftOn)
                    val rtX = cx + ha + (w - cx - ha) * 0.5f
                    drawTri(Offset(rtX + arrowSize * 0.6f, cy), Offset(rtX - arrowSize * 0.6f, cy - arrowSize), Offset(rtX - arrowSize * 0.6f, cy + arrowSize), rightOn)

                    // Subtle center dimple
                    drawCircle(
                        color = Color.White.copy(alpha = alpha * 0.14f),
                        radius = arm * 0.20f,
                        center = Offset(cx, cy)
                    )
                }
            }
        }

        ControlType.JOYSTICK -> {
            val activeMag = hypot(joystickThumbOffset.x.toDouble(), joystickThumbOffset.y.toDouble()).toFloat()
            Box(modifier = modifier) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val radius = min(size.width, size.height) * 0.47f
                    val center = Offset(size.width * 0.5f, size.height * 0.5f)
                    drawCircle(
                        color = baseBg.copy(alpha = (alpha * 0.72f).coerceIn(0.14f, 0.80f)),
                        radius = radius,
                        center = center
                    )
                    drawCircle(
                        color = accent.copy(alpha = (alpha * 0.70f).coerceIn(0.24f, 0.84f)),
                        radius = radius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    // Subtle direction arc glow when pushed
                    if (activeDirKeys.isNotEmpty() && activeMag > 0.08f) {
                        val angleDeg = Math.toDegrees(atan2(joystickThumbOffset.y.toDouble(), joystickThumbOffset.x.toDouble())).toFloat()
                        drawArc(
                            color = accent.copy(alpha = 0.92f),
                            startAngle = angleDeg - 28f,
                            sweepAngle = 56f,
                            useCenter = false,
                            topLeft = Offset(center.x - radius, center.y - radius),
                            size = Size(radius * 2f, radius * 2f),
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    val knobR = radius * 0.40f
                    val maxTravel = radius - knobR * 0.68f
                    val knobCenter = Offset(
                        x = center.x + joystickThumbOffset.x * maxTravel,
                        y = center.y + joystickThumbOffset.y * maxTravel
                    )
                    drawCircle(
                        color = if (activeDirKeys.isNotEmpty()) accent.copy(alpha = 0.92f) else textCol.copy(alpha = (alpha * 0.82f).coerceIn(0.25f, 0.88f)),
                        radius = knobR,
                        center = knobCenter
                    )
                }
            }
        }
    }
}

/**
 * Runtime multi-touch virtual controller overlay:
 * 1) Strict single-hold key reconciliation (emits key_down once on press, holds continuously
 *    for exact real-time duration, emits key_up once on release; never loops).
 * 2) Slide-to-trigger combos: as long as a finger stays pressed (whether starting on a button
 *    or on empty space), sliding onto any button immediately triggers it and releases the previous one.
 */
@Composable
fun VirtualControlsOverlay(
    layout: ControlLayout,
    enabled: Boolean,
    onKeyEvent: (evdevKey: Int, pressed: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    passEmpty: Boolean = false
) {
    if (!enabled || layout.controls.isEmpty()) return

    val view = LocalView.current
    val density = LocalDensity.current
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val latestLayout by rememberUpdatedState(layout)
    val latestOnKey by rememberUpdatedState(onKeyEvent)

    val emittedKeys = remember { mutableSetOf<Int>() }
    val pointerDirLock = remember { mutableMapOf<PointerId, String>() }
    val pointerActiveButton = remember { mutableMapOf<PointerId, String>() }
    val pointerStartedEmpty = remember { mutableSetOf<PointerId>() }
    val pointerHeldKeys = remember { mutableMapOf<PointerId, Set<Int>>() }
    val toggledButtons = remember { mutableStateMapOf<String, Set<Int>>() }
    val pressedControls = remember { mutableStateMapOf<String, Boolean>() }
    val dirKeyHighlights = remember { mutableStateMapOf<String, Set<Int>>() }
    val joystickOffsets = remember { mutableStateMapOf<String, Offset>() }

    fun reconcileEmittedKeys() {
        val desired = linkedSetOf<Int>()
        pointerHeldKeys.values.forEach { desired.addAll(it) }
        toggledButtons.values.forEach { desired.addAll(it) }
        val toRelease = emittedKeys.filter { it !in desired }
        val toPress = desired.filter { it !in emittedKeys }
        toRelease.forEach { k ->
            emittedKeys.remove(k)
            latestOnKey(k, false)
        }
        toPress.forEach { k ->
            emittedKeys.add(k)
            latestOnKey(k, true)
        }
    }

    fun releaseAll() {
        pointerDirLock.clear()
        pointerActiveButton.clear()
        pointerStartedEmpty.clear()
        pointerHeldKeys.clear()
        toggledButtons.clear()
        pressedControls.clear()
        dirKeyHighlights.clear()
        joystickOffsets.clear()
        val snapshot = emittedKeys.toList()
        emittedKeys.clear()
        snapshot.forEach { k -> latestOnKey(k, false) }
    }

    DisposableEffect(layout.id, enabled) {
        onDispose {
            releaseAll()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
            .pointerInput(layout.id, layout.updatedAt, passEmpty) {
                val btnHitPad = 6.dp.toPx()
                val dirHitPad = 12.dp.toPx()
                val mouse = mutableSetOf<PointerId>()
                val boundsById = HashMap<String, ControlPixelBounds>(layout.controls.size)
                val controlsById = HashMap<String, ControlItem>(layout.controls.size)
                var cachedLayout: ControlLayout? = null
                var cachedSize = IntSize.Zero
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val curLayout = latestLayout
                        val size = canvasSize
                        if (size.width <= 0 || size.height <= 0) continue

                        if (cachedLayout !== curLayout || cachedSize != size) {
                            boundsById.clear()
                            controlsById.clear()
                            for (index in curLayout.controls.indices) {
                                val item = curLayout.controls[index]
                                boundsById[item.id] = computeControlBounds(item, size)
                                controlsById[item.id] = item
                            }
                            cachedLayout = curLayout
                            cachedSize = size
                        }

                        for (index in event.changes.indices) {
                            val change = event.changes[index]
                            val pid = change.id
                            if (pid in mouse) {
                                if (!change.pressed) mouse.remove(pid)
                                continue
                            }
                            if (change.pressed) {
                                val isFreshDown = !change.previousPressed
                                if (isFreshDown) {
                                    val hit = curLayout.controls.lastOrNull { item ->
                                        val pad = if (item.type == ControlType.BUTTON) btnHitPad else dirHitPad
                                        boundsById[item.id]?.contains(change.position, pad) == true
                                    }
                                    when {
                                        hit == null -> {
                                            if (passEmpty) {
                                                mouse.add(pid)
                                                continue
                                            }
                                            pointerStartedEmpty.add(pid)
                                        }
                                        hit.type == ControlType.DPAD || hit.type == ControlType.JOYSTICK -> {
                                            pointerDirLock[pid] = hit.id
                                        }
                                        else -> {
                                            // Button hit: handled by unified slide-combo path below
                                        }
                                    }
                                }

                                // Consume pressed pointers so slide-from-empty-space stays uninterrupted
                                change.consume()

                                val lockedDirId = pointerDirLock[pid]
                                if (lockedDirId != null) {
                                    val ctrl = controlsById[lockedDirId]
                                    val b = boundsById[lockedDirId]
                                    if (ctrl != null && b != null) {
                                        val binding = ctrl.directional ?: DirectionalBinding()
                                        val prev = pointerHeldKeys[pid].orEmpty()
                                        val (keys, thumb) = computeDirectionalKeys(binding, b, change.position, prev)
                                        if (prev != keys && keys.isNotEmpty() && curLayout.settings.hapticFeedback) {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        }
                                        pointerHeldKeys[pid] = keys
                                        dirKeyHighlights[ctrl.id] = keys
                                        if (ctrl.type == ControlType.JOYSTICK) {
                                            joystickOffsets[ctrl.id] = thumb
                                        }
                                    }
                                } else {
                                    // Slide-to-trigger channel: any held finger sliding onto a button triggers it
                                    val hitButton = curLayout.controls.lastOrNull { item ->
                                        item.type == ControlType.BUTTON &&
                                            boundsById[item.id]?.contains(change.position, btnHitPad) == true
                                    }
                                    if (hitButton != null) {
                                        pointerStartedEmpty.remove(pid)
                                        val prevBtnId = pointerActiveButton[pid]
                                        val enteredNew = prevBtnId != hitButton.id
                                        pointerActiveButton[pid] = hitButton.id
                                        if (enteredNew && curLayout.settings.hapticFeedback) {
                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        }
                                        if (hitButton.button?.triggerMode == ButtonTriggerMode.TOGGLE) {
                                            if (enteredNew) {
                                                if (toggledButtons.containsKey(hitButton.id)) {
                                                    toggledButtons.remove(hitButton.id)
                                                } else {
                                                    toggledButtons[hitButton.id] = hitButton.button.keys.toSet()
                                                }
                                            }
                                            pointerHeldKeys.remove(pid)
                                        } else {
                                            pointerHeldKeys[pid] = hitButton.button?.keys?.toSet().orEmpty()
                                        }
                                    } else {
                                        // Not on a button: release previous button key, and allow empty-start finger to slide into D-pad/Joystick
                                        pointerActiveButton.remove(pid)
                                        pointerHeldKeys.remove(pid)
                                        if (pid in pointerStartedEmpty) {
                                            val hitDir = curLayout.controls.lastOrNull { item ->
                                                (item.type == ControlType.DPAD || item.type == ControlType.JOYSTICK) &&
                                                    boundsById[item.id]?.contains(change.position, dirHitPad) == true
                                            }
                                            if (hitDir != null) {
                                                pointerStartedEmpty.remove(pid)
                                                pointerDirLock[pid] = hitDir.id
                                                val b = boundsById.getValue(hitDir.id)
                                                val binding = hitDir.directional ?: DirectionalBinding()
                                                val (keys, thumb) = computeDirectionalKeys(binding, b, change.position, emptySet())
                                                if (keys.isNotEmpty() && curLayout.settings.hapticFeedback) {
                                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                }
                                                pointerHeldKeys[pid] = keys
                                                dirKeyHighlights[hitDir.id] = keys
                                                if (hitDir.type == ControlType.JOYSTICK) {
                                                    joystickOffsets[hitDir.id] = thumb
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                val prevDir = pointerDirLock.remove(pid)
                                pointerActiveButton.remove(pid)
                                pointerStartedEmpty.remove(pid)
                                pointerHeldKeys.remove(pid)
                                change.consume()
                                if (prevDir != null && pointerDirLock.values.none { it == prevDir }) {
                                    dirKeyHighlights.remove(prevDir)
                                    joystickOffsets.remove(prevDir)
                                }
                            }
                        }

                        // Sync visual pressed states
                        val activeIds = buildSet {
                            addAll(pointerDirLock.values)
                            addAll(pointerActiveButton.values)
                        }
                        pressedControls.keys.toList().forEach { id ->
                            if (id !in activeIds) pressedControls.remove(id)
                        }
                        activeIds.forEach { id -> pressedControls[id] = true }

                        reconcileEmittedKeys()
                    }
                }
            }
    ) {
        if (canvasSize.width > 0 && canvasSize.height > 0) {
            layout.controls.forEach { item ->
                val bounds = computeControlBounds(item, canvasSize)
                val wDp = with(density) { bounds.width.toDp() }
                val hDp = with(density) { bounds.height.toDp() }
                ControlItemVisual(
                    item = item,
                    globalOpacity = layout.settings.globalOpacity,
                    isPressed = pressedControls[item.id] == true,
                    isToggled = toggledButtons.containsKey(item.id),
                    activeDirKeys = dirKeyHighlights[item.id].orEmpty(),
                    joystickThumbOffset = joystickOffsets[item.id] ?: Offset.Zero,
                    modifier = Modifier
                        .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                        .size(wDp, hDp)
                )
            }
        }
    }
}
