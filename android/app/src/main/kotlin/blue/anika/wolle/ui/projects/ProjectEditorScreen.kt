package blue.anika.wolle.ui.projects

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import blue.anika.wolle.R
import blue.anika.wolle.data.api.dto.ImageDto
import blue.anika.wolle.ui.common.DestructiveDeleteDialog
import blue.anika.wolle.ui.common.DiscardChangesDialog
import blue.anika.wolle.ui.common.EditorPhoto
import blue.anika.wolle.ui.common.EditorPhotoStrip
import blue.anika.wolle.ui.common.FeedbackKind
import blue.anika.wolle.ui.common.FieldLabel
import blue.anika.wolle.ui.common.MarkdownTextField
import blue.anika.wolle.ui.common.PhosphorIcons
import blue.anika.wolle.ui.common.PhotoEditHostProvider
import blue.anika.wolle.ui.common.PhotoEditTarget
import blue.anika.wolle.ui.common.PhotoEditorDialog
import blue.anika.wolle.ui.common.PhotoReorder
import blue.anika.wolle.ui.common.StagedPhoto
import blue.anika.wolle.ui.common.StagedRemovalList
import blue.anika.wolle.ui.common.StricknaniSnackbarHost
import blue.anika.wolle.ui.common.photoAutoScroll
import blue.anika.wolle.ui.common.rememberCameraDeniedNotifier
import blue.anika.wolle.ui.common.rememberPhotoCapture
import blue.anika.wolle.ui.common.rememberPhotoRemovalAnnouncer
import blue.anika.wolle.ui.common.showFeedback
import blue.anika.wolle.ui.common.urlHostOrNull
import blue.anika.wolle.ui.imports.EditorImportState
import blue.anika.wolle.ui.imports.readPickedImportFile
import java.io.File
import kotlinx.coroutines.launch

/**
 * First LazyColumn position of the steps (after details, photos, attachments, materials,
 * description and the steps header).
 */
private const val FIRST_STEP_ITEM = 7

/**
 * The project form, arranged so related things sit together and the common path needs no scrolling
 * back up: details, photos, attachments, materials (linked yarns, needles, stitch sample),
 * description and notes, then one card per step. Save is pinned to the bottom above the keyboard;
 * leaving with unsaved changes asks first; removing a step can be undone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectEditorScreen(
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
    onBack: () -> Unit,
    viewModel: ProjectEditorViewModel = hiltViewModel(),
) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    val reorderAvailable by viewModel.reorderAvailable.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val knownTags by viewModel.knownTags.collectAsStateWithLifecycle()
    val yarns by viewModel.yarns.collectAsStateWithLifecycle()
    val banner by viewModel.ownerBanner.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()
    val canDelete by viewModel.canDelete.collectAsStateWithLifecycle()
    val canEdit by viewModel.canEdit.collectAsStateWithLifecycle()
    // A reader (viewer, derived yarn) has no editor: a stale link or back stack leaves at once.
    LaunchedEffect(canEdit) { if (viewModel.isEditing && !canEdit) onBack() }
    val picksFromOwner by viewModel.picksFromOwner.collectAsStateWithLifecycle()
    val candidates by viewModel.candidates.collectAsStateWithLifecycle()
    val isDirty by viewModel.isDirty.collectAsStateWithLifecycle()
    val initialForm by viewModel.initialForm.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val importNotice by viewModel.importNotice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val amountLabel = stringResource(R.string.yarn_detail_field_amount)
    // The import is ready: its result fills this form's own fields.
    LaunchedEffect(importState) {
        val ready = importState as? EditorImportState.Ready ?: return@LaunchedEffect
        viewModel.applyImport(ready.draft) { preview ->
            projectImportNotes(context, preview.request.notes, preview.details)
        }
    }
    // Not saved across recreation: a delete prompt must never reappear by itself.
    var deleteRequestId by remember { mutableStateOf<Int?>(null) }
    // A new project's link: offer to import the pattern instead, once per link (as on the web).
    var importOfferUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var declinedImportUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val offerImport = { value: String ->
        val url = value.trim()
        if (
            urlHostOrNull(url) != null && url != declinedImportUrl && viewModel.offersLinkImport()
        ) {
            importOfferUrl = url
        }
    }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    val storedDraft by viewModel.restorableDraft.collectAsStateWithLifecycle()
    var showYarnPicker by rememberSaveable { mutableStateOf(false) }
    val isLoaded by viewModel.isLoaded.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nameFocus = remember { FocusRequester() }
    val detailsFocus = remember { FocusRequester() }
    val stitchSampleFocus = remember { FocusRequester() }
    val descriptionFocus = remember { FocusRequester() }
    val notesFocus = remember { FocusRequester() }
    val stepFocus = remember { FocusRequester() }
    val newStepFocus = remember { FocusRequester() }
    var newStepIndex by remember { mutableStateOf<Int?>(null) }
    val focusedStepId = viewModel.initialFocus?.let(ProjectEditorFocus::stepId)
    var initialFocusApplied by rememberSaveable { mutableStateOf(false) }
    val stepRemovedMessage = stringResource(R.string.project_editor_step_removed)
    val undoLabel = stringResource(R.string.common_undo)
    val announceRemoval = rememberPhotoRemovalAnnouncer(snackbarHostState)
    var photoEdit by remember { mutableStateOf<Triple<PhotoEditTarget, String, String>?>(null) }
    val editImage: (ImageDto) -> Unit = { image ->
        val projectId = viewModel.projectId
        val original = viewModel.imageUrl(image.url)
        if (projectId != null && original != null) {
            photoEdit =
                Triple(PhotoEditTarget.ProjectImage(projectId, image.id), original, image.altText)
        }
    }
    // A photo uploaded just now opens its editor at once.
    val photoToEdit by viewModel.photoToEdit.collectAsStateWithLifecycle()
    LaunchedEffect(photoToEdit) {
        photoToEdit?.let {
            editImage(it)
            viewModel.photoEditShown()
        }
    }
    photoEdit?.let { (target, url, altText) ->
        PhotoEditorDialog(
            target = target,
            imageUrl = url,
            altText = altText,
            onDismiss = { photoEdit = null },
            onSaved = { saved ->
                (target as? PhotoEditTarget.ProjectImage)?.let {
                    viewModel.imageEdited(
                        it.imageId,
                        saved.url,
                        saved.thumbnailUrl,
                        saved.altText,
                    )
                }
            },
        )
    }

    val leave = { if (isDirty && !saved) showDiscardDialog = true else onBack() }
    BackHandler(enabled = isDirty && !saved && !deleted) { showDiscardDialog = true }

    // Opened from a long-press on one detail section or step: scroll there once the project is
    // loaded and put the cursor in its first field.
    LaunchedEffect(isLoaded) {
        val focus = viewModel.initialFocus
        if (!isLoaded || initialFocusApplied || focus == null) return@LaunchedEffect
        initialFocusApplied = true
        val stepIndex = focusedStepId?.let { id -> form.steps.indexOfFirst { it.id == id } }
        val index = projectEditorItemIndex(focus, stepIndex) ?: return@LaunchedEffect
        listState.scrollToItem(index)
        withFrameNanos {}
        val requester =
            when {
                focusedStepId != null -> stepFocus
                focus == ProjectEditorFocus.STITCH_SAMPLE -> stitchSampleFocus
                focus == ProjectEditorFocus.DESCRIPTION -> descriptionFocus
                focus == ProjectEditorFocus.NOTES -> notesFocus
                focus == ProjectEditorFocus.DETAILS -> detailsFocus
                else -> null
            }
        requester?.let { runCatching { it.requestFocus() } }
    }
    // A freshly added step scrolls into view with the cursor in its title.
    LaunchedEffect(newStepIndex, form.steps.size) {
        val index = newStepIndex ?: return@LaunchedEffect
        if (index > form.steps.lastIndex) return@LaunchedEffect
        listState.animateScrollToItem(FIRST_STEP_ITEM + index)
        withFrameNanos {}
        runCatching { newStepFocus.requestFocus() }
        newStepIndex = null
    }
    var pickingStepIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    val titleImagePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            uris.forEach(viewModel::addTitleImage)
        }
    val stepImagePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            val index = pickingStepIndex
            if (index != null) uris.forEach { uri -> viewModel.addStepImage(index, uri) }
            pickingStepIndex = null
        }
    val titleCapture =
        rememberPhotoCapture(
            onPhoto = viewModel::addTitleImage,
            onPermissionDenied = rememberCameraDeniedNotifier(snackbarHostState),
        )
    val stepCapture =
        rememberPhotoCapture(
            onPhoto = { uri ->
                val index = pickingStepIndex
                if (index != null) viewModel.addStepImage(index, uri)
                pickingStepIndex = null
            },
            onPermissionDenied = rememberCameraDeniedNotifier(snackbarHostState),
        )
    val attachmentPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            uris.forEach(viewModel::addAttachment)
        }

    LaunchedEffect(saved) { if (saved) onSaved() }
    LaunchedEffect(deleted) { if (deleted) onDeleted() }
    PhotoEditHostProvider { hostModifier ->
        Scaffold(
            modifier = hostModifier,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { StricknaniSnackbarHost(snackbarHostState) },
            topBar = {
                ProjectEditorTopBar(
                    isEditing = viewModel.isEditing,
                    banner = banner,
                    canDelete = canDelete,
                    isSaving = isSaving,
                    onBack = leave,
                    onDelete = { deleteRequestId = viewModel.projectId },
                )
            },
            bottomBar = {
                ProjectEditorSaveBar(
                    isEditing = viewModel.isEditing,
                    isDirty = isDirty,
                    isSaving = isSaving,
                    removedImages = form.removedImageIds.size,
                    onSave = { viewModel.save(amountLabel) },
                    onCancel = leave,
                )
            },
        ) { innerPadding ->
            LazyColumn(
                modifier =
                    Modifier.fillMaxSize()
                        .padding(innerPadding)
                        .testTag("e2e-project-editor-form")
                        .photoAutoScroll(listState),
                state = listState,
                contentPadding =
                    PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 0: the import card (new projects) and the name, at the top like the title of the
                // project page.
                item {
                    ProjectEditorHeaderSection(
                        form = form,
                        isEditing = viewModel.isEditing,
                        hasStoredDraft = storedDraft != null,
                        importState = importState,
                        importNotice = importNotice,
                        importOffered = viewModel.offersImport(),
                        aiImports = viewModel.aiImports(),
                        allowLink = viewModel.allowsLinkImport(),
                        sharedLink = viewModel.sharedLink.orEmpty(),
                        onRestoreDraft = viewModel::restoreDraft,
                        onDiscardDraft = viewModel::discardDraft,
                        onStartImport = viewModel::startImport,
                        onStartText = viewModel::startTextImport,
                        onStartFile = { picked ->
                            scope.launch {
                                viewModel.startFileImport(
                                    readPickedImportFile(context.contentResolver, picked)
                                )
                            }
                        },
                        onFormChange = viewModel::updateForm,
                        nameFocus = nameFocus,
                    )
                }
                // 1: photos (add tile last), first like the gallery on the project page.
                item {
                    ProjectGallerySection(
                        form = form,
                        initialForm = initialForm,
                        reorderAvailable = reorderAvailable,
                        imageUrl = viewModel::imageUrl,
                        importThumbnailUrl = viewModel::importThumbnailUrl,
                        onRemoveExisting = { id ->
                            viewModel.removeExistingTitleImage(id)?.let(announceRemoval)
                        },
                        onRemoveNew = { index ->
                            viewModel.removeTitleImage(index)?.let(announceRemoval)
                        },
                        onEditImage = editImage,
                        onAddPhoto = { titleImagePicker.launch("image/*") },
                        onTakePhoto = titleCapture.launch.takeIf { titleCapture.available },
                        onMoveImage = viewModel::moveTitleImage,
                        onRestoreImage = viewModel::restoreTitleImage,
                        onToggleImportImage = viewModel::toggleImportImage,
                    )
                }
                // 2: pattern PDFs and other files, close to the photos (SNA-81).
                item {
                    ProjectAttachmentsSection(
                        form = form,
                        onRemove = viewModel::removeAttachment,
                        onToggleAsset = viewModel::toggleImportAsset,
                        onAdd = { attachmentPicker.launch("*/*") },
                    )
                }
                // 3: the details card: category, needles, stitch sample, tags, link.
                item {
                    ProjectDetailsSection(
                        form = form,
                        categoryNames = categories.map { it.name },
                        knownTags = knownTags,
                        onFormChange = viewModel::updateForm,
                        onLinkFocusLost = offerImport,
                        detailsFocus = detailsFocus,
                        stitchSampleFocus = stitchSampleFocus,
                    )
                }
                // 4: what you knit it with: linked yarns, then other materials.
                item {
                    ProjectMaterialsSection(
                        form = form,
                        yarns = yarns,
                        previewUrl = viewModel::previewUrl,
                        onUnlinkYarn = viewModel::toggleYarnSelected,
                        onPickYarns = { showYarnPicker = true },
                        onSetImportYarns = viewModel::setImportYarns,
                        onFormChange = viewModel::updateForm,
                    )
                }
                // 5: free text.
                item {
                    ProjectPatternSection(
                        form = form,
                        onFormChange = viewModel::updateForm,
                        descriptionFocus = descriptionFocus,
                        notesFocus = notesFocus,
                    )
                }
                // 6: steps header.
                item { ProjectStepsHeader() }
                projectEditorStepItems(
                    form = form,
                    initialForm = initialForm,
                    focusedStepId = focusedStepId,
                    stepFocus = stepFocus,
                    newStepIndex = newStepIndex,
                    newStepFocus = newStepFocus,
                    reorderAvailable = reorderAvailable,
                    imageUrl = viewModel::imageUrl,
                    importThumbnailUrl = viewModel::importThumbnailUrl,
                    onRemoveImportImage = viewModel::removeStepImportImage,
                    onUpdateStep = viewModel::updateStep,
                    onMoveStep = viewModel::moveStep,
                    onRemoveStep = { index, step ->
                        viewModel.removeStep(index)
                        scope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            val result =
                                snackbarHostState.showFeedback(
                                    message = stepRemovedMessage,
                                    kind = FeedbackKind.Info,
                                    actionLabel = undoLabel,
                                )
                            if (result == SnackbarResult.ActionPerformed) {
                                viewModel.insertStep(index, step)
                            }
                        }
                    },
                    onAddImage = { index ->
                        pickingStepIndex = index
                        stepImagePicker.launch("image/*")
                    },
                    onTakePhoto =
                        if (stepCapture.available) {
                            { index ->
                                pickingStepIndex = index
                                stepCapture.launch()
                            }
                        } else null,
                    onMoveStepImage = viewModel::moveStepImage,
                    onEditImage = editImage,
                    onRemoveExistingImage = { index, id ->
                        viewModel.removeExistingStepImage(index, id)?.let(announceRemoval)
                    },
                    onRemoveNewImage = { index, imageIndex ->
                        viewModel.removeStepImage(index, imageIndex)?.let(announceRemoval)
                    },
                    onRestoreImage = viewModel::restoreStepImage,
                )
                item {
                    ProjectAddStepButton {
                        viewModel.addStep()
                        newStepIndex = form.steps.size
                    }
                }
            }
        }
    }

    if (showYarnPicker) {
        YarnPickerSheet(
            yarns = yarns,
            selected = form.selectedYarnIds,
            previewUrl = viewModel::previewUrl,
            onToggle = viewModel::toggleYarnSelected,
            onDismiss = { showYarnPicker = false },
            ownerNote =
                if (picksFromOwner) {
                    if (candidates.offline) stringResource(R.string.yarn_picker_owner_offline)
                    else stringResource(R.string.yarn_picker_owner_yarns)
                } else null,
            onQueryChange = if (picksFromOwner) viewModel::searchYarnCandidates else null,
        )
    }

    if (showDiscardDialog) {
        DiscardChangesDialog(
            onKeepEditing = { showDiscardDialog = false },
            onDiscard = {
                showDiscardDialog = false
                viewModel.discardDraftOnLeave()
                onBack()
            },
        )
    }

    importOfferUrl?.let { url ->
        ProjectImportOfferDialog(
            aiImports = viewModel.aiImports(),
            onAccept = {
                importOfferUrl = null
                viewModel.startImport(url)
            },
            onDecline = {
                declinedImportUrl = url
                importOfferUrl = null
            },
        )
    }

    if (deleteRequestId != null) {
        DestructiveDeleteDialog(
            title = stringResource(R.string.project_editor_delete_dialog_title, form.name),
            text = stringResource(R.string.project_editor_delete_dialog_text),
            onConfirm = {
                val requested = deleteRequestId
                deleteRequestId = null
                if (requested != null) viewModel.delete(requested)
            },
            onDismiss = { deleteRequestId = null },
        )
    }
}

/** One instruction step: number badge, title, text, photos; reorder and remove in a menu. */
@Composable
internal fun StepEditorCard(
    number: Int,
    step: ProjectEditorStep,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    titleModifier: Modifier,
    imageUrl: (String) -> String?,
    importImageUrl: (String) -> String?,
    onRemoveImportImage: (String) -> Unit,
    onTitleChange: (String) -> Unit,
    onDescriptionChange: (String) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onAddImage: () -> Unit,
    onTakePhoto: (() -> Unit)?,
    reorder: PhotoReorder?,
    onEditExistingImage: (ImageDto) -> Unit,
    onRemoveExistingImage: (Int) -> Unit,
    onRemoveNewImage: (Int) -> Unit,
    stagedImages: List<StagedPhoto>,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        shape = MaterialTheme.shapes.large,
        colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("$number", style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text(
                    stringResource(R.string.project_editor_step_number, number),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription =
                                stringResource(R.string.project_editor_step_actions, number),
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.project_editor_move_step_up)) },
                            leadingIcon = { Icon(Icons.Filled.ArrowUpward, null) },
                            enabled = canMoveUp,
                            onClick = {
                                menuOpen = false
                                onMove(-1)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.project_editor_move_step_down)) },
                            leadingIcon = { Icon(Icons.Filled.ArrowDownward, null) },
                            enabled = canMoveDown,
                            onClick = {
                                menuOpen = false
                                onMove(1)
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    stringResource(R.string.project_editor_remove_step),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    PhosphorIcons.Trash,
                                    null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onRemove()
                            },
                        )
                    }
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(end = 12.dp, top = 6.dp),
            ) {
                OutlinedTextField(
                    value = step.title,
                    onValueChange = onTitleChange,
                    label = {
                        FieldLabel(
                            stringResource(R.string.project_editor_step_title_label),
                            PhosphorIcons.ListNumbers,
                        )
                    },
                    modifier = titleModifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Next,
                        ),
                )
                MarkdownTextField(
                    value = step.description,
                    onValueChange = onDescriptionChange,
                    label = stringResource(R.string.project_editor_step_description_label),
                    labelIcon = PhosphorIcons.TextAlignLeft,
                    minLines = 3,
                )
                EditorPhotoStrip(
                    photos =
                        step.existingImages.map { image ->
                            EditorPhoto(
                                key = "existing-${image.id}",
                                model = imageUrl(image.thumbnailUrl),
                                description = image.altText,
                                onRemove = { onRemoveExistingImage(image.id) },
                                onEdit = { onEditExistingImage(image) },
                            )
                        } +
                            step.images.mapIndexed { imageIndex, upload ->
                                EditorPhoto(
                                    key = "new-${upload.path}",
                                    model = File(upload.path),
                                    description = upload.fileName,
                                    onRemove = { onRemoveNewImage(imageIndex) },
                                )
                            } +
                            step.importImageUrls.map { url ->
                                EditorPhoto(
                                    key = "import-$url",
                                    model = importImageUrl(url),
                                    description = url.substringAfterLast('/'),
                                    onRemove = { onRemoveImportImage(url) },
                                )
                            },
                    addLabel = stringResource(R.string.editor_add_photo_short),
                    removeLabel = stringResource(R.string.project_editor_remove_image),
                    editLabel = stringResource(R.string.photo_edit_title),
                    onAdd = onAddImage,
                    takePhotoLabel = stringResource(R.string.photo_take),
                    onTakePhoto = onTakePhoto,
                    thumbnailSize = 84,
                    reorder = reorder,
                )
                StagedRemovalList(stagedImages)
            }
        }
    }
}

/** Editor sections a detail long-press can open; steps are addressed by their server ID. */
internal object ProjectEditorFocus {
    const val DETAILS = "details"
    const val ATTACHMENTS = "attachments"
    const val STITCH_SAMPLE = "stitch_sample"
    const val LINKED_YARNS = "linked_yarns"
    const val DESCRIPTION = "description"
    const val NOTES = "notes"

    fun step(id: Int): String = "step:$id"

    fun stepId(focus: String): Int? =
        if (focus.startsWith("step:")) focus.removePrefix("step:").toIntOrNull() else null
}

/**
 * LazyColumn position of a focus target in [ProjectEditorScreen]. Keep in sync with the items
 * there, which follow the project page: name 0, photos 1, attachments 2, details (category,
 * needles, stitch sample, tags, link) 3, materials (linked yarns, other materials) 4, description
 * and notes 5, steps header 6, then one item per step from [FIRST_STEP_ITEM]. [stepIndex] is the
 * step's index in the form, or null/-1 when the step is unknown (the steps header is used then).
 */
internal fun projectEditorItemIndex(focus: String, stepIndex: Int?): Int? =
    when {
        ProjectEditorFocus.stepId(focus) != null ->
            if (stepIndex != null && stepIndex >= 0) FIRST_STEP_ITEM + stepIndex
            else FIRST_STEP_ITEM - 1
        focus == ProjectEditorFocus.ATTACHMENTS -> 2
        focus == ProjectEditorFocus.DETAILS || focus == ProjectEditorFocus.STITCH_SAMPLE -> 3
        focus == ProjectEditorFocus.LINKED_YARNS -> 4
        focus == ProjectEditorFocus.DESCRIPTION || focus == ProjectEditorFocus.NOTES -> 5
        else -> null
    }
