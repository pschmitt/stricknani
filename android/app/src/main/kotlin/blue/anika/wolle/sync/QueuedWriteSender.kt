package blue.anika.wolle.sync

import blue.anika.wolle.data.settings.SettingsRepository
import blue.anika.wolle.ui.common.RefreshTrigger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** Sends queued edits as the first half of a pull-to-refresh. */
@Singleton
class QueuedWriteSender
@Inject
constructor(
    private val engine: WriteReplayEngine,
    private val settingsRepository: SettingsRepository,
) {
    // Not the caller's scope: leaving the screen must not cancel a write between its request and
    // the local bookkeeping.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Sends what is queued when the user asked for the refresh. Never fails the refresh: a refused
     * or unsent write stays in the queue with its own status. A long photo upload continues in the
     * background while the refresh goes on.
     */
    suspend fun sendBeforeRefresh(trigger: RefreshTrigger) {
        if (trigger != RefreshTrigger.UserInitiated) return
        if (!settingsRepository.isConfigured.value || settingsRepository.sessionExpired.value)
            return
        val sending = scope.launch {
            runCatching { engine.replayAll() }
                .onFailure { Timber.w("Sending queued edits before a refresh failed") }
        }
        withTimeoutOrNull(MAX_WAIT_MILLIS) { sending.join() }
    }

    private companion object {
        const val MAX_WAIT_MILLIS = 10_000L
    }
}
