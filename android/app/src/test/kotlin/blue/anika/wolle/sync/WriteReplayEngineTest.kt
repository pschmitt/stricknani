package blue.anika.wolle.sync

import blue.anika.wolle.data.db.dao.PendingMutationDao
import blue.anika.wolle.data.db.entity.MutationEntityType
import blue.anika.wolle.data.db.entity.MutationOperation
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import blue.anika.wolle.data.errorreporting.SyncFailureClass
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

/** In-memory outbox: the queue semantics of the Room DAO, without Room. */
private class FakePendingMutationDao : PendingMutationDao {
    val rows = MutableStateFlow<List<PendingMutationEntity>>(emptyList())
    private var nextId = 1L

    fun add(
        operation: String = MutationOperation.UPDATE,
        localId: Int = 5,
        entityType: String = MutationEntityType.PROJECT,
        key: String? = null,
    ): PendingMutationEntity {
        val row =
            PendingMutationEntity(
                id = nextId++,
                entityType = entityType,
                operation = operation,
                localId = localId,
                payloadJson = "{}",
                createdAt = 0,
                idempotencyKey = key,
            )
        rows.value += row
        return row
    }

    fun row(id: Long) = rows.value.firstOrNull { it.id == id }

    private fun update(id: Long, change: (PendingMutationEntity) -> PendingMutationEntity) {
        rows.value = rows.value.map { if (it.id == id) change(it) else it }
    }

    override suspend fun getAll() = rows.value.filter { !it.isConflict && !it.isFailed }

    override suspend fun getById(id: Long) = row(id)

    override suspend fun getReplayable(entityType: String, operation: String, localId: Int) =
        getAllReplayable(entityType, operation, localId).firstOrNull()

    override suspend fun getAllReplayable(entityType: String, operation: String, localId: Int) =
        rows.value.filter {
            it.entityType == entityType &&
                it.operation == operation &&
                it.localId == localId &&
                !it.isConflict
        }

    override suspend fun getReplayableLocalIds(entityType: String, localIds: List<Int>) =
        rows.value
            .filter { it.entityType == entityType && !it.isConflict && it.localId in localIds }
            .map { it.localId }
            .distinct()

    override suspend fun countAll() = rows.value.size

    override fun observeCount(): Flow<Int> = rows.map { r -> r.count { !it.isConflict } }

    override fun observeFailed(): Flow<List<PendingMutationEntity>> = rows.map { r ->
        r.filter { it.lastErrorMessage != null }
    }

    override suspend fun insert(mutation: PendingMutationEntity): Long {
        val id = nextId++
        rows.value += mutation.copy(id = id)
        return id
    }

    override suspend fun delete(id: Long) {
        rows.value = rows.value.filter { it.id != id }
    }

    override suspend fun deleteIfUnchanged(id: Long, sentPayloadJson: String?): Int {
        val before = rows.value.size
        rows.value = rows.value.filterNot { it.id == id && it.payloadJson == sentPayloadJson }
        return before - rows.value.size
    }

    override suspend fun setError(id: Long, message: String?) =
        update(id) { it.copy(lastErrorMessage = message) }

    override suspend fun setSent(id: Long, sentJson: String) = Unit

    override suspend fun rebase(id: Long, payloadJson: String, baseJson: String) = error("not used")

    override suspend fun countReplayable(
        entityType: String,
        localId: Int,
        operations: List<String>,
    ): Int = error("not used")

    override suspend fun replacePayload(id: Long, payloadJson: String) =
        update(id) {
            it.copy(
                payloadJson = payloadJson,
                lastErrorMessage = null,
                isFailed = false,
                attemptCount = 0,
            )
        }

    override suspend fun deleteResolvedConflicts(entityType: String, localId: Int) {
        rows.value =
            rows.value.filterNot {
                it.entityType == entityType && it.localId == localId && it.isConflict
            }
    }

    override suspend fun dismissConflict(id: Long) {
        rows.value = rows.value.filterNot { it.id == id && (it.isConflict || it.isFailed) }
    }

    override suspend fun recordAttemptFailure(id: Long, message: String) =
        update(id) { it.copy(lastErrorMessage = message, attemptCount = it.attemptCount + 1) }

    override suspend fun markFailed(id: Long, message: String) =
        update(id) {
            it.copy(lastErrorMessage = message, isFailed = true, attemptCount = it.attemptCount + 1)
        }

    override suspend fun retryFailed() {
        rows.value =
            rows.value.map {
                if (it.isFailed)
                    it.copy(isFailed = false, lastErrorMessage = null, attemptCount = 0)
                else it
            }
    }

    override suspend fun retryFailed(id: Long) =
        update(id) {
            if (it.isFailed) it.copy(isFailed = false, lastErrorMessage = null, attemptCount = 0)
            else it
        }

    override suspend fun deleteForLocalId(entityType: String, localId: Int) {
        rows.value = rows.value.filterNot { it.entityType == entityType && it.localId == localId }
    }

    override suspend fun deleteAll() {
        rows.value = emptyList()
    }

    override suspend fun countUnsynced() = rows.value.count { !it.isConflict }

    override suspend fun markConflict(id: Long, message: String) =
        update(id) { it.copy(lastErrorMessage = message, isConflict = true) }

    override suspend fun reassignLocalId(entityType: String, oldLocalId: Int, newLocalId: Int) {
        rows.value =
            rows.value.map {
                if (it.entityType == entityType && it.localId == oldLocalId)
                    it.copy(localId = newLocalId)
                else it
            }
    }
}

private class RecordingDispatcher(
    private val dao: FakePendingMutationDao,
    var behaviour: suspend (PendingMutationEntity) -> Unit = {},
) : QueuedWriteDispatcher {
    val replayed = mutableListOf<PendingMutationEntity>()
    val adopted = mutableListOf<Long>()
    val discarded = mutableListOf<Long>()

    override suspend fun replay(mutation: PendingMutationEntity) {
        replayed += mutation
        behaviour(mutation)
        if (mutation.operation == MutationOperation.CREATE) {
            // What the repository does once the server answered: the temp id becomes the real one.
            dao.reassignLocalId(mutation.entityType, mutation.localId, REAL_ID)
        }
    }

    override suspend fun adoptServerCopy(mutation: PendingMutationEntity) {
        adopted += mutation.id
    }

    override suspend fun discardPlaceholder(mutation: PendingMutationEntity) {
        discarded += mutation.id
    }

    companion object {
        const val REAL_ID = 4711
    }
}

private class RecordingReporter : ReplayFailureReporter {
    val reports = mutableListOf<Pair<SyncFailureClass, Int>>()

    override suspend fun report(
        mutation: PendingMutationEntity,
        failureClass: SyncFailureClass,
        httpStatus: Int,
        stackTrace: List<StackTraceElement>,
    ) {
        reports += failureClass to httpStatus
    }
}

private fun http(code: Int, body: String = "{}") =
    HttpException(Response.error<Any>(code, body.toResponseBody("application/json".toMediaType())))

class WriteReplayEngineTest {
    private val dao = FakePendingMutationDao()
    private val dispatcher = RecordingDispatcher(dao)
    private val reporter = RecordingReporter()
    private val engine = WriteReplayEngine(dao, dispatcher, reporter)

    @Test
    fun `replays in insertion order and empties the queue`() = runBlocking {
        val first = dao.add(localId = 1)
        val second = dao.add(MutationOperation.DELETE, localId = 2)
        val third = dao.add(localId = 3)

        assertFalse(engine.replayAll())

        assertEquals(listOf(first.id, second.id, third.id), dispatcher.replayed.map { it.id })
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun `a later mutation of a created item replays against the real id`() = runBlocking {
        dao.add(MutationOperation.CREATE, localId = -1, key = "key-1")
        dao.add(MutationOperation.UPDATE, localId = -1)

        assertFalse(engine.replayAll())

        assertEquals(
            listOf(-1, RecordingDispatcher.REAL_ID),
            dispatcher.replayed.map { it.localId },
        )
    }

    @Test
    fun `a retried create reuses its persisted idempotency key`() = runBlocking {
        val create = dao.add(MutationOperation.CREATE, localId = -1, key = "key-1")
        var attempt = 0
        dispatcher.behaviour = { if (attempt++ == 0) throw IOException("connection reset") }

        assertTrue(engine.replayAll())
        assertEquals(1, dao.row(create.id)!!.attemptCount)
        assertEquals("key-1", dao.row(create.id)!!.idempotencyKey)
        assertFalse(engine.replayAll())

        assertEquals(listOf("key-1", "key-1"), dispatcher.replayed.map { it.idempotencyKey })
        assertNull(dao.row(create.id))
    }

    @Test
    fun `a transient failure keeps the order and leaves the rest untouched`() = runBlocking {
        val first = dao.add(localId = 1)
        val second = dao.add(localId = 2)
        dispatcher.behaviour = { throw http(503) }

        assertTrue(engine.replayAll())

        assertEquals(listOf(first.id), dispatcher.replayed.map { it.id })
        assertEquals(1, dao.row(first.id)!!.attemptCount)
        assertFalse(dao.row(first.id)!!.isFailed)
        assertNotNull(dao.row(second.id))
    }

    @Test
    fun `an item the server fails on does not hold up other items`() = runBlocking {
        val broken = dao.add(localId = 1)
        val dependent = dao.add(MutationOperation.DELETE, localId = 1)
        val restore =
            dao.add(
                MutationOperation.TRASH_RESTORE,
                localId = 1,
                entityType = MutationEntityType.TRASH,
            )
        val healthy = dao.add(localId = 2)
        dispatcher.behaviour = { if (it.localId == 1) throw http(500) }

        assertTrue(engine.replayAll())

        assertEquals(listOf(broken.id, healthy.id), dispatcher.replayed.map { it.id })
        assertEquals(1, dao.row(broken.id)!!.attemptCount)
        assertFalse(dao.row(broken.id)!!.isFailed)
        assertNotNull(dao.row(dependent.id))
        assertNotNull(dao.row(restore.id))
        assertNull(dao.row(healthy.id))
    }

    @Test
    fun `a payload replaced while it is sent stays queued and is sent next`() = runBlocking {
        val edit = dao.add(localId = 1)
        var attempt = 0
        dispatcher.behaviour = {
            if (attempt++ == 0) dao.replacePayload(edit.id, """{"name":"newer"}""")
        }

        assertFalse(engine.replayAll())

        assertEquals(
            listOf("{}", """{"name":"newer"}"""),
            dispatcher.replayed.map { it.payloadJson },
        )
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun `a refusal of the older edit does not fail the newer one`() = runBlocking {
        val edit = dao.add(localId = 1)
        var attempt = 0
        dispatcher.behaviour = {
            if (attempt++ == 0) {
                dao.replacePayload(edit.id, """{"name":"valid"}""")
                throw http(422)
            }
        }

        assertFalse(engine.replayAll())

        assertEquals(2, dispatcher.replayed.size)
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun `rate limiting and timeouts are transient`() {
        assertEquals(ReplayFailureDisposition.Transient, classifyReplayFailure(http(429)))
        assertEquals(ReplayFailureDisposition.Transient, classifyReplayFailure(http(408)))
        assertEquals(ReplayFailureDisposition.Transient, classifyReplayFailure(http(401)))
        assertEquals(ReplayFailureDisposition.Transient, classifyReplayFailure(http(502)))
        assertEquals(ReplayFailureDisposition.ServerError, classifyReplayFailure(http(500)))
        assertEquals(ReplayFailureDisposition.Transient, classifyReplayFailure(IOException()))
        assertEquals(ReplayFailureDisposition.Terminal, classifyReplayFailure(http(400)))
        assertEquals(ReplayFailureDisposition.Terminal, classifyReplayFailure(http(422)))
        assertEquals(
            ReplayFailureDisposition.Terminal,
            classifyReplayFailure(IllegalStateException("bad payload")),
        )
    }

    @Test
    fun `a poison row is marked failed and the queue carries on`() = runBlocking {
        val poison = dao.add(localId = 1)
        val healthy = dao.add(localId = 2)
        dispatcher.behaviour = { if (it.localId == 1) throw http(422) }

        assertFalse(engine.replayAll())

        assertTrue(dao.row(poison.id)!!.isFailed)
        assertEquals(1, dao.row(poison.id)!!.attemptCount)
        assertNull(dao.row(healthy.id))
        // Not picked up again until the user retries it.
        dispatcher.replayed.clear()
        assertFalse(engine.replayAll())
        assertTrue(dispatcher.replayed.isEmpty())
        dao.retryFailed(poison.id)
        dispatcher.behaviour = {}
        assertFalse(engine.replayAll())
        assertEquals(listOf(poison.id), dispatcher.replayed.map { it.id })
    }

    @Test
    fun `a decode error is terminal, not retried forever`() = runBlocking {
        val broken = dao.add(localId = 1)
        dispatcher.behaviour = { throw kotlinx.serialization.SerializationException("bad json") }

        assertFalse(engine.replayAll())

        assertTrue(dao.row(broken.id)!!.isFailed)
    }

    @Test
    fun `mutations of a create that failed for good stay queued`() = runBlocking {
        val create = dao.add(MutationOperation.CREATE, localId = -1, key = "k")
        val edit = dao.add(MutationOperation.UPDATE, localId = -1)
        val other = dao.add(MutationOperation.UPDATE, localId = 9)
        dispatcher.behaviour = { if (it.id == create.id) throw http(400) }

        assertFalse(engine.replayAll())

        assertTrue(dao.row(create.id)!!.isFailed)
        assertNotNull(dao.row(edit.id))
        assertEquals(listOf(create.id, other.id), dispatcher.replayed.map { it.id })
        assertNull(dao.row(other.id))
    }

    @Test
    fun `a 403 becomes a conflict, adopts the server copy and does not block the queue`() =
        runBlocking {
            val refused = dao.add(localId = 1)
            val next = dao.add(localId = 2)
            dispatcher.behaviour = { if (it.localId == 1) throw http(403) }

            assertFalse(engine.replayAll())

            assertTrue(dao.row(refused.id)!!.isConflict)
            assertEquals(listOf(refused.id), dispatcher.adopted)
            assertNull(dao.row(next.id))
            assertEquals(SyncFailureClass.FORBIDDEN, reporter.reports.first().first)
            // The message no longer claims the draft is kept in place.
            assertFalse(dao.row(refused.id)!!.lastErrorMessage!!.contains("Your draft is kept"))
        }

    @Test
    fun `a reused idempotency key is a conflict and drops the placeholder`() = runBlocking {
        val create = dao.add(MutationOperation.CREATE, localId = -1, key = "k")
        dispatcher.behaviour = {
            throw http(409, """{"error":{"code":"idempotency_key_reused","message":"x"}}""")
        }

        assertFalse(engine.replayAll())

        assertTrue(dao.row(create.id)!!.isConflict)
        assertEquals(listOf(create.id), dispatcher.discarded)
    }

    @Test
    fun `concurrent passes are serialized and a create is sent once`() = runBlocking {
        dao.add(MutationOperation.CREATE, localId = -1, key = "k")
        val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()
        val release = CompletableDeferred<Unit>()
        dispatcher.behaviour = {
            maxInFlight.set(maxOf(maxInFlight.get(), inFlight.incrementAndGet()))
            release.await()
            delay(20)
            inFlight.decrementAndGet()
        }

        val first = async(Dispatchers.Default) { engine.replayAll() }
        val second = async(Dispatchers.Default) { engine.replayAll() }
        delay(100)
        release.complete(Unit)
        first.await()
        second.await()

        assertEquals(1, maxInFlight.get())
        assertEquals(1, dispatcher.replayed.count { it.operation == MutationOperation.CREATE })
        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun `sign-out clears the queue only when no replay is in flight`() = runBlocking {
        dao.add(localId = 1)
        val release = CompletableDeferred<Unit>()
        dispatcher.behaviour = { release.await() }

        val replay = async(Dispatchers.Default) { engine.replayAll() }
        delay(100)
        val wipe = async(Dispatchers.Default) { engine.whileIdle { dao.deleteAll() } }
        delay(100)
        // The wipe is waiting for the pass; the row is still there.
        assertEquals(1, dao.rows.value.size)
        release.complete(Unit)
        replay.await()
        wipe.await()

        assertTrue(dao.rows.value.isEmpty())
    }

    @Test
    fun `the idempotency-key marker is recognised`() {
        assertTrue(isIdempotencyKeyReused("""{"error":{"code":"idempotency_key_reused"}}"""))
        assertFalse(isIdempotencyKeyReused("""{"error":{"code":"conflict"}}"""))
    }
}
