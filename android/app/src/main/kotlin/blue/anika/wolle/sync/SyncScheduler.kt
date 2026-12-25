package blue.anika.wolle.sync

import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import blue.anika.wolle.data.db.dao.PendingMutationDao
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Enqueues [SyncWorker] (pulls server changes in) and [WriteReplayWorker] (pushes queued local
 * edits out, SNA-8) periodically and on-demand (app launch, pull-to-refresh, right after a local
 * write).
 */
@Singleton
class SyncScheduler
@Inject
constructor(
    private val workManager: WorkManager,
    private val pendingMutationDao: PendingMutationDao,
    private val server: ServerLocation,
) {

    /** Current and recent state of one-off work plus any active periodic sync work. */
    val syncWorkInfos: Flow<List<WorkInfo>> =
        combine(
                workManager.getWorkInfosForUniqueWorkFlow(ONE_OFF_REPLAY_WORK_NAME),
                workManager.getWorkInfosForUniqueWorkFlow(ONE_OFF_SYNC_WORK_NAME),
            ) { replay, oneOffSync ->
                replay + oneOffSync.filter { it.state == WorkInfo.State.RUNNING }
            }
            .combine(workManager.getWorkInfosForUniqueWorkFlow(REPLAY_PERIODIC_WORK_NAME)) {
                oneOff,
                periodicReplay ->
                oneOff + periodicReplay.filter { it.state == WorkInfo.State.RUNNING }
            }
            .combine(workManager.getWorkInfosForUniqueWorkFlow(SYNC_PERIODIC_WORK_NAME)) {
                current,
                periodicSync ->
                current + periodicSync.filter { it.state == WorkInfo.State.RUNNING }
            }

    private val constraints: Constraints
        get() = server.serverConstraints()

    fun schedulePeriodic() {
        val syncRequest =
            PeriodicWorkRequestBuilder<SyncWorker>(SYNC_PERIODIC_INTERVAL_HOURS, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(
                    Data.Builder()
                        .putBoolean(SyncWorker.KEY_NOTIFY_ON_CHANGE, true)
                        .putBoolean(SyncWorker.KEY_BACKGROUND, true)
                        .build()
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_MINUTES,
                    TimeUnit.MINUTES,
                )
                .build()
        workManager.enqueueUniquePeriodicWork(
            SYNC_PERIODIC_WORK_NAME,
            // UPDATE is important for installs that already had the periodic request before
            // SNA-14: KEEP would preserve that old request without the notification input flag.
            ExistingPeriodicWorkPolicy.UPDATE,
            syncRequest,
        )

        // More frequent than the pull sync - a queued local edit should flush promptly once
        // connectivity returns, not wait up to SYNC_PERIODIC_INTERVAL_HOURS.
        val replayRequest =
            PeriodicWorkRequestBuilder<WriteReplayWorker>(
                    REPLAY_PERIODIC_INTERVAL_MINUTES,
                    TimeUnit.MINUTES,
                )
                .setConstraints(constraints)
                .setInputData(Data.Builder().putBoolean(SyncWorker.KEY_BACKGROUND, true).build())
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_MINUTES,
                    TimeUnit.MINUTES,
                )
                .build()
        workManager.enqueueUniquePeriodicWork(
            REPLAY_PERIODIC_WORK_NAME,
            // UPDATE so installs that already had this request get the background flag.
            ExistingPeriodicWorkPolicy.UPDATE,
            replayRequest,
        )
    }

    /** Stops all replay and sync work: sign-out, where nothing may run for the old account. */
    fun cancelAll() {
        workManager.cancelUniqueWork(SYNC_PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(REPLAY_PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(ONE_OFF_SYNC_WORK_NAME)
        workManager.cancelUniqueWork(ONE_OFF_REPLAY_WORK_NAME)
        workManager.cancelUniqueWork(THUMBNAIL_WORK_NAME)
    }

    /** When a one-off sync was last asked for in this process ([SystemClock.elapsedRealtime]). */
    @Volatile private var lastSyncRequest: Long? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * The app came back on screen. The process can live for days, so the sync of its start is not
     * enough: ask again when the last one is a while ago.
     */
    fun syncOnReturn() {
        if (isReturnSyncDue(lastSyncRequest, SystemClock.elapsedRealtime())) syncOnStart()
    }

    /**
     * The app was started: pulls, and sends at once what an earlier process left in the queue. A
     * replay that was cut off (the app was closed or killed) otherwise sits out its retry delay.
     */
    fun syncOnStart() {
        syncNow()
        scope.launch {
            // A replay that runs sends everything itself, so it is waited for, never replaced. One
            // that died with its process counts as running until WorkManager has put it back.
            workManager.getWorkInfosForUniqueWorkFlow(ONE_OFF_REPLAY_WORK_NAME).first { work ->
                work.none { it.state == WorkInfo.State.RUNNING }
            }
            if (pendingMutationDao.getAll().isNotEmpty()) {
                enqueueReplayThenSync(ExistingWorkPolicy.REPLACE)
            }
        }
    }

    /** Downloads missing list photos later, on an unmetered network. */
    fun prefetchThumbnails() {
        workManager.enqueueUniqueWork(
            THUMBNAIL_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ThumbnailPrefetchWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .build(),
        )
    }

    /** Queues an immediate one-off sync without making the caller wait for it. */
    fun syncNow() {
        lastSyncRequest = SystemClock.elapsedRealtime()
        val request =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_MINUTES,
                    TimeUnit.MINUTES,
                )
                .build()
        workManager.enqueueUniqueWork(ONE_OFF_SYNC_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    /**
     * Queues an immediate replay-then-sync pass without making the caller wait for it - replay
     * first so a just-made local edit reaches the server before the resulting sync pulls fresh data
     * back down. Called right after every `ProjectRepository`/`YarnRepository` write.
     */
    fun replayThenSyncNow() {
        scope.launch {
            val current =
                workManager.getWorkInfosForUniqueWorkFlow(ONE_OFF_REPLAY_WORK_NAME).first()
            enqueueReplayThenSync(
                replayEnqueuePolicy(current.map { WorkProgress(it.state, it.runAttemptCount) })
            )
        }
    }

    private fun enqueueReplayThenSync(policy: ExistingWorkPolicy) {
        val replayRequest =
            OneTimeWorkRequestBuilder<WriteReplayWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_MINUTES,
                    TimeUnit.MINUTES,
                )
                .build()
        val syncRequest =
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    BACKOFF_DELAY_MINUTES,
                    TimeUnit.MINUTES,
                )
                .build()
        workManager
            .beginUniqueWork(
                ONE_OFF_REPLAY_WORK_NAME,
                policy,
                replayRequest,
            )
            .then(syncRequest)
            .enqueue()
    }

    private companion object {
        const val SYNC_PERIODIC_WORK_NAME = "stricknani_periodic_sync"
        const val REPLAY_PERIODIC_WORK_NAME = "stricknani_periodic_replay"
        const val ONE_OFF_SYNC_WORK_NAME = "stricknani_one_off_sync"
        const val ONE_OFF_REPLAY_WORK_NAME = "stricknani_one_off_replay"
        const val THUMBNAIL_WORK_NAME = "stricknani_thumbnails"
        const val SYNC_PERIODIC_INTERVAL_HOURS = 6L
        const val REPLAY_PERIODIC_INTERVAL_MINUTES = 15L
        const val BACKOFF_DELAY_MINUTES = 15L
    }
}

/** State and number of runs so far of one piece of queued work. */
internal data class WorkProgress(val state: WorkInfo.State, val runAttemptCount: Int)

/**
 * How a new replay joins the [current] ones. A running replay is never replaced: that would cancel
 * it between a request and its local bookkeeping, so the new one waits and then sends what was
 * queued meanwhile. One that failed and sits out its retry delay (15 minutes and up) is replaced,
 * or a new edit would wait behind that delay too.
 */
internal fun replayEnqueuePolicy(current: List<WorkProgress>): ExistingWorkPolicy {
    val running = current.any { it.state == WorkInfo.State.RUNNING }
    val waitsForRetry = current.any {
        it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount > 0
    }
    return if (waitsForRetry && !running) ExistingWorkPolicy.REPLACE
    else ExistingWorkPolicy.APPEND_OR_REPLACE
}

/** Null [lastRequest]: this process has not synced yet. Both times are elapsed realtime. */
internal fun isReturnSyncDue(lastRequest: Long?, now: Long): Boolean =
    lastRequest == null || now - lastRequest >= RETURN_SYNC_AFTER_MILLIS

internal const val RETURN_SYNC_AFTER_MILLIS = 5 * 60 * 1000L
