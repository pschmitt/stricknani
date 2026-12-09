package blue.anika.wolle.data.drafts

import blue.anika.wolle.ui.projects.ProjectEditorDraft
import blue.anika.wolle.ui.projects.ProjectEditorFormState
import blue.anika.wolle.ui.projects.ProjectEditorStep
import blue.anika.wolle.ui.projects.toDraft
import blue.anika.wolle.ui.projects.withDraft
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

private class MemoryStore : EditorDraftStore {
    val map = mutableMapOf<String, String>()

    override fun load(key: String) = map[key]

    override fun save(key: String, json: String) {
        map[key] = json
    }

    override fun clear(key: String) {
        map.remove(key)
    }

    override fun clearAll() = map.clear()
}

@OptIn(ExperimentalCoroutinesApi::class)
class EditorDraftControllerTest {
    private val key = editorDraftKey(7, "project", 3)

    private fun controller(scope: TestScope, store: EditorDraftStore, k: String? = key) =
        EditorDraftController(scope.backgroundScope, store, k, ProjectEditorDraft.serializer())

    @Test
    fun `a stored draft that differs from the loaded form is offered`() = runTest {
        val store = MemoryStore()
        val stored = ProjectEditorDraft(name = "Socks")
        store.save(key, Json.encodeToString(ProjectEditorDraft.serializer(), stored))
        val c = controller(this, store)
        c.offerStored(ProjectEditorDraft(name = "Old"))
        assertEquals(stored, c.pending.value)
        assertEquals(stored, c.takePending())
        assertNull(c.pending.value)
    }

    @Test
    fun `a stored draft equal to the loaded form is dropped`() = runTest {
        val store = MemoryStore()
        val same = ProjectEditorDraft(name = "Same")
        store.save(key, Json.encodeToString(ProjectEditorDraft.serializer(), same))
        val c = controller(this, store)
        c.offerStored(same)
        assertNull(c.pending.value)
        assertNull(store.load(key))
    }

    @Test
    fun `discard and finish remove the draft`() = runTest {
        val store = MemoryStore()
        store.save(
            key,
            Json.encodeToString(ProjectEditorDraft.serializer(), ProjectEditorDraft("A")),
        )
        val c = controller(this, store)
        c.offerStored(ProjectEditorDraft())
        assertNotNull(c.pending.value)
        c.discard()
        assertNull(store.load(key))
        assertNull(c.pending.value)
    }

    @Test
    fun `edits are written after a pause and cleared when equal to the loaded form`() = runTest {
        val store = MemoryStore()
        val c = controller(this, store)
        val current = MutableStateFlow(ProjectEditorDraft())
        val loaded = MutableStateFlow(ProjectEditorDraft())
        c.track(current, loaded, MutableStateFlow(true))
        runCurrent()
        current.value = ProjectEditorDraft(name = "Hat")
        advanceTimeBy(1_000)
        runCurrent()
        assertNotNull(store.load(key))
        current.value = ProjectEditorDraft()
        advanceTimeBy(1_000)
        runCurrent()
        assertNull(store.load(key))
        c.finish()
        current.value = ProjectEditorDraft(name = "After")
        advanceTimeBy(1_000)
        runCurrent()
        assertNull(store.load(key))
    }

    @Test
    fun `no signed-in account means no draft`() = runTest {
        val store = MemoryStore()
        val c = controller(this, store, k = null)
        c.offerStored(ProjectEditorDraft())
        assertNull(c.pending.value)
    }

    @Test
    fun `restoring a draft keeps the pictures of steps that still exist`() {
        val form =
            ProjectEditorFormState(
                name = "Old",
                steps = listOf(ProjectEditorStep(id = 5, title = "Cast on")),
            )
        val draft =
            form
                .copy(
                    name = "New",
                    steps =
                        listOf(
                            ProjectEditorStep(id = 5, title = "Cast on 40"),
                            ProjectEditorStep(title = "Knit"),
                        ),
                )
                .toDraft()
        val restored = form.withDraft(draft)
        assertEquals("New", restored.name)
        assertEquals(listOf("Cast on 40", "Knit"), restored.steps.map { it.title })
        assertEquals(listOf<Int?>(5, null), restored.steps.map { it.id })
    }
}
