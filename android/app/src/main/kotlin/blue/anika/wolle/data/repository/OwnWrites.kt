package blue.anika.wolle.data.repository

import blue.anika.wolle.data.api.dto.ProjectDto
import blue.anika.wolle.data.api.dto.ProjectStatus
import blue.anika.wolle.data.api.dto.ProjectWriteRequest
import blue.anika.wolle.data.api.dto.StepDto
import blue.anika.wolle.data.api.dto.StepWriteRequest
import blue.anika.wolle.data.api.dto.YarnDto
import blue.anika.wolle.data.api.dto.YarnWriteRequest
import blue.anika.wolle.data.db.entity.MutationEntityType
import blue.anika.wolle.data.db.entity.MutationOperation
import blue.anika.wolle.data.db.entity.PendingMutationEntity
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Recognises this device's own writes whose answer never arrived. */

/**
 * The names of the items whose create still waits in the queue. The server may have stored one
 * already, when only its answer got lost. A pulled item that is not cached and has such a name can
 * be that one, so it is held back while its placeholder is still shown: the create is sent again
 * with the same key and its answer replaces the placeholder.
 */
internal fun List<PendingMutationEntity>.waitingCreateNames(
    entityType: String,
    json: Json,
): Set<String> =
    filter {
            it.entityType == entityType &&
                it.operation == MutationOperation.CREATE &&
                it.localId < 0
        }
        .mapNotNull { create ->
            create.payloadJson?.let { payload ->
                runCatching {
                        if (entityType == MutationEntityType.PROJECT)
                            json.decodeFromString<ProjectWriteRequest>(payload).name
                        else json.decodeFromString<YarnWriteRequest>(payload).name
                    }
                    .getOrNull()
                    ?.trim()
            }
        }
        .toSet()

/** The edits in [sentJson] ([PendingMutationEntity.sentJson]), oldest first. */
internal inline fun <reified T> decodeSent(sentJson: String?, json: Json): List<T> =
    sentJson?.let { runCatching { json.decodeFromString<List<T>>(it) }.getOrNull() }.orEmpty()

/** [sentJson] with [request] added, or null when it is in there already. */
internal inline fun <reified T> sentWith(sentJson: String?, request: T, json: Json): String? {
    val sent = decodeSent<T>(sentJson, json)
    return if (request in sent) null
    else json.encodeToString((sent + request).takeLast(MAX_REMEMBERED_EDITS))
}

@PublishedApi internal const val MAX_REMEMBERED_EDITS = 5

/**
 * Whether [project] has exactly the content this edit writes. When an edit that was sent before
 * matches, the server applied it and only the answer got lost: nothing of anybody else would be
 * overwritten by the next edit. Fields the edit leaves alone (null) do not count, nor do photos,
 * files and the favorite mark, which an edit cannot overwrite.
 */
internal fun ProjectWriteRequest.isContentOf(project: ProjectDto): Boolean =
    sameText(name, project.name) &&
        sameText(category, project.category) &&
        sameText(needles, project.needles) &&
        sameText(stitchSample, project.stitchSample) &&
        sameText(description, project.description) &&
        sameText(notes, project.notes) &&
        (washingInstructions == null ||
            sameText(washingInstructions, project.washingInstructions)) &&
        (washingSymbols == null ||
            washingSymbols.takeUnless { it.isEmpty() } ==
                project.washingSymbols?.takeUnless { it.isEmpty() }) &&
        sameText(otherMaterials, project.otherMaterials) &&
        tags == project.tags &&
        sameText(link, project.link) &&
        isAiEnhanced == project.isAiEnhanced &&
        (status == null ||
            ProjectStatus.normalize(status) == ProjectStatus.normalize(project.status)) &&
        yarnIds.toSet() == project.yarnIds.toSet() &&
        sameSteps(steps, project.steps)

/** Same as the project variant, for a yarn. */
internal fun YarnWriteRequest.isContentOf(yarn: YarnDto): Boolean =
    sameText(name, yarn.name) &&
        sameText(description, yarn.description) &&
        sameText(brand, yarn.brand) &&
        sameText(colorway, yarn.colorway) &&
        sameText(dyeLot, yarn.dyeLot) &&
        sameText(fiberContent, yarn.fiberContent) &&
        sameText(weightCategory, yarn.weightCategory) &&
        sameText(recommendedNeedles, yarn.recommendedNeedles) &&
        weightGrams == yarn.weightGrams &&
        lengthMeters == yarn.lengthMeters &&
        sameText(notes, yarn.notes) &&
        (washingInstructions == null || sameText(washingInstructions, yarn.washingInstructions)) &&
        (washingSymbols == null ||
            washingSymbols.takeUnless { it.isEmpty() } ==
                yarn.washingSymbols?.takeUnless { it.isEmpty() }) &&
        sameText(link, yarn.link) &&
        isAiEnhanced == yarn.isAiEnhanced

/** The server trims text and stores blank text as none. */
private fun sameText(sent: String?, stored: String?): Boolean =
    sent?.trim().orEmpty() == stored?.trim().orEmpty()

private fun sameSteps(sent: List<StepWriteRequest>, stored: List<StepDto>): Boolean =
    sent.size == stored.size &&
        sent.zip(stored.sortedBy { it.stepNumber }).all { (step, saved) ->
            sameText(step.title, saved.title) && sameText(step.description, saved.description)
        }
