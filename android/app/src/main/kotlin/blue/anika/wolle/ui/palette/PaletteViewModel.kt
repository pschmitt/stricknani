package blue.anika.wolle.ui.palette

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import blue.anika.wolle.data.media.MediaUrlResolver
import blue.anika.wolle.data.repository.AdminRepository
import blue.anika.wolle.data.repository.CategoryRepository
import blue.anika.wolle.data.repository.ProjectRepository
import blue.anika.wolle.data.repository.YarnRepository
import blue.anika.wolle.data.settings.AppPreferencesRepository
import blue.anika.wolle.data.settings.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

/** The searchable things from Room (offline, like the lists' own search), newest first. */
data class PaletteData(
    val projects: List<PaletteEntry> = emptyList(),
    val yarns: List<PaletteEntry> = emptyList(),
    val categories: List<PaletteEntry> = emptyList(),
    /** Reading the library failed: the sheet says so and offers Try again (like the web). */
    val failed: Boolean = false,
) {
    fun all(): List<PaletteEntry> = projects + yarns + categories
}

/** A library read that fails ends as [PaletteData.failed] instead of an empty, silent list. */
internal fun Flow<PaletteData>.orFailed(): Flow<PaletteData> = catch { failure ->
    if (failure is CancellationException) throw failure
    Timber.w(failure, "palette search failed")
    emit(PaletteData(failed = true))
}

@HiltViewModel
class PaletteViewModel
@Inject
constructor(
    projectRepository: ProjectRepository,
    yarnRepository: YarnRepository,
    categoryRepository: CategoryRepository,
    adminRepository: AdminRepository,
    private val mediaUrlResolver: MediaUrlResolver,
    private val preferences: AppPreferencesRepository,
) : ViewModel() {
    private val attempt = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val data: StateFlow<PaletteData> =
        attempt
            .flatMapLatest {
                combine(
                        projectRepository.observeAll(),
                        yarnRepository.observeAll(),
                        categoryRepository.observeAll(),
                    ) { projects, yarns, categories ->
                        PaletteData(
                            PaletteEntries.projects(projects, mediaUrlResolver::resolve),
                            PaletteEntries.yarns(yarns, mediaUrlResolver::resolve),
                            PaletteEntries.categories(categories),
                        )
                    }
                    .orFailed()
            }
            .flowOn(Dispatchers.Default)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                PaletteData(),
            )

    val isAdmin: StateFlow<Boolean> =
        adminRepository.isAdmin
            .map { it == true }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    val themeMode: StateFlow<ThemeMode> =
        preferences.themeMode.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            ThemeMode.SYSTEM,
        )

    /** Read the library again after a failure. */
    fun retry() {
        attempt.value += 1
    }

    fun setDarkMode(dark: Boolean) {
        viewModelScope.launch {
            preferences.setThemeMode(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
