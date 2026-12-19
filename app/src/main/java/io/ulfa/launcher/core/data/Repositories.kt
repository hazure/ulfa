package io.ulfa.launcher.core.data

import io.ulfa.launcher.core.model.Game
import io.ulfa.launcher.core.model.InputMode
import io.ulfa.launcher.core.model.LauncherOptions
import io.ulfa.launcher.core.model.Scaling
import java.io.File

interface GameRepository {
    fun list(): List<Game>
    fun save(game: Game)
    fun install(archive: File, work: File, input: InputMode = InputMode.Touch, filter: Scaling = Scaling.Auto): Game
    fun delete(game: Game)
}

interface RuntimeRepository {
    fun recover()
    fun verify(): String
    fun install(archive: File, work: File): String
}

internal interface PreferencesRepository {
    val value: LauncherOptions
    fun save(options: LauncherOptions)
}
