package io.ulfa.launcher

import io.ulfa.launcher.core.util.*
import io.ulfa.launcher.feature.games.visibleGames
import io.ulfa.launcher.feature.shared.*
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import io.ulfa.launcher.controls.ControlLayoutRepository
import io.ulfa.launcher.core.model.*
import io.ulfa.launcher.feature.sessions.*
import io.ulfa.launcher.core.data.*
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
    for (commit in listOf(false, true)) test("predictive spring commit=$commit at 60 and 120 Hz") {
        for (hz in listOf(60, 120)) {
            var time = 0L
            val frames = mutableListOf<Float>()
            lateinit var motion: BackMotion
            val clock = object : MonotonicFrameClock {
                override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                    time += 1_000_000_000L / hz
                    frames.add(motion.reveal)
                    return onFrame(time)
                }
            }
            var pops = 0
            runBlocking(clock) {
                motion = BackMotion(this, true, false)
                check(motion.begin(Source.System))
                val progress = if (commit) .6f else .5f
                motion.move(Source.System, progress, true, 120f, 20)
                check(motion.reveal == progress)
                motion.settle(Source.System, commit) { pops++ }
                motion.close { pops++ }
                yield()
            }
            check(frames.size > 5 && frames.any { it in .05f.. .45f || it in .65f.. .95f })
            check(motion.reveal == if (commit) 1f else 0f)
            check(pops == if (commit) 1 else 0)
            check(motion.begin(Source.Edge) == !commit)
        }
    }
    test("single gesture owner, edge velocity and release lock") {
        val s = BackSession()
        check(s.begin(Source.Edge) && !s.begin(Source.System))
        s.move(Source.Edge, .35f, false, 55f)
        s.move(Source.System, .99f, true, 478f)
        check(s.direction == 1f && s.touchY == 55f && !Motion.accepts(s.progress, 0f))
        check(Motion.accepts(.36f, 0f) && Motion.accepts(.08f, 2f))
        check(!s.release(Source.System) && s.release(Source.Edge) && !s.begin(Source.Button))
        s.complete(false) { error("cancelled") }
        check(s.begin(Source.System) && !s.begin(Source.Edge))
    }
    test("persist both navigation styles and theme motion preferences") {
        for (push in listOf(true, false)) {
            val o = LauncherOptions(Appearance.Dark, monet = true, predictive = true, edge = true, push = push)
            val saved = LauncherOptions.decode(root.text("style", o.encode()).readText())
            check(saved == o && Motion.parallax(saved.push) == if (push) .30f else .035f)
        }
    }
    test("cold launcher intro once, never on restored or active session") {
        val entry = ColdEntry()
        check(entry.take(true, false, false) && !entry.take(true, false, false))
        for (excluded in listOf(Triple(true,true,false), Triple(false,false,false), Triple(true,false,true))) {
            val skip = ColdEntry()
            check(!skip.take(excluded.first, excluded.second, excluded.third) && !skip.take(true,false,false))
        }
    }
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
    test("launcher preferences persist independent switches, scales and new-game defaults") {
        val file = root.text("options.json")
        for (mode in Appearance.entries) {
            val options = LauncherOptions(mode, monet = true, blur = false, floating = false, glass = false,
                badges = false, predictive = false, edge = true, push = false, scale = 117,
                input = InputMode.Mixed, filter = Scaling.Pixel)
            file.writeText(options.encode())
            check(LauncherOptions.decode(file.readText()) == options)
        }
        check(LauncherOptions.decode(null) == LauncherOptions())
        check(LauncherOptions.decode("{broken") == LauncherOptions())
        check(LauncherOptions.decode("""{"appearance":"invalid","scale":12}""") == LauncherOptions(scale = 75))
        check(LauncherOptions.decode("""{"scale":250,"edge":true}""") == LauncherOptions(scale = 125, edge = true))
    }
    test("game search uses active executable title, ignores case, and preserves library order") {
        val other = game.copy(id = UUID.randomUUID().toString(), selected = 2)
        val entries = listOf(other, game)
        check(visibleGames(entries, "  test32  ", false) == listOf(game))
        check(visibleGames(entries, "TEST", false) == listOf(game, other))
        check(visibleGames(entries, "", true) == entries)
        check(visibleGames(entries, "no-match", true).isEmpty())
        check(entries.first() == other)
    }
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
        Session.size(256, 256); Session.size(3840, 2160)
        for (w in listOf(254, 641, 3842)) reject { Session.size(w, 900) }
        for (h in listOf(254, 901, 2162)) reject { Session.size(1600, h) }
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
            val frame = JSONObject().put("width", w).put("height", h).put("stride", w * 4).put("hasFd", true).put("format", "BGRA8888")
            client.checkFrame(frame, bytes)
            reject { client.checkFrame(frame, bytes - 1) }
            reject { client.checkFrame(frame.put("width", w + 2), bytes) }
            reject { client.checkFrame(frame.put("width", w).put("height", h - 1), bytes) }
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
                val pixels = ByteBuffer.allocateDirect(bytes.toInt())
                client.readFrame(frame, shm.fd).copyPixelsToBuffer(pixels)
                check(pixels.position() == bytes.toInt() && pixels.getInt(w * 4) == 0x12345678)
                check(pixels.getInt(bytes.toInt() - 4) == 0x11223344)
                client.releaseFrame()
            }
            val viewport = DisplayViewportMapper.computeAspectFitViewport(2400, 1080, w, h)
            check(viewport.left == 240.0 && viewport.height == 1080.0)
        }
    }
    test("DAC same session 1280x720 -> 256x384 -> 64x64, Bitmap lifetime and real SHM") {
        DacDisplayClient(Display("s", 1280, 720, "/d", "/k")).use { client ->
            RandomAccessFile(File(root, "dynamic"), "rw").use { shm ->
                val msg = JSONObject().put("hasFd", true).put("format", "RGBA8888")
                fun frame(w: Int, h: Int): android.graphics.Bitmap {
                    shm.setLength(w * h * 4L)
                    msg.put("width", w).put("height", h).put("stride", w * 4)
                    return client.readFrame(msg, shm.fd).also { check(it.width == w && it.height == h) }
                }
                val first = frame(1280, 720)
                val second = frame(256, 384)
                check(first.isRecycled && shm.length() == 393216L && second.byteCount == 393216)
                check(frame(256, 384) === second)
                shm.setLength(393215)
                reject { client.readFrame(msg, shm.fd) }
                check(!second.isRecycled)
                frame(64, 64)
                check(second.isRecycled)
                reject { frame(62, 64) }; reject { frame(64, 62) }
                client.releaseFrame()
            }
        }
    }
    test("double aspect fit, normalized corners and black bars") {
        val area = DisplayViewportMapper.computeAspectFitViewport(2400, 1080, 256, 384)
        check(area == DisplayViewportRect(840.0, 0.0, 1560.0, 1080.0))
        check(area.normalize(1200.0, 540.0) == (0.5 to 0.5))
        check(area.normalize(840.0, 0.0) == (0.0 to 0.0) && area.normalize(1560.0, 1080.0) == (1.0 to 1.0))
        check(area.normalize(839.99, 200.0) == null && area.normalize(1560.01, 200.0) == null)
        val wide = DisplayViewportMapper.computeAspectFitViewport(1001, 2200, 1280, 720)
        check(wide.normalize(512.0, 0.0) == null && wide.normalize(500.5, 1100.0) == (0.5 to 0.5))
    }
    test("per-game settings, legacy config, automatic nearest filter at 256x384") {
        val saved = game.copy(inputMode = InputMode.Mixed, scaling = Scaling.Smooth)
        check(Game.decode(saved.json()) == saved)
        val legacy = saved.json().apply { remove("inputMode"); remove("scaling") }
        check(Game.decode(legacy) == game.copy(inputMode = InputMode.Keys))
        check(Scaling.Auto.sharp(256, 384) && Scaling.Auto.sharp(960, 480) && !Scaling.Auto.sharp(960, 482))
        check(!Scaling.Smooth.sharp(256, 384) && Scaling.Pixel.sharp(1920, 1080))
    }
    test("touch gestures, pointer NDJSON, keyboard coexistence and reset") {
        val q = VKeyOutbox()
        fun next(type: String): JSONObject {
            val line = checkNotNull(q.poll(0)).line
            check(line.endsWith('\n'))
            return JSONObject(line).also { check(it.getString("type") == type) { line } }
        }
        fun button(name: String, state: String) {
            val msg = next("pointer_button")
            check(msg.getString("button") == name && msg.getString("state") == state)
        }
        val mouse = TouchMouse({ DisplayViewportMapper.computeAspectFitViewport(2400, 1080, 256, 384) }, q, 8.0, 2.0)
        val one = Contact(1,1200.0,540.0,true)
        val two = Contact(2,1300.0,540.0,true)
        mouse.update(listOf(one.copy(x=100.0)), 0); check(q.poll(0) == null)
        mouse.update(listOf(one), 10); mouse.press()
        val move = next("pointer_move")
        check(move.getDouble("x") == 0.5 && move.getDouble("y") == 0.5)
        button("left", "down")
        mouse.update(listOf(one.copy(pressed=false)), 120)
        next("pointer_move"); button("left", "up")
        mouse.update(listOf(one), 200); next("pointer_move"); mouse.update(listOf(two), 230)
        mouse.update(listOf(one.copy(pressed=false), two.copy(pressed=false)), 310)
        check(next("pointer_move").getDouble("x") > 0.5)
        val click = checkNotNull(q.poll(0))
        for ((line, state) in listOf(click.line to "down", checkNotNull(click.pulseUp) to "up")) {
            val msg = JSONObject(line)
            check(msg.getString("type") == "pointer_button" && msg.getString("button") == "right" && msg.getString("state") == state)
        }
        mouse.update(listOf(one, two), 410); next("pointer_move")
        mouse.update(listOf(one.copy(y=520.0),two.copy(y=520.0)), 450)
        check(next("pointer_scroll").getDouble("dy") == 10.0)
        mouse.reset(); check(q.poll(0) == null)
        q.sendKey(30, true); check(next("key").getBoolean("pressed"))
        q.button("middle", true); button("middle", "down")
        q.releaseAll(); next("release_all"); check(q.poll(0) == null)
    }
    test("hold survives a live viewport change and cancel releases once") {
        val q = VKeyOutbox()
        var area = DisplayViewportMapper.computeAspectFitViewport(2400, 1080, 1280, 720)
        val mouse = TouchMouse({ area }, q, 8.0, 2.0)
        val p = Contact(1, 1200.0, 540.0, true)
        check(mouse.update(listOf(p), 0))
        mouse.press()
        check(JSONObject(q.poll(0)!!.line).getString("type") == "pointer_move")
        check(JSONObject(q.poll(0)!!.line).getString("state") == "down")
        check(JSONObject(q.poll(0)!!.line).getDouble("x") == 0.5)
        area = DisplayViewportMapper.computeAspectFitViewport(2400, 1080, 256, 384)
        mouse.update(listOf(p.copy(x = 1380.0)), 100)
        check(JSONObject(q.poll(0)!!.line).getDouble("x") == 0.75)
        mouse.reset()
        check(JSONObject(q.poll(0)!!.line).getString("state") == "up" && q.poll(0) == null)
    }
    for (name in listOf("left", "right")) test("touch-only $name click over filesystem Unix socket") {
        val addr = LocalSocketAddress(File(root, "$name.sock").path, LocalSocketAddress.Namespace.FILESYSTEM)
        LocalSocket().use { bound ->
            bound.bind(addr)
            LocalServerSocket(bound.fileDescriptor).use { listener ->
                val gate = java.util.concurrent.CountDownLatch(1)
                VKeySocketClient { check(gate.await(3, java.util.concurrent.TimeUnit.SECONDS)); addr.name }.use { client ->
                    val mouse = TouchMouse({ DisplayViewportRect(0.0, 0.0, 200.0, 200.0) }, client.outbox, 8.0, 1.0)
                    val p = Contact(1, 100.0, 50.0, true)
                    val fingers = if (name == "left") listOf(p) else listOf(p, p.copy(id = 2, x = 150.0))
                    mouse.update(fingers, 10)
                    mouse.update(fingers.map { it.copy(pressed = false) }, 30)
                    check(!mouse.waitingForHold)
                    mouse.reset()
                    gate.countDown()
                    val poll = StructPollfd().apply { fd = bound.fileDescriptor; events = OsConstants.POLLIN.toShort() }
                    check(Os.poll(arrayOf(poll), 3000) == 1)
                    listener.accept().use { peer ->
                        peer.soTimeout = 3000
                        val input = peer.inputStream.bufferedReader()
                        fun read(type: String) = JSONObject(checkNotNull(input.readLine())).also { check(it.getString("type") == type) }
                        read("release_all")
                        val move = read("pointer_move")
                        check(move.getDouble("x") == (if (name == "left") 0.5 else 0.625) && move.getDouble("y") == 0.25)
                        val down = read("pointer_button")
                        val start = System.nanoTime()
                        val up = read("pointer_button")
                        val ms = (System.nanoTime() - start) / 1e6
                        check(down.getString("button") == name && down.getString("state") == "down")
                        check(up.getString("button") == name && up.getString("state") == "up")
                        println("$name socket pulse $ms ms")
                        check(ms in 35.0..180.0)
                    }
                }
            }
        }
    }
    test("drag config persistence, legacy defaults, bounds and steps") {
        val c = TouchDragConfig(1.6f, 60, 330, 1.2f)
        val file = root.text("drag.json", c.encode())
        check(TouchDragConfig.decode(file.readText()) == c)
        check(TouchDragConfig.decode("{}") == TouchDragConfig())
        check(TouchDragConfig.decode(null) == TouchDragConfig())
        check(TouchDragConfig.decode("""{"dragSpeed":-1,"leftHoldMs":999,"rightHoldMs":0,"dragSlopScale":9}""") ==
            TouchDragConfig(.5f, 250, 120, 2f))
        check(TouchDragConfig(3f, 12, 500, 0f).bounded() == TouchDragConfig(2.5f, 40, 450, .5f))
        check(TouchDragConfig(1.63f, 62, 331, 1.19f).bounded() == c)
    }
    test("10000 moves coalesce between button edges without reset") {
        val out = VKeyOutbox()
        out.move(.5, .5)
        out.button("right", true)
        repeat(10000) { out.move(it / 10000.0, .7) }
        out.button("right", false)
        fun next() = JSONObject(checkNotNull(out.poll(0)).line)
        check(next().getDouble("x") == .5)
        check(next().getString("state") == "down")
        check(next().getDouble("x") == .9999)
        check(next().getString("state") == "up" && out.poll(0) == null)
    }
    test("drag socket: deadlines, edge clamp, multipliers, slop, handoff, scroll") {
        dragSocket(root)
    }
    test("session lease: stale stop rejected and wake release exactly once") {
        var locks = 0
        val lease = SessionLease("game", { locks++ }, { locks-- })
        check(locks == 1 && lease.accepts("game") && !lease.accepts("previous"))
        lease.close(); lease.close()
        check(locks == 0 && !lease.accepts("game"))
        check(android.app.Service::class.java.isAssignableFrom(ContainerSessionService::class.java))
    }
    test("DAC background drain, cached redraw, socket recovery and input") {
        val address = LocalSocketAddress(File(root,"dac.sock").path, LocalSocketAddress.Namespace.FILESYSTEM)
        val keyAddress = LocalSocketAddress(File(root,"keys.sock").path, LocalSocketAddress.Namespace.FILESYSTEM)
        val updates = java.util.concurrent.LinkedBlockingQueue<DisplayViewportRect>()
        fun holder(w: Int, h: Int): android.view.SurfaceHolder {
            val canvas = android.graphics.Canvas(android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888))
            val cls = android.view.SurfaceHolder::class.java
            return java.lang.reflect.Proxy.newProxyInstance(cls.classLoader,arrayOf(cls)) { _, method, _ ->
                if (method.name == "lockCanvas") canvas else null
            } as android.view.SurfaceHolder
        }
        fun viewport() = checkNotNull(updates.poll(4,java.util.concurrent.TimeUnit.SECONDS))
        fun descriptors() = File("/proc/self/fd").list()!!.size
        LocalSocket().use { bound -> LocalSocket().use { kb ->
            bound.bind(address); kb.bind(keyAddress)
            LocalServerSocket(bound.fileDescriptor).use { server -> LocalServerSocket(kb.fileDescriptor).use { input ->
                VKeySocketClient { keyAddress.name }.use { keys ->
                    input.accept().use { keyPeer ->
                        keyPeer.soTimeout = 3000
                        val lines = keyPeer.inputStream.bufferedReader()
                        check(lines.readLine().contains("release_all"))
                        DacDisplayClient(Display("s",1280,720,address.name,keyAddress.name)).use { dac ->
                            RandomAccessFile(File(root,"pixels"),"rw").use { shm ->
                                shm.setLength(256*384*4L)
                                fun subscribe(): LocalSocket {
                                    val poll = StructPollfd().apply { fd = bound.fileDescriptor; events = OsConstants.POLLIN.toShort() }
                                    check(Os.poll(arrayOf(poll),4000)==1)
                                    val peer=server.accept()
                                    peer.soTimeout=3000
                                    check(peer.inputStream.bufferedReader().readLine().contains("consumer_subscribe"))
                                    peer.outputStream.write("{\"type\":\"ack\"}\n".toByteArray())
                                    return peer
                                }
                                fun frame(peer: LocalSocket) {
                                    peer.setFileDescriptorsForSend(arrayOf(shm.fd))
                                    peer.outputStream.write("{\"type\":\"shm_frame\",\"hasFd\":true,\"width\":256,\"height\":384,\"stride\":1024,\"format\":\"RGBA8888\"}\n".toByteArray())
                                }
                                val first = holder(256,384)
                                dac.attachSurface(first) { updates.add(it) }
                                dac.start()
                                subscribe().use { peer ->
                                    frame(peer)
                                    check(viewport().width==256.0)
                                    keys.releaseAll(); check(lines.readLine().contains("release_all"))
                                    dac.detachSurface(first)
                                    val before = descriptors()
                                    repeat(150) { frame(peer) }
                                    val until = System.nanoTime()+4_000_000_000L
                                    while (dac.received<151 && System.nanoTime()<until) Thread.yield()
                                    check(dac.received==151L && descriptors()<=before && updates.isEmpty())
                                    dac.attachSurface(holder(1200,600)) { updates.add(it) }
                                    dac.detachSurface(first)
                                    check(viewport().normalize(600.0,300.0)==(0.5 to 0.5))
                                }
                                subscribe().use { peer ->
                                    frame(peer)
                                    val until=System.nanoTime()+3_000_000_000L
                                    while (dac.received<152 && System.nanoTime()<until) Thread.yield()
                                    check(dac.received==152L)
                                    keys.outbox.move(0.5,0.5);keys.outbox.click("left")
                                    check(lines.readLine().contains("pointer_move") && lines.readLine().contains("down") && lines.readLine().contains("up"))
                                }
                            }
                        }
                    }
                }
            } }
        } }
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
    test("new import inherits launcher defaults without rewriting existing games") {
        val base = root.dir("default-library")
        val library = Library(base)
        val zip = File(root, "unity.zip")
        val before = library.install(zip, base.dir("first"))
        val after = library.install(zip, base.dir("second"), InputMode.Mixed, Scaling.Pixel)
        val restored = Library(base).list().associateBy { it.id }
        check(restored[before.id] == before && before.inputMode == InputMode.Touch && before.scaling == Scaling.Auto)
        check(restored[after.id] == after && after.inputMode == InputMode.Mixed && after.scaling == Scaling.Pixel)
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
        val log = io.ulfa.launcher.core.util.RuntimeLog(root)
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
