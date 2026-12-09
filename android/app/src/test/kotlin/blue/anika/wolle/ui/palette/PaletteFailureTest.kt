package blue.anika.wolle.ui.palette

import java.io.IOException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteFailureTest {
    @Test
    fun `a failed library read ends as failed instead of an empty list`() = runTest {
        val results = flow<PaletteData> { throw IOException("database closed") }.orFailed().toList()

        assertEquals(1, results.size)
        assertTrue(results.single().failed)
        assertTrue(results.single().all().isEmpty())
    }

    @Test
    fun `a working read passes through unchanged`() = runTest {
        val data = PaletteData()

        val results = flowOf(data).orFailed().toList()

        assertEquals(listOf(data), results)
        assertFalse(results.single().failed)
    }
}
