package blue.anika.wolle.data.drafts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * Persists one editor's unsaved text ([D], a serializable snapshot of the form's text fields) and
 * offers it back when the editor opens again: [pending] is the stored draft that differs from the
 * loaded form, until the user restores or discards it. Nothing is written while it is pending, and
 * nothing at all without an [key] (no signed-in account).
 */
class EditorDraftController<D : Any>(
    private val scope: CoroutineScope,
    private val store: EditorDraftStore,
    private val key: String?,
    private val serializer: KSerializer<D>,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _pending = MutableStateFlow<D?>(null)
    val pending: StateFlow<D?> = _pending.asStateFlow()

    private var writesEnabled = true

    /**
     * Reads the stored draft after the form loaded; it is offered only if it differs from [loaded].
     */
    fun offerStored(loaded: D) {
        val raw = key?.let(store::load) ?: return
        val stored =
            runCatching { json.decodeFromString(serializer, raw) }.getOrNull()
                ?: return clear().let {}
        if (stored == loaded) clear() else _pending.value = stored
    }

    /** Takes the pending draft (the user chose Restore); writing resumes. */
    fun takePending(): D? = _pending.value.also { _pending.value = null }

    /** The user chose Discard: the stored draft goes. */
    fun discard() {
        _pending.value = null
        clear()
    }

    /** Saved, or left for good: the draft goes and nothing is written again. */
    fun finish() {
        writesEnabled = false
        _pending.value = null
        clear()
    }

    private fun clear() {
        key?.let(store::clear)
    }

    /** Writes [current] shortly after it changes, or removes the draft when it equals [loaded]. */
    @OptIn(FlowPreview::class)
    fun track(current: Flow<D>, loaded: Flow<D>, isLoaded: Flow<Boolean>) {
        val k = key ?: return
        scope.launch {
            kotlinx.coroutines.flow
                .combine(current, loaded, isLoaded) { c, l, ready -> Triple(c, l, ready) }
                .debounce(WRITE_DEBOUNCE_MILLIS)
                .collect { (c, l, ready) ->
                    if (!ready || !writesEnabled || _pending.value != null) return@collect
                    if (c == l) store.clear(k)
                    else store.save(k, json.encodeToString(serializer, c))
                }
        }
    }

    private companion object {
        const val WRITE_DEBOUNCE_MILLIS = 400L
    }
}
