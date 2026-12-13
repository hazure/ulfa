package io.ulfa.launcher.display

import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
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
    private val density: Double
) {
    private val fingers = mutableMapOf<Long, Contact>()
    private var start = 0L
    private var left = false
    private var two = false
    private var scrolling = false
    private var cancelled = false
    private var originX = 0.0
    private var originY = 0.0
    private var lastY = 0.0
    private var moved = false

    val waitingForHold get() = fingers.size == 1 && !two && !left && !cancelled

    fun press() {
        if (waitingForHold) {
            output.button("left", true)
            left = true
        }
    }

    fun reset() {
        if (left) output.button("left", false)
        fingers.clear()
        left = false
        two = false
        scrolling = false
        moved = false
        cancelled = false
    }

    // Only contacts that began inside the image and outside a control reach this gesture.
    fun update(changes: List<Contact>, now: Long): Boolean {
        val area = viewport()
        val wasEmpty = fingers.isEmpty()
        for (p in changes) {
            val inside = area.normalize(p.x, p.y) != null
            if (p.id !in fingers && (!inside || !p.pressed)) continue
            if (!inside) cancelled = true
            fingers[p.id] = p
        }
        if (fingers.isEmpty()) return false
        if (wasEmpty) start = now
        if (fingers.size > 2) cancelled = true
        val x = fingers.values.sumOf { it.x } / fingers.size
        val y = fingers.values.sumOf { it.y } / fingers.size
        if (wasEmpty || !two && fingers.size == 2) {
            originX = x
            originY = y
            lastY = y
        }
        when {
            cancelled -> if (left) {
                output.button("left", false)
                left = false
            }
            fingers.size == 2 -> {
                if (!two) {
                    if (left) output.button("left", false)
                    left = false
                    two = true
                    area.normalize(x, y)?.let { output.move(it.first, it.second) }
                }
                if (hypot(x - originX, y - originY) > slop) moved = true
                if (abs(y - originY) > slop) scrolling = true
                if (scrolling && y != lastY) {
                    output.scroll((lastY - y) / density)
                    lastY = y
                }
            }
            !two -> {
                val up = !fingers.values.first().pressed
                if (hypot(x - originX, y - originY) > slop) moved = true
                if (moved && !wasEmpty && !up) press()
                area.normalize(x, y)?.let { output.move(it.first, it.second) }
                if (up && !left) output.click("left")
            }
        }
        fingers.entries.removeAll { !it.value.pressed }
        if (fingers.isEmpty()) {
            if (two && !cancelled && !moved && now - start <= 300) {
                output.click("right")
            }
            reset()
        }
        return wasEmpty && waitingForHold
    }
}

internal fun Modifier.touchMouse(area: State<DisplayViewportRect>, outbox: VKeyOutbox) = pointerInput(outbox) {
    val mouse = TouchMouse({ area.value }, outbox, viewConfiguration.touchSlop.toDouble(), density.toDouble())
    val accepted = mutableSetOf<Long>()
    coroutineScope {
        var hold: Job? = null
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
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
                    if (changes.isEmpty()) continue
                    val arm = mouse.update(changes, event.changes.first().uptimeMillis)
                    if (!mouse.waitingForHold || arm) {
                        hold?.cancel()
                        hold = null
                    }
                    if (arm) {
                        // A short chord window prevents a two-finger tap from also clicking left.
                        hold = launch { delay(85); mouse.press() }
                    }
                }
            }
        } finally {
            hold?.cancel()
            mouse.reset()
        }
    }
}
