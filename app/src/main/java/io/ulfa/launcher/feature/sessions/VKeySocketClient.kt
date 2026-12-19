package io.ulfa.launcher.feature.sessions

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import io.ulfa.launcher.controls.EvdevKeyCatalog
import io.ulfa.launcher.core.util.AppLogger
import java.io.Closeable
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal class VKeyOutbox {
    class Packet(val line: String, val pulseUp: String? = null, val motion: Boolean = false)
    private val pending = LinkedBlockingDeque<Packet>(264)
    private val pressedCodes = linkedSetOf<Int>()
    private val buttons = linkedSetOf<String>()
    private var position: String? = null

    private fun buttonLine(name: String, down: Boolean) =
        "{\"type\":\"pointer_button\",\"button\":\"$name\",\"state\":\"${if (down) "down" else "up"}\"}\n"

    @Synchronized
    fun move(x: Double, y: Double) {
        require(x in 0.0..1.0 && y in 0.0..1.0)
        val line = "{\"type\":\"pointer_move\",\"x\":$x,\"y\":$y}\n"
        position = line
        // Producers are serialized. A concurrent poll may already own this exact packet.
        val tail = pending.peekLast()
        if (tail?.motion == true) pending.removeLastOccurrence(tail)
        if (!pending.offer(Packet(line, motion = true))) resync()
    }

    // Keep both edges together, including while the socket is still connecting.
    @Synchronized
    fun click(name: String) {
        require(name == "left" || name == "right")
        val packet = Packet(buttonLine(name, true), buttonLine(name, false))
        if (!pending.offer(packet)) {
            resync()
            pending.add(packet)
        }
    }

    @Synchronized
    fun button(name: String, down: Boolean) {
        require(name == "left" || name == "right" || name == "middle")
        val changed = if (down) buttons.add(name) else buttons.remove(name)
        if (changed && !pending.offer(Packet(buttonLine(name, down)))) resync()
    }

    @Synchronized
    fun scroll(dy: Double) {
        require(dy.isFinite())
        if (!pending.offer(Packet("{\"type\":\"pointer_scroll\",\"dy\":$dy}\n"))) resync()
    }

    private fun key(code: Int, down: Boolean) =
        "{\"type\":\"key\",\"code\":$code,\"pressed\":$down}\n"

    @Synchronized
    fun sendKey(code: Int, pressed: Boolean) {
        if (!EvdevKeyCatalog.isValidEvdev(code)) return
        val changed = if (pressed) pressedCodes.add(code) else pressedCodes.remove(code)
        if (changed && !pending.offer(Packet(key(code, pressed)))) resync()
    }

    @Synchronized
    fun releaseAll() {
        pressedCodes.clear()
        buttons.clear()
        position = null
        resync()
    }

    // A reset supersedes every pending up. Only keys still held may follow it.
    // Even the entire catalog plus the reset fits in the queue.
    @Synchronized
    fun resync() {
        pending.clear()
        pending.add(Packet("{\"type\":\"release_all\"}\n"))
        pressedCodes.forEach { pending.add(Packet(key(it, true))) }
        position?.let { pending.add(Packet(it, motion = true)) }
        buttons.forEach { pending.add(Packet(buttonLine(it, true))) }
    }

    fun poll(timeoutMs: Long): Packet? = pending.poll(timeoutMs, TimeUnit.MILLISECONDS)
}

internal class VKeySocketClient(private val socketPath: () -> String) : Closeable {
    val outbox = VKeyOutbox()
    private val stopped = CountDownLatch(1)
    private val closed get() = stopped.count == 0L

    init {
        outbox.resync()
        thread(name = "ULFA-VKey", isDaemon = true) { runWorker() }
    }

    @Synchronized
    fun sendKey(code: Int, pressed: Boolean) {
        if (!closed) outbox.sendKey(code, pressed)
    }

    fun releaseAll() = outbox.releaseAll()

    @Synchronized
    override fun close() {
        stopped.countDown()
        releaseAll()
    }

    private fun runWorker() {
        var backoff = 100L
        var nextWarning = 0L
        var nextConnected = 0L
        while (!closed) {
            val start = SystemClock.elapsedRealtime()
            var connected = false
            try {
                LocalSocket().use { socket ->
                    socket.connect(LocalSocketAddress(socketPath(), LocalSocketAddress.Namespace.FILESYSTEM))
                    socket.soTimeout = 1000
                    if (closed) return
                    val poll = arrayOf(StructPollfd().apply {
                        fd = socket.fileDescriptor
                        events = OsConstants.POLLIN.toShort()
                    })
                    connected = true
                    // Flush into the socket without LocalSocketImpl.flush waiting
                    // for the peer to consume the entire kernel send buffer.
                    FileOutputStream(socket.fileDescriptor).use { output ->
                        while (!closed) {
                            val packet = outbox.poll(500)
                            if (packet == null) {
                                // This protocol has no replies. Readability signals EOF.
                                if (Os.poll(poll, 0) != 0) throw IOException("VKey peer closed")
                                continue
                            }
                            output.write(packet.line.toByteArray(Charsets.US_ASCII))
                            output.flush()
                            // Measure from the actual write, not from enqueue time. Only the
                            // socket worker waits. Disconnect releases any held button at the peer.
                            packet.pulseUp?.let { up ->
                                if (stopped.await(45, TimeUnit.MILLISECONDS)) return
                                output.write(up.toByteArray(Charsets.US_ASCII))
                                output.flush()
                            }
                            if (start >= nextConnected) {
                                AppLogger.i(TAG, "connected, state reset")
                                nextConnected = start + 10_000L
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (closed) return
                if (connected) outbox.resync()
                val now = SystemClock.elapsedRealtime()
                if (now - start >= 5000) backoff = 100L
                if (now >= nextWarning) {
                    AppLogger.w(TAG, "reconnecting in ${backoff}ms (${e.message})")
                    nextWarning = now + 10_000L
                }
                if (stopped.await(backoff, TimeUnit.MILLISECONDS)) return
                backoff = (backoff * 2).coerceAtMost(3000L)
            }
        }
    }

    private companion object {
        const val TAG = "ULFA_VKEY"
    }
}
