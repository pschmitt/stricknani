package blue.anika.wolle.ui.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import blue.anika.wolle.R
import blue.anika.wolle.data.api.dto.ImageDto
import blue.anika.wolle.data.db.entity.YarnEntity
import blue.anika.wolle.ui.common.CategorySelectField
import blue.anika.wolle.ui.common.DestructiveDeleteIcon
import blue.anika.wolle.ui.common.DraftRestoreBanner
import blue.anika.wolle.ui.common.EditorListRow
import blue.anika.wolle.ui.common.EditorPhoto
import blue.anika.wolle.ui.common.EditorPhotoStrip
import blue.anika.wolle.ui.common.EditorSaveBar
import blue.anika.wolle.ui.common.EditorSectionCard
import blue.anika.wolle.ui.common.FieldLabel
import blue.anika.wolle.ui.common.ImportAssetRow
import blue.anika.wolle.ui.common.ImportImagePicker
import blue.anika.wolle.ui.common.MarkdownTextField
import blue.anika.wolle.ui.common.NewBanner
import blue.anika.wolle.ui.common.NewBannerKind
import blue.anika.wolle.ui.common.OwnerBanner
import blue.anika.wolle.ui.common.OwnerBannerData
import blue.anika.wolle.ui.common.PhosphorIcons
import blue.anika.wolle.ui.common.PhotoReorder
import blue.anika.wolle.ui.common.ProjectStatusSelectField
import blue.anika.wolle.ui.common.StagedPhoto
import blue.anika.wolle.ui.common.StagedRemovalList
import blue.anika.wolle.ui.common.StickyNoteField
import blue.anika.wolle.ui.common.UrlTextField
import blue.anika.wolle.ui.common.WashingInstructionsCard
import blue.anika.wolle.ui.common.stagedPhotoLabel
import blue.anika.wolle.ui.imports.EditorImportState
import blue.anika.wolle.ui.imports.ImportLinkCard
import blue.anika.wolle.ui.imports.ImportNotice
import blue.anika.wolle.ui.imports.PickedImportFile
import blue.anika.wolle.ui.trash.UnsavedStatus
import blue.anika.wolle.ui.trash.saveBarState
import blue.anika.wolle.ui.trash.stagedRemovals
import blue.anika.wolle.ui.trash.unsavedStatus
import java.io.File

/**
 * The draft banner, the import card (new projects) and the name, at the top like the project page.
 */
@Composable
internal fun ProjectEditorHeaderSection(
    form: ProjectEditorFormState,
    isEditing: Boolean,
    hasStoredDraft: Boolean,
    importState: EditorImportState,
    importNotice: ImportNotice?,
    importOffered: Boolean,
    aiImports: Boolean,
    allowLink: Boolean,
    sharedLink: String,
    onRestoreDraft: () -> Unit,
    onDiscardDraft: () -> Unit,
    onStartImport: (String) -> Unit,
    onStartText: (String) -> Unit,
    onStartFile: (PickedImportFile) -> Unit,
    onFormChange: ((ProjectEditorFormState) -> ProjectEditorFormState) -> Unit,
    nameFocus: FocusRequester,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (hasStoredDraft) {
            DraftRestoreBanner(
                onRestore = onRestoreDraft,
                onDiscard = onDiscardDraft,
            )
        }
        if (!isEditing) {
            NewBanner(
                kind = NewBannerKind.Project,
                title = stringResource(R.string.new_banner_project_title),
                subtitle = stringResource(R.string.new_banner_project_subtitle),
            )
        }
        if (
            !isEditing &&
                (importOffered || importState !is EditorImportState.Idle || importNotice != null)
        ) {
            ImportLinkCard(
                yarn = false,
                state = importState,
                notice = importNotice,
                ai = aiImports,
                onStart = onStartImport,
                initialUrl = sharedLink,
                allowLink = allowLink,
                onStartText = onStartText,
                onStartFile = onStartFile,
            )
        }
        OutlinedTextField(
            value = form.name,
            onValueChange = { value ->
                onFormChange { it.copy(name = value) }
            },
            label = {
                FieldLabel(
                    stringResource(R.string.project_editor_name_label),
                    PhosphorIcons.Hoodie,
                )
            },
            modifier =
                Modifier.fillMaxWidth()
                    .focusRequester(nameFocus)
                    .testTag("e2e-project-editor-name"),
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
        )
    }
}

/** The photos (add tile last), first like the gallery on the project page. */
@Composable
internal fun ProjectGallerySection(
    form: ProjectEditorFormState,
    initialForm: ProjectEditorFormState,
    reorderAvailable: Boolean,
    imageUrl: (String) -> String?,
    importThumbnailUrl: (String) -> String?,
    onRemoveExisting: (Int) -> Unit,
    onRemoveNew: (Int) -> Unit,
    onEditImage: (ImageDto) -> Unit,
    onAddPhoto: () -> Unit,
    onTakePhoto: (() -> Unit)?,
    onMoveImage: (Int, Int) -> Unit,
    onRestoreImage: (Int) -> Unit,
    onToggleImportImage: (String) -> Unit,
) {
    EditorSectionCard(
        title = stringResource(R.string.editor_section_gallery),
        icon = PhosphorIcons.Images,
    ) {
        val removeLabel = stringResource(R.string.project_editor_remove_image)
        EditorPhotoStrip(
            photos =
                form.existingTitleImages.map { image ->
                    EditorPhoto(
                        key = "existing-${image.id}",
                        model = imageUrl(image.thumbnailUrl),
                        description = image.altText,
                        onRemove = {
                            onRemoveExisting(image.id)
                        },
                        onEdit = { onEditImage(image) },
                    )
                } +
                    form.titleImages.mapIndexed { index, upload ->
                        EditorPhoto(
                            key = "new-${upload.path}",
                            model = File(upload.path),
                            description = upload.fileName,
                            onRemove = {
                                onRemoveNew(index)
                            },
                        )
                    },
            addLabel = stringResource(R.string.editor_add_photo_short),
            removeLabel = removeLabel,
            editLabel = stringResource(R.string.photo_edit_title),
            onAdd = { onAddPhoto() },
            takePhotoLabel = stringResource(R.string.photo_take),
            onTakePhoto = onTakePhoto,
            reorder =
                if (reorderAvailable) {
                    PhotoReorder(form.existingTitleImages.size) { from, to ->
                        onMoveImage(from, to)
                    }
                } else null,
        )
        StagedRemovalList(
            photos =
                stagedRemovals(
                        initialForm.existingTitleImages,
                        form.removedImageIds,
                    ) {
                        it.id
                    }
                    .map { image ->
                        StagedPhoto(
                            key = "title-${image.id}",
                            model = imageUrl(image.thumbnailUrl),
                            label =
                                stagedPhotoLabel(
                                    image.altText,
                                    initialForm.existingTitleImages.indexOf(image) + 1,
                                ),
                            onUndo = { onRestoreImage(image.id) },
                        )
                    },
            modifier = Modifier.padding(top = 12.dp),
        )
        // Pictures the import found: tick the ones to keep.
        if (form.importImageUrls.isNotEmpty()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Text(
                    stringResource(R.string.import_pick_photos),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ImportImagePicker(
                    urls = form.importImageUrls,
                    selected = form.selectedImportImages,
                    onToggle = onToggleImportImage,
                    thumbnailUrl = importThumbnailUrl,
                )
            }
        }
    }
}

/** Pattern PDFs and other files, close to the photos. */
@Composable
internal fun ProjectAttachmentsSection(
    form: ProjectEditorFormState,
    onRemove: (Int) -> Unit,
    onToggleAsset: (String) -> Unit,
    onAdd: () -> Unit,
) {
    EditorSectionCard(
        title = stringResource(R.string.project_editor_attachments_label),
        icon = PhosphorIcons.Paperclip,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val removeLabel = stringResource(R.string.project_editor_remove_attachment)
            form.attachments.forEachIndexed { index, attachment ->
                EditorListRow(
                    leading = {
                        Icon(
                            Icons.Filled.InsertDriveFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    title = attachment.fileName,
                    subtitle = null,
                    removeLabel = removeLabel,
                    onRemove = { onRemove(index) },
                )
            }
            // Diagrams and PDFs the import found: tick the ones to keep.
            if (form.importAssets.isNotEmpty()) {
                Text(
                    stringResource(R.string.import_pick_assets),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                form.importAssets.forEach { asset ->
                    ImportAssetRow(
                        asset = asset,
                        selected = asset.url in form.selectedImportAssets,
                        onToggle = { onToggleAsset(asset.url) },
                    )
                }
            }
            OutlinedButton(
                onClick = { onAdd() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(stringResource(R.string.project_editor_add_attachment))
            }
        }
    }
}

/** The details card: status, category, needles, stitch sample, tags, link. */
@Composable
internal fun ProjectDetailsSection(
    form: ProjectEditorFormState,
    categoryNames: List<String>,
    knownTags: List<TagCount>,
    onFormChange: ((ProjectEditorFormState) -> ProjectEditorFormState) -> Unit,
    onLinkFocusLost: (String) -> Unit,
    detailsFocus: FocusRequester,
    stitchSampleFocus: FocusRequester,
) {
    EditorSectionCard(
        title = stringResource(R.string.editor_section_project_details),
        icon = PhosphorIcons.Info,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ProjectStatusSelectField(
                value = form.status,
                onValueChange = { value ->
                    onFormChange { it.copy(status = value) }
                },
                label = stringResource(R.string.project_editor_status_label),
                labelIcon = Icons.Outlined.Flag,
            )
            CategorySelectField(
                value = form.category,
                onValueChange = { value ->
                    onFormChange { it.copy(category = value) }
                },
                label = stringResource(R.string.common_field_category),
                labelIcon = PhosphorIcons.FolderSimple,
                categories = categoryNames,
                modifier = Modifier.focusRequester(detailsFocus),
            )
            OutlinedTextField(
                value = form.needles,
                onValueChange = { value ->
                    onFormChange { it.copy(needles = value) }
                },
                label = {
                    FieldLabel(
                        stringResource(R.string.common_field_needles),
                        PhosphorIcons.Needle,
                    )
                },
                placeholder = {
                    Text(stringResource(R.string.project_editor_needles_hint))
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            )
            // Stitch samples are often several lines (stitches, rows, needle,
            // washed or not): the shared Markdown editor, one line break per line.
            MarkdownTextField(
                value = form.stitchSample,
                onValueChange = { value ->
                    onFormChange { it.copy(stitchSample = value) }
                },
                label = stringResource(R.string.common_field_stitch_sample),
                labelIcon = PhosphorIcons.Ruler,
                fieldModifier = Modifier.focusRequester(stitchSampleFocus),
                minLines = 2,
                keepLineBreaks = true,
            )
            TagChipField(
                tags = form.tags,
                text = form.tagInput,
                suggestions =
                    remember(knownTags, form.tagInput, form.tags) {
                        suggestTags(knownTags, form.tagInput, form.tags)
                    },
                onPickSuggestion = { tag ->
                    onFormChange { it.withPickedTag(tag) }
                },
                onTextChange = { value, commitAll ->
                    onFormChange { it.withTagText(value, commitAll) }
                },
                onRemove = { index ->
                    onFormChange { it.withoutTag(index) }
                },
                onBackspaceInEmptyField = {
                    onFormChange { it.withoutLastTagIfInputEmpty() }
                },
            )
            UrlTextField(
                value = form.link,
                onValueChange = { value ->
                    onFormChange { it.copy(link = value) }
                },
                label = stringResource(R.string.project_editor_link_label),
                labelIcon = PhosphorIcons.Link,
                modifier = Modifier.fillMaxWidth(),
                onFocusLost = onLinkFocusLost,
            )
        }
    }
}

/** What you knit it with: linked yarns, then other materials and washing. */
@Composable
internal fun ProjectMaterialsSection(
    form: ProjectEditorFormState,
    yarns: List<YarnEntity>,
    previewUrl: (YarnEntity) -> String?,
    onUnlinkYarn: (Int) -> Unit,
    onPickYarns: () -> Unit,
    onSetImportYarns: (List<ImportYarnReview>) -> Unit,
    onFormChange: ((ProjectEditorFormState) -> ProjectEditorFormState) -> Unit,
) {
    EditorSectionCard(
        title = stringResource(R.string.editor_section_materials),
        icon = PhosphorIcons.Needle,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val linked = yarns.filter { it.id in form.selectedYarnIds }
            linked.forEach { yarn ->
                EditorListRow(
                    leading = {
                        YarnThumbnail(previewUrl(yarn), size = 40)
                    },
                    title = yarn.name,
                    subtitle = yarnSubtitle(yarn),
                    removeLabel =
                        stringResource(
                            R.string.project_editor_unlink_yarn,
                            yarn.name,
                        ),
                    onRemove = { onUnlinkYarn(yarn.id) },
                )
            }
            if (linked.isEmpty()) {
                Text(
                    stringResource(R.string.project_editor_no_yarns_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (yarns.isNotEmpty()) {
                OutlinedButton(
                    onClick = { onPickYarns() },
                    modifier = Modifier.fillMaxWidth().testTag("project-editor-pick-yarns"),
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text(stringResource(R.string.project_editor_add_yarn))
                }
            }
            // The yarns the pattern names: from the stash, new, or left out.
            if (form.importYarns.isNotEmpty()) {
                ProjectImportYarns(
                    review = ProjectImportReview(form.importYarns),
                    onReview = { onSetImportYarns(it.yarns) },
                    stash = yarns,
                    previewUrl = previewUrl,
                    showExtras = false,
                )
            }
            // Other materials go under the linked yarns, as on the project page.
            MarkdownTextField(
                value = form.otherMaterials,
                onValueChange = { value ->
                    onFormChange { it.copy(otherMaterials = value) }
                },
                label = stringResource(R.string.common_field_other_materials),
                labelIcon = PhosphorIcons.Scissors,
                modifier = Modifier.padding(top = 4.dp),
                minLines = 2,
                keepLineBreaks = true,
            )
            WashingInstructionsCard(
                value = form.washingInstructions,
                symbols = form.washingSymbols,
                onSymbolsChange = { value ->
                    onFormChange { it.copy(washingSymbols = value) }
                },
                onValueChange = { value ->
                    onFormChange { it.copy(washingInstructions = value) }
                },
            )
        }
    }
}

/** Free text: pattern notes and the sticky note. */
@Composable
internal fun ProjectPatternSection(
    form: ProjectEditorFormState,
    onFormChange: ((ProjectEditorFormState) -> ProjectEditorFormState) -> Unit,
    descriptionFocus: FocusRequester,
    notesFocus: FocusRequester,
) {
    EditorSectionCard(
        title = stringResource(R.string.editor_section_pattern),
        icon = PhosphorIcons.NotePencil,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MarkdownTextField(
                value = form.description,
                onValueChange = { value ->
                    onFormChange { it.copy(description = value) }
                },
                label = stringResource(R.string.project_detail_pattern_notes_title),
                labelIcon = PhosphorIcons.TextAlignLeft,
                fieldModifier =
                    Modifier.focusRequester(descriptionFocus)
                        .testTag("e2e-project-editor-description"),
                minLines = 4,
            )
            StickyNoteField(
                value = form.notes,
                onValueChange = { value ->
                    onFormChange { it.copy(notes = value) }
                },
                label = stringResource(R.string.project_detail_notes_title),
                labelIcon = PhosphorIcons.NotePencil,
                fieldModifier = Modifier.focusRequester(notesFocus),
                minLines = 3,
            )
        }
    }
}

/** The "Steps" heading above the step cards. */
@Composable
internal fun ProjectStepsHeader(modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
    ) {
        Icon(
            PhosphorIcons.ListNumbers,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            stringResource(R.string.editor_section_steps),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** Adds an empty step at the end. */
@Composable
internal fun ProjectAddStepButton(onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(vertical = 14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            Icons.Filled.Add,
            contentDescription = null,
            modifier = Modifier.padding(end = 8.dp),
        )
        Text(stringResource(R.string.project_editor_add_step))
    }
}

/** One card per step; the steps follow the "Steps" heading in the editor's list. */
internal fun LazyListScope.projectEditorStepItems(
    form: ProjectEditorFormState,
    initialForm: ProjectEditorFormState,
    focusedStepId: Int?,
    stepFocus: FocusRequester,
    newStepIndex: Int?,
    newStepFocus: FocusRequester,
    reorderAvailable: Boolean,
    imageUrl: (String) -> String?,
    importThumbnailUrl: (String) -> String?,
    onRemoveImportImage: (Int, String) -> Unit,
    onUpdateStep: (Int, (ProjectEditorStep) -> ProjectEditorStep) -> Unit,
    onMoveStep: (Int, Int) -> Unit,
    onRemoveStep: (Int, ProjectEditorStep) -> Unit,
    onAddImage: (Int) -> Unit,
    onTakePhoto: ((Int) -> Unit)?,
    onMoveStepImage: (Int, Int, Int) -> Unit,
    onEditImage: (ImageDto) -> Unit,
    onRemoveExistingImage: (Int, Int) -> Unit,
    onRemoveNewImage: (Int, Int) -> Unit,
    onRestoreImage: (Int, Int) -> Unit,
) {
    itemsIndexed(form.steps, key = { index, step -> step.id ?: "new-step-$index" }) { index, step ->
        StepEditorCard(
            number = index + 1,
            step = step,
            canMoveUp = index > 0,
            canMoveDown = index < form.steps.lastIndex,
            titleModifier =
                Modifier.let {
                        if (step.id != null && step.id == focusedStepId) {
                            it.focusRequester(stepFocus)
                        } else it
                    }
                    .let {
                        if (index == newStepIndex) it.focusRequester(newStepFocus) else it
                    },
            imageUrl = imageUrl,
            importImageUrl = importThumbnailUrl,
            onRemoveImportImage = { url ->
                onRemoveImportImage(index, url)
            },
            onTitleChange = { value ->
                onUpdateStep(index) { it.copy(title = value) }
            },
            onDescriptionChange = { value ->
                onUpdateStep(index) { it.copy(description = value) }
            },
            onMove = { direction -> onMoveStep(index, direction) },
            onRemove = { onRemoveStep(index, step) },
            onAddImage = { onAddImage(index) },
            onTakePhoto = onTakePhoto?.let { take -> { take(index) } },
            reorder =
                if (reorderAvailable) {
                    PhotoReorder(step.existingImages.size, firstIsCover = false) { from, to ->
                        onMoveStepImage(index, from, to)
                    }
                } else null,
            onEditExistingImage = onEditImage,
            onRemoveExistingImage = { id ->
                onRemoveExistingImage(index, id)
            },
            onRemoveNewImage = { imageIndex ->
                onRemoveNewImage(index, imageIndex)
            },
            stagedImages =
                run {
                    val initialImages =
                        initialForm.steps
                            .firstOrNull { it.id != null && it.id == step.id }
                            ?.existingImages
                            .orEmpty()
                    stagedRemovals(initialImages, form.removedImageIds) { it.id }
                        .map { image ->
                            StagedPhoto(
                                key = "step-${image.id}",
                                model = imageUrl(image.thumbnailUrl),
                                label =
                                    stagedPhotoLabel(
                                        image.altText,
                                        initialImages.indexOf(image) + 1,
                                    ),
                                onUndo = {
                                    onRestoreImage(index, image.id)
                                },
                            )
                        }
                },
        )
    }
}

/** The editor's top bar: back, title, delete (existing projects) and the owner chip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectEditorTopBar(
    isEditing: Boolean,
    banner: OwnerBannerData?,
    canDelete: Boolean,
    isSaving: Boolean,
    onBack: () -> Unit,
    onDelete: () -> Unit,
) {
    Column {
        TopAppBar(
            title = {
                Text(
                    stringResource(
                        if (isEditing) R.string.project_editor_title_edit
                        else R.string.project_new_label
                    )
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                    )
                }
            },
            actions = {
                if (isEditing && canDelete) {
                    IconButton(
                        onClick = { onDelete() },
                        enabled = !isSaving,
                    ) {
                        DestructiveDeleteIcon(
                            contentDescription =
                                stringResource(R.string.project_editor_delete_description)
                        )
                    }
                }
            },
        )
        banner?.let {
            OwnerBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
}

/** The pinned save row: unsaved status or "All changes saved", Cancel and Save. */
@Composable
internal fun ProjectEditorSaveBar(
    isEditing: Boolean,
    isDirty: Boolean,
    isSaving: Boolean,
    removedImages: Int,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    EditorSaveBar(
        isSaving = isSaving,
        onSave = onSave,
        onCancel = onCancel,
        allSaved = saveBarState(isEditing, isDirty, isSaving).allSaved,
        statusText =
            when (unsavedStatus(isDirty, isSaving, removedImages)) {
                UnsavedStatus.Plain -> stringResource(R.string.editor_unsaved_changes)
                UnsavedStatus.WithRemovals ->
                    stringResource(R.string.editor_unsaved_changes_removals)
                null -> null
            },
    )
}

/** "Import this pattern instead?" after a link was typed into a new project. */
@Composable
internal fun ProjectImportOfferDialog(
    aiImports: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(stringResource(R.string.project_editor_import_offer_title)) },
        text = {
            Text(
                stringResource(
                    if (aiImports) R.string.project_editor_import_offer_text_ai
                    else R.string.project_editor_import_offer_text
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = onAccept,
                modifier = Modifier.testTag("project-editor-import-offer-accept"),
            ) {
                Text(stringResource(R.string.project_editor_import_offer_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline) {
                Text(stringResource(R.string.project_editor_import_offer_decline))
            }
        },
    )
}
