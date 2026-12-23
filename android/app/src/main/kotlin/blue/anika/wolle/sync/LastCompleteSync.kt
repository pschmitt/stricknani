package blue.anika.wolle.sync

import blue.anika.wolle.data.db.entity.MutationEntityType
import blue.anika.wolle.data.db.entity.SyncStateEntity
import blue.anika.wolle.data.repository.SyncScope
import blue.anika.wolle.data.repository.syncCursorKey
import blue.anika.wolle.data.util.DateTimeUtils

/**
 * The time up to which everything is synced: the oldest of the three kinds, so one that keeps
 * failing shows as an old time instead of hiding behind the others. Null until each kind synced
 * once. A kind has one cursor per scope (own items, everybody's); the newer one is in use.
 */
fun lastCompleteSyncMillis(states: List<SyncStateEntity>): Long? {
    val cursors = states.associate { it.entityType to it.cursor }
    return listOf("category", MutationEntityType.YARN, MutationEntityType.PROJECT)
        .map { kind ->
            SyncScope.entries
                .mapNotNull { cursors[syncCursorKey(kind, it)] }
                .maxOfOrNull(DateTimeUtils::parseToEpochMillis) ?: return null
        }
        .min()
}
