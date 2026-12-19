package io.ulfa.launcher

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.ulfa.launcher.data.Game
import io.ulfa.launcher.data.InputMode
import io.ulfa.launcher.data.Scaling
import io.ulfa.launcher.ui.background.BackgroundPreferences
import org.json.JSONObject

internal enum class Appearance { System, Light, Dark }

internal data class LauncherOptions(
    val appearance: Appearance = Appearance.System, val monet: Boolean = false,
    val blur: Boolean = true, val floating: Boolean = true, val glass: Boolean = true,
    val badges: Boolean = true, val predictive: Boolean = true, val edge: Boolean = false,
    val push: Boolean = true, val scale: Int = 100, val input: InputMode = InputMode.Touch,
    val filter: Scaling = Scaling.Auto
) {
    fun encode() = JSONObject().put("appearance", appearance.name).put("monet", monet)
        .put("blur", blur).put("floating", floating).put("glass", glass).put("badges", badges)
        .put("predictive", predictive).put("edge", edge).put("push", push).put("scale", scale.coerceIn(75, 125))
        .put("input", input.name).put("filter", filter.name).toString()

    companion object {
        fun decode(text: String?): LauncherOptions {
            val obj = runCatching { JSONObject(text ?: "{}") }.getOrNull() ?: return LauncherOptions()
            return LauncherOptions(
                Appearance.entries.firstOrNull { it.name == obj.optString("appearance") } ?: Appearance.System,
                obj.optBoolean("monet"), obj.optBoolean("blur", true), obj.optBoolean("floating", true),
                obj.optBoolean("glass", true), obj.optBoolean("badges", true), obj.optBoolean("predictive", true),
                obj.optBoolean("edge"), obj.optBoolean("push", true), obj.optInt("scale", 100).coerceIn(75, 125),
                InputMode.entries.firstOrNull { it.name == obj.optString("input") } ?: InputMode.Touch,
                Scaling.entries.firstOrNull { it.name == obj.optString("filter") } ?: Scaling.Auto
            )
        }
    }
}

internal class LauncherPreferences(context: Context) {
    val background = BackgroundPreferences(context)
    private val store = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    var value by mutableStateOf(LauncherOptions.decode(store.getString("options", null)))
        private set

    fun save(options: LauncherOptions) {
        value = options.copy(scale = options.scale.coerceIn(75, 125))
        store.edit().putString("options", value.encode()).apply()
    }
}

internal fun visibleGames(games: List<Game>, query: String, descending: Boolean): List<Game> {
    val term = query.trim()
    val sorted = games.filter { it.entry.title.contains(term, ignoreCase = true) }.sortedBy { it.entry.title.lowercase() }
    return if (descending) sorted.asReversed() else sorted
}
