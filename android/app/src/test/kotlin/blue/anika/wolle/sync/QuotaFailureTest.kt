package blue.anika.wolle.sync

import blue.anika.wolle.ui.sharing.PeopleSearchState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaFailureTest {
    @Test
    fun quotaBodyIsRecognised() {
        assertTrue(isQuotaExceeded("""{"error":{"code":"quota_exceeded"}}"""))
        assertFalse(isQuotaExceeded("""{"error":{"code":"validation_error"}}"""))
    }

    @Test
    fun oneLetterAsksForMore() {
        assertTrue(PeopleSearchState(query = "a").needsMoreLetters)
        assertTrue(PeopleSearchState(query = " a ").needsMoreLetters)
        assertFalse(PeopleSearchState(query = "").needsMoreLetters)
        assertFalse(PeopleSearchState(query = "an").needsMoreLetters)
    }
}
