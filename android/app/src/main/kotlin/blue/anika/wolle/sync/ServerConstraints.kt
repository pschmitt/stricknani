package blue.anika.wolle.sync

import androidx.work.Constraints
import androidx.work.NetworkType

/** Where the server of this session runs. */
interface ServerLocation {
    /** The app uses the server inside the app (T130, `LocalServer`) instead of a remote one. */
    val isLocalMode: Boolean
}

/**
 * What background work that talks to the server has to wait for: a network, unless the server runs
 * on this phone. Read when the work is enqueued, because the mode can change with the account.
 */
fun ServerLocation.serverConstraints(): Constraints =
    if (isLocalMode) Constraints.NONE
    else Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
