package blue.anika.wolle.ui.common

import blue.anika.wolle.R
import blue.anika.wolle.data.db.entity.MutationEntityType
import blue.anika.wolle.data.db.entity.MutationOperation
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncIssueConflictTest {
    private val json = Json

    private fun conflict(
        operation: String = MutationOperation.UPDATE,
        localId: Int = 7,
        payload: String? = """{"name":"Socks"}""",
        isConflict: Boolean = true,
    ) =
        PendingMutationEntity(
            id = 1,
            entityType = MutationEntityType.PROJECT,
            operation = operation,
            localId = localId,
            payloadJson = payload,
            createdAt = 0,
            isConflict = isConflict,
        )

    @Test
    fun `a conflicted project edit can be re-applied`() {
        assertTrue(conflict().canReapplyConflict())
    }

    @Test
    fun `only conflicted edits of existing items with a payload can be re-applied`() {
        assertFalse(conflict(isConflict = false).canReapplyConflict())
        assertFalse(conflict(operation = MutationOperation.DELETE).canReapplyConflict())
        assertFalse(conflict(localId = -3).canReapplyConflict())
        assertFalse(conflict(payload = null).canReapplyConflict())
        assertFalse(conflict(payload = " ").canReapplyConflict())
    }

    @Test
    fun `the draft text lists the written fields and drops the version stamp`() {
        val text =
            conflictDraftText(
                json,
                """
                {"name":"Socks","notes":"Cast on 60","expected_updated_at":"2026-01-01T00:00:00Z",
                                    "empty":"","skipped":null,"tags":["wool","gift"],"steps":[{"title":"Heel"}]}
                """
                    .trimIndent(),
            )

        assertEquals(
            "name: Socks\nnotes: Cast on 60\ntags:\n  wool\n  gift\nsteps:\n  title: Heel",
            text,
        )
    }

    @Test
    fun `nothing readable gives no draft text`() {
        assertNull(conflictDraftText(json, null))
        assertNull(conflictDraftText(json, "not json"))
        assertNull(conflictDraftText(json, """{"expected_updated_at":"x"}"""))
    }

    @Test
    fun `a failed row is explained as refused, not as retrying`() {
        val refused = conflict(isConflict = false).copy(isFailed = true)
        assertEquals(
            R.string.sync_issue_refused_detail,
            refused.syncIssuePresentation().detailResId,
        )
    }
}
