package blue.anika.wolle

import android.content.Context
import android.content.Intent
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * [MainActivity] is exported (launcher and web links), so any app can send it an intent with one of
 * the app's own notification actions: open an export file (and have it granted read access), an
 * import draft, a synced list. The app's own notifications therefore carry a secret nonce that
 * only this installation knows; [MainActivity] ignores those actions without it.
 *
 * The nonce is generated once per installation and kept in private storage, not per process: a
 * notification posted before the process died is still on the shelf afterwards and must keep
 * working when it is tapped.
 */
object IntentGuard {
    const val EXTRA_NONCE = "blue.anika.wolle.extra.NONCE"
    private const val PREFS = "intent_guard"
    private const val KEY = "nonce"
    private const val MIN_LENGTH = 32

    /** This installation's nonce; created on first use. */
    @Synchronized
    fun nonce(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY, null)
        if (existing != null && existing.length >= MIN_LENGTH) return existing
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val created = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        prefs.edit().putString(KEY, created).apply()
        return created
    }

    /** Whether [intent] was built by this installation (see [withIntentNonce]). */
    fun isTrusted(context: Context, intent: Intent?): Boolean =
        matches(nonce(context), intent?.getStringExtra(EXTRA_NONCE))

    /** Constant-time comparison; false for a missing nonce. */
    fun matches(expected: String, actual: String?): Boolean =
        actual != null &&
            MessageDigest.isEqual(
                expected.toByteArray(Charsets.UTF_8),
                actual.toByteArray(Charsets.UTF_8),
            )

    /** Marks an intent for one of the app's own notifications. */
    fun Intent.withIntentNonce(context: Context): Intent = putExtra(EXTRA_NONCE, nonce(context))
}
