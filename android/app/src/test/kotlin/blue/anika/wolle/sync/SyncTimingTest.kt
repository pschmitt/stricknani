package blue.anika.wolle.sync

import androidx.work.ExistingWorkPolicy.APPEND_OR_REPLACE
import androidx.work.ExistingWorkPolicy.REPLACE
import androidx.work.WorkInfo.State
import blue.anika.wolle.data.db.entity.SyncStateEntity
import blue.anika.wolle.data.util.DateTimeUtils
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTimingTest {

    @Test
    fun `a new edit replaces a replay that waits for its retry`() {
        val waiting = listOf(WorkProgress(State.ENQUEUED, 2), WorkProgress(State.BLOCKED, 0))
        assertEquals(REPLACE, replayEnqueuePolicy(waiting))
        // The replay went through and only the pull after it waits for a retry.
        assertEquals(
            REPLACE,
            replayEnqueuePolicy(
                listOf(WorkProgress(State.SUCCEEDED, 1), WorkProgress(State.ENQUEUED, 1))
            ),
        )
    }

    @Test
    fun `a running or not yet started replay is never replaced`() {
        assertEquals(APPEND_OR_REPLACE, replayEnqueuePolicy(emptyList()))
        assertEquals(
            APPEND_OR_REPLACE,
            replayEnqueuePolicy(
                listOf(WorkProgress(State.RUNNING, 1), WorkProgress(State.BLOCKED, 0))
            ),
        )
        assertEquals(
            APPEND_OR_REPLACE,
            replayEnqueuePolicy(listOf(WorkProgress(State.ENQUEUED, 0))),
        )
        // A running one next to a waiting one, as after several quick edits.
        assertEquals(
            APPEND_OR_REPLACE,
            replayEnqueuePolicy(
                listOf(WorkProgress(State.ENQUEUED, 1), WorkProgress(State.RUNNING, 1))
            ),
        )
    }

    @Test
    fun `returning to the app syncs only when the last sync is a while ago`() {
        assertTrue(isReturnSyncDue(null, 1_000))
        assertFalse(isReturnSyncDue(1_000, 1_000 + RETURN_SYNC_AFTER_MILLIS - 1))
        assertTrue(isReturnSyncDue(1_000, 1_000 + RETURN_SYNC_AFTER_MILLIS))
    }

    @Test
    fun `a failed step does not stop the ones after it`() = runBlocking {
        val ran = mutableListOf<String>()
        val categories = IOException("categories")
        val failure =
            firstFailureOfAll(
                { categories.also { ran += "categories" } },
                { null.also { ran += "yarns" } },
                { IOException("projects").also { ran += "projects" } },
            )
        assertEquals(listOf("categories", "yarns", "projects"), ran)
        assertSame(categories, failure)
        assertNull(firstFailureOfAll({ null }))
    }

    @Test
    fun `last synced is the kind that is furthest behind`() {
        val old = "2026-01-01T00:00:00Z"
        val new = "2026-01-02T00:00:00Z"
        val oldMillis = DateTimeUtils.parseToEpochMillis(old)
        val newMillis = DateTimeUtils.parseToEpochMillis(new)

        assertNull(lastCompleteSyncMillis(emptyList()))
        // Projects never synced.
        assertNull(lastCompleteSyncMillis(states("category" to new, "yarn" to new)))
        assertEquals(
            oldMillis,
            lastCompleteSyncMillis(states("category" to new, "yarn" to new, "project" to old)),
        )
        // The cursor of a scope no longer in use does not count.
        assertEquals(
            newMillis,
            lastCompleteSyncMillis(
                states("category" to new, "yarn" to new, "project" to old, "project@all" to new)
            ),
        )
    }

    @Test
    fun `thumbnails are loaded once and only when missing`() = runBlocking {
        val loaded = mutableListOf<String>()
        prefetchMissing(
            urls = listOf("a", "b", "a", "c"),
            isCached = { it == "b" },
            load = { loaded.add(it) },
        )
        assertEquals(listOf("a", "c"), loaded)
    }

    @Test
    fun `thumbnail loading gives up when the server is gone`() = runBlocking {
        val tried = mutableListOf<String>()
        prefetchMissing(
            urls = List(10) { "$it" },
            isCached = { false },
            load = {
                tried += it
                it == "1"
            },
        )
        assertEquals(listOf("0", "1", "2", "3", "4"), tried)
    }

    private fun states(vararg cursors: Pair<String, String>) = cursors.map { (kind, cursor) ->
        SyncStateEntity(kind, cursor)
    }
}
