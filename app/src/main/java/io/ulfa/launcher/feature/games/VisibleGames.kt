package io.ulfa.launcher.feature.games

import io.ulfa.launcher.core.model.Game

internal sealed interface LookupState {
    data object EmptyLibrary : LookupState
    data object NoMatch : LookupState
    data class Matches(val games: List<Game>) : LookupState
}

internal fun lookupGames(games: List<Game>, query: String, descending: Boolean): LookupState {
    if (games.isEmpty()) return LookupState.EmptyLibrary
    val matches = visibleGames(games, query, descending)
    return if (matches.isEmpty()) LookupState.NoMatch else LookupState.Matches(matches)
}

internal fun visibleGames(games: List<Game>, query: String, descending: Boolean): List<Game> {
    val term = query.trim()
    val sorted = games.filter { it.entry.title.contains(term, ignoreCase = true) }.sortedBy { it.entry.title.lowercase() }
    return if (descending) sorted.asReversed() else sorted
}
