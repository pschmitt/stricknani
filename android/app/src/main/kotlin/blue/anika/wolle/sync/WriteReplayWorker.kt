package blue.anika.wolle.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import blue.anika.wolle.data.settings.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Flushes `PendingMutationDao`'s outbox (SNA-8) once connectivity returns - see
 * `ProjectRepository.createProject`/`updateProject`/`deleteProject` (and the yarn equivalents) for
 * where mutations get queued. The replay itself, its ordering, conflict, failure and idempotency
 * rules live in [WriteReplayEngine]; this worker only decides whether a pass may run now.
 */
@HiltWorker
class WriteReplayWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: WriteReplayEngine,
    private val settingsRepository: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Signed out (or never connected): there is no account to send anything to.
        if (!settingsRepository.isConfigured.value) return Result.success()
        // An expired OIDC sign-in would only 401 each write. They stay queued untouched (not
        // failed, not dropped) and replay after the user signs in again.
        if (settingsRepository.sessionExpired.value) return Result.success()
        if (
            shouldSkipBackgroundWork(
                background = inputData.getBoolean(SyncWorker.KEY_BACKGROUND, false),
                powerSaveMode = applicationContext.isPowerSaveMode(),
            )
        ) {
            return Result.success()
        }
        return if (engine.replayAll()) Result.retry() else Result.success()
    }
}
