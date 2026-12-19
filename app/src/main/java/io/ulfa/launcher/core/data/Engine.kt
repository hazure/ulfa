package io.ulfa.launcher.core.data

import io.ulfa.launcher.core.util.RuntimeLog
import io.ulfa.launcher.core.util.AppLogger
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

class Engine(private val root: File) {
    val home = File(root, "ulfalib")
    val log = RuntimeLog(root)
    @Volatile private var process: Process? = null
    @Volatile private var stopped = false

    fun stop() {
        stopped = true
        process?.destroy()
    }

    private fun run(args: List<String>, input: String, accept: (String) -> Unit) {
        check(!stopped) { "已取消" }
        val builder = ProcessBuilder(listOf(File(home, "libulfa.so").path) + args).directory(home)
        builder.environment()["TMPDIR"] = root.path
        val child = builder.start()
        process = child
        val stderr = thread(name = "ULFA-stderr") {
            try {
                log.drain(child.errorStream)
            } catch (e: IOException) {
                if (!stopped && process === child) AppLogger.w("ULFA_LOG", "读取运行日志失败", e)
            }
        }
        var exited = false
        try {
            check(!stopped) { "已取消" }
            child.outputStream.use { it.write(input.toByteArray()) }
            var failure: EngineFailure? = null
            try {
                child.inputStream.bufferedReader().useLines { lines -> lines.forEach(accept) }
            } catch (e: EngineFailure) {
                // Let a terminal error exit normally so the stderr reader reaches EOF.
                failure = e
            }
            val exit = child.waitFor()
            exited = true
            failure?.let { throw it }
            check(exit == 0) { "ULFAlib 退出码 $exit，请检查 ulfa.log" }
        } finally {
            process = null
            if (!exited) {
                child.destroy()
                child.waitFor()
            }
            stderr.join()
        }
    }

    fun verify(): String {
        val layout = File(home, "layout.json")
        require(layout.length() in 1..1048576L) { "缺少有效的 layout.json" }
        val version = JSONObject(layout.readText()).getString("version")
        var result = false
        run(listOf("verify", "--runtimeDir", home.path), "") { line ->
            val event = JSONObject(line)
            require(event.getInt("schemaVersion") == 1 && event.getString("command") == "verify")
            if (!event.getBoolean("success")) throw EngineFailure(event.getJSONObject("error"))
            if (event.getString("event") == "result") result = true
        }
        check(result) { "verify 未返回 result" }
        return version
    }

    fun launch(config: JSONObject, progress: (LaunchPhase) -> Unit, ready: (Display) -> Unit) {
        val gate = LaunchGate(config.getString("sessionId"), config.getInt("displayWidth"), config.getInt("displayHeight"))
        log.rotate()
        run(listOf("launch", "--config", "-"), config.toString()) { line ->
            val phase = gate.phase
            val display = gate.display
            gate.accept(line)
            if (gate.phase != phase) gate.phase?.let(progress)
            if (gate.display != display) gate.display?.let(ready)
        }
        check(gate.result && gate.display != null) { "启动事件不完整，请检查 ulfa.log" }
    }
}
