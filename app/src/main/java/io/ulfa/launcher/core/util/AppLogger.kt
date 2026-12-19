package io.ulfa.launcher.core.util

import android.system.Os
import android.util.Log
import java.io.File
import java.io.InputStream

object AppLogger {
    fun i(tag: String, text: String) = Log.i(tag, text)
    fun w(tag: String, text: String, cause: Throwable? = null) = Log.w(tag, text, cause)
}

class RuntimeLog(root: File) {
    private val current = File(root, "ulfa.log")
    private val backup = File(root, "ulfa.1.log")

    fun rotate() {
        if (current.length() > 0L) Os.rename(current.path, backup.path)
    }

    fun drain(stream: InputStream) = stream.use {
        val buffer = ByteArray(16384)
        var writable = true
        while (true) {
            val count = it.read(buffer)
            if (count < 0) break
            if (writable) runCatching {
                if (current.length() + count > 2 * 1024 * 1024) rotate()
                current.appendBytes(buffer.copyOf(count))
            }.onFailure { e ->
                writable = false
                AppLogger.w("ULFA_LOG", "日志写入失败", e)
            }
        }
    }

    fun tail() = listOf(backup, current).filter { it.isFile }.joinToString("\n") {
        "${it.name}\n${it.readText().takeLast(32000)}"
    }.ifEmpty { "暂无日志" }

    fun clear() = listOf(current, backup).forEach { check(!it.exists() || it.delete()) { "无法清除 ${it.name}" } }
}
