package io.ulfa.launcher.feature.sessions

import io.ulfa.launcher.core.model.Game
import io.ulfa.launcher.core.data.Display
import java.io.Closeable

internal class GameScreen(val game: Game, val display: Display) : Closeable {
    val client = DacDisplayClient(display, game.scaling)
    val keys = VKeySocketClient { display.vkey }
    override fun close() {
        client.close()
        keys.close()
    }
}

internal class SessionLease(val id: String, acquire: () -> Unit, private val release: () -> Unit) : Closeable {
    init { acquire() }
    private var open = true
    fun accepts(value: String?) = open && id == value
    override fun close() {
        if (open) {
            open = false
            release()
        }
    }
}
