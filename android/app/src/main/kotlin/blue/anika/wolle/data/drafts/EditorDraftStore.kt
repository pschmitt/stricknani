package blue.anika.wolle.data.drafts

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Where the editors keep their unsaved text, one JSON snapshot per account and resource (the key
 * carries the account id, so another account never sees it). Cleared on sign-out. Only text lives
 * here: pictures, files and imports are not part of a draft.
 */
interface EditorDraftStore {
    fun load(key: String): String?

    fun save(key: String, json: String)

    fun clear(key: String)

    fun clearAll()
}

@Singleton
class SharedPreferencesEditorDraftStore @Inject constructor(@ApplicationContext context: Context) :
    EditorDraftStore {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("editor_drafts", Context.MODE_PRIVATE)

    override fun load(key: String): String? = prefs.getString(key, null)

    override fun save(key: String, json: String) {
        prefs.edit().putString(key, json).apply()
    }

    override fun clear(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun clearAll() {
        prefs.edit().clear().apply()
    }
}

/** The key of a draft: account, kind (`project` or `yarn`) and the resource id or `new`. */
fun editorDraftKey(userId: Long, kind: String, id: Int?): String = "$userId:$kind:${id ?: "new"}"
