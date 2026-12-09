package blue.anika.wolle.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** [PendingMutationEntity.entityType]. */
object MutationEntityType {
    const val PROJECT = "project"
    const val YARN = "yarn"

    /** A queued "restore from the trash" (undo of a delete that already reached the server). */
    const val TRASH = "trash"
}

/** [PendingMutationEntity.operation]. */
object MutationOperation {
    const val CREATE = "create"
    const val UPDATE = "update"
    const val DELETE = "delete"
    const val TRASH_RESTORE = "trash_restore"
    const val PROJECT_TITLE_IMAGE_UPLOAD = "project_title_image_upload"
    const val PROJECT_STEP_IMAGE_UPLOAD = "project_step_image_upload"
    const val PROJECT_ATTACHMENT_UPLOAD = "project_attachment_upload"
    const val PROJECT_ATTACHMENT_DELETE = "project_attachment_delete"
    const val PROJECT_IMAGE_DELETE = "project_image_delete"
    const val YARN_PHOTO_UPLOAD = "yarn_photo_upload"
    const val YARN_PHOTO_DELETE = "yarn_photo_delete"
    const val PROJECT_TITLE_IMAGE_ORDER = "project_title_image_order"
    const val PROJECT_STEP_IMAGE_ORDER = "project_step_image_order"
    const val YARN_PHOTO_ORDER = "yarn_photo_order"
}

/**
 * One queued offline write, replayed by `sync/WriteReplayWorker.kt` once connectivity returns.
 * [localId] is the id the row is currently known by in Room: a negative client-generated temp id
 * for a still-unsynced [MutationOperation.CREATE] (see `ProjectRepository.createProject`/
 * `YarnRepository.createYarn`), or the real server id otherwise. [payloadJson] is the write request
 * DTO (`ProjectWriteRequest`/`YarnWriteRequest`), a serialized `PendingUpload` for a media upload,
 * or a serialized deletion payload for an image/attachment delete, verbatim JSON. A regular
 * project/yarn delete keeps a `QueuedDeleteSnapshot` of the removed cache row so that Undo can put
 * it back while the delete is still queued (`null` for deletes queued by older app versions).
 */
@Entity(tableName = "pending_mutations")
data class PendingMutationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entityType: String,
    val operation: String,
    val localId: Int,
    val payloadJson: String?,
    val createdAt: Long,
    val lastErrorMessage: String? = null,
    /**
     * SNA-33: set when a replay came back as a definitive, already-resolved conflict (the server
     * rejected it with 409 because a newer edit landed first, or the target was deleted upstream)
     * rather than a transient failure worth retrying. `WriteReplayWorker` excludes these rows from
     * future replay passes - they're kept (not deleted outright) so `lastErrorMessage` stays
     * visible as a "Sync issue" via
     * `PendingMutationDao.observeFailed()`/`HomeViewModel.failedMutations`.
     */
    val isConflict: Boolean = false,
    /**
     * Client-generated key sent as the `Idempotency-Key` header of a queued CREATE, created when
     * the mutation is enqueued and reused on every retry, so a resend after a cancelled or lost
     * response returns the already-created resource instead of a duplicate. `null` for other
     * operations (and for creates queued by app versions before the key existed).
     */
    val idempotencyKey: String? = null,
    /** How many replay attempts have failed so far (transient or terminal). */
    @ColumnInfo(defaultValue = "0") val attemptCount: Int = 0,
    /**
     * Set when the server definitively rejected the write (a 4xx other than 408/429, or a response
     * the app cannot process): replay skips the row and carries on with the rest of the queue
     * instead of retrying it forever. The user can Retry or Dismiss it.
     */
    @ColumnInfo(defaultValue = "0") val isFailed: Boolean = false,
)
