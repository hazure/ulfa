package io.ulfa.launcher.feature.sessions

import io.ulfa.launcher.core.model.DomainError
import io.ulfa.launcher.core.model.Game

internal sealed class ImportTarget(val label: String) {
    data object Runtime : ImportTarget("正在导入并校验运行时")
    data object Game : ImportTarget("正在解压并识别游戏")
}

internal sealed interface ImportState {
    data class RuntimeInstalled(val version: String) : ImportState
    data class GameInstalled(val game: Game) : ImportState
}

internal sealed interface RuntimeState {
    data object Missing : RuntimeState
    data object Checking : RuntimeState
    data class Ready(val version: String) : RuntimeState
    data class Failed(val error: DomainError) : RuntimeState
}

internal sealed interface SessionState {
    val id: String?
    data object Idle : SessionState { override val id: String? = null }
    data class Starting(override val id: String) : SessionState
    data class Running(override val id: String, val screen: GameScreen) : SessionState
    data class Stopping(override val id: String, val screen: GameScreen?) : SessionState
}
