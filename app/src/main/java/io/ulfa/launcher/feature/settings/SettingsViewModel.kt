package io.ulfa.launcher.feature.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import io.ulfa.launcher.core.coroutines.DispatcherProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import androidx.lifecycle.viewModelScope
import io.ulfa.launcher.core.data.PreferencesRepository
import io.ulfa.launcher.core.model.LauncherOptions
import kotlinx.coroutines.launch

@Immutable
internal data class SettingsState(val options: LauncherOptions)

// Settings and its theme subpage edit the same persisted options.
internal class SettingsViewModel(
    private val preferences: PreferencesRepository,
    private val dispatchers: DispatcherProvider
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState(preferences.value))
    val state = _state.asStateFlow()

    fun save(options: LauncherOptions) {
        viewModelScope.launch(dispatchers.main) {
            preferences.save(options)
            _state.update { it.copy(options = preferences.value) }
        }
    }
}
