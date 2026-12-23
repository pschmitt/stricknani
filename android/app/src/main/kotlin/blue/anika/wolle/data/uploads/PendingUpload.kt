package blue.anika.wolle.data.uploads

import kotlinx.serialization.Serializable

/** A copied local file that can safely outlive the picker activity and an offline edit. */
@Serializable
data class PendingUpload(
    val path: String,
    val fileName: String,
    val contentType: String = "application/octet-stream",
    val altText: String = "",
    val stepIndex: Int? = null,
) {
    /**
     * Sent as `Idempotency-Key`, so a resend after a lost response does not store the photo twice.
     * The UUID [PendingUploadStore] starts the file name with: it stays the same for as long as the
     * upload is queued, also for uploads queued by an older app version.
     */
    val idempotencyKey: String?
        get() = UPLOAD_ID.matchAt(path.substringAfterLast('/'), 0)?.value
}

// Not a private companion object: `serializer()` lives in the companion of a serializable class.
private val UPLOAD_ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
