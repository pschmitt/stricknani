package blue.anika.wolle.ui.yarns

import blue.anika.wolle.data.api.dto.WashingSymbols
import kotlinx.serialization.Serializable

/** The text of the yarn editor that survives leaving it unsaved; pictures are not part of it. */
@Serializable
data class YarnEditorDraft(
    val name: String = "",
    val description: String = "",
    val brand: String = "",
    val colorway: String = "",
    val dyeLot: String = "",
    val fiberContent: String = "",
    val weightCategory: String = "",
    val recommendedNeedles: String = "",
    val weightGrams: String = "",
    val lengthMeters: String = "",
    val notes: String = "",
    val washingInstructions: String = "",
    val washingSymbols: WashingSymbols = WashingSymbols(),
    val link: String = "",
)

internal fun YarnEditorFormState.toDraft(): YarnEditorDraft =
    YarnEditorDraft(
        name = name,
        description = description,
        brand = brand,
        colorway = colorway,
        dyeLot = dyeLot,
        fiberContent = fiberContent,
        weightCategory = weightCategory,
        recommendedNeedles = recommendedNeedles,
        weightGrams = weightGrams,
        lengthMeters = lengthMeters,
        notes = notes,
        washingInstructions = washingInstructions,
        washingSymbols = washingSymbols,
        link = link,
    )

internal fun YarnEditorFormState.withDraft(draft: YarnEditorDraft): YarnEditorFormState =
    copy(
        name = draft.name,
        description = draft.description,
        brand = draft.brand,
        colorway = draft.colorway,
        dyeLot = draft.dyeLot,
        fiberContent = draft.fiberContent,
        weightCategory = draft.weightCategory,
        recommendedNeedles = draft.recommendedNeedles,
        weightGrams = draft.weightGrams,
        lengthMeters = draft.lengthMeters,
        notes = draft.notes,
        washingInstructions = draft.washingInstructions,
        washingSymbols = draft.washingSymbols,
        link = draft.link,
    )
