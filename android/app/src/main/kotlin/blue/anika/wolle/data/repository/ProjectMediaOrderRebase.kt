package blue.anika.wolle.data.repository

import blue.anika.wolle.data.api.dto.ProjectDto
import blue.anika.wolle.data.api.dto.ProjectWriteRequest
import blue.anika.wolle.data.api.dto.YarnDto
import blue.anika.wolle.data.api.dto.YarnWriteRequest

/**
 * The queued edit based on the version that our own media change (upload, delete or reorder)
 * produced, or null when anything else changed too.
 *
 * Changing media moves the project's concurrency timestamp, so an edit queued before would be
 * rejected as outdated although nobody else touched the project. Any other changed field can be a
 * remote edit and must keep the queued update's original precondition. Only what an edit can
 * overwrite counts: the favorite mark, the link's archive state and the sharing are not part of it.
 */
internal fun ProjectWriteRequest.rebaseExpectedUpdatedAtAfterMediaChange(
    before: ProjectDto,
    after: ProjectDto,
): ProjectWriteRequest? =
    takeIf {
            expectedUpdatedAt == before.updatedAt &&
                before.copy(
                    updatedAt = after.updatedAt,
                    images = after.images,
                    attachments = after.attachments,
                    isFavorite = after.isFavorite,
                    linkArchive = after.linkArchive,
                    owner = after.owner,
                    access = after.access,
                ) == after
        }
        ?.copy(expectedUpdatedAt = after.updatedAt)

/** Same as the project variant, for a yarn and its photos. */
internal fun YarnWriteRequest.rebaseExpectedUpdatedAtAfterMediaChange(
    before: YarnDto,
    after: YarnDto,
): YarnWriteRequest? =
    takeIf {
            expectedUpdatedAt == before.updatedAt &&
                before.copy(
                    updatedAt = after.updatedAt,
                    photos = after.photos,
                    isFavorite = after.isFavorite,
                    linkArchive = after.linkArchive,
                    owner = after.owner,
                    access = after.access,
                ) == after
        }
        ?.copy(expectedUpdatedAt = after.updatedAt)
