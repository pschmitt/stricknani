package blue.anika.wolle

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An intent without this installation's nonce must not drive MainActivity's notification actions.
 */
class IntentGuardTest {
    private val nonce = "a".repeat(43)

    @Test
    fun `the right nonce is accepted`() {
        assertTrue(IntentGuard.matches(nonce, nonce))
    }

    @Test
    fun `a missing, empty or different nonce is rejected`() {
        assertFalse(IntentGuard.matches(nonce, null))
        assertFalse(IntentGuard.matches(nonce, ""))
        assertFalse(IntentGuard.matches(nonce, "a".repeat(42) + "b"))
        assertFalse(IntentGuard.matches(nonce, nonce + "a"))
    }
}
