package io.ulfa.launcher.core.data

import org.json.JSONObject
import java.io.File

data class LaunchPhase(val phase: String, val coldStart: Boolean, val step: Int, val totalSteps: Int, val detail: String)
data class Display(val sessionId: String, val width: Int, val height: Int, val socket: String, val vkey: String)

internal class EngineFailure(error: JSONObject) :
    IllegalStateException("${error.getString("code")} · ${error.getString("message")}")

class LaunchGate(private val id: String, private val width: Int, private val height: Int) {
    var phase: LaunchPhase? = null
        private set
    var display: Display? = null
        private set
    var result = false
        private set

    fun accept(line: String) {
        val event = JSONObject(line)
        require(event.getInt("schemaVersion") == 1 && event.getString("command") == "launch") { "启动协议不匹配" }
        val data = event.optJSONObject("data")
        if (data?.has("sessionId") == true && data.getString("sessionId") != id) return
        if (!event.getBoolean("success") || event.getString("event") == "error") {
            throw EngineFailure(event.getJSONObject("error"))
        }
        when (event.getString("event")) {
            "result" -> result = true
            "launch_phase" -> {
                if (data?.optString("sessionId") != id) return
                val cold = data.get("coldStart") as Boolean
                val phases = if (cold) listOf("cold_start_prepare", "cold_start_wineboot", "display_ready", "game_running")
                    else listOf("cold_start_prepare", "display_ready", "game_running")
                val index = phase?.step ?: 0
                if (phase?.coldStart?.let { it != cold } == true || data.getInt("step") != index + 1 ||
                    data.getInt("totalSteps") != phases.size || phases.getOrNull(index) != data.getString("phase")) return
                phase = LaunchPhase(phases[index], cold, index + 1, phases.size, data.optString("detail"))
            }
            "display" -> {
                if (data?.optString("sessionId") != id || display != null || phase?.phase != "display_ready") return
                Session.size(width, height)
                require(data.getInt("displayWidth") == width && data.getInt("displayHeight") == height) { "显示尺寸与会话不一致" }
                val socket = Session.path(data.getString("displaySocketPath"))
                val vkey = Session.path(data.getString("vkeySocketPath"))
                require(socket != vkey && File(socket).parent == File(vkey).parent &&
                    listOf(socket, vkey).all { it.toByteArray().size <= 107 }) { "显示或按键套接字路径无效" }
                display = Display(id, width, height, socket, vkey)
            }
        }
    }
}
