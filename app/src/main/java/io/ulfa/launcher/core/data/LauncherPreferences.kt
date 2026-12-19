package io.ulfa.launcher.core.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.ulfa.launcher.core.model.LauncherOptions

internal class LauncherPreferences(context: Context) : PreferencesRepository {
    private val store = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    override var value by mutableStateOf(LauncherOptions.decode(store.getString("options", null)))
        private set

    override fun save(options: LauncherOptions) {
        value = options.copy(scale = options.scale.coerceIn(75, 125))
        store.edit().putString("options", value.encode()).apply()
    }
}
