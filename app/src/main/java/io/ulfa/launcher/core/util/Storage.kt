package io.ulfa.launcher.core.util

import android.system.Os
import android.system.OsConstants
import java.io.File
import java.util.UUID

fun gameId(id: String): String = id.also { require(UUID.fromString(id).toString() == id) }

fun atomicText(file: File, value: String) {
    val parent = requireNotNull(file.parentFile)
    check(parent.isDirectory || parent.mkdirs())
    val temp = File.createTempFile(".write-", ".tmp", parent)
    try {
        temp.outputStream().use { it.write(value.toByteArray()); it.fd.sync() }
        Os.rename(temp.path, file.path)
    } finally {
        temp.delete()
    }
}

// Wine prefixes contain drive mappings. Never descend through a link, even for accounting.
fun File.realDirectory() = OsConstants.S_ISDIR(Os.lstat(path).st_mode)

fun File.bytesUsed(): Long = if (realDirectory()) {
    listFiles().orEmpty().sumOf { it.bytesUsed() }
} else Os.lstat(path).st_size

fun File.removeTree() {
    if (realDirectory()) checkNotNull(listFiles()).forEach { it.removeTree() }
    check(delete()) { "无法删除 $name" }
}
