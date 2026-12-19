package io.ulfa.launcher.feature.games

import androidx.lifecycle.ViewModel
import io.ulfa.launcher.core.coroutines.DispatcherProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.ulfa.launcher.core.model.Game
import io.ulfa.launcher.feature.sessions.LauncherState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal data class GamesState(val query: String, val descending: Boolean, val result: LookupState)

internal class GamesViewModel(
    private val saved: SavedStateHandle,
    private val source: StateFlow<LauncherState>,
    dispatchers: DispatcherProvider
) : ViewModel() {
    private val _state = MutableStateFlow(GamesState(saved["query"] ?: "", saved["descending"] ?: false, LookupState.EmptyLibrary))
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch(dispatchers.main) {
            source.map { it.games }.distinctUntilChanged().collect { games -> refresh(games) }
        }
    }

    private fun refresh(games: List<Game>, query: String = state.value.query, descending: Boolean = state.value.descending) {
        _state.update { it.copy(query = query, descending = descending, result = lookupGames(games, query, descending)) }
    }

    fun search(query: String) {
        saved["query"] = query
        refresh(source.value.games, query = query)
    }

    fun sort() {
        val descending = !state.value.descending
        saved["descending"] = descending
        refresh(source.value.games, descending = descending)
    }
}
