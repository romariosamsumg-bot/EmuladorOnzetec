package com.retroplay.feature.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.profile.ProfileRepository
import com.retroplay.domain.profile.ProfileStats
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.feature.media.MediaLibrary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** "Meu perfil": quem está jogando, quanto jogou, os mais jogados, os zerados e a mídia. */
@HiltViewModel
class MyProfileViewModel @Inject constructor(
    profiles: ProfileRepository,
    library: LibraryRepository,
    private val catalog: SystemCatalog,
    private val media: MediaLibrary,
) : ViewModel() {

    val profile: StateFlow<Profile?> = profiles.active.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** null enquanto carrega. */
    val stats: StateFlow<ProfileStats?> = library.observeAll()
        .map { ProfileStats.of(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _media = MutableStateFlow(0 to 0)
    /** Prints e destaques gravados neste aparelho. */
    val mediaCounts: StateFlow<Pair<Int, Int>> = _media.asStateFlow()

    fun refreshMedia() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { runCatching { media.list() }.getOrDefault(emptyList()) }
            _media.value = items.count { !it.isVideo } to items.count { it.isVideo }
        }
    }

    fun system(game: Game): GameSystem? = game.systemId?.let(catalog::byId)
}
