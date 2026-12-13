package io.ulfa.launcher.display

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import io.ulfa.launcher.controls.EvdevKeyCatalog
import io.ulfa.launcher.logging.AppLogger
import java.io.Closeable
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal class VKeyOutbox {
    private val pending = LinkedBlockingQueue<String>(256)
    private val pressedCodes = linkedSetOf<Int>()

    private fun key(code: Int, down: Boolean) =
        "{\"type\":\"key\",\"code\":$code,\"pressed\":$down}\n"

    @Synchronized
    fun sendKey(code: Int, pressed: Boolean) {
        if (!EvdevKeyCatalog.isValidEvdev(code)) return
        val changed = if (pressed) pressedCodes.add(code) else pressedCodes.remove(code)
        if (changed && !pending.offer(key(code, pressed))) resync()
    }

    @Synchronized
    fun releaseAll() {
        pressedCodes.clear()
        resync()
    }

    // A reset supersedes every pending up. Only keys still held may follow it.
    // Even the entire catalog plus the reset fits in the queue.
    @Synchronized
    fun resync() {
        pending.clear()
        pending.add("{\"type\":\"release_all\"}\n")
        pressedCodes.forEach { pending.add(key(it, true)) }
    }

    fun poll(timeoutMs: Long): String? = pending.poll(timeoutMs, TimeUnit.MILLISECONDS)
}

internal class VKeySocketClient(private val socketPath: () -> String) : Closeable {
    private val outbox = VKeyOutbox()
    private val stopped = CountDownLatch(1)
    private val closed get() = stopped.count == 0L

    init {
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
            try {
                LocalSocket().use { socket ->
                    socket.connect(LocalSocketAddress(socketPath(), LocalSocketAddress.Namespace.FILESYSTEM))
                    socket.soTimeout = 1000
                    if (closed) return
                    val poll = arrayOf(StructPollfd().apply {
                        fd = socket.fileDescriptor
                        events = OsConstants.POLLIN.toShort()
                    })
                    outbox.resync()
                    // Flush into the socket without LocalSocketImpl.flush waiting
                    // for the peer to consume the entire kernel send buffer.
                    FileOutputStream(socket.fileDescriptor).use { output ->
                        while (!closed) {
                            val line = outbox.poll(500)
                            if (line == null) {
                                // This protocol has no replies. Readability signals EOF.
                                if (Os.poll(poll, 0) != 0) throw IOException("VKey peer closed")
                                continue
                            }
                            output.write(line.toByteArray(Charsets.US_ASCII))
                            output.flush()
                            if (start >= nextConnected) {
                                AppLogger.i(TAG, "connected, state reset")
                                nextConnected = start + 10_000L
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (closed) return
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
