package io.ulfa.launcher.feature.home

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import io.ulfa.launcher.core.coroutines.DispatcherProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
internal data class HomeState(val gpu: String = "读取 GPU…")

internal class HomeViewModel(private val dispatchers: DispatcherProvider) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch(dispatchers.main) {
            val gpu = withContext(dispatchers.io) { renderer() }
            _state.update { it.copy(gpu = gpu) }
        }
    }
}
