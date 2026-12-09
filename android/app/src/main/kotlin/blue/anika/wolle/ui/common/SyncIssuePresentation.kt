package blue.anika.wolle.ui.common

import androidx.annotation.StringRes
import blue.anika.wolle.R
import blue.anika.wolle.data.db.entity.MutationEntityType
import blue.anika.wolle.data.db.entity.MutationOperation
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import blue.anika.wolle.sync.QUOTA_EXCEEDED_MESSAGE
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The stable, localized copy used to explain a queued mutation that needs attention. */
data class SyncIssuePresentation(
    @StringRes val operationLabelResId: Int,
    @StringRes val headlineResId: Int,
    @StringRes val detailResId: Int,
)

/**
 * Maps persisted outbox state to UI copy rather than exposing exception messages directly. The
 * latter are implementation/server details and are not consistently localized.
 */
fun PendingMutationEntity.syncIssuePresentation(): SyncIssuePresentation {
    val operationLabelResId =
        when (entityType to operation) {
            MutationEntityType.PROJECT to MutationOperation.CREATE ->
                R.string.sync_issue_project_create
            MutationEntityType.PROJECT to MutationOperation.UPDATE ->
                R.string.sync_issue_project_update
            MutationEntityType.PROJECT to MutationOperation.DELETE ->
                R.string.sync_issue_project_delete
            MutationEntityType.PROJECT to MutationOperation.PROJECT_IMAGE_DELETE ->
                R.string.sync_issue_project_update
            MutationEntityType.PROJECT to MutationOperation.PROJECT_TITLE_IMAGE_ORDER ->
                R.string.sync_issue_project_update
            MutationEntityType.PROJECT to MutationOperation.PROJECT_STEP_IMAGE_ORDER ->
                R.string.sync_issue_project_update
            MutationEntityType.YARN to MutationOperation.YARN_PHOTO_ORDER ->
                R.string.sync_issue_yarn_update
            MutationEntityType.YARN to MutationOperation.CREATE -> R.string.sync_issue_yarn_create
            MutationEntityType.YARN to MutationOperation.UPDATE -> R.string.sync_issue_yarn_update
            MutationEntityType.YARN to MutationOperation.DELETE -> R.string.sync_issue_yarn_delete
            MutationEntityType.YARN to MutationOperation.YARN_PHOTO_DELETE ->
                R.string.sync_issue_yarn_update
            MutationEntityType.TRASH to MutationOperation.TRASH_RESTORE ->
                R.string.sync_issue_trash_restore
            else -> R.string.sync_issue_unknown_change
        }
    return SyncIssuePresentation(
        operationLabelResId = operationLabelResId,
        headlineResId =
            when {
                isConflict -> R.string.sync_issue_conflict_headline
                isFailed && lastErrorMessage == QUOTA_EXCEEDED_MESSAGE ->
                    R.string.sync_issue_quota_headline
                isFailed -> R.string.sync_issue_refused_headline
                else -> R.string.sync_issue_failure_headline
            },
        detailResId =
            when {
                isConflict -> R.string.sync_issue_conflict_detail
                isFailed && lastErrorMessage == QUOTA_EXCEEDED_MESSAGE ->
                    R.string.sync_issue_quota_detail
                isFailed -> R.string.sync_issue_refused_detail
                else -> R.string.sync_issue_failure_detail
            },
    )
}

/** Anything that is not a resolved conflict can be sent again: transient errors and refusals. */
fun List<PendingMutationEntity>.hasRetryableSyncIssues(): Boolean = any { !it.isConflict }

/** A conflicted project or yarn edit whose item still exists can be applied again. */
fun PendingMutationEntity.canReapplyConflict(): Boolean =
    isConflict &&
        operation == MutationOperation.UPDATE &&
        (entityType == MutationEntityType.PROJECT || entityType == MutationEntityType.YARN) &&
        localId > 0 &&
        !payloadJson.isNullOrBlank()

/**
 * The text of a queued edit as plain `field: value` lines, so a conflicted edit can be copied out
 * and pasted back by hand. Null when the payload holds nothing readable.
 */
fun conflictDraftText(json: Json, payloadJson: String?): String? {
    if (payloadJson.isNullOrBlank()) return null
    val root = runCatching { json.parseToJsonElement(payloadJson) }.getOrNull() ?: return null
    val lines = mutableListOf<String>()
    fun walk(key: String?, element: JsonElement, depth: Int) {
        val indent = "  ".repeat(depth)
        when (element) {
            is JsonNull -> Unit
            is JsonPrimitive -> {
                val value = element.content.trim()
                if (value.isNotEmpty()) {
                    lines += if (key == null) "$indent$value" else "$indent$key: $value"
                }
            }
            is JsonArray -> {
                if (element.isEmpty()) return
                if (key != null) lines += "$indent$key:"
                element.forEach { walk(null, it, depth + 1) }
            }
            is JsonObject -> {
                if (key != null) lines += "$indent$key:"
                element.forEach { (k, v) ->
                    if (k != "expected_updated_at")
                        walk(k, v, if (key != null) depth + 1 else depth)
                }
            }
        }
    }
    walk(null, root, 0)
    return lines.joinToString("\n").ifBlank { null }
}
