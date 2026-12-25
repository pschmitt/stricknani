package blue.anika.wolle.data.repository

import androidx.room.withTransaction
import blue.anika.wolle.data.api.ApiCapabilities
import blue.anika.wolle.data.api.SyncApi
import blue.anika.wolle.data.api.YarnsApi
import blue.anika.wolle.data.api.dto.YarnDto
import blue.anika.wolle.data.api.dto.YarnWriteRequest
import blue.anika.wolle.data.api.v2.MediaOrderRequest
import blue.anika.wolle.data.api.v2.SyncV2Api
import blue.anika.wolle.data.api.v2.YarnsV2Api
import blue.anika.wolle.data.api.v2.runScopedV2Sync
import blue.anika.wolle.data.api.v2.staleAfterFullResync
import blue.anika.wolle.data.api.v2.toV1
import blue.anika.wolle.data.db.AppDatabase
import blue.anika.wolle.data.db.dao.PendingMutationDao
import blue.anika.wolle.data.db.dao.SyncStateDao
import blue.anika.wolle.data.db.dao.YarnDao
import blue.anika.wolle.data.db.entity.MutationEntityType
import blue.anika.wolle.data.db.entity.MutationOperation
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import blue.anika.wolle.data.db.entity.SyncStateEntity
import blue.anika.wolle.data.db.entity.YarnEntity
import blue.anika.wolle.data.media.MediaCacheEvictor
import blue.anika.wolle.data.uploads.PendingGalleryImageDelete
import blue.anika.wolle.data.uploads.PendingMediaOrder
import blue.anika.wolle.data.uploads.PendingUpload
import blue.anika.wolle.data.uploads.PendingUploadStore
import blue.anika.wolle.data.util.DateTimeUtils
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import timber.log.Timber

private const val ENTITY_TYPE = "yarn"

data class YarnRefreshResult(val detail: YarnDto, val changed: Boolean)

/**
 * Cache-first access to yarns, delta-synced against `/api/v2/sync/yarns` (v1 on servers without
 * v2).
 */
@Singleton
class YarnRepository
@Inject
constructor(
    private val database: AppDatabase,
    private val yarnDao: YarnDao,
    private val syncStateDao: SyncStateDao,
    private val syncApi: SyncApi,
    private val syncV2Api: SyncV2Api,
    private val yarnsApi: YarnsApi,
    private val yarnsV2Api: YarnsV2Api,
    private val capabilities: ApiCapabilities,
    private val pendingMutationDao: PendingMutationDao,
    private val pendingUploadStore: PendingUploadStore,
    private val json: Json,
    private val everyoneScope: EveryoneScope,
    private val mediaCacheEvictor: MediaCacheEvictor,
) {
    /**
     * Items with an own photo or file change that may have reached the server without the app
     * having read the version it produced (its answer got lost). Until that is known, a refused
     * edit can be a conflict with oneself, see [rebaseOntoOwnMediaChange]. Changes that wait in the
     * queue are found there; this also covers a photo sent straight from the editor.
     */
    private val unsettledMedia: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** What the lists show: an administrator on Mine sees only their own rows (cache untouched). */
    fun observeAll(): Flow<List<YarnEntity>> =
        combine(yarnDao.observeAll(), everyoneScope.listFilter) { rows, me ->
            rows.visibleTo(me, { it.ownerId }) { isSharedWithMe(it.accessRole, it.accessDerived) }
        }

    /** Every cached row regardless of the Mine filter, for detail screens resolving links by id. */
    fun observeAllIncludingForeign(): Flow<List<YarnEntity>> = yarnDao.observeAll()

    /**
     * Makes sure [id] is in Room before a detail screen reads it: fetches it when the cache misses
     * (see [loadIfMissing]). The row is cached whoever owns it; lists hide foreign rows on Mine
     * through [observeAll]'s filter, so it does not re-enter the Mine list.
     */
    suspend fun loadIfMissing(id: Int): ItemLoad =
        loadIfMissing(
            id = id,
            isCached = { yarnDao.getById(id) != null },
            isDeletedLocally = {
                pendingMutationDao.getReplayable(
                    MutationEntityType.YARN,
                    MutationOperation.DELETE,
                    id,
                ) != null
            },
            fetchAndCache = { refreshOne(id) },
        )

    fun observeById(id: Int): Flow<YarnEntity?> = yarnDao.observeById(id)

    fun decodeDetail(entity: YarnEntity): YarnDto = json.decodeFromString(entity.detailJson)

    /** Refreshes one yarn and returns its detail so a detail screen can refresh linked projects. */
    suspend fun refreshOne(id: Int): YarnRefreshResult {
        val detail = fetchYarn(id)
        val refreshed = detail.toEntity(json)
        val changed = yarnDao.getById(id)?.let { it != refreshed } ?: true
        yarnDao.upsertAll(listOf(refreshed))
        return YarnRefreshResult(detail = detail, changed = changed)
    }

    private suspend fun fetchYarn(id: Int): YarnDto =
        if (capabilities.useV2()) yarnsV2Api.getYarn(id).data.toV1() else yarnsApi.getYarn(id)

    /** See `ProjectRepository.toggleFavorite`'s kdoc - same optimistic-with-rollback pattern. */
    suspend fun toggleFavorite(entity: YarnEntity, wasFavorite: Boolean) {
        yarnDao.upsertAll(listOf(entity.copy(isFavorite = !wasFavorite)))
        try {
            val updated =
                if (capabilities.useV2()) {
                    val response =
                        if (wasFavorite) yarnsV2Api.unfavoriteYarn(entity.id)
                        else yarnsV2Api.favoriteYarn(entity.id)
                    response.data.toV1()
                } else if (wasFavorite) yarnsApi.unfavoriteYarn(entity.id)
                else yarnsApi.favoriteYarn(entity.id)
            yarnDao.upsertAll(listOf(updated.toEntity(json)))
        } catch (e: Exception) {
            yarnDao.upsertAll(listOf(entity.copy(isFavorite = wasFavorite)))
            throw e
        }
    }

    /**
     * Returns whether this sync actually pulled any change - see SyncWorker/SyncNotifier (SNA-14).
     */
    suspend fun sync(): Boolean = syncDetailed().changed

    /** The cached rows of [ids] (server ids), for naming what a sync changed. */
    suspend fun cachedByIds(ids: Collection<Int>): List<YarnEntity> = ids.mapNotNull {
        yarnDao.getById(it)
    }

    /**
     * Same as [sync], but says which items changed (for the sync notification). One pull at a time:
     * a pull-to-refresh during a background sync waits for it and then only asks for what changed
     * since, instead of both reading the same cursor and downloading everything twice.
     */
    suspend fun syncDetailed(): ItemSyncResult = syncLock.withLock {
        if (capabilities.useV2()) syncV2() else syncV1()
    }

    private val syncLock = Mutex()

    private suspend fun syncV1(): ItemSyncResult {
        // A v1 server has no scope: it only ever serves the user's own items.
        val cursor = syncStateDao.getCursor(ENTITY_TYPE)
        val response = syncApi.syncYarns(since = cursor)
        var heldBack = false
        val changed = applyDelta(response.updated, response.deletedIds) { heldBack = true }
        if (!heldBack) {
            syncStateDao.setCursor(SyncStateEntity(ENTITY_TYPE, response.serverTime))
        }
        return changed
    }

    /**
     * `GET /api/v2/sync/yarns` with cursor paging and `full_resync_required` handling (see
     * [runV2Sync]). The delta semantics are those of [syncV1]: pending local writes win, tombstones
     * delete, and the new cursor is stored only after every page was applied.
     */
    private suspend fun syncV2(): ItemSyncResult {
        var changed = ItemSyncResult.None
        var heldBack = false
        val scope = everyoneScope.forSync()
        val cursorKey = syncCursorKey(ENTITY_TYPE, scope)
        val outcome =
            runScopedV2Sync(
                since = syncStateDao.getCursor(cursorKey),
                idOf = { it.id },
                fetch = { since, cursor ->
                    syncV2Api.syncYarns(since = since, cursor = cursor, scope = scope.wire).data
                },
                onPage = { updated, deletedIds ->
                    changed += applyDelta(updated.map { it.toV1() }, deletedIds) { heldBack = true }
                },
            )
        if (outcome.fullResync) {
            val localIds = yarnDao.getServerIds()
            val pending =
                localIds
                    .takeIf { it.isNotEmpty() }
                    ?.let { pendingMutationDao.getReplayableLocalIds(ENTITY_TYPE, it).toSet() }
                    ?: emptySet()
            val stale = staleAfterFullResync(localIds, outcome.seenIds, pending)
            if (stale.isNotEmpty()) {
                yarnDao.deleteByIds(stale)
                changed += ItemSyncResult(deletedCount = stale.size)
            }
        }
        // What was held back has to come again with the next pull.
        if (!heldBack) syncStateDao.setCursor(SyncStateEntity(cursorKey, outcome.serverTime))
        return changed
    }

    /**
     * Applies one batch of server changes to Room; see [applyItemDelta]. An item that can be the
     * result of a create still in the queue is left out ([waitingCreateNames]), so it is not listed
     * next to its placeholder, and [onHeldBack] is called.
     */
    private suspend fun applyDelta(
        updated: List<YarnDto>,
        deletedIds: List<Int>,
        onHeldBack: () -> Unit,
    ): ItemSyncResult {
        val waiting = pendingMutationDao.getAll().waitingCreateNames(ENTITY_TYPE, json)
        val (heldBack, applicable) =
            updated.partition { it.name.trim() in waiting && yarnDao.getById(it.id) == null }
        if (heldBack.isNotEmpty()) onHeldBack()
        return applyItemDeltaDetailed(
            updated = applicable,
            deletedIds = deletedIds,
            idOf = { it.id },
            toEntity = { it.toEntity(json) },
            pendingIds = { ids ->
                pendingMutationDao.getReplayableLocalIds(ENTITY_TYPE, ids).toSet()
            },
            upsert = { yarnDao.upsertAll(it) },
            load = { yarnDao.getById(it) },
            delete = { yarnDao.deleteByIds(it) },
            evictMedia = { row ->
                mediaCacheEvictor.evict(
                    json.decodeFromString<YarnDto>(row.detailJson).mediaPaths() +
                        listOfNotNull(row.previewUrl)
                )
            },
        )
    }

    /** See `ProjectRepository.createProject`'s kdoc - same placeholder-row-plus-queue pattern. */
    suspend fun createYarn(request: YarnWriteRequest): Int {
        return database.withTransaction {
            val tempId = minOf(yarnDao.minId() ?: 0, 0) - 1
            yarnDao.upsertAll(listOf(request.toPlaceholderEntity(tempId, json)))
            pendingMutationDao.insert(
                PendingMutationEntity(
                    entityType = MutationEntityType.YARN,
                    operation = MutationOperation.CREATE,
                    localId = tempId,
                    payloadJson = json.encodeToString(request),
                    createdAt = System.currentTimeMillis(),
                    idempotencyKey = java.util.UUID.randomUUID().toString(),
                )
            )
            tempId
        }
    }

    /**
     * See `ProjectRepository.updateProject`'s kdoc - same `expectedUpdatedAt` stamping (SNA-33).
     */
    suspend fun updateYarn(id: Int, request: YarnWriteRequest): Boolean {
        return database.withTransaction {
            val existing = yarnDao.getById(id) ?: return@withTransaction false
            yarnDao.upsertAll(listOf(request.applyTo(existing, json)))
            pendingMutationDao.deleteResolvedConflicts(MutationEntityType.YARN, id)
            val queued =
                pendingMutationDao.getReplayable(
                    MutationEntityType.YARN,
                    MutationOperation.UPDATE,
                    id,
                )
            val payload =
                json.encodeToString(
                    request
                        .withExpectedUpdatedAt(id, existing.detailJson, json)
                        .coalesceExpectedUpdatedAt(queued?.payloadJson, json)
                )
            if (queued == null) {
                pendingMutationDao.insert(
                    PendingMutationEntity(
                        entityType = MutationEntityType.YARN,
                        operation = MutationOperation.UPDATE,
                        localId = id,
                        payloadJson = payload,
                        createdAt = System.currentTimeMillis(),
                        baseJson = existing.detailJson.takeIf { id > 0 },
                    )
                )
            } else {
                pendingMutationDao.replacePayload(queued.id, payload)
            }
            true
        }
    }

    suspend fun deleteYarn(id: Int) {
        database.withTransaction {
            // Kept with the queued delete so that Undo can put the row back before it is sent.
            val snapshot = yarnDao.getById(id)?.let { json.encodeToString(it) }
            yarnDao.deleteByIds(listOf(id))
            pendingMutationDao.deleteResolvedConflicts(MutationEntityType.YARN, id)
            pendingMutationDao.insert(
                PendingMutationEntity(
                    entityType = MutationEntityType.YARN,
                    operation = MutationOperation.DELETE,
                    localId = id,
                    payloadJson = snapshot,
                    createdAt = System.currentTimeMillis(),
                )
            )
            true
        }
    }

    /**
     * Undo of [deleteYarn] while the delete is still in the write queue: drops the queued delete
     * and puts the cached row back. False when nothing could be cancelled (the delete was already
     * sent, or was queued without a snapshot); the caller then restores from the server's trash.
     */
    suspend fun undoQueuedDelete(id: Int): Boolean = database.withTransaction {
        val snapshot =
            QueuedDeleteUndo.cancelQueuedDelete(pendingMutationDao, MutationEntityType.YARN, id)
                ?: return@withTransaction false
        yarnDao.upsertAll(listOf(json.decodeFromString<YarnEntity>(snapshot)))
        true
    }

    /** Whether the delete of this row still waits in the write queue. */
    suspend fun hasQueuedDelete(id: Int): Boolean =
        QueuedDeleteUndo.hasQueuedDelete(pendingMutationDao, MutationEntityType.YARN, id)

    suspend fun queuePhotoUpload(yarnId: Int, upload: PendingUpload) {
        database.withTransaction {
            pendingMutationDao.insert(
                PendingMutationEntity(
                    entityType = MutationEntityType.YARN,
                    operation = MutationOperation.YARN_PHOTO_UPLOAD,
                    localId = yarnId,
                    payloadJson = json.encodeToString(upload),
                    createdAt = System.currentTimeMillis(),
                )
            )
        }
    }

    /** Removes a photo from the local detail immediately and queues its server deletion. */
    suspend fun queuePhotoDelete(yarnId: Int, photoId: Int) {
        database.withTransaction {
            yarnDao.getById(yarnId)?.let { existing ->
                val current = json.decodeFromString<YarnDto>(existing.detailJson)
                val updated = removeYarnPhoto(current, photoId)
                if (updated != current) yarnDao.upsertAll(listOf(updated.toEntity(json)))
            }
            pendingMutationDao.deleteResolvedConflicts(MutationEntityType.YARN, yarnId)
            pendingMutationDao.insert(
                PendingMutationEntity(
                    entityType = MutationEntityType.YARN,
                    operation = MutationOperation.YARN_PHOTO_DELETE,
                    localId = yarnId,
                    payloadJson = json.encodeToString(PendingGalleryImageDelete(photoId)),
                    createdAt = System.currentTimeMillis(),
                )
            )
        }
    }

    /**
     * Applies a new photo order to the cached detail at once and queues it for replay. A second
     * reorder before the first replayed replaces it, so only the latest order is sent.
     */
    suspend fun queuePhotoOrder(yarnId: Int, ids: List<Int>) {
        database.withTransaction {
            yarnDao.getById(yarnId)?.let { existing ->
                val current = json.decodeFromString<YarnDto>(existing.detailJson)
                val updated = current.withPhotoOrder(ids)
                if (updated != current) yarnDao.upsertAll(listOf(updated.toEntity(json)))
            }
            pendingMutationDao.deleteResolvedConflicts(MutationEntityType.YARN, yarnId)
            val queued =
                pendingMutationDao.getReplayable(
                    MutationEntityType.YARN,
                    MutationOperation.YARN_PHOTO_ORDER,
                    yarnId,
                )
            val payload = json.encodeToString(PendingMediaOrder(ids))
            if (queued == null) {
                pendingMutationDao.insert(
                    PendingMutationEntity(
                        entityType = MutationEntityType.YARN,
                        operation = MutationOperation.YARN_PHOTO_ORDER,
                        localId = yarnId,
                        payloadJson = payload,
                        createdAt = System.currentTimeMillis(),
                    )
                )
            } else {
                pendingMutationDao.replacePayload(queued.id, payload)
            }
        }
    }

    /**
     * Called only by [blue.anika.wolle.sync.WriteReplayWorker]. 404, 405 and 422 mean the order can
     * never apply (the yarn or its photos changed elsewhere, or the server has no such route): the
     * action is dropped by returning normally and the yarn is re-read. Other failures stay queued.
     */
    suspend fun replayPhotoOrder(id: Int, order: PendingMediaOrder) {
        replayMediaChange(id) {
            if (!sendMediaOrder { yarnsV2Api.reorderPhotos(id, MediaOrderRequest(order.ids)) }) {
                Timber.i("Dropped queued photo order for yarn $id")
            }
        }
    }

    /**
     * Sends one media change and shows its result. The change moves the yarn's timestamp, so the
     * yarn is read before and after: an edit that waits behind it, or that is made while the file
     * uploads, is then based on the new version instead of conflicting with our own change.
     */
    private suspend fun replayMediaChange(id: Int, send: suspend () -> Unit) {
        val before = fetchYarnOrNull(id)
        unsettledMedia += id
        send()
        // Already applied: a failed read must not keep it queued. Without it, a waiting edit keeps
        // its original timestamp, so a genuine conflict is still detected.
        val after = fetchYarnOrNull(id) ?: return
        database.withTransaction {
            val queued = queuedUpdate(id)
            if (queued != null) {
                // An earlier attempt whose answer got lost may have moved the version already, so
                // [before] can be newer than what the edit is based on: compare with that too.
                val rebased =
                    listOfNotNull(before, queued.base).firstNotNullOfOrNull {
                        queued.request.rebaseExpectedUpdatedAtAfterMediaChange(it, after)
                    }
                if (rebased != null) rebase(queued.id, rebased, after)
            }
            val entity = after.toEntity(json)
            yarnDao.upsertAll(listOf(queued?.request?.applyTo(entity, json) ?: entity))
        }
        unsettledMedia -= id
    }

    /**
     * After the server refused the waiting edit as outdated (409): the same edit based on the
     * current version, when only an own photo or file change with an unknown outcome moved it. Null
     * when the yarn was edited elsewhere, or when no own change can explain the new version. A
     * failed read propagates, so the edit stays queued instead of being given up as a conflict.
     */
    private suspend fun rebaseOntoOwnMediaChange(id: Int): YarnWriteRequest? {
        val unsettled =
            id in unsettledMedia ||
                pendingMutationDao.countReplayable(
                    MutationEntityType.YARN,
                    id,
                    MutationOperation.MEDIA_CHANGES,
                ) > 0
        if (!unsettled) return null
        val current = fetchYarn(id)
        return database.withTransaction {
            val queued = queuedUpdate(id)
            val base = queued?.base
            if (base == null || base.updatedAt == current.updatedAt) null
            else
                queued.request.rebaseExpectedUpdatedAtAfterMediaChange(base, current)?.also {
                    rebase(queued.id, it, current)
                }
        }
    }

    private suspend fun rebase(queueId: Long, request: YarnWriteRequest, base: YarnDto) =
        pendingMutationDao.rebase(
            queueId,
            json.encodeToString(request),
            json.encodeToString(base),
        )

    /** A waiting edit: its queue id, what it sends and the version it was made on. */
    private class QueuedUpdate(val id: Long, val request: YarnWriteRequest, val base: YarnDto?)

    /** The waiting edit of this yarn. */
    private suspend fun queuedUpdate(id: Int): QueuedUpdate? {
        val row = queuedUpdateRow(id) ?: return null
        val request =
            runCatching { json.decodeFromString<YarnWriteRequest>(row.payloadJson!!) }.getOrNull()
                ?: return null
        val base =
            row.baseJson?.let {
                runCatching { json.decodeFromString<YarnDto>(it) }.getOrNull()
            }
        return QueuedUpdate(row.id, request, base)
    }

    private suspend fun fetchYarnOrNull(id: Int): YarnDto? =
        try {
            fetchYarn(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    /**
     * The caller left (or otherwise lost) this item: drops the local row and its cached media at
     * once, as the sync tombstone would. Queued writes are kept; their replay learns the 404.
     */
    suspend fun forgetLocally(id: Int) {
        yarnDao.getById(id)?.let { row ->
            runCatching {
                mediaCacheEvictor.evict(
                    json.decodeFromString<YarnDto>(row.detailJson).mediaPaths() +
                        listOfNotNull(row.previewUrl)
                )
            }
        }
        yarnDao.deleteByIds(listOf(id))
    }

    /**
     * After a refused write (403, role lowered): shows the server's copy instead of the refused
     * edit. A 404 means access ended entirely, so the local row goes; anything else (offline) is
     * left to the next sync.
     */
    suspend fun adoptServerCopy(id: Int) {
        try {
            refreshOne(id)
        } catch (e: HttpException) {
            if (e.code() == 404) yarnDao.deleteByIds(listOf(id))
        } catch (e: java.io.IOException) {
            Timber.i("Could not refresh yarn $id after a refused write")
        }
    }

    /** Called only by `WriteReplayWorker` once a queued create actually reaches the server. */
    suspend fun replayCreate(
        tempId: Int,
        request: YarnWriteRequest,
        idempotencyKey: String? = null,
    ): Int {
        val created =
            if (capabilities.useV2()) yarnsV2Api.createYarn(request, idempotencyKey).data.toV1()
            else yarnsApi.createYarn(request, idempotencyKey)
        database.withTransaction {
            yarnDao.deleteByIds(listOf(tempId))
            yarnDao.upsertAll(listOf(created.toEntity(json)))
            pendingMutationDao.reassignLocalId(MutationEntityType.YARN, tempId, created.id)
        }
        return created.id
    }

    /** Called only by `WriteReplayWorker` - a 409 (SNA-33 conflict) propagates to its caller. */
    suspend fun replayUpdate(id: Int, request: YarnWriteRequest) {
        val (sent, updated) = sendUpdate(id, request)
        database.withTransaction {
            val entity = updated.toEntity(json)
            // Edited again while this request was running: keep showing and queueing the newer
            // edit, based on the version that was just written.
            val newer = queuedUpdate(id)?.takeIf { it.request != sent }
            if (newer != null) {
                val rebased = newer.request.copy(expectedUpdatedAt = updated.updatedAt)
                rebase(newer.id, rebased, updated)
                yarnDao.upsertAll(listOf(rebased.applyTo(entity, json)))
            } else {
                // Sent, so it leaves the queue in the same step: an edit made from here on is based
                // on the new version and gets its own entry.
                queuedUpdate(id)?.let { pendingMutationDao.delete(it.id) }
                yarnDao.upsertAll(listOf(entity))
            }
        }
    }

    /**
     * Sends an edit and returns it as it was accepted, with the server's answer. An edit refused
     * because of an own media change, or an own edit whose answer got lost, is sent again on the
     * version that change produced.
     */
    private suspend fun sendUpdate(
        id: Int,
        request: YarnWriteRequest,
    ): Pair<YarnWriteRequest, YarnDto> =
        try {
            rememberSent(id, request)
            request to
                if (capabilities.useV2()) yarnsV2Api.updateYarn(id, request).data.toV1()
                else yarnsApi.updateYarn(id, request)
        } catch (e: HttpException) {
            if (e.code() != 409) throw e
            sendUpdate(id, rebaseOntoOwnMediaChange(id) ?: rebaseOntoOwnEdit(id) ?: throw e)
        }

    /**
     * Notes in the queue, before it is sent, what the server may have applied from here on. Stored,
     * because the answer also gets lost when the app is killed.
     */
    private suspend fun rememberSent(id: Int, request: YarnWriteRequest) =
        database.withTransaction {
            val queued = queuedUpdateRow(id) ?: return@withTransaction
            sentWith(queued.sentJson, request, json)?.let {
                pendingMutationDao.setSent(queued.id, it)
            }
        }

    /**
     * After the server refused the waiting edit as outdated (409): the same edit based on the
     * current version, when that is exactly what an earlier attempt wrote ([isContentOf]). Null
     * when it was edited elsewhere. A failed read propagates, so the edit stays queued.
     */
    private suspend fun rebaseOntoOwnEdit(id: Int): YarnWriteRequest? {
        val sent = decodeSent<YarnWriteRequest>(queuedUpdateRow(id)?.sentJson, json)
        if (sent.isEmpty()) return null
        val current = fetchYarn(id)
        if (sent.none { it.isContentOf(current) }) return null
        return database.withTransaction {
            queuedUpdate(id)
                ?.takeIf { it.request.expectedUpdatedAt != current.updatedAt }
                ?.let { queued ->
                    queued.request.copy(expectedUpdatedAt = current.updatedAt).also {
                        rebase(queued.id, it, current)
                    }
                }
        }
    }

    private suspend fun queuedUpdateRow(id: Int): PendingMutationEntity? =
        pendingMutationDao.getReplayable(
            MutationEntityType.YARN,
            MutationOperation.UPDATE,
            id,
        )

    /** See `ProjectRepository.adoptRemoteProject`'s kdoc - same SNA-33 conflict-adoption role. */
    suspend fun adoptRemoteYarn(dto: YarnDto) {
        yarnDao.upsertAll(listOf(dto.toEntity(json)))
    }

    /** See `ProjectRepository.dropDeletedProject`'s kdoc - same SNA-33 race-with-sync handling. */
    suspend fun dropDeletedYarn(id: Int) {
        yarnDao.deleteByIds(listOf(id))
    }

    /** See `ProjectRepository.replayDelete`'s kdoc - a 404 is success, not a failure (SNA-33). */
    suspend fun replayDelete(id: Int) {
        try {
            if (capabilities.useV2()) yarnsV2Api.deleteYarn(id) else yarnsApi.deleteYarn(id)
        } catch (e: HttpException) {
            if (e.code() != 404) throw e
        }
    }

    /** Called only by [blue.anika.wolle.sync.WriteReplayWorker]. */
    suspend fun replayPhotoUpload(id: Int, upload: PendingUpload) {
        val file = pendingUploadStore.multipart(upload)
        replayMediaChange(id) {
            if (capabilities.useV2()) yarnsV2Api.uploadPhoto(id, file, upload.idempotencyKey)
            else yarnsApi.uploadPhoto(id, file)
            pendingUploadStore.delete(upload)
        }
    }

    /** Photo deletion is idempotent: a 404 means the photo is already gone. */
    suspend fun replayPhotoDelete(id: Int, photoId: Int) {
        removePhotoFromLocalDetail(id, photoId)
        replayMediaChange(id) {
            try {
                if (capabilities.useV2()) yarnsV2Api.deletePhoto(id, photoId)
                else yarnsApi.deletePhoto(yarnId = id, photoId = photoId)
            } catch (e: HttpException) {
                if (e.code() != 404) throw e
            }
        }
    }

    private suspend fun removePhotoFromLocalDetail(yarnId: Int, photoId: Int) {
        database.withTransaction {
            yarnDao.getById(yarnId)?.let { existing ->
                val current = json.decodeFromString<YarnDto>(existing.detailJson)
                val updated = removeYarnPhoto(current, photoId)
                if (updated != current) yarnDao.upsertAll(listOf(updated.toEntity(json)))
            }
        }
    }
}

/**
 * `YarnResponse` (unlike `YarnListItemResponse`) has no server-computed `preview_url` - the primary
 * photo's thumbnail is the client-side equivalent, falling back to the first photo.
 */
internal fun YarnDto.toEntity(json: Json): YarnEntity =
    YarnEntity(
        id = id,
        name = name,
        brand = brand,
        colorway = colorway,
        weightCategory = weightCategory,
        isFavorite = isFavorite,
        updatedAt = DateTimeUtils.parseToEpochMillis(updatedAt),
        previewUrl = (photos.firstOrNull { it.isPrimary } ?: photos.firstOrNull())?.thumbnailUrl,
        detailJson = json.encodeToString(this),
        ownerId = owner?.id,
        ownerName = owner?.name?.ifBlank { null } ?: owner?.email?.ifBlank { null },
        ownerAvatarUrl = owner?.avatarUrl,
        accessRole = access?.role,
        accessDerived = access?.derived ?: false,
        canEdit = access?.canEdit,
        canManage = access?.canManage,
    )

internal fun removeYarnPhoto(yarn: YarnDto, photoId: Int): YarnDto =
    yarn.copy(photos = yarn.photos.filterNot { it.id == photoId })

private fun nowIso(): String = OffsetDateTime.now(ZoneOffset.UTC).toString()

/** A not-yet-synced local row, shown immediately while the queued create is in flight. */
private fun YarnWriteRequest.toPlaceholderEntity(tempId: Int, json: Json): YarnEntity {
    val now = nowIso()
    return YarnDto(
            id = tempId,
            name = name,
            description = description,
            brand = brand,
            colorway = colorway,
            dyeLot = dyeLot,
            fiberContent = fiberContent,
            weightCategory = weightCategory,
            recommendedNeedles = recommendedNeedles,
            weightGrams = weightGrams,
            lengthMeters = lengthMeters,
            notes = notes,
            washingInstructions = washingInstructions?.takeIf { it.isNotBlank() },
            washingSymbols = washingSymbols,
            link = link,
            linkArchive = null,
            isAiEnhanced = isAiEnhanced,
            isFavorite = false,
            createdAt = now,
            updatedAt = now,
            projectIds = emptyList(),
            photos = emptyList(),
        )
        .toEntity(json)
}

/**
 * Applies edited fields onto the cached detail, preserving what the form doesn't touch (photos
 * /favorite state/linked project ids).
 */
private fun YarnWriteRequest.applyTo(existing: YarnEntity, json: Json): YarnEntity {
    val current = json.decodeFromString<YarnDto>(existing.detailJson)
    val updated =
        current.copy(
            name = name,
            description = description,
            brand = brand,
            colorway = colorway,
            dyeLot = dyeLot,
            fiberContent = fiberContent,
            weightCategory = weightCategory,
            recommendedNeedles = recommendedNeedles,
            weightGrams = weightGrams,
            lengthMeters = lengthMeters,
            notes = notes,
            washingInstructions =
                (washingInstructions ?: current.washingInstructions)?.takeIf { it.isNotBlank() },
            washingSymbols = washingSymbols ?: current.washingSymbols,
            link = link,
            isAiEnhanced = isAiEnhanced,
            updatedAt = nowIso(),
        )
    return updated.toEntity(json)
}

/** See [ProjectWriteRequest.withExpectedUpdatedAt] for why temporary ids omit the precondition. */
internal fun YarnWriteRequest.withExpectedUpdatedAt(
    localId: Int,
    existingDetailJson: String,
    json: Json,
): YarnWriteRequest =
    copy(
        expectedUpdatedAt =
            localId
                .takeIf { it > 0 }
                ?.let { json.decodeFromString<YarnDto>(existingDetailJson).updatedAt }
    )

/** Keeps the original server snapshot when several local edits are coalesced before replay. */
internal fun YarnWriteRequest.coalesceExpectedUpdatedAt(
    previousPayloadJson: String?,
    json: Json,
): YarnWriteRequest =
    copy(
        expectedUpdatedAt =
            previousPayloadJson?.let { payload ->
                runCatching {
                        json.decodeFromString<YarnWriteRequest>(payload).expectedUpdatedAt
                    }
                    .getOrNull()
            } ?: expectedUpdatedAt
    )
