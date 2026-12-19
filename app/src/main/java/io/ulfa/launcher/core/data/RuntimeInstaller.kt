package io.ulfa.launcher.core.data

import android.system.Os
import android.system.OsConstants
import io.ulfa.launcher.core.util.atomicText
import io.ulfa.launcher.core.util.removeTree
import java.io.File

class RuntimeInstaller(private val root: File) : RuntimeRepository {
    private val engine = Engine(root)
    private val home = engine.home
    private val previous = File(root, ".runtime-previous")
    private val journal = File(root, ".runtime-delta")
    private val retired = File(root, ".runtime-retired")

    companion object {
        const val SUMS = "SHA256SUMS.txt"
        val delta = setOf("libulfa.so", "deps/dac_layer/libulfa_dac.so", "deps/dac_layer/libVkLayer_ulfa_dac.so",
            "deps/dac_layer/VkLayer_ulfa_dac.json")

        fun updateSums(dir: File) {
            val file = File(dir, SUMS)
            require(file.length() in 1..(16L shl 20)) { "运行时清单缺失或过大" }
            val pending = delta.toMutableSet()
            val line = Regex("(?m)^([0-9a-f]{64})  ([^\\r\\n]+)(?=\\r?$)")
            val updated = line.replace(file.readText()) { match ->
                val name = match.groupValues[2]
                if (name !in delta) match.value else {
                    require(pending.remove(name)) { "清单条目重复：$name" }
                    LocalArchive.sha256(File(dir, name)) + match.value.substring(64)
                }
            }
            require(pending.isEmpty()) { "清单缺少 $pending，请先导入完整包" }
            atomicText(file, updated)
        }
    }

    // A published backup is also the rollback marker. Keep it until verify succeeds.
    override fun recover() {
        if (retired.exists()) retired.removeTree()
        if (previous.exists()) {
            if (home.exists()) home.removeTree()
            Os.rename(previous.path, home.path)
        }
        if (journal.exists()) {
            for (name in delta + SUMS) {
                val old = File(journal, name)
                if (old.isFile) Os.rename(old.path, File(home, name).path)
            }
            journal.removeTree()
        }
    }

    override fun verify() = engine.verify()

    override fun install(archive: File, work: File): String {
        recover()
        val stage = File(work, "runtime")
        LocalArchive.unpack(archive, stage, true)
        val files = stage.walkTopDown().filter { it.isFile }.map { it.relativeTo(stage).path }.toSet()
        val partial = files == delta
        val unix = "deps/bionic_wine/lib/wine/aarch64-unix/wine"
        val required = delta + setOf(SUMS, "layout.json", unix, "deps/bionic_wine/bin/wineserver", "deps/box64/box64", "deps/dxvk/dxgi.dll")
        if (partial) {
            require(required.all { File(home, it).isFile }) { "四文件增量包要求已有完整运行时和 SHA256SUMS.txt，请先导入完整包" }
        } else {
            require(files.containsAll(required)) { "包结构不完整，请选择完整运行时或四文件增量包" }
        }
        for (name in files) {
            if (name == "libulfa.so" || name == unix || name in setOf("deps/bionic_wine/bin/wineserver", "deps/box64/box64") ||
                name in delta && name.endsWith(".so")) Os.chmod(File(stage, name).path, 493) // 0755
        }
        val hadBase = home.exists()
        val backup = if (partial) journal else previous
        try {
            if (partial) {
                val saved = File(work, "original")
                for (name in delta + SUMS) {
                    val old = File(home, name)
                    val stat = Os.lstat(old.path)
                    require(OsConstants.S_ISREG(stat.st_mode) && old.canonicalPath == old.path)
                    val copy = old.copyTo(File(saved, name))
                    Os.chmod(copy.path, stat.st_mode and 511)
                }
                Os.rename(saved.path, journal.path)
                for (name in delta) Os.rename(File(stage, name).path, File(home, name).path)
                updateSums(home)
            } else {
                if (hadBase) Os.rename(home.path, previous.path)
                Os.rename(stage.path, home.path)
            }
            val version = verify()
            if (backup.exists()) Os.rename(backup.path, retired.path)
            return version
        } catch (e: Exception) {
            if (!hadBase && home.exists()) home.removeTree()
            recover()
            throw e
        } finally {
            if (retired.exists()) retired.removeTree()
        }
    }
}
