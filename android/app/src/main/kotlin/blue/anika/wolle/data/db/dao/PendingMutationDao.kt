package blue.anika.wolle.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingMutationDao {
    /**
     * Excludes mutations already resolved as a conflict (SNA-33, see [markConflict]) and those the
     * server definitively rejected (see [markFailed]).
     */
    @Query("SELECT * FROM pending_mutations WHERE isConflict = 0 AND isFailed = 0 ORDER BY id ASC")
    suspend fun getAll(): List<PendingMutationEntity>

    @Query("SELECT * FROM pending_mutations WHERE id = :id")
    suspend fun getById(id: Long): PendingMutationEntity?

    /**
     * Returns the first replayable mutation of one kind for an entity. Repositories use this to
     * coalesce repeated local edits without changing the mutation's insertion position.
     */
    @Query(
        """
        SELECT * FROM pending_mutations
        WHERE entityType = :entityType
          AND operation = :operation
          AND localId = :localId
          AND isConflict = 0
        ORDER BY id ASC
        LIMIT 1
        """
    )
    suspend fun getReplayable(
        entityType: String,
        operation: String,
        localId: Int,
    ): PendingMutationEntity?

    /** All replayable mutations of one kind for an entity, oldest first. */
    @Query(
        """
        SELECT * FROM pending_mutations
        WHERE entityType = :entityType
          AND operation = :operation
          AND localId = :localId
          AND isConflict = 0
        ORDER BY id ASC
        """
    )
    suspend fun getAllReplayable(
        entityType: String,
        operation: String,
        localId: Int,
    ): List<PendingMutationEntity>

    /** IDs with a non-resolved local mutation that must not be overwritten by delta sync. */
    @Query(
        """
        SELECT DISTINCT localId FROM pending_mutations
        WHERE entityType = :entityType
          AND isConflict = 0
          AND localId IN (:localIds)
        """
    )
    suspend fun getReplayableLocalIds(entityType: String, localIds: List<Int>): List<Int>

    /** Every queued mutation, conflicts included: all of it belongs to the signed-in account. */
    @Query("SELECT COUNT(*) FROM pending_mutations") suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM pending_mutations WHERE isConflict = 0")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM pending_mutations WHERE lastErrorMessage IS NOT NULL ORDER BY id ASC")
    fun observeFailed(): Flow<List<PendingMutationEntity>>

    @Insert suspend fun insert(mutation: PendingMutationEntity): Long

    @Query("DELETE FROM pending_mutations WHERE id = :id") suspend fun delete(id: Long)

    /**
     * Takes a sent write out of the queue, unless a newer local edit replaced its payload while the
     * request was running ([replacePayload]): that edit still has to be sent. Returns the number of
     * rows removed.
     */
    @Query("DELETE FROM pending_mutations WHERE id = :id AND payloadJson IS :sentPayloadJson")
    suspend fun deleteIfUnchanged(id: Long, sentPayloadJson: String?): Int

    @Query("UPDATE pending_mutations SET lastErrorMessage = :message WHERE id = :id")
    suspend fun setError(id: Long, message: String?)

    /** Replaces a coalesced edit and clears an old transient failure for that edit. */
    @Query(
        """
        UPDATE pending_mutations
        SET payloadJson = :payloadJson, lastErrorMessage = NULL, isFailed = 0, attemptCount = 0
        WHERE id = :id
        """
    )
    suspend fun replacePayload(id: Long, payloadJson: String)

    /** Bases a waiting edit on a newer version of its item, which is remembered as [baseJson]. */
    @Query(
        """
        UPDATE pending_mutations
        SET payloadJson = :payloadJson, baseJson = :baseJson, sentJson = NULL,
            lastErrorMessage = NULL, isFailed = 0, attemptCount = 0
        WHERE id = :id
        """
    )
    suspend fun rebase(id: Long, payloadJson: String, baseJson: String)

    /** Remembers the edits that were sent without an answer so far. */
    @Query("UPDATE pending_mutations SET sentJson = :sentJson WHERE id = :id")
    suspend fun setSent(id: Long, sentJson: String)

    /** How many mutations of the given kinds still wait for one entity. */
    @Query(
        """
        SELECT COUNT(*) FROM pending_mutations
        WHERE entityType = :entityType
          AND localId = :localId
          AND operation IN (:operations)
          AND isConflict = 0
        """
    )
    suspend fun countReplayable(entityType: String, localId: Int, operations: List<String>): Int

    /** A newer local edit supersedes an already-resolved conflict for the same entity. */
    @Query(
        """
        DELETE FROM pending_mutations
        WHERE entityType = :entityType AND localId = :localId AND isConflict = 1
        """
    )
    suspend fun deleteResolvedConflicts(entityType: String, localId: Int)

    /** Dismisses a conflict or a failed write; transient errors are never dismissable. */
    @Query("DELETE FROM pending_mutations WHERE id = :id AND (isConflict = 1 OR isFailed = 1)")
    suspend fun dismissConflict(id: Long)

    /** Records one more failed replay attempt together with its message. */
    @Query(
        "UPDATE pending_mutations SET lastErrorMessage = :message, attemptCount = attemptCount + 1 WHERE id = :id"
    )
    suspend fun recordAttemptFailure(id: Long, message: String)

    /** Terminal failure: replay skips the row from now on, until [retryFailed]. */
    @Query(
        "UPDATE pending_mutations SET lastErrorMessage = :message, isFailed = 1, attemptCount = attemptCount + 1 WHERE id = :id"
    )
    suspend fun markFailed(id: Long, message: String)

    /** Puts every terminally failed write back in the queue for another attempt. */
    @Query(
        "UPDATE pending_mutations SET isFailed = 0, lastErrorMessage = NULL, attemptCount = 0 WHERE isFailed = 1"
    )
    suspend fun retryFailed()

    /** Puts one terminally failed write back in the queue for another attempt. */
    @Query(
        "UPDATE pending_mutations SET isFailed = 0, lastErrorMessage = NULL, attemptCount = 0 WHERE id = :id AND isFailed = 1"
    )
    suspend fun retryFailed(id: Long)

    /** Everything still queued against one local id (a placeholder that will never be created). */
    @Query("DELETE FROM pending_mutations WHERE entityType = :entityType AND localId = :localId")
    suspend fun deleteForLocalId(entityType: String, localId: Int)

    /** Drops the whole queue: sign-out, where nothing may leak into the next account. */
    @Query("DELETE FROM pending_mutations") suspend fun deleteAll()

    /** Replayable writes that never reached the server (everything but resolved conflicts). */
    @Query("SELECT COUNT(*) FROM pending_mutations WHERE isConflict = 0")
    suspend fun countUnsynced(): Int

    /**
     * Marks a mutation as a definitively resolved conflict (SNA-33) - stops `WriteReplayWorker`
     * from retrying it (see [getAll]'s filter) while keeping it visible as a "Sync issue" via
     * [observeFailed] until the user next dismisses/overwrites it.
     */
    @Query(
        "UPDATE pending_mutations SET lastErrorMessage = :message, isConflict = 1 WHERE id = :id"
    )
    suspend fun markConflict(id: Long, message: String)

    /**
     * After a queued create actually lands server-side, later queued mutations for the same
     * not-yet-synced row (an edit made before the create replayed) still point at the old temp id -
     * repoint them at the real server id so they replay against the right resource.
     */
    @Query(
        """
        UPDATE pending_mutations SET localId = :newLocalId
        WHERE entityType = :entityType AND localId = :oldLocalId
        """
    )
    suspend fun reassignLocalId(entityType: String, oldLocalId: Int, newLocalId: Int)
}
