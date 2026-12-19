package io.ulfa.launcher.core.data

import io.ulfa.launcher.core.model.*
import io.ulfa.launcher.core.util.*
import android.system.Os
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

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

class Library(private val root: File) : GameRepository {
    private val games = File(root, "games")
    private fun config(id: String) = File(root, "game_configs/${gameId(id)}.json")
    override fun save(game: Game) {
        Session.json(root, game, "validation", "")
        atomicText(config(game.id), game.json().toString(2))
    }

    override fun list(): List<Game> = games.listFiles().orEmpty().filter { it.realDirectory() && !it.name.startsWith('.') }
        .map { dir ->
            val file = config(dir.name)
            if (file.exists()) Game.decode(JSONObject(file.readText())).also { require(it.id == dir.name) }
            else Game(dir.name, UnityScanner.scan(dir)).also { save(it) }
        }.sortedBy { it.entry.title.lowercase() }

    override fun install(archive: File, work: File, input: InputMode, filter: Scaling): Game {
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

    override fun delete(game: Game) {
        File(games, gameId(game.id)).removeTree()
        listOf(config(game.id), File(root, "vkey_layouts/${game.id}.json")).forEach {
            check(!it.exists() || it.delete()) { "无法删除 ${it.name}" }
        }
    }
}
