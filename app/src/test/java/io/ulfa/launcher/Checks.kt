package io.ulfa.launcher

import android.system.Os
import io.ulfa.launcher.controls.ControlLayoutRepository
import io.ulfa.launcher.data.*
import io.ulfa.launcher.display.*
import io.ulfa.launcher.runtime.*
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.UUID

private var count = 0
private fun test(name: String, verify: () -> Unit) {
    verify()
    println("PASS ${++count} $name")
}
private fun reject(block: () -> Unit) = check(runCatching(block).isFailure) { "unexpected acceptance" }
private fun File.dir(name: String) = File(this, name).also { check(it.mkdirs()) }
private fun File.text(name: String, text: String = "") = File(this, name).apply { writeText(text) }

fun main(args: Array<String>) {
    Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
        System.err.println("Uncaught failure in ${thread.name}")
        failure.printStackTrace()
        kotlin.system.exitProcess(1)
    }
    val root = File(args[0])
    val dir = root.dir("pe")
    fun exe(name: String, machine: Int) {
        val bytes = ByteArray(512)
        bytes[0] = 77; bytes[1] = 90; bytes[60] = 96; bytes[96] = 80; bytes[97] = 69
        bytes[100] = machine.toByte(); bytes[101] = (machine shr 8).toByte()
        File(dir, "$name.exe").writeBytes(bytes)
        dir.dir("${name}_Data").text("app.info", "\uFEFFStudio\r\nTitle $name\nignored")
    }
    exe("Test", 0x8664); exe("Test32", 0x14c); exe("TestARM", 0xaa64)
    exe("UnityCrashHandler64", 0x8664); exe("UnityCrashHandler32", 0x14c)
    test("Unity siblings, crash filters, PE Machine, metadata") {
        check(UnityScanner.scan(dir).isEmpty())
        dir.text("UnityPlayer.dll"); dir.dir("MonoBleedingEdge"); dir.text("winhttp.dll"); dir.text("Other.exe")
        val entries = UnityScanner.scan(dir)
        check(entries.map { it.arch } == listOf("x64", "x86", "ARM64"))
        check(entries.all { it.backend == "Mono" && it.hasWinhttpLoader && it.companyName == "Studio" })
        check(entries.first().savePath == "AppData/LocalLow/Studio/Title Test")
        dir.text("GameAssembly.dll")
        check(UnityScanner.scan(dir).all { it.backend == "IL2CPP" })
    }
    val game = Game(UUID.randomUUID().toString(), UnityScanner.scan(dir), 1, Api.Vulkan, 1600, 900,
        isolated = true, loader = true, args = "--title \"two words\" '' 'Z:\\Test'", dll = "test=b", env = "DXVK_HUD=fps")
    test("strict session fields, quoted argv, env precedence, overrides, config round-trip") {
        check(Game.decode(JSONObject(game.json().toString())) == game)
        val o = Session.json(root, game, "s", "WINEDEBUG=-all\nDXVK_HUD=old")
        val keys = setOf("sessionId", "runtimeDir", "executablePath", "prefixDir", "displayWidth", "displayHeight", "extraArgs", "dllOverrides", "env")
        check(o.keys().asSequence().toSet() == keys && keys.none { o.isNull(it) })
        check(o.getString("prefixDir").endsWith("prefixes/${game.id}"))
        check(o.getString("executablePath").endsWith("${game.id}/Test32.exe"))
        check(o.getString("dllOverrides") == "test=b;winhttp=n,b")
        check(o.getJSONObject("env").getString("DXVK_HUD") == "fps" && o.getJSONObject("env").length() == 2)
        val a = o.getJSONArray("extraArgs")
        check(List(a.length()) { a.getString(it) } == listOf("-force-vulkan", "-screen-width", "1600", "-screen-height", "900",
            "-screen-fullscreen", "0", "-popupwindow", "--title", "two words", "", "Z:\\Test"))
        val defaults = Session.json(root, Game(game.id, game.entries, window = false), "s", "")
        check(defaults.getJSONArray("extraArgs").length() == 0 && defaults.getString("prefixDir").endsWith("/shared"))
        reject { Session.arguments("\"unterminated") }
    }
    test("managed environment, DLL and size boundaries") {
        for (key in listOf("LD_LIBRARY_PATH", "LD_PRELOAD", "Path", "WINEPREFIX", "ULFA_DISPLAY_WIDTH", "ulfa_dac_x",
            "VK_LAYER_X", "VK_DRIVER_FILES", "VK_ICD_FILENAMES", "XDG_CACHE_HOME", "WAYLAND_DISPLAY", "BOX64_PATH",
            "ANDROID_DATA", "WINEDLLOVERRIDES", "DYLD_FOO", "GCONV_PATH", "3INVALID")) {
            reject { Session.json(root, game, "s", "$key=x") }
            reject { Session.json(root, game.copy(env = "$key=x"), "s", "") }
        }
        reject { Session.json(root, game.copy(dll = "bad=mode"), "s", "") }
        Session.size(640, 360); Session.size(3840, 2160)
        for (w in listOf(638, 641, 3842)) reject { Session.size(w, 900) }
        for (h in listOf(358, 901, 2162)) reject { Session.size(1600, h) }
    }
    for (cold in listOf(true, false)) test("ordered phase / ready gate cold=$cold") {
        val gate = LaunchGate("s", 1600, 900)
        fun event(type: String, data: String) = """{"schemaVersion":1,"command":"launch","success":true,"event":"$type","data":$data}"""
        val display = event("display", """{"sessionId":"s","displayWidth":1600,"displayHeight":900,"displaySocketPath":"/d","vkeySocketPath":"/k"}""")
        val phases = listOfNotNull("cold_start_prepare", if (cold) "cold_start_wineboot" else null, "display_ready", "game_running")
        phases.forEachIndexed { i, phase ->
            if (phase != "game_running") { gate.accept(display); check(gate.display == null) }
            gate.accept(event("launch_phase", """{"sessionId":"s","phase":"$phase","coldStart":$cold,"step":${i+1},"totalSteps":${phases.size}}"""))
            check(gate.phase?.phase == phase)
            if (phase == "display_ready") {
                gate.accept(display.replace("\"s\"", "\"stale\"")); check(gate.display == null)
                reject { gate.accept(display.replace("1600", "1602")) }
                gate.accept(display); check(gate.display == Display("s", 1600, 900, "/d", "/k"))
            }
        }
        gate.accept(event("result", "{}")); check(gate.result)
        reject { gate.accept("""{"schemaVersion":1,"command":"launch","event":"error","success":false,"error":{"code":"ULFA_ERROR","message":"bad"}}""") }
    }
    for ((w, h) in listOf(1280 to 720, 1600 to 900, 3840 to 2160)) test("DAC $w x $h stride, offset, size, viewport") {
        DacDisplayClient(Display("s", w, h, "/d", "/k")).use { client ->
            val bytes = w * h * 4L
            check(client.expectedBytes.toLong() == bytes)
            val frame = JSONObject().put("width", w).put("height", h).put("stride", w * 4).put("hasFd", true).put("format", "BGRA8888")
            client.checkFrame(frame, bytes)
            reject { client.checkFrame(frame, bytes - 1) }
            reject { client.checkFrame(frame.put("width", w + 2), bytes) }
            reject { client.checkFrame(frame.put("width", w).put("height", h - 2), bytes) }
            frame.put("height", h).put("offset", 32).put("stride", w * 4 + 4)
            client.checkFrame(frame, bytes + 32 + 4 * h)
            reject { client.checkFrame(frame, bytes) }
            RandomAccessFile(File(root, "frame-$w"), "rw").use { shm ->
                val stride = w * 4L + 4
                shm.setLength(32 + h * stride)
                shm.seek(32 + stride - 4)
                shm.writeInt(0x7fffffff) // padding
                shm.writeInt(0x12345678)
                shm.seek(32 + h * stride - 8)
                shm.writeInt(0x11223344)
                val pixels = ByteBuffer.allocateDirect(client.expectedBytes)
                client.readPixels(frame, shm.fd, pixels)
                check(pixels.remaining() == client.expectedBytes && pixels.getInt(w * 4) == 0x12345678)
                check(pixels.getInt(client.expectedBytes - 4) == 0x11223344)
            }
            val viewport = DisplayViewportMapper.computeAspectFitViewport(2400f, 1080f, w.toFloat(), h.toFloat())
            check(viewport.left == 240f && viewport.height == 1080f)
        }
    }
    test("guard excludes UI, foreign UID and caller") {
        fun match(name: String, pid: Int = 7, uid: Int = 2) = RuntimeProcessGuard.matches(pid, uid, 4, 2, "io.ulfa.launcher:game", listOf(name))
        check(match("io.ulfa.launcher") == null && match("wine", 4) == null && match("wineserver", uid = 1) == null)
        check(listOf("io.ulfa.launcher:game", "/app/libulfa.so", "wineserver", "wine64").all { match(it) != null })
    }
    test("isolated VKey layout, default fallback") {
        val repo = ControlLayoutRepository(root, game.id)
        repo.save(repo.load().copy(name = "custom"))
        check(repo.load().name == "custom" && ControlLayoutRepository(root, UUID.randomUUID().toString()).load().name != "custom")
    }
    test("four archive formats, strip wrapper and isolate games") {
        val library = Library(root)
        for (ext in listOf("zip", "tar", "tar.gz", "tgz")) library.install(File(root, "unity.$ext"), root.dir("work-$ext"))
        check(library.list().map { it.id }.toSet().size == 4)
    }
    test("traversal and link rejection") {
        for (name in listOf("soft.tar", "hard.tar", "escape.tar", "soft.zip")) {
            reject { LocalArchive.unpack(File(root, name), File(root, "bad-$name"), false) }
        }
        check(!File(root, "escape").exists())
    }
    test("atomic manifest replacement: 4 modified, 2596 byte-identical") {
        val sample = root.dir("sample")
        val names = RuntimeInstaller.delta + List(2596) { "deps/stub $it" }
        RuntimeInstaller.delta.forEach { name -> File(sample, name).apply { parentFile!!.mkdirs(); writeText(name) } }
        val sums = sample.text(RuntimeInstaller.SUMS, names.joinToString("") { "${"0".repeat(64)}  $it\n" })
        val before = sums.readLines()
        val inode = Os.stat(sums.path).st_ino
        RuntimeInstaller.updateSums(sample)
        val after = sums.readLines()
        check(inode != Os.stat(sums.path).st_ino && after.size == 2600 && before.drop(4) == after.drop(4))
        check(after.take(4) == RuntimeInstaller.delta.map { "${LocalArchive.sha256(File(sample, it))}  $it" })
        val broken = sums.readText().substringAfter('\n')
        sums.writeText(broken); reject { RuntimeInstaller.updateSums(sample) }; check(sums.readText() == broken)
    }
    test("rotate, read and clear both runtime logs") {
        val log = io.ulfa.launcher.logging.RuntimeLog(root)
        log.drain("first run".byteInputStream())
        log.rotate()
        log.drain("second run".byteInputStream())
        check(File(root, "ulfa.1.log").readText() == "first run")
        check(File(root, "ulfa.log").readText() == "second run")
        check(log.tail().contains("second run"))
        log.clear()
        check(!File(root, "ulfa.1.log").exists() && !File(root, "ulfa.log").exists())
    }
    if (args.size == 3) integration(root, File(args[1]), File(args[2]))
    println("ART $count passed")
}

private fun integration(root: File, full: File, delta: File) {
    val installer = RuntimeInstaller(root)
    val home = File(root, "ulfalib")
    val sums = File(home, RuntimeInstaller.SUMS)
    val prefixMarker = root.dir("prefixes").text("keep", "save")
    test("delta without base refused") {
        val error = runCatching { installer.install(delta, root.dir("nobase")) }.exceptionOrNull()
        check(error?.message?.contains("请先导入完整包") == true) { error.toString() }
    }
    test("full import + executable verify") {
        check(installer.install(full, root.dir("full")) == "v0.1.0")
        check(sums.readLines().size == 2600)
    }
    test("real delta replacement + verify, preserve games and prefixes") {
        val old = sums.readText()
        RuntimeInstaller.delta.forEach { File(home, it).writeText("old $it") }
        RuntimeInstaller.updateSums(home)
        check(sums.readLines().zip(old.lines()).count { it.first != it.second } == 4)
        check(installer.install(delta, root.dir("delta")) == "v0.1.0")
        check(sums.readText() == old && Os.stat(File(home, "libulfa.so").path).st_mode and 511 == 493)
        check(prefixMarker.readText() == "save" && Library(root).list().size == 4)
    }
    test("verify failure rolls back delta and original sums") {
        val layout = File(home, "layout.json")
        val original = layout.readBytes()
        val marker = File(home, "deps/dac_layer/VkLayer_ulfa_dac.json")
        val before = marker.readText()
        val old = sums.readText()
        marker.writeText("previous")
        RuntimeInstaller.updateSums(home)
        val saved = sums.readText()
        layout.appendText(" ")
        val failure = runCatching { installer.install(delta, root.dir("rollback")) }.exceptionOrNull()
        check(failure?.message?.contains("layout.json") == true) { failure.toString() }
        check(sums.readText() == saved && marker.readText() == "previous")
        layout.writeBytes(original); marker.writeText(before); sums.writeText(old)
        installer.verify()
    }
    val command = "cmd.exe"
    val game = Game(UUID.randomUUID().toString(), listOf(UnityEntry(command, "ARM64", "Unknown", "", "", false)),
        window = false, args = "/c exit 0")
    File(home, "deps/bionic_wine/lib/wine/aarch64-windows/$command").copyTo(File(root, "games/${game.id}/$command"))
    for (cold in listOf(true, false)) test("real stdin, Wine, NDJSON and socket announcement cold=$cold") {
        val phases = mutableListOf<LaunchPhase>()
        val config = Session.json(root, if (cold) game else game.copy(width = 1600, height = 900), "test-$cold", "")
        val engine = Engine(root)
        try {
            engine.launch(config, { phases.add(it) }) { check(phases.last().phase == "display_ready") }
        } catch (e: Exception) {
            println(engine.log.tail().takeLast(1000))
            throw e
        }
        check(phases.all { it.coldStart == cold } && phases.size == if (cold) 4 else 3)
    }
}
