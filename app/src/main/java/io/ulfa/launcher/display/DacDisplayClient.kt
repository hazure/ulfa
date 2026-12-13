package io.ulfa.launcher.display

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.system.Os
import android.view.SurfaceHolder
import io.ulfa.launcher.runtime.Display
import io.ulfa.launcher.runtime.Session
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FileDescriptor
import java.nio.ByteBuffer
import kotlin.concurrent.thread

class DacDisplayClient(private val display: Display) : Closeable {
    val expectedBytes: Int
    init {
        Session.size(display.width, display.height)
        expectedBytes = display.width * display.height * 4
    }

    fun checkFrame(message: JSONObject, length: Long) {
        val stride = message.getLong("stride")
        val offset = message.optLong("offset", 0)
        require(message.getInt("width") == display.width && message.getInt("height") == display.height &&
            message.getBoolean("hasFd") && message.getString("format") in formats &&
            stride in (display.width * 4L)..(1L shl 30) && offset in 0..minOf(length, Int.MAX_VALUE.toLong()) &&
            (length - offset) / display.height >= stride) { "SHM 帧与会话不匹配" }
    }

    @Volatile private var closed = false
    private val socket = LocalSocket()
    private val swap by lazy { ColorMatrixColorFilter(floatArrayOf(
        0f,0f,1f,0f,0f, 0f,1f,0f,0f,0f, 1f,0f,0f,0f,0f, 0f,0f,0f,1f,0f)) }
    private val paint by lazy { Paint(Paint.FILTER_BITMAP_FLAG) }

    fun start(holder: SurfaceHolder, ended: (String?) -> Unit) {
        thread(name = "ULFA-DAC") {
            val pending = ArrayDeque<FileDescriptor>()
            var bitmap: Bitmap? = null
            var failure: String? = null
            try {
                socket.connect(LocalSocketAddress(display.socket, LocalSocketAddress.Namespace.FILESYSTEM))
                val sub = JSONObject().put("type", "consumer_subscribe").put("sessionId", display.sessionId)
                socket.outputStream.write("$sub\n".toByteArray())
                val input = socket.inputStream
                val packet = ByteArray(8192)
                val line = ByteArrayOutputStream()
                var subscribed = false
                val pixels = ByteBuffer.allocateDirect(expectedBytes)
                val image = Bitmap.createBitmap(display.width, display.height, Bitmap.Config.ARGB_8888)
                bitmap = image
                image.setHasAlpha(false)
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
                                "surface_ready", "surface_resize" -> require(msg.getInt("width") == display.width &&
                                    msg.getInt("height") == display.height) { "显示画布尺寸不一致" }
                                "shm_frame" -> if (subscribed && fd != null) draw(holder, msg, fd, pixels, image)
                            }
                        } finally {
                            if (fd != null) Os.close(fd)
                        }
                    }
                }
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
            } finally {
                pending.forEach { runCatching { Os.close(it) } }
                bitmap?.recycle()
                runCatching { socket.close() }
                if (!closed) ended(failure)
            }
        }
    }

    internal fun readPixels(msg: JSONObject, fd: FileDescriptor, pixels: ByteBuffer) {
        checkFrame(msg, Os.fstat(fd).st_size)
        val stride = msg.getLong("stride")
        val step = display.width * 4
        val offset = msg.optLong("offset", 0)
        pixels.clear()
        while (pixels.position() < expectedBytes) {
            val pos = pixels.position()
            val row = pos / step
            if (stride != step.toLong()) pixels.limit((row + 1) * step)
            check(Os.pread(fd, pixels, offset + row * stride + pos % step) > 0) { "SHM 帧截断" }
        }
        pixels.rewind()
    }

    private fun draw(holder: SurfaceHolder, msg: JSONObject, fd: FileDescriptor, pixels: ByteBuffer, image: Bitmap) {
        readPixels(msg, fd, pixels)
        image.copyPixelsFromBuffer(pixels)
        paint.colorFilter = if (msg.getString("format") == "RGBA8888") null else swap
        val canvas = holder.lockCanvas() ?: return
        try {
            val area = DisplayViewportMapper.computeAspectFitViewport(canvas.width.toFloat(), canvas.height.toFloat(),
                image.width.toFloat(), image.height.toFloat())
            canvas.drawColor(android.graphics.Color.BLACK)
            canvas.drawBitmap(image, null, RectF(area.left, area.top, area.right, area.bottom), paint)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    override fun close() {
        closed = true
        runCatching { socket.shutdownInput() }
        socket.close()
    }

    private companion object {
        val formats = setOf("BGRA8888", "RGBA8888", "ARGB8888", "XRGB8888")
    }
}
