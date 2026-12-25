package blue.anika.wolle.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.WorkManagerTestInitHelper
import blue.anika.wolle.data.db.AppDatabase
import blue.anika.wolle.data.db.entity.MutationEntityType
import blue.anika.wolle.data.db.entity.MutationOperation
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** [SyncScheduler] on WorkManager's test scheduler, with stand-ins for the two workers. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class SyncSchedulerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: AppDatabase
    private lateinit var workManager: WorkManager
    private lateinit var scheduler: SyncScheduler

    private var local = true
    private val replays = AtomicInteger()
    private val cancelled = AtomicInteger()
    private var replay: suspend () -> ListenableWorker.Result = {
        ListenableWorker.Result.success()
    }

    @Before
    fun setUp() {
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker =
                    object : CoroutineWorker(appContext, workerParameters) {
                        override suspend fun doWork(): Result {
                            if (workerClassName != WriteReplayWorker::class.java.name)
                                return Result.success()
                            replays.incrementAndGet()
                            return try {
                                replay()
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                cancelled.incrementAndGet()
                                throw e
                            }
                        }
                    }
            }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setWorkerFactory(factory).build(),
        )
        workManager = WorkManager.getInstance(context)
        database =
            Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        scheduler =
            SyncScheduler(
                workManager,
                database.pendingMutationDao(),
                object : ServerLocation {
                    override val isLocalMode
                        get() = local
                },
            )
    }

    @After
    fun tearDown() {
        database.close()
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    private suspend fun queueCreate() =
        database
            .pendingMutationDao()
            .insert(
                PendingMutationEntity(
                    entityType = MutationEntityType.PROJECT,
                    operation = MutationOperation.CREATE,
                    localId = -1,
                    payloadJson = """{"name":"Scarf"}""",
                    createdAt = 0,
                )
            )

    private suspend fun work(name: String): List<WorkInfo> =
        workManager.getWorkInfosForUniqueWorkFlow(name).first()

    private suspend fun waitUntil(condition: suspend () -> Boolean) =
        withTimeout(10_000) { while (!condition()) delay(20) }

    @Test
    fun `starting the app sends a change that waits for its retry`() = runBlocking {
        queueCreate()
        replay = { ListenableWorker.Result.retry() }
        scheduler.replayThenSyncNow()
        waitUntil { work(REPLAY).any { it.state == ENQUEUED && it.runAttemptCount == 1 } }
        replay = { ListenableWorker.Result.success() }

        scheduler.syncOnStart()

        waitUntil { replays.get() == 2 }
        waitUntil { work(REPLAY).all { it.state == WorkInfo.State.SUCCEEDED } }
    }

    @Test
    fun `starting the app does not cut off a replay that runs`() = runBlocking {
        queueCreate()
        val answer = CompletableDeferred<Unit>()
        replay = {
            answer.await()
            database.pendingMutationDao().deleteAll()
            ListenableWorker.Result.success()
        }
        scheduler.replayThenSyncNow()
        waitUntil { replays.get() == 1 }

        scheduler.syncOnStart()
        delay(500)
        answer.complete(Unit)

        waitUntil { work(REPLAY).all { it.state == WorkInfo.State.SUCCEEDED } }
        delay(500)
        assertEquals(1, replays.get())
        assertEquals(0, cancelled.get())
    }

    @Test
    fun `starting the app with nothing to send only pulls`() = runBlocking {
        scheduler.syncOnStart()
        delay(500)

        assertEquals(0, replays.get())
        assertTrue(work(REPLAY).isEmpty())
        assertEquals(1, work(PULL).size)
    }

    @Test
    fun `the server on this phone is reached without a network`() = runBlocking {
        queueCreate()
        scheduler.schedulePeriodic()
        scheduler.replayThenSyncNow()

        // The test scheduler has no network: only work without that constraint runs.
        waitUntil { work(REPLAY).size == 2 && work(REPLAY).all { it.state.isFinished } }
        scheduler.syncNow()
        assertEquals(setOf(NetworkType.NOT_REQUIRED), requiredNetworks())
    }

    @Test
    fun `a remote server is only asked with a network`() = runBlocking {
        local = false
        queueCreate()
        scheduler.schedulePeriodic()
        scheduler.replayThenSyncNow()
        waitUntil { work(REPLAY).size == 2 }
        scheduler.syncNow()
        delay(500)

        assertEquals(0, replays.get())
        assertEquals(setOf(NetworkType.CONNECTED), requiredNetworks())
    }

    private suspend fun requiredNetworks() =
        listOf(REPLAY, PULL, "stricknani_periodic_replay", "stricknani_periodic_sync")
            .flatMap { name -> work(name).also { assertTrue(name, it.isNotEmpty()) } }
            .map { it.constraints.requiredNetworkType }
            .toSet()

    private companion object {
        val ENQUEUED = WorkInfo.State.ENQUEUED
        const val REPLAY = "stricknani_one_off_replay"
        const val PULL = "stricknani_one_off_sync"
    }
}
