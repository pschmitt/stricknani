package blue.anika.wolle.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import blue.anika.wolle.data.db.dao.ProjectDao
import blue.anika.wolle.data.db.dao.YarnDao
import blue.anika.wolle.data.media.MediaUrlResolver
import blue.anika.wolle.data.settings.SettingsRepository
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Loads the list photos of recently changed projects and yarns into the image disk cache, so the
 * lists show photos offline even for items never scrolled to. Queued after a sync by
 * [SyncScheduler.prefetchThumbnails]; its constraints keep it off mobile data and a low battery.
 */
@HiltWorker
class ThumbnailPrefetchWorker
@AssistedInject
constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val projectDao: ProjectDao,
    private val yarnDao: YarnDao,
    private val mediaUrlResolver: MediaUrlResolver,
    private val settingsRepository: SettingsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!settingsRepository.isConfigured.value || settingsRepository.sessionExpired.value) {
            return Result.success()
        }
        if (applicationContext.isPowerSaveMode()) return Result.success()
        val loader = SingletonImageLoader.get(applicationContext)
        val urls =
            (projectDao.recentPreviewUrls(MAX_PER_KIND) + yarnDao.recentPreviewUrls(MAX_PER_KIND))
                .mapNotNull(mediaUrlResolver::resolve)
        prefetchMissing(
            urls = urls,
            isCached = { url -> loader.diskCache?.openSnapshot(url)?.use { true } ?: false },
            load = { url ->
                val request =
                    ImageRequest.Builder(applicationContext)
                        .data(url)
                        // Only the file on disk matters: decode small and keep it out of memory.
                        .size(Size(DECODE_SIZE, DECODE_SIZE))
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .build()
                loader.execute(request) is SuccessResult
            },
        )
        return Result.success()
    }

    private companion object {
        const val MAX_PER_KIND = 200
        const val DECODE_SIZE = 32
    }
}

/**
 * Loads each of [urls] that is not cached yet, one after another. Gives up after a few failures in
 * a row: the server is then likely gone, and the next sync queues another pass.
 */
internal suspend fun prefetchMissing(
    urls: List<String>,
    isCached: suspend (String) -> Boolean,
    load: suspend (String) -> Boolean,
) {
    var failuresInARow = 0
    for (url in urls.distinct()) {
        if (isCached(url)) continue
        if (load(url)) failuresInARow = 0 else failuresInARow++
        if (failuresInARow == MAX_FAILURES_IN_A_ROW) return
    }
}

internal const val MAX_FAILURES_IN_A_ROW = 3
