package io.ulfa.launcher.core.data

import io.ulfa.launcher.core.model.Game
import io.ulfa.launcher.core.util.gameId
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Session {
    private val managedPrefixes = listOf("LD_", "DYLD_", "ULFA_DISPLAY_", "ULFA_DAC_", "XDG_", "VK_LAYER_",
        "VK_DRIVER_", "VK_ICD_", "ANDROID_")
    private val managed = setOf("PATH", "HOME", "TMP", "TMPDIR", "TEMP", "SHELL", "WINEPREFIX", "WINELOADER",
        "WINESERVER", "WINEDLLPATH", "WINEDATADIR", "WINEDLLOVERRIDES", "HODLL", "HODLL64", "WINEARCH",
        "WINELOADERNOEXEC", "WINEPRELOADRESERVE", "WAYLAND_DISPLAY", "WAYLAND_SOCKET", "DISPLAY", "VK_ADD_LAYER_PATH",
        "VK_INSTANCE_LAYERS", "FONTCONFIG_FILE", "FONTCONFIG_PATH", "BOX64_PATH", "BOX64_LD_LIBRARY_PATH",
        "BOX64_LD_PRELOAD", "BOX64_RCFILE", "FEX_ROOTFS", "FEX_THUNKHOSTLIBS", "FEX_THUNKGUESTLIBS",
        "ULFA_AUDIO_DRIVER", "GCONV_PATH", "GLIBC_TUNABLES")

    fun environment(raw: String): Map<String, String> = buildMap {
        raw.lineSequence().filter { it.isNotBlank() }.forEach { line ->
            val name = line.substringBefore('=').trim()
            val key = name.uppercase()
            require('=' in line && name.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]*")) && '\u0000' !in line) {
                "环境变量格式应为 KEY=value，每行一项"
            }
            require(key !in managed && managedPrefixes.none { key.startsWith(it) }) { "$name 由 ULFAlib 管理，不能覆盖" }
            val value = line.substringAfter('=')
            require(name != "ULFA_TURNIP_VARIANT" || value.matches(Regex("[A-Za-z0-9_-]+"))) { "Turnip 版本无效" }
            put(name, value)
        }
    }

    fun arguments(raw: String): List<String> = buildList {
        require('\u0000' !in raw)
        var quote: Char? = null
        var started = false
        val word = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            when {
                c == '\\' && i < raw.length && (raw[i] == quote || quote == null && (raw[i] in "\"'" || raw[i].isWhitespace())) -> word.append(raw[i++])
                c == quote -> quote = null
                quote != null -> word.append(c)
                c == '"' || c == '\'' -> quote = c
                c.isWhitespace() -> {
                    if (started) add(word.toString())
                    word.clear()
                    started = false
                    continue
                }
                else -> word.append(c)
            }
            started = true
        }
        require(quote == null) { "额外参数的引号未闭合" }
        if (started) add(word.toString())
    }

    fun size(w: Int, h: Int) {
        require(w in 256..3840 && h in 256..2160 && w % 2 == 0 && h % 2 == 0) {
            "宽 256–3840、高 256–2160，均须为偶数"
        }
    }

    fun path(value: String): String {
        val file = File(value)
        require(file.isAbsolute && value != "/" && file.normalize().path == value && value.trim() == value && '\u0000' !in value) {
            "需要规范化的绝对路径"
        }
        return value
    }

    private fun overrides(game: Game): String {
        val groups = game.dll.split(';').filter { it.isNotBlank() }
        for (group in groups) {
            val mode = group.substringAfter('=').lowercase().replace(" ", "")
            require('=' in group && mode.matches(Regex("(d|n|b|n,b|b,n|native|builtin|native,builtin|builtin,native|disabled)?")) &&
                group.substringBefore('=').split(',').all { it.trim().lowercase().removeSuffix(".dll").matches(Regex("\\*?[a-z0-9_+.-]+")) }) {
                "DLL 覆盖格式错误：$group"
            }
        }
        return (if (game.loader) groups + "winhttp=n,b" else groups).joinToString(";")
    }

    fun json(root: File, game: Game, id: String, global: String): JSONObject {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,96}")))
        val exe = game.entry.exe
        require(exe.endsWith(".exe", true) && '/' !in exe && '\\' !in exe)
        val runtime = path(File(root, "ulfalib").path)
        require(':' !in runtime)
        size(game.width, game.height)
        val args = buildList {
            if (game.api.arg.isNotEmpty()) add(game.api.arg)
            if (game.window) addAll(listOf("-screen-width", game.width.toString(), "-screen-height", game.height.toString(),
                "-screen-fullscreen", "0", "-popupwindow"))
            addAll(arguments(game.args))
        }
        return JSONObject().put("sessionId", id).put("runtimeDir", runtime)
            .put("executablePath", path(File(root, "games/${gameId(game.id)}/$exe").path))
            .put("prefixDir", path(File(root, "prefixes/${game.prefix}").path))
            .put("displayWidth", game.width).put("displayHeight", game.height)
            .put("extraArgs", JSONArray(args)).put("dllOverrides", overrides(game))
            .put("env", JSONObject(environment(global) + environment(game.env)))
    }
}
