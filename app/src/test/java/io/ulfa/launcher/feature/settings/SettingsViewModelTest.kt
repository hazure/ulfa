package io.ulfa.launcher.feature.settings

import io.ulfa.launcher.core.coroutines.DispatcherProvider
import io.ulfa.launcher.core.data.PreferencesRepository
import io.ulfa.launcher.core.model.LauncherOptions
import io.ulfa.launcher.core.util.gameId
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class SettingsViewModelTest {
    @Test fun publishesPersistedOptionsWithoutMutatingPreviousState() {
        val repo = object : PreferencesRepository {
            override var value = LauncherOptions(scale = 85)
            override fun save(options: LauncherOptions) {
                value = options.copy(scale = options.scale.coerceIn(75, 125))
            }
        }
        val vm = SettingsViewModel(repo, DispatcherProvider(main = Dispatchers.Unconfined))
        val previous = vm.state.value
        vm.save(previous.options.copy(scale = 200, monet = true))
        assertEquals(85, previous.options.scale)
        assertEquals(125, vm.state.value.options.scale)
        assertTrue(vm.state.value.options.monet)
        assertEquals(repo.value, vm.state.value.options)
    }

    @Test fun onlyCanonicalGameIdsAreAccepted() {
        val id = "a0000000-1234-4000-8000-000000000000"
        assertEquals(id, gameId(id))
        for (invalid in listOf("../$id", id.uppercase(), "1-2-3-4-5", "")) {
            assertThrows(IllegalArgumentException::class.java) { gameId(invalid) }
        }
    }
}
