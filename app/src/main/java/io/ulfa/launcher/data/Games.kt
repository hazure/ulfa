package io.ulfa.launcher.data

import android.system.Os
import io.ulfa.launcher.runtime.LocalArchive
import io.ulfa.launcher.runtime.Session
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

data class UnityEntry(
    val exe: String, val arch: String, val backend: String,
    val companyName: String, val productName: String, val hasWinhttpLoader: Boolean
) {
    val title get() = productName.ifBlank { exe.substringBeforeLast('.') }
    val savePath get() = if (companyName.isNotBlank() && productName.isNotBlank())
        "AppData/LocalLow/$companyName/$productName" else "未提供 app.info"

    fun json() = JSONObject().put("exe", exe).put("arch", arch).put("backend", backend)
        .put("companyName", companyName).put("productName", productName).put("hasWinhttpLoader", hasWinhttpLoader)
}

object UnityScanner {
    private fun machine(file: File): String = RandomAccessFile(file, "r").use { input ->
        if (input.length() < 64 || input.readUnsignedShort() != 0x4d5a) return "Unknown"
        input.seek(60)
        val pe = Integer.reverseBytes(input.readInt()).toLong()
        if (pe !in 64..input.length() - 6) return "Unknown"
        input.seek(pe)
        if (input.readInt() != 0x50450000) return "Unknown"
        when (input.read() or (input.read() shl 8)) {
            0x8664 -> "x64"
            0x014c -> "x86"
            0xaa64 -> "ARM64"
            else -> "Unknown"
        }
    }

    fun scan(dir: File): List<UnityEntry> {
        val entries = dir.listFiles().orEmpty()
        fun file(name: String) = entries.any { it.name.equals(name, true) && it.isFile }
        fun folder(name: String) = entries.firstOrNull { it.name.equals(name, true) && it.isDirectory }
        if (!file("UnityPlayer.dll")) return emptyList()
        val backend = when {
            file("GameAssembly.dll") -> "IL2CPP"
            folder("MonoBleedingEdge") != null || folder("Mono") != null -> "Mono"
            else -> "Unknown"
        }
        val loader = file("winhttp.dll")
        return entries.sortedBy { it.name }.mapNotNull { exe ->
            if (!exe.isFile || !exe.extension.equals("exe", true) || exe.name.lowercase() in
                setOf("unitycrashhandler64.exe", "unitycrashhandler32.exe")) return@mapNotNull null
            val data = folder(exe.nameWithoutExtension + "_Data") ?: return@mapNotNull null
            val info = File(data, "app.info")
            val lines = if (info.isFile && info.length() <= 65536) info.useLines { it.take(2).toList() } else emptyList()
            UnityEntry(exe.name, machine(exe), backend, lines.getOrNull(0).orEmpty().removePrefix("\uFEFF").trim(),
                lines.getOrNull(1).orEmpty().trim(), loader)
        }
    }
}

enum class Api(val label: String, val arg: String) {
    Auto("自动", ""), D3D11("Direct3D 11", "-force-d3d11"), Vulkan("Vulkan", "-force-vulkan"), GL("OpenGL", "-force-glcore")
}

enum class InputMode(val label: String) {
    Touch("触控直点鼠标"), Keys("虚拟按键"), Mixed("混合模式")
}

enum class Scaling(val label: String) {
    Auto("自动"), Pixel("锐利像素"), Smooth("平滑双线性");

    fun sharp(width: Int, height: Int) = this == Pixel || this == Auto && minOf(width, height) <= 480
}

data class Game(
    val id: String, val entries: List<UnityEntry>, val selected: Int = 0, val api: Api = Api.Auto,
    val width: Int = 1280, val height: Int = 720, val window: Boolean = true, val isolated: Boolean = false,
    val loader: Boolean = false, val args: String = "", val dll: String = "", val env: String = "",
    val inputMode: InputMode = InputMode.Touch, val scaling: Scaling = Scaling.Auto
) {
    val entry get() = entries[selected]
    val prefix get() = if (isolated) id else "shared"

    fun json() = JSONObject().put("gameId", id).put("entries", JSONArray(entries.map { it.json() }))
        .put("selected", selected).put("api", api.name).put("width", width).put("height", height)
        .put("window", window).put("isolated", isolated).put("loader", loader)
        .put("args", args).put("dll", dll).put("env", env)
        .put("inputMode", inputMode.name).put("scaling", scaling.name)

    companion object {
        fun decode(o: JSONObject): Game {
            val list = o.getJSONArray("entries")
            val entries = List(list.length()) { i ->
                with(list.getJSONObject(i)) {
                    UnityEntry(getString("exe"), getString("arch"), getString("backend"), getString("companyName"),
                        getString("productName"), getBoolean("hasWinhttpLoader"))
                }
            }
            val selected = o.getInt("selected")
            require(selected in entries.indices)
            return Game(gameId(o.getString("gameId")), entries, selected, Api.valueOf(o.getString("api")),
                o.getInt("width"), o.getInt("height"), o.getBoolean("window"), o.getBoolean("isolated"),
                o.getBoolean("loader"), o.getString("args"), o.getString("dll"), o.getString("env"),
                InputMode.valueOf(o.optString("inputMode", InputMode.Keys.name)),
                Scaling.valueOf(o.optString("scaling", Scaling.Auto.name)))
        }
    }
}

class Library(private val root: File) {
    private val games = File(root, "games")
    private fun config(id: String) = File(root, "game_configs/${gameId(id)}.json")
    fun save(game: Game) {
        Session.json(root, game, "validation", "")
        atomicText(config(game.id), game.json().toString(2))
    }

    fun list(): List<Game> = games.listFiles().orEmpty().filter { it.realDirectory() && !it.name.startsWith('.') }
        .map { dir ->
            val file = config(dir.name)
            if (file.exists()) Game.decode(JSONObject(file.readText())).also { require(it.id == dir.name) }
            else Game(dir.name, UnityScanner.scan(dir)).also { save(it) }
        }.sortedBy { it.entry.title.lowercase() }

    fun install(archive: File, work: File, input: InputMode = InputMode.Touch, filter: Scaling = Scaling.Auto): Game {
        val stage = File(work, "game")
        LocalArchive.unpack(archive, stage, false)
        val entries = UnityScanner.scan(stage)
        require(entries.isNotEmpty()) { "未找到同级的 .exe、对应 _Data 目录和 UnityPlayer.dll" }
        val game = Game(UUID.randomUUID().toString(), entries, inputMode = input, scaling = filter)
        check(games.isDirectory || games.mkdirs())
        val target = File(games, game.id)
        check(!target.exists())
        Os.rename(stage.path, target.path)
        try {
            save(game)
        } catch (e: Exception) {
            Os.rename(target.path, stage.path)
            throw e
        }
        return game
    }

    fun delete(game: Game) {
        File(games, gameId(game.id)).removeTree()
        listOf(config(game.id), File(root, "vkey_layouts/${game.id}.json")).forEach {
            check(!it.exists() || it.delete()) { "无法删除 ${it.name}" }
        }
    }
}
