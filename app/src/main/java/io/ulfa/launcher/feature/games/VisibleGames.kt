package io.ulfa.launcher.feature.games

import io.ulfa.launcher.core.model.Game

internal fun visibleGames(games: List<Game>, query: String, descending: Boolean): List<Game> {
    val term = query.trim()
    val sorted = games.filter { it.entry.title.contains(term, ignoreCase = true) }.sortedBy { it.entry.title.lowercase() }
    return if (descending) sorted.asReversed() else sorted
}
