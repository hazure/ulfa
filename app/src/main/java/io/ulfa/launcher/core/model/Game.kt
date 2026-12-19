package io.ulfa.launcher.core.model

import io.ulfa.launcher.core.util.gameId
import org.json.JSONArray
import org.json.JSONObject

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
