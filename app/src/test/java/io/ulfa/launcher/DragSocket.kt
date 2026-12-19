package io.ulfa.launcher

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import io.ulfa.launcher.feature.sessions.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal fun dragSocket(root: File) {
    val address = LocalSocketAddress(File(root, "drag.sock").path, LocalSocketAddress.Namespace.FILESYSTEM)
    LocalSocket().use { bound ->
        bound.bind(address)
        LocalServerSocket(bound.fileDescriptor).use { listener ->
            val gate = CountDownLatch(1)
            VKeySocketClient { check(gate.await(5, TimeUnit.SECONDS)); address.name }.use { keys ->
                // Back up the real worker before connecting, so every move competes for queue space.
                with(keys.outbox) {
                    move(.25, .5)
                    button("right", true)
                    repeat(10000) { move(it / 10000.0, .7) }
                    button("right", false)
                }
                gate.countDown()
                val poll = StructPollfd().apply { fd = bound.fileDescriptor; events = OsConstants.POLLIN.toShort() }
                check(Os.poll(arrayOf(poll), 3000) == 1)
                listener.accept().use { peer ->
                    peer.soTimeout = 3000
                    val loop = HandlerThread("drag-test").apply { start() }
                    val scope = CoroutineScope(Handler(loop.looper).asCoroutineDispatcher())
                    try { exercise(keys.outbox, peer, scope) }
                    finally { scope.cancel(); loop.quitSafely(); loop.join() }
                }
            }
        }
    }
}

private fun exercise(out: VKeyOutbox, peer: LocalSocket, scope: CoroutineScope) {
    val input = peer.inputStream.bufferedReader()
    fun read(type: String) = JSONObject(checkNotNull(input.readLine())).also {
        check(it.getString("type") == type) { "expected $type, got $it" }
    }
    fun move(x: Double, y: Double = .5) {
        val m = read("pointer_move")
        check(abs(m.getDouble("x") - x) < 1e-6 && abs(m.getDouble("y") - y) < 1e-6) { "$x $y vs $m" }
    }
    fun edge(name: String, state: String) {
        val e = read("pointer_button")
        check(e.getString("button") == name && e.getString("state") == state) { e }
    }
    read("release_all")
    move(.25); edge("right", "down"); move(.9999, .7); edge("right", "up")
    val p = Contact(1, 150.0, 150.0, true)
    val b = Contact(2, 170.0, 150.0, true)
    var cfg = TouchDragConfig()
    val mouse = TouchMouse({ DisplayViewportRect(50.0, 50.0, 250.0, 250.0) }, out, 10.0, 2.0, { cfg }, scope)
    fun send(vararg contacts: Contact) {
        mouse.update(contacts.toList(), SystemClock.uptimeMillis())
    }
    fun hold(duration: Int, right: Boolean) {
        val start = SystemClock.uptimeMillis()
        val x = if (right) .55 else .5
        if (right) send(p, b) else send(p)
        move(x)
        move(x)
        edge(if (right) "right" else "left", "down")
        val elapsed = SystemClock.uptimeMillis() - start
        println("hold $duration ms -> $elapsed ms")
        check(elapsed in duration.toLong()..duration + 100L)
        move(x)
    }
    send(p.copy(x = 20.0)); send(p.copy(x = 20.0, pressed = false))
    out.sendKey(30, true)
    check(read("key").getBoolean("pressed"))
    for (speed in listOf(2f, 1f, .5f)) {
        cfg = TouchDragConfig(dragSpeed = speed, dragSlopScale = .5f)
        send(p); move(.5)
        send(p.copy(x = 153.0))
        send(p.copy(x = 158.0))
        move(.5); edge("left", "down"); move(.5 + .04 * speed)
        send(p.copy(x = -100.0, y = 420.0)); move(0.0, 1.0)
        send(p.copy(x = 410.0, y = -100.0)); move(1.0, 0.0)
        send(p.copy(pressed = false)); move(.5); edge("left", "up")
    }
    cfg = TouchDragConfig(dragSlopScale = 2f)
    send(p); move(.5)
    send(p.copy(x = 158.0)); send(p.copy(x = 158.0, pressed = false))
    move(.5); edge("left", "down")
    val start = SystemClock.uptimeMillis()
    edge("left", "up")
    check(SystemClock.uptimeMillis() - start in 35L..180L)
    for (ms in listOf(60, 180)) {
        cfg = TouchDragConfig(leftHoldMs = ms)
        hold(ms, false)
        send(p.copy(x = 190.0)); move(.7)
        if (ms == 180) {
            send(b); edge("left", "up"); move(.65)
        }
        mouse.reset()
        if (ms == 60) edge("left", "up")
    }
    cfg = TouchDragConfig(rightHoldMs = 150)
    hold(150, true)
    send(p.copy(x = -20.0), b.copy(x = 0.0)); move(0.0)
    send(p.copy(x = 180.0), b.copy(x = 200.0)); move(.7)
    send(b.copy(pressed = false))
    send(p.copy(x = 190.0)); move(.75)
    send(p.copy(x = 380.0)); move(1.0)
    send(p.copy(x = 380.0, pressed = false)); edge("right", "up")
    send(p, b); move(.55)
    send(p.copy(x = 180.0), b.copy(x = 200.0))
    send(p.copy(y = 110.0), b.copy(y = 110.0))
    check(read("pointer_scroll").getDouble("dy") == 20.0)
    send(p.copy(y = 110.0, pressed = false), b.copy(y = 110.0, pressed = false))
    out.sendKey(30, false)
    check(!read("key").getBoolean("pressed"))
}
