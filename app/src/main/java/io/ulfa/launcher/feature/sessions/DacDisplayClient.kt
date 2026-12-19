package io.ulfa.launcher.feature.sessions

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.system.Os
import android.view.SurfaceHolder
import androidx.compose.ui.graphics.FilterQuality
import io.ulfa.launcher.core.model.Scaling
import io.ulfa.launcher.core.data.Display
import io.ulfa.launcher.core.data.Session
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FileDescriptor
import java.nio.ByteBuffer
import kotlin.concurrent.thread

internal class DacDisplayClient(private val display: Display, @Volatile var scaling: Scaling = Scaling.Auto) : Closeable {
    private var bitmap: Bitmap? = null
    private var pixels: ByteBuffer? = null
    private var viewport: DisplayViewportRect? = null

    init {
        Session.size(display.width, display.height)
    }

    private fun dimension(msg: JSONObject, key: String, max: Int): Int {
        val value = msg.getLong(key)
        require(value in 64L..max.toLong() && value % 2 == 0L) { "无效的帧尺寸" }
        return value.toInt()
    }

    fun checkFrame(message: JSONObject, length: Long) {
        val width = dimension(message, "width", 3840)
        val height = dimension(message, "height", 2160)
        val stride = message.getLong("stride")
        val offset = if (message.has("offset")) message.getLong("offset") else 0L
        require(message.getBoolean("hasFd") && message.getString("format") in formats &&
            stride in (width * 4L)..(1L shl 30) && offset in 0..minOf(length, Int.MAX_VALUE.toLong()) &&
            (length - offset) / height >= stride) { "SHM 帧布局或长度无效" }
    }

    @Volatile private var closed = false
    @Volatile private var socket: LocalSocket? = null
    private val stop = java.util.concurrent.CountDownLatch(1)
    private val signal = java.util.concurrent.ArrayBlockingQueue<Unit>(1)
    private class Target(val holder: SurfaceHolder, val resized: (DisplayViewportRect) -> Unit)
    private class Frame(val msg: JSONObject, val fd: FileDescriptor) {
        fun close() { runCatching { Os.close(fd) } }
    }
    @Volatile private var target: Target? = null
    private var queued: Frame? = null
    @Volatile internal var received = 0L
        private set

    @Synchronized fun attachSurface(holder: SurfaceHolder, resized: (DisplayViewportRect) -> Unit = {}) {
        if (closed) return
        target = Target(holder, resized)
        signal.offer(Unit)
    }

    @Synchronized fun detachSurface(holder: SurfaceHolder? = null) {
        if (holder != null && target?.holder !== holder) return
        target = null
        queued?.close()
        queued = null
    }

    @Synchronized private fun enqueue(msg: JSONObject, fd: FileDescriptor) {
        if (target != null && !closed) {
            queued?.close()
            queued = Frame(msg, Os.dup(fd))
            signal.offer(Unit)
        }
    }
    private val swap by lazy { ColorMatrixColorFilter(floatArrayOf(
        0f,0f,1f,0f,0f, 0f,1f,0f,0f,0f, 1f,0f,0f,0f,0f, 0f,0f,0f,1f,0f)) }
    private val paint by lazy { Paint(Paint.FILTER_BITMAP_FLAG) }

    fun start() {
        thread(name = "ULFA-render", isDaemon = true) {
            var last: java.lang.ref.WeakReference<Target>? = null
            var format = ""
            try {
                while (!closed) {
                    signal.take()
                    val (view, frame) = synchronized(this) { (target to queued).also { queued = null } }
                    try {
                        if (view == null || view !== target) continue
                        if (frame != null) {
                            readFrame(frame.msg, frame.fd)
                            format = frame.msg.getString("format")
                        }
                        if (view !== last?.get()) {
                            viewport = null
                            last = java.lang.ref.WeakReference(view)
                        }
                        val image = bitmap ?: continue
                        if (target === view) draw(view, image, format)
                    } catch (e: Exception) {
                        android.util.Log.w("ULFA_DAC", "Frame skipped", e)
                    } finally { frame?.close() }
                }
            } finally { releaseFrame() }
        }
        thread(name = "ULFA-DAC", isDaemon = true) {
            var retry = 100L
            while (!closed) {
                val before = received
                try {
                    LocalSocket().use { connection ->
                        socket = connection
                        if (!closed) receive(connection)
                    }
                } catch (e: Exception) {
                    if (!closed) android.util.Log.w("ULFA_DAC", "Resubscribe in ${retry}ms: ${e.message}")
                } finally { socket = null }
                if (received != before) retry = 100L
                if (stop.await(retry, java.util.concurrent.TimeUnit.MILLISECONDS)) break
                retry = (retry * 2).coerceAtMost(3000L)
            }
        }
    }

    private fun receive(socket: LocalSocket) {
            val pending = ArrayDeque<FileDescriptor>()
            try {
                socket.connect(LocalSocketAddress(display.socket, LocalSocketAddress.Namespace.FILESYSTEM))
                val sub = JSONObject().put("type", "consumer_subscribe").put("sessionId", display.sessionId)
                socket.outputStream.write("$sub\n".toByteArray())
                val input = socket.inputStream
                val packet = ByteArray(8192)
                val line = ByteArrayOutputStream()
                var subscribed = false
                while (!closed) {
                    val n = input.read(packet)
                    socket.ancillaryFileDescriptors?.forEach { pending.addLast(it) }
                    if (n < 0) break
                    require(pending.size <= 16)
                    for (i in 0 until n) {
                        if (packet[i] != 10.toByte()) {
                            require(line.size() < 65536)
                            line.write(packet[i].toInt())
                            continue
                        }
                        val msg = JSONObject(line.toString("UTF-8"))
                        line.reset()
                        val fd = if (msg.optBoolean("hasFd")) pending.removeFirst() else null
                        try {
                            if (msg.optString("sessionId", display.sessionId) != display.sessionId) continue
                            when (msg.getString("type")) {
                                "ack" -> subscribed = true
                                "error" -> error(msg.optString("message"))
                                "surface_ready", "surface_resize" -> {
                                    dimension(msg, "width", 3840)
                                    dimension(msg, "height", 2160)
                                }
                                "shm_frame" -> if (subscribed) enqueue(msg, requireNotNull(fd))
                            }
                        } finally {
                            if (fd != null) Os.close(fd)
                            if (fd != null) received++
                        }
                    }
                }
            } finally {
                pending.forEach { runCatching { Os.close(it) } }
            }
    }

    // Only the renderer touches pixels. A socket reconnect keeps the last image.
    internal fun releaseFrame() {
        bitmap?.recycle()
        bitmap = null
        pixels = null
    }

    internal fun readFrame(msg: JSONObject, fd: FileDescriptor): Bitmap {
        checkFrame(msg, Os.fstat(fd).st_size)
        val width = msg.getInt("width")
        val height = msg.getInt("height")
        if (bitmap?.width != width || bitmap?.height != height) {
            releaseFrame()
            pixels = ByteBuffer.allocateDirect(width * height * 4)
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { setHasAlpha(false) }
        }
        val buffer = checkNotNull(pixels)
        readPixels(msg, fd, buffer)
        return checkNotNull(bitmap).also { it.copyPixelsFromBuffer(buffer) }
    }

    private fun readPixels(msg: JSONObject, fd: FileDescriptor, pixels: ByteBuffer) {
        val stride = msg.getLong("stride")
        val step = msg.getInt("width") * 4
        val offset = msg.optLong("offset", 0)
        pixels.clear()
        while (pixels.position() < pixels.capacity()) {
            val pos = pixels.position()
            val row = pos / step
            if (stride != step.toLong()) pixels.limit((row + 1) * step)
            check(Os.pread(fd, pixels, offset + row * stride + pos % step) > 0) { "SHM 帧截断" }
        }
        pixels.rewind()
    }

    private fun draw(view: Target, image: Bitmap, format: String) {
        val holder = view.holder
        val filter = if (scaling.sharp(image.width, image.height)) FilterQuality.None else FilterQuality.Low
        paint.isFilterBitmap = filter == FilterQuality.Low
        paint.colorFilter = if (format == "RGBA8888") null else swap
        val canvas = holder.lockCanvas() ?: return
        val area: DisplayViewportRect
        try {
            area = DisplayViewportMapper.computeAspectFitViewport(canvas.width, canvas.height, image.width, image.height)
            canvas.drawColor(android.graphics.Color.BLACK)
            canvas.drawBitmap(image, null, RectF(area.left.toFloat(), area.top.toFloat(), area.right.toFloat(), area.bottom.toFloat()), paint)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
        if (target === view && viewport != area) {
            viewport = area
            view.resized(area)
        }
    }

    override fun close() {
        closed = true
        stop.countDown()
        detachSurface()
        signal.offer(Unit)
        runCatching { socket?.shutdownInput() }
    }

    private companion object {
        val formats = setOf("BGRA8888", "RGBA8888", "ARGB8888", "XRGB8888")
    }
}
