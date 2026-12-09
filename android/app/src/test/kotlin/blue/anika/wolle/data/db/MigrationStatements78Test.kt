package blue.anika.wolle.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 7 -> 8 migration (queue hardening) only adds columns and keys for queued creates. */
class MigrationStatements78Test {
    @Test
    fun `adds the three queue columns to pending_mutations, nothing else`() {
        assertEquals(7, MIGRATION_7_8.startVersion)
        assertEquals(8, MIGRATION_7_8.endVersion)
        val alters = MIGRATION_7_8_STATEMENTS.filter { it.startsWith("ALTER TABLE ") }
        assertEquals(3, alters.size)
        assertTrue(alters.all { it.contains("`pending_mutations`") })
        for (column in listOf("idempotencyKey", "attemptCount", "isFailed")) {
            assertTrue(column, alters.any { it.contains("ADD COLUMN `$column`") })
        }
    }

    @Test
    fun `never removes a queued write, and keys only the creates`() {
        assertTrue(MIGRATION_7_8_STATEMENTS.none { it.contains("DROP") || it.contains("DELETE") })
        val backfill = MIGRATION_7_8_STATEMENTS.single { it.startsWith("UPDATE") }
        assertTrue(backfill.contains("WHERE `operation` = 'create'"))
        assertTrue(backfill.contains("randomblob(16)"))
    }
}
