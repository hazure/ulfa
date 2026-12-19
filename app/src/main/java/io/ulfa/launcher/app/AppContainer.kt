package io.ulfa.launcher.app

import android.content.Context
import io.ulfa.launcher.core.coroutines.DispatcherProvider
import io.ulfa.launcher.core.data.LauncherPreferences
import io.ulfa.launcher.core.data.Library
import io.ulfa.launcher.core.data.RuntimeInstaller
import io.ulfa.launcher.feature.sessions.Launcher

// One owner per UI process, including while the Activity is recreated or behind the game.
internal object AppContainer {
    val dispatchers = DispatcherProvider()
    private val applicationScope = dispatchers.mainSupervisorScope()
    private var instance: Launcher? = null

    fun get(context: Context): Launcher {
        instance?.let { return it }
        val app = context.applicationContext
        val root = app.filesDir
        return Launcher(app, Library(root), RuntimeInstaller(root), lazy { LauncherPreferences(app) },
            applicationScope, dispatchers)
            .also { instance = it }
    }
}
