package blue.anika.wolle.ui.projects

import blue.anika.wolle.data.api.dto.WashingSymbols
import kotlinx.serialization.Serializable

/**
 * The text of the project editor that survives leaving it unsaved: the fields, tags, yarn choice
 * and step texts. Pictures, files and imports are not part of a draft.
 */
@Serializable
data class ProjectEditorDraft(
    val name: String = "",
    val category: String = "",
    val needles: String = "",
    val stitchSample: String = "",
    val description: String = "",
    val notes: String = "",
    val washingInstructions: String = "",
    val washingSymbols: WashingSymbols = WashingSymbols(),
    val otherMaterials: String = "",
    val tags: List<String> = emptyList(),
    val tagInput: String = "",
    val link: String = "",
    val status: String = "",
    val yarnIds: List<Int> = emptyList(),
    val steps: List<StepDraft> = emptyList(),
) {
    @Serializable
    data class StepDraft(val id: Int? = null, val title: String = "", val description: String = "")
}

internal fun ProjectEditorFormState.toDraft(): ProjectEditorDraft =
    ProjectEditorDraft(
        name = name,
        category = category,
        needles = needles,
        stitchSample = stitchSample,
        description = description,
        notes = notes,
        washingInstructions = washingInstructions,
        washingSymbols = washingSymbols,
        otherMaterials = otherMaterials,
        tags = tags,
        tagInput = tagInput,
        link = link,
        status = status,
        yarnIds = selectedYarnIds.sorted(),
        steps = steps.map { ProjectEditorDraft.StepDraft(it.id, it.title, it.description) },
    )

/**
 * The form with [draft]'s text on top. A step keeps the pictures of the loaded step with the same
 * id; a step the draft added has none yet.
 */
internal fun ProjectEditorFormState.withDraft(draft: ProjectEditorDraft): ProjectEditorFormState {
    val loadedSteps = steps.associateBy { it.id }
    return copy(
        name = draft.name,
        category = draft.category,
        needles = draft.needles,
        stitchSample = draft.stitchSample,
        description = draft.description,
        notes = draft.notes,
        washingInstructions = draft.washingInstructions,
        washingSymbols = draft.washingSymbols,
        otherMaterials = draft.otherMaterials,
        tags = draft.tags,
        tagInput = draft.tagInput,
        link = draft.link,
        status = draft.status.ifBlank { status },
        selectedYarnIds = draft.yarnIds.toSet(),
        steps =
            draft.steps.map { step ->
                val loaded = step.id?.let(loadedSteps::get)
                (loaded ?: ProjectEditorStep(id = step.id)).copy(
                    title = step.title,
                    description = step.description,
                )
            },
    )
}
