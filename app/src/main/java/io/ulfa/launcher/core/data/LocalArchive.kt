package io.ulfa.launcher.core.data

import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile

/** Only ordinary files and directories are ever written, into a new private tree. */
internal object LocalArchive {
    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun relative(raw: String): String {
        val name = raw.replace('\\', '/')
        val parts = name.split('/')
        require(name.length <= 4096 && !name.startsWith('/') && ':' !in name && '\u0000' !in name &&
            ".." !in parts && parts.size <= 100) { "压缩包包含非法路径：$raw" }
        return parts.filter { it.isNotEmpty() && it != "." }.joinToString("/")
    }

    private class Output(val root: File) {
        private val seen = HashSet<String>()
        private var remaining = 24L shl 30
        private val buffer = ByteArray(65536)

        fun write(name: String, directory: Boolean, size: Long, input: InputStream, crc: Long? = null, executable: Boolean = false) {
            val path = relative(name)
            require(size in 0..remaining && seen.size < 100000 && seen.add(path)) { "条目重复或超过解包限制：$name" }
            if (directory && path.isEmpty()) return
            val file = File(root, path)
            require(path.isNotEmpty() && file.canonicalPath == root.path + "/" + path) { "条目越界：$name" }
            if (directory) {
                require(size == 0L && (file.mkdirs() || file.isDirectory)) { "目录冲突：$name" }
                return
            }
            file.parentFile?.mkdirs()
            check(file.createNewFile()) { "文件冲突：$name" }
            remaining -= size
            val sum = crc?.let { CRC32() }
            file.outputStream().use { out ->
                var left = size
                while (left > 0) {
                    val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    require(n > 0) { "压缩包不完整：$name" }
                    out.write(buffer, 0, n)
                    sum?.update(buffer, 0, n)
                    left -= n
                }
            }
            if (executable) android.system.Os.chmod(file.path, 493)
            if (sum != null) require(sum.value == crc && input.read() == -1) { "ZIP 校验失败：$name" }
        }
    }

    fun unpack(archive: File, dest: File, runtime: Boolean) {
        check(dest.mkdir()) { "无法创建临时目录" }
        val output = Output(dest.canonicalFile)
        when (archive.extension.lowercase()) {
            "zip" -> unzip(archive, output)
            "tar" -> archive.inputStream().buffered().use { untar(it, output) }
            "tgz", "gz" -> GZIPInputStream(archive.inputStream().buffered()).use { untar(it, output) }
            else -> error("不支持的压缩格式")
        }
        val wrapper = dest.listFiles()?.singleOrNull()
        if (wrapper != null && wrapper.isDirectory && (!runtime || wrapper.name !in setOf("deps", "bin", "lib"))) {
            val temp = File(dest.parentFile, "unwrapped")
            check(wrapper.renameTo(temp) && dest.delete() && temp.renameTo(dest)) { "无法移除外层目录" }
        }
        if (runtime) {
            val sums = File(dest, "SHA256SUMS.txt")
            if (sums.isFile) {
                require(sums.length() in 1..(16L shl 20)) { "运行时摘要大小无效" }
                val pattern = Regex("([0-9a-fA-F]{64}) [ *](.+)")
                val pending = dest.walkTopDown().filter { it.isFile && it != sums }.toMutableSet()
                sums.forEachLine { line ->
                    if (line.isNotBlank()) {
                        val match = pattern.matchEntire(line) ?: error("运行时摘要格式无效")
                        val file = File(dest, relative(match.groupValues[2]))
                        check(pending.remove(file) && sha256(file).equals(match.groupValues[1], true)) {
                            "运行时摘要不匹配：${file.name}"
                        }
                    }
                }
                check(pending.isEmpty()) { "运行时摘要未覆盖全部文件" }
            } else if (File(dest, "libulfa.so").exists() && File(dest, "deps/bionic_wine").exists() &&
                File(dest, "layout.json").exists()) {
                error("完整运行时包缺少 SHA256SUMS.txt")
            }
        }
    }

    private fun ByteArray.le(pos: Int, count: Int): Long = (0 until count).fold(0L) { acc, i ->
        acc or ((this[pos + i].toLong() and 255) shl (8 * i))
    }

    // ZipEntry on Android does not expose Unix mode bits. Inspect the central directory first.
    private fun unzip(archive: File, out: Output) {
        val names = HashSet<String>()
        val executable = HashSet<String>()
        RandomAccessFile(archive, "r").use { file ->
            val tail = ByteArray(minOf(file.length(), 65557L).toInt())
            file.seek(file.length() - tail.size)
            file.readFully(tail)
            val end = (tail.size - 22 downTo 0).firstOrNull {
                tail.le(it, 4) == 0x06054b50L && it + 22 + tail.le(it + 20, 2) == tail.size.toLong()
            } ?: error("ZIP 尾部无效")
            val start = tail.le(end + 16, 4)
            val count = tail.le(end + 10, 2).toInt()
            require(count in 1..65534 && tail.le(end + 4, 4) == 0L &&
                start + tail.le(end + 12, 4) == file.length() - tail.size + end) { "不支持分卷或 ZIP64" }
            file.seek(start)
            val header = ByteArray(46)
            val offsets = HashSet<Long>()
            repeat(count) {
                file.readFully(header)
                val mode = header.le(40, 2).toInt() and 0xf000
                require(header.le(0, 4) == 0x02014b50L && mode in setOf(0, 0x4000, 0x8000) &&
                    header.le(38, 2).toInt() and 0x400 == 0 && offsets.add(header.le(42, 4))) { "ZIP 含链接或特殊条目" }
                val name = ByteArray(header.le(28, 2).toInt()).also { file.readFully(it) }.toString(Charsets.UTF_8)
                relative(name)
                if (header.le(40, 2).toInt() and 73 != 0) executable.add(name)
                require(names.add(name)) { "ZIP 文件名重复" }
                val extra = ByteArray(header.le(30, 2).toInt()).also { file.readFully(it) }
                var i = 0
                while (i < extra.size) {
                    require(i + 4 <= extra.size && extra.le(i, 2).toInt() !in setOf(0x756e, 0x000d)) { "不支持 ZIP Unix 链接扩展" }
                    i += 4 + extra.le(i + 2, 2).toInt()
                }
                require(i == extra.size)
                file.seek(file.filePointer + header.le(32, 2))
            }
            require(file.filePointer == file.length() - tail.size + end)
        }
        ZipFile(archive).use { zip ->
            for (entry in zip.entries()) {
                require(names.remove(entry.name)) { "ZIP 目录不一致" }
                zip.getInputStream(entry).use { out.write(entry.name, entry.isDirectory, entry.size, it, entry.crc, entry.name in executable) }
            }
            require(names.isEmpty()) { "ZIP 目录缺失" }
        }
    }

    private fun untar(input: InputStream, out: Output) {
        val block = ByteArray(512)
        fun readBlock(n: Int = 512) {
            var pos = 0
            while (pos < n) {
                val got = input.read(block, pos, n - pos)
                require(got > 0) { "TAR 不完整" }
                pos += got
            }
        }
        fun text(at: Int, size: Int) = String(block, at, size, Charsets.UTF_8).substringBefore('\u0000')
        var longName: String? = null
        var metadata = false
        while (true) {
            readBlock()
            if (block.all { it == 0.toByte() }) {
                require(!metadata) { "TAR 缺少文件条目" }
                readBlock()
                require(block.all { it == 0.toByte() }) { "TAR 尾部无效" }
                while (true) {
                    val n = input.read(block)
                    if (n < 0) return
                    require((0 until n).all { block[it] == 0.toByte() }) { "TAR 尾部存在额外条目" }
                }
            }
            val sum = block.indices.sumOf { if (it in 148..155) 32 else block[it].toInt() and 255 }
            require(text(148, 8).trim().toIntOrNull(8) == sum) { "TAR 头校验失败" }
            val type = block[156].toInt().toChar()
            require(type in "\u000005xL" && text(157, 100).isEmpty()) { "TAR 含链接或不支持的特殊条目" }
            val size = text(124, 12).trim().toLong(8)
            val prefix = if (text(257, 6) == "ustar") text(345, 155) else ""
            val name = text(0, 100)
            relative(name)
            val path = if (prefix.isEmpty()) name else "$prefix/$name"
            relative(path)
            if (type == 'x' || type == 'L') {
                require(!metadata && size in 1..65536) { "TAR 扩展头无效" }
                val data = ByteArray(size.toInt())
                java.io.DataInputStream(input).readFully(data)
                metadata = true
                if (type == 'L') {
                    longName = relative(data.toString(Charsets.UTF_8).trimEnd('\u0000'))
                } else {
                    var at = 0
                    while (at < data.size) {
                        val space = (at until data.size).first { data[it].toInt() == 32 }
                        val length = String(data, at, space - at, Charsets.US_ASCII).toInt()
                        require(length in (space - at + 4)..(data.size - at) && data[at + length - 1].toInt() == 10)
                        val record = String(data, space + 1, at + length - space - 2, Charsets.UTF_8)
                        when (record.substringBefore('=')) {
                            "path" -> longName = relative(record.substringAfter('='))
                            "mtime", "atime", "ctime", "uid", "gid", "uname", "gname" -> Unit
                            else -> error("TAR 包含不支持的扩展属性")
                        }
                        at += length
                    }
                }
            } else {
                out.write(longName ?: path, type == '5', size, input, executable = text(100, 8).trim().toInt(8) and 73 != 0)
                metadata = false
                longName = null
            }
            readBlock(((512 - size % 512) % 512).toInt())
        }
    }
}
