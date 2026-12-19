package io.ulfa.launcher.feature.sessions

import android.os.SystemClock
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

internal data class Contact(val id: Long, val x: Double, val y: Double, val pressed: Boolean)

internal class TouchMouse(
    private val viewport: () -> DisplayViewportRect,
    private val output: VKeyOutbox,
    private val slop: Double,
    private val density: Double,
    private val config: () -> TouchDragConfig = { TouchDragConfig() },
    private val scope: CoroutineScope? = null
) {
    private enum class Mode { Idle, LeftWait, Left, RightWait, Right, TapTail, ScrollWait, Scroll, Ignore }
    private var mode = Mode.Idle
    private val fingers = mutableMapOf<Long, Contact>()
    private var x = 0.0
    private var y = 0.0
    private var anchor = 0.0 to 0.0
    private var cursor = anchor
    private var lastY = 0.0
    private var deadline = 0L
    private var timer: Job? = null
    val waitingForHold get() = mode == Mode.LeftWait || mode == Mode.RightWait

    private fun cancelTimer() {
        timer?.cancel()
        timer = null
    }

    private fun center() = fingers.values.sumOf { it.x } / fingers.size to
        fingers.values.sumOf { it.y } / fingers.size

    private fun move(point: Pair<Double, Double>) {
        cursor = point
        output.move(point.first, point.second)
    }

    private fun begin(right: Boolean, now: Long) {
        cancelTimer()
        if (mode == Mode.Left) output.button("left", false)
        val point = center()
        x = point.first
        y = point.second
        lastY = y
        anchor = viewport().normalize(x, y) ?: run { mode = Mode.Ignore; return }
        move(anchor)
        mode = if (right) Mode.RightWait else Mode.LeftWait
        deadline = now + if (right) config().rightHoldMs else config().leftHoldMs
        // Use the event timestamp even when delivery was delayed by rendering.
        val due = deadline
        timer = scope?.launch(start = CoroutineStart.LAZY) {
            delay(due - SystemClock.uptimeMillis())
            synchronized(this@TouchMouse) {
                if (timer === coroutineContext[Job]) press()
            }
        }
        timer?.start()
    }

    private fun drag() {
        val (cx, cy) = center()
        move(viewport().drag(anchor, cx - x, cy - y, config().dragSpeed))
    }

    @Synchronized fun press() {
        if (!waitingForHold) return
        cancelTimer()
        val right = mode == Mode.RightWait
        mode = if (right) Mode.Right else Mode.Left
        move(anchor)
        output.button(if (right) "right" else "left", true)
        drag()
    }

    @Synchronized fun reset() {
        cancelTimer()
        if (mode == Mode.Left) output.button("left", false)
        if (mode == Mode.Right) output.button("right", false)
        fingers.clear()
        mode = Mode.Idle
    }

    @Synchronized fun update(changes: List<Contact>, now: Long): Boolean {
        var contactsChanged = false
        for (p in changes) {
            val known = p.id in fingers
            if (!known && (!p.pressed || viewport().normalize(p.x, p.y) == null)) continue
            if (!known || !p.pressed) contactsChanged = true
            fingers[p.id] = p
        }
        if (fingers.isEmpty()) return false
        val remaining = fingers.values.count { it.pressed }
        if (mode == Mode.Right) {
            if (remaining == 0) reset()
            else if (contactsChanged) {
                fingers.entries.removeAll { !it.value.pressed }
                val point = center()
                x = point.first
                y = point.second
                anchor = cursor
            } else drag()
            return false
        }
        if (fingers.size > 2) {
            cancelTimer()
            if (mode == Mode.Left) output.button("left", false)
            mode = Mode.Ignore
        }
        if (mode == Mode.Idle || (remaining == 2 && (mode == Mode.LeftWait || mode == Mode.Left))) {
            begin(remaining == 2, now)
            return waitingForHold
        }
        val (cx, cy) = center()
        val limit = slop * config().dragSlopScale
        val moved = hypot(cx - x, cy - y) > limit
        if (waitingForHold && now >= deadline) {
            press()
            fingers.entries.removeAll { !it.value.pressed }
            if (fingers.isEmpty()) reset()
            else if (mode == Mode.Right && fingers.size == 1) {
                x = fingers.values.first().x
                y = fingers.values.first().y
                anchor = cursor
            }
            return false
        }
        when (mode) {
            Mode.LeftWait -> if (moved) press()
            Mode.Left -> drag()
            Mode.RightWait -> if (moved) {
                cancelTimer()
                mode = Mode.ScrollWait
            } else if (remaining == 1) {
                cancelTimer()
                mode = Mode.TapTail
                val tail = fingers.values.single { it.pressed }
                x = tail.x
                y = tail.y
            }
            Mode.TapTail -> if (moved || remaining > 1) mode = Mode.Ignore
            else -> Unit
        }
        if (mode == Mode.ScrollWait && abs(cy - y) > limit) mode = Mode.Scroll
        if (mode == Mode.Scroll && fingers.size == 2 && cy != lastY) {
            output.scroll((lastY - cy) / density)
            lastY = cy
        }
        if ((mode == Mode.Scroll || mode == Mode.ScrollWait) && remaining < 2) mode = Mode.Ignore
        fingers.entries.removeAll { !it.value.pressed }
        if (fingers.isEmpty()) {
            if ((waitingForHold || mode == Mode.TapTail) && now < deadline) {
                move(anchor)
                output.click(if (mode == Mode.LeftWait) "left" else "right")
            }
            reset()
        }
        return false
    }
}

internal fun Modifier.touchMouse(area: State<DisplayViewportRect>, outbox: VKeyOutbox, config: State<TouchDragConfig>) =
    pointerInput(outbox) { coroutineScope {
        val mouse = TouchMouse({ area.value }, outbox, viewConfiguration.touchSlop.toDouble(), density.toDouble(),
            { config.value }, this)
        val accepted = mutableSetOf<Long>()
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    // Compose synthesizes consumed ups when the input stream is cancelled.
                    if (event.changes.any { !it.pressed && it.isConsumed && it.id.value in accepted }) {
                        accepted.clear()
                        mouse.reset()
                        continue
                    }
                    val changes = event.changes.mapNotNull { p ->
                        val id = p.id.value
                        val x = p.position.x.toDouble()
                        val y = p.position.y.toDouble()
                        if (!p.previousPressed && p.pressed && !p.isConsumed && area.value.normalize(x, y) != null) accepted.add(id)
                        if (id !in accepted) return@mapNotNull null
                        if (!p.pressed) accepted.remove(id)
                        p.consume()
                        Contact(id, x, y, p.pressed)
                    }
                    if (changes.isNotEmpty()) mouse.update(changes, event.changes.first().uptimeMillis)
                }
            }
        } finally { mouse.reset() }
    } }
