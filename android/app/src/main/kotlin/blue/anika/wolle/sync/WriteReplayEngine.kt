package blue.anika.wolle.sync

import blue.anika.wolle.data.db.dao.PendingMutationDao
import blue.anika.wolle.data.db.entity.MutationOperation
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import blue.anika.wolle.data.errorreporting.SyncFailureClass
import blue.anika.wolle.data.errorreporting.SyncFailureClassifier
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

/**
 * Sends one queued write (and reconciles the cache around it); implemented over the repositories.
 */
interface QueuedWriteDispatcher {
    suspend fun replay(mutation: PendingMutationEntity)

    suspend fun adoptServerCopy(mutation: PendingMutationEntity)

    suspend fun discardPlaceholder(mutation: PendingMutationEntity)
}

/** Reports a handled (not crashing) replay failure, with PII-free fields only. */
fun interface ReplayFailureReporter {
    suspend fun report(
        mutation: PendingMutationEntity,
        failureClass: SyncFailureClass,
        httpStatus: Int,
        stackTrace: List<StackTraceElement>,
    )
}

/** What a failed replay means for the queue. */
internal enum class ReplayFailureDisposition {
    /** Nothing gets through right now (offline, rate limited, signed out): try all later. */
    Transient,

    /** The server failed on this request: try it later, but it says little about other items. */
    ServerError,

    /** The request itself can never succeed: skip the row, keep going, let the user decide. */
    Terminal,
}

/**
 * 4xx answers other than 408/429 (and 401, which a new sign-in fixes) and every non-network
 * exception (a payload that does not decode, an unknown operation) are terminal; they would fail
 * the same way on every retry and must not block the rows behind them. 502 to 504 come from a proxy
 * in front of a server that is down, so they stop the pass like a missing connection.
 */
internal fun classifyReplayFailure(failure: Throwable): ReplayFailureDisposition =
    when (failure) {
        is HttpException ->
            when (failure.code()) {
                401,
                408,
                429,
                in 502..504 -> ReplayFailureDisposition.Transient
                in 400..499 -> ReplayFailureDisposition.Terminal
                else -> ReplayFailureDisposition.ServerError
            }
        is IOException -> ReplayFailureDisposition.Transient
        else -> ReplayFailureDisposition.Terminal
    }

/** The server's answer to a create whose idempotency key belongs to a since-deleted resource. */
internal fun isIdempotencyKeyReused(errorBody: String): Boolean =
    errorBody.contains("idempotency_key_reused")

/**
 * The queue replay itself. A process-wide singleton: the periodic and the one-off replay worker may
 * run at the same time, and two passes reading the same rows would send a CREATE twice, so every
 * pass holds [lock]. A CREATE additionally carries its persisted `Idempotency-Key`, so a resend
 * after a cancelled or lost response is answered with the resource the first attempt made.
 */
@Singleton
class WriteReplayEngine
@Inject
constructor(
    private val pendingMutationDao: PendingMutationDao,
    private val dispatcher: QueuedWriteDispatcher,
    private val reporter: ReplayFailureReporter,
) {
    private val lock = Mutex()

    /**
     * Runs [block] while no replay pass is in flight and none can start: sign-out clears the queue
     * and the cache here, so a pass can never send a write of the old account half-way through.
     */
    suspend fun <T> whileIdle(block: suspend () -> T): T = lock.withLock { block() }

    /** Replays the queue once, in insertion order; true when a later pass should retry. */
    suspend fun replayAll(): Boolean = lock.withLock {
        var retryLater = false
        // Creates that failed for good: later mutations against their temp id stay queued.
        val blockedTempIds = mutableSetOf<Pair<String, Int>>()
        // Items the server failed on in this pass: their later mutations may depend on the failed
        // one, so they wait. Keyed by id alone because a queued restore from the trash carries its
        // own entity type but must stay behind the delete of the same item.
        val waitingIds = mutableSetOf<Int>()
        // Re-read each row after the previous mutation. A CREATE can reassign the local temp id
        // on all later mutations, so replaying the initial snapshot would target the old id.
        for (queuedMutation in pendingMutationDao.getAll()) {
            var mutation = pendingMutationDao.getById(queuedMutation.id)
            while (mutation != null && !mutation.isConflict && !mutation.isFailed) {
                if (mutation.localId in waitingIds) break
                val key = mutation.entityType to mutation.localId
                if (mutation.localId < 0 && key in blockedTempIds) break
                when (send(mutation)) {
                    Outcome.Sent -> break
                    // The user changed it again while it was being sent.
                    Outcome.Superseded -> mutation = pendingMutationDao.getById(mutation.id)
                    Outcome.Resolved,
                    Outcome.Skipped -> {
                        if (mutation.isUnsyncedCreate()) blockedTempIds += key
                        break
                    }
                    Outcome.RetryItemLater -> {
                        retryLater = true
                        waitingIds += mutation.localId
                        break
                    }
                    // Nothing behind this row would get through either.
                    Outcome.RetryQueueLater -> return@withLock true
                }
            }
        }
        retryLater
    }

    private suspend fun send(mutation: PendingMutationEntity): Outcome =
        try {
            dispatcher.replay(mutation)
            val removed = pendingMutationDao.deleteIfUnchanged(mutation.id, mutation.payloadJson)
            if (removed == 0 && pendingMutationDao.getById(mutation.id) != null) Outcome.Superseded
            else Outcome.Sent
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (conflict: ConflictException) {
            pendingMutationDao.markConflict(mutation.id, conflict.message!!)
            reporter.report(
                mutation,
                SyncFailureClass.CONFLICT,
                conflict.httpStatus,
                conflict.stackTrace.toList(),
            )
            // Not retried: resolved, not pending.
            Outcome.Resolved
        } catch (failure: Exception) {
            handleFailure(mutation, failure)
        }

    private fun PendingMutationEntity.isUnsyncedCreate() =
        operation == MutationOperation.CREATE && localId < 0

    private enum class Outcome {
        Sent,
        Superseded,
        Resolved,
        Skipped,
        RetryItemLater,
        RetryQueueLater,
    }

    private suspend fun handleFailure(
        mutation: PendingMutationEntity,
        failure: Exception,
    ): Outcome {
        val http = failure as? HttpException
        if (http?.code() == 403) {
            // A queued edit of somebody else's item, replayed after the role was lowered or
            // withdrawn: resolved as a visible conflict like any other rejected write, so it
            // neither blocks the queue nor is retried. The draft stays in the conflict row; the
            // cache adopts the server's copy (or drops the row when access ended entirely).
            pendingMutationDao.markConflict(mutation.id, NOT_ALLOWED_MESSAGE)
            reporter.report(mutation, SyncFailureClass.FORBIDDEN, 403, failure.stackTrace.toList())
            dispatcher.adoptServerCopy(mutation)
            return Outcome.Resolved
        }
        if (http?.code() == 409 && isIdempotencyKeyReused(http.errorBodyText())) {
            // The create already happened and its result was deleted since: never create it again.
            pendingMutationDao.markConflict(mutation.id, IDEMPOTENCY_KEY_REUSED_MESSAGE)
            reporter.report(mutation, SyncFailureClass.CONFLICT, 409, failure.stackTrace.toList())
            dispatcher.discardPlaceholder(mutation)
            return Outcome.Resolved
        }
        if (http != null && isQuotaExceeded(http.errorBodyText())) {
            // 422 on a create, 413 on an upload: retrying cannot help until space is freed.
            pendingMutationDao.markFailed(mutation.id, QUOTA_EXCEEDED_MESSAGE)
            reporter.report(
                mutation,
                SyncFailureClassifier.classify(failure),
                http.code(),
                failure.stackTrace.toList(),
            )
            return Outcome.Skipped
        }
        reporter.report(
            mutation,
            SyncFailureClassifier.classify(failure),
            http?.code() ?: 0,
            failure.stackTrace.toList(),
        )
        val message = failure.message ?: "Sync failed"
        return when (classifyReplayFailure(failure)) {
            ReplayFailureDisposition.Transient -> {
                pendingMutationDao.recordAttemptFailure(mutation.id, message)
                Outcome.RetryQueueLater
            }
            ReplayFailureDisposition.ServerError -> {
                pendingMutationDao.recordAttemptFailure(mutation.id, message)
                Outcome.RetryItemLater
            }
            ReplayFailureDisposition.Terminal -> {
                // The refusal was about the older edit; the newer one deserves its own answer.
                if (pendingMutationDao.getById(mutation.id)?.payloadJson != mutation.payloadJson) {
                    return Outcome.Superseded
                }
                pendingMutationDao.markFailed(mutation.id, message)
                Outcome.Skipped
            }
        }
    }
}

/** The server refused a write because the account reached its storage or item limit. */
internal fun isQuotaExceeded(errorBody: String): Boolean = errorBody.contains("quota_exceeded")

/**
 * A direct (online) write the server refused for the account limit: 422 on create, 413 on upload.
 */
fun Throwable.isQuotaExceededFailure(): Boolean =
    this is HttpException && (code() == 413 || code() == 422) && isQuotaExceeded(errorBodyText())

const val QUOTA_EXCEEDED_MESSAGE =
    "Storage limit reached: you have reached the limit for your account."

internal const val IDEMPOTENCY_KEY_REUSED_MESSAGE =
    "This item was already created and has been deleted since - it was not created again."
