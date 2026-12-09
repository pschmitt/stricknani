package blue.anika.wolle.ui.yarns

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import blue.anika.wolle.R
import blue.anika.wolle.ui.common.DestructiveDeleteDialog
import blue.anika.wolle.ui.common.DestructiveDeleteIcon
import blue.anika.wolle.ui.common.DiscardChangesDialog
import blue.anika.wolle.ui.common.DraftRestoreBanner
import blue.anika.wolle.ui.common.EditorPhoto
import blue.anika.wolle.ui.common.EditorPhotoStrip
import blue.anika.wolle.ui.common.EditorSaveBar
import blue.anika.wolle.ui.common.EditorSectionCard
import blue.anika.wolle.ui.common.FieldLabel
import blue.anika.wolle.ui.common.ImportImagePicker
import blue.anika.wolle.ui.common.MarkdownTextField
import blue.anika.wolle.ui.common.NewBanner
import blue.anika.wolle.ui.common.NewBannerKind
import blue.anika.wolle.ui.common.OwnerBanner
import blue.anika.wolle.ui.common.PhosphorIcons
import blue.anika.wolle.ui.common.PhotoEditHostProvider
import blue.anika.wolle.ui.common.PhotoEditTarget
import blue.anika.wolle.ui.common.PhotoEditorDialog
import blue.anika.wolle.ui.common.PhotoReorder
import blue.anika.wolle.ui.common.StagedPhoto
import blue.anika.wolle.ui.common.StagedRemovalList
import blue.anika.wolle.ui.common.StickyNoteField
import blue.anika.wolle.ui.common.StricknaniSnackbarHost
import blue.anika.wolle.ui.common.SuggestionTextField
import blue.anika.wolle.ui.common.UrlTextField
import blue.anika.wolle.ui.common.WashingInstructionsCard
import blue.anika.wolle.ui.common.photoAutoScroll
import blue.anika.wolle.ui.common.rememberCameraDeniedNotifier
import blue.anika.wolle.ui.common.rememberPhotoCapture
import blue.anika.wolle.ui.common.rememberPhotoRemovalAnnouncer
import blue.anika.wolle.ui.common.stagedPhotoLabel
import blue.anika.wolle.ui.imports.EditorImportState
import blue.anika.wolle.ui.imports.ImportLinkCard
import blue.anika.wolle.ui.projects.yarnImportNotes
import blue.anika.wolle.ui.trash.UnsavedStatus
import blue.anika.wolle.ui.trash.saveBarState
import blue.anika.wolle.ui.trash.stagedRemovals
import blue.anika.wolle.ui.trash.unsavedStatus
import java.io.File

/**
 * Common yarn weight names (Craft Yarn Council), offered as suggestions; anything else can still be
 * typed, as on the website.
 */
internal val YARN_WEIGHT_SUGGESTIONS =
    listOf(
        "Lace",
        "Fingering",
        "Sport",
        "DK",
        "Worsted",
        "Aran",
        "Bulky",
        "Super Bulky",
        "Jumbo",
    )

/**
 * The yarn form in the order you read a yarn label: name, brand, colourway and dye lot; photos;
 * then fibre, weight, needles and yardage; then free text. Same behaviour as the project editor:
 * Save pinned to the bottom above the keyboard, and leaving with unsaved changes asks first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YarnEditorScreen(
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
    onBack: () -> Unit,
    viewModel: YarnEditorViewModel = hiltViewModel(),
) {
    val form by viewModel.form.collectAsStateWithLifecycle()
    val reorderAvailable by viewModel.reorderAvailable.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()
    val canDelete by viewModel.canDelete.collectAsStateWithLifecycle()
    val canEdit by viewModel.canEdit.collectAsStateWithLifecycle()
    // A reader (viewer, derived yarn) has no editor: a stale link or back stack leaves at once.
    LaunchedEffect(canEdit) { if (viewModel.isEditing && !canEdit) onBack() }
    val isDirty by viewModel.isDirty.collectAsStateWithLifecycle()
    val initialForm by viewModel.initialForm.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val importNotice by viewModel.importNotice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The import is ready: its result fills this form's own fields.
    LaunchedEffect(importState) {
        val ready = importState as? EditorImportState.Ready ?: return@LaunchedEffect
        viewModel.applyImport(ready.draft) { preview -> yarnImportNotes(context, preview.notes) }
    }
    val banner by viewModel.ownerBanner.collectAsStateWithLifecycle()
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    val storedDraft by viewModel.restorableDraft.collectAsStateWithLifecycle()
    val isLoaded by viewModel.isLoaded.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val announceRemoval = rememberPhotoRemovalAnnouncer(snackbarHostState)
    val detailsFocus = remember { FocusRequester() }
    val descriptionFocus = remember { FocusRequester() }
    val notesFocus = remember { FocusRequester() }
    var initialFocusApplied by rememberSaveable { mutableStateOf(false) }

    val leave = { if (isDirty && !saved) showDiscardDialog = true else onBack() }
    BackHandler(enabled = isDirty && !saved && !deleted) { showDiscardDialog = true }

    var photoEdit by remember { mutableStateOf<Triple<PhotoEditTarget, String, String>?>(null) }
    photoEdit?.let { (target, url, altText) ->
        PhotoEditorDialog(
            target = target,
            imageUrl = url,
            altText = altText,
            onDismiss = { photoEdit = null },
            onSaved = { saved ->
                (target as? PhotoEditTarget.YarnPhoto)?.let {
                    viewModel.photoEdited(
                        it.photoId,
                        saved.url,
                        saved.thumbnailUrl,
                        saved.altText,
                    )
                }
            },
        )
    }

    // Opened from a long-press on a yarn detail section: scroll there once loaded and put the
    // cursor in its first field.
    LaunchedEffect(isLoaded) {
        val focus = viewModel.initialFocus
        if (!isLoaded || initialFocusApplied || focus == null) return@LaunchedEffect
        initialFocusApplied = true
        val index = yarnEditorItemIndex(focus) ?: return@LaunchedEffect
        listState.scrollToItem(index)
        withFrameNanos {}
        val requester =
            when (focus) {
                YarnEditorFocus.DETAILS -> detailsFocus
                YarnEditorFocus.DESCRIPTION -> descriptionFocus
                YarnEditorFocus.NOTES -> notesFocus
                else -> null
            }
        requester?.let { runCatching { it.requestFocus() } }
    }
    val photoPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            viewModel.addPhotos(uris)
        }
    val photoCapture =
        rememberPhotoCapture(
            onPhoto = { uri -> viewModel.addPhotos(listOf(uri)) },
            onPermissionDenied = rememberCameraDeniedNotifier(snackbarHostState),
        )

    LaunchedEffect(saved) { if (saved) onSaved() }
    LaunchedEffect(deleted) { if (deleted) onDeleted() }
    val nextSentences =
        KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Next,
        )
    PhotoEditHostProvider { hostModifier ->
        Scaffold(
            modifier = hostModifier,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { StricknaniSnackbarHost(snackbarHostState) },
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Text(
                                stringResource(
                                    if (viewModel.isEditing) R.string.yarn_editor_title_edit
                                    else R.string.yarns_list_new_yarn_fab
                                )
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = leave) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.common_back),
                                )
                            }
                        },
                        actions = {
                            if (viewModel.isEditing && canDelete) {
                                IconButton(
                                    onClick = { showDeleteDialog = true },
                                    enabled = !isSaving,
                                ) {
                                    DestructiveDeleteIcon(
                                        contentDescription =
                                            stringResource(R.string.yarn_editor_delete_description)
                                    )
                                }
                            }
                        },
                    )
                    banner?.let {
                        OwnerBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            },
            bottomBar = {
                EditorSaveBar(
                    isSaving = isSaving,
                    onSave = viewModel::save,
                    onCancel = leave,
                    allSaved = saveBarState(viewModel.isEditing, isDirty, isSaving).allSaved,
                    statusText =
                        when (unsavedStatus(isDirty, isSaving, form.removedPhotoIds.size)) {
                            UnsavedStatus.Plain -> stringResource(R.string.editor_yarn_edits_stay)
                            UnsavedStatus.WithRemovals ->
                                stringResource(R.string.editor_unsaved_changes_removals)
                            null -> null
                        },
                )
            },
        ) { innerPadding ->
            LazyColumn(
                modifier =
                    Modifier.fillMaxSize()
                        .padding(innerPadding)
                        .testTag("e2e-yarn-editor-form")
                        .photoAutoScroll(listState),
                state = listState,
                contentPadding =
                    PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 0: the import card (new yarns) and what's on the label.
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (storedDraft != null) {
                            DraftRestoreBanner(
                                onRestore = viewModel::restoreDraft,
                                onDiscard = viewModel::discardDraft,
                            )
                        }
                        if (!viewModel.isEditing) {
                            NewBanner(
                                kind = NewBannerKind.Yarn,
                                title = stringResource(R.string.new_banner_yarn_title),
                                subtitle = stringResource(R.string.new_banner_yarn_subtitle),
                            )
                        }
                        if (
                            !viewModel.isEditing &&
                                (viewModel.offersLinkImport() ||
                                    importState !is EditorImportState.Idle ||
                                    importNotice != null)
                        ) {
                            ImportLinkCard(
                                yarn = true,
                                state = importState,
                                notice = importNotice,
                                ai = viewModel.importAvailability().ai,
                                onStart = viewModel::startImport,
                                initialUrl = viewModel.sharedLink.orEmpty(),
                            )
                        }
                        EditorSectionCard(
                            title = stringResource(R.string.editor_section_yarn_details),
                            icon = PhosphorIcons.Info,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedTextField(
                                    value = form.name,
                                    onValueChange = { value ->
                                        viewModel.updateForm { it.copy(name = value) }
                                    },
                                    label = {
                                        FieldLabel(
                                            stringResource(R.string.yarn_editor_name_label),
                                            PhosphorIcons.Yarn,
                                        )
                                    },
                                    modifier =
                                        Modifier.fillMaxWidth()
                                            .focusRequester(detailsFocus)
                                            .testTag("e2e-yarn-editor-name"),
                                    singleLine = true,
                                    keyboardOptions = nextSentences,
                                )
                                OutlinedTextField(
                                    value = form.brand,
                                    onValueChange = { value ->
                                        viewModel.updateForm { it.copy(brand = value) }
                                    },
                                    label = {
                                        FieldLabel(
                                            stringResource(R.string.yarn_detail_field_brand),
                                            PhosphorIcons.Storefront,
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    keyboardOptions = nextSentences,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedTextField(
                                        value = form.colorway,
                                        onValueChange = { value ->
                                            viewModel.updateForm { it.copy(colorway = value) }
                                        },
                                        label = {
                                            FieldLabel(
                                                stringResource(R.string.yarn_detail_field_colorway),
                                                PhosphorIcons.Palette,
                                            )
                                        },
                                        modifier = Modifier.weight(1.4f),
                                        singleLine = true,
                                        keyboardOptions = nextSentences,
                                    )
                                    OutlinedTextField(
                                        value = form.dyeLot,
                                        onValueChange = { value ->
                                            viewModel.updateForm { it.copy(dyeLot = value) }
                                        },
                                        label = {
                                            FieldLabel(
                                                stringResource(R.string.yarn_detail_field_dye_lot),
                                                PhosphorIcons.Palette,
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                        singleLine = true,
                                        keyboardOptions =
                                            KeyboardOptions(
                                                capitalization = KeyboardCapitalization.Characters,
                                                imeAction = ImeAction.Next,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
                // 1: photos, right under the name - a yarn is recognised by its colour.
                item {
                    EditorSectionCard(
                        title = stringResource(R.string.editor_section_photos),
                        icon = PhosphorIcons.Images,
                    ) {
                        EditorPhotoStrip(
                            photos =
                                form.existingPhotos.map { photo ->
                                    EditorPhoto(
                                        key = "existing-${photo.id}",
                                        model = viewModel.imageUrl(photo.thumbnailUrl),
                                        description = photo.altText,
                                        onRemove = {
                                            viewModel
                                                .removeExistingPhoto(photo.id)
                                                ?.let(announceRemoval)
                                        },
                                        onEdit = {
                                            val yarnId = viewModel.yarnId
                                            val original = viewModel.imageUrl(photo.url)
                                            if (yarnId != null && original != null) {
                                                photoEdit =
                                                    Triple(
                                                        PhotoEditTarget.YarnPhoto(yarnId, photo.id),
                                                        original,
                                                        photo.altText,
                                                    )
                                            }
                                        },
                                    )
                                } +
                                    form.photos.mapIndexed { index, upload ->
                                        EditorPhoto(
                                            key = "new-${upload.path}",
                                            model = File(upload.path),
                                            description = upload.fileName,
                                            onRemove = {
                                                viewModel.removePhoto(index)?.let(announceRemoval)
                                            },
                                        )
                                    },
                            addLabel = stringResource(R.string.editor_add_photo_short),
                            removeLabel = stringResource(R.string.yarn_editor_remove_photo),
                            editLabel = stringResource(R.string.photo_edit_title),
                            onAdd = { photoPicker.launch("image/*") },
                            takePhotoLabel = stringResource(R.string.photo_take),
                            onTakePhoto = photoCapture.launch.takeIf { photoCapture.available },
                            reorder =
                                if (reorderAvailable) {
                                    PhotoReorder(form.existingPhotos.size) { from, to ->
                                        viewModel.moveExistingPhoto(from, to)
                                    }
                                } else null,
                        )
                        StagedRemovalList(
                            photos =
                                stagedRemovals(initialForm.existingPhotos, form.removedPhotoIds) {
                                        it.id
                                    }
                                    .map { photo ->
                                        StagedPhoto(
                                            key = "photo-${photo.id}",
                                            model = viewModel.imageUrl(photo.thumbnailUrl),
                                            label =
                                                stagedPhotoLabel(
                                                    photo.altText,
                                                    initialForm.existingPhotos.indexOf(photo) + 1,
                                                ),
                                            onUndo = { viewModel.restorePhoto(photo.id) },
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
                                    onToggle = viewModel::toggleImportImage,
                                    thumbnailUrl = viewModel::importThumbnailUrl,
                                )
                            }
                        }
                    }
                }
                // 2: what it's made of and how it knits.
                item {
                    EditorSectionCard(
                        title = stringResource(R.string.editor_section_yarn_specs),
                        icon = PhosphorIcons.SlidersHorizontal,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                value = form.fiberContent,
                                onValueChange = { value ->
                                    viewModel.updateForm { it.copy(fiberContent = value) }
                                },
                                label = {
                                    FieldLabel(
                                        stringResource(R.string.yarn_detail_field_fiber_content),
                                        PhosphorIcons.Leaf,
                                    )
                                },
                                placeholder = {
                                    Text(stringResource(R.string.yarn_editor_fiber_content_hint))
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = nextSentences,
                            )
                            SuggestionTextField(
                                value = form.weightCategory,
                                onValueChange = { value ->
                                    viewModel.updateForm { it.copy(weightCategory = value) }
                                },
                                label = stringResource(R.string.yarn_detail_field_weight_category),
                                labelIcon = PhosphorIcons.Scales,
                                suggestions = YARN_WEIGHT_SUGGESTIONS,
                            )
                            OutlinedTextField(
                                value = form.recommendedNeedles,
                                onValueChange = { value ->
                                    viewModel.updateForm { it.copy(recommendedNeedles = value) }
                                },
                                label = {
                                    FieldLabel(
                                        stringResource(
                                            R.string.yarn_detail_field_recommended_needles
                                        ),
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
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedTextField(
                                    value = form.weightGrams,
                                    onValueChange = { value ->
                                        viewModel.updateForm {
                                            it.copy(weightGrams = value.filter(Char::isDigit))
                                        }
                                    },
                                    label = {
                                        FieldLabel(
                                            stringResource(R.string.yarn_editor_weight_grams_label),
                                            PhosphorIcons.Scales,
                                        )
                                    },
                                    suffix = { Text("g") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    keyboardOptions =
                                        KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Next,
                                        ),
                                )
                                OutlinedTextField(
                                    value = form.lengthMeters,
                                    onValueChange = { value ->
                                        viewModel.updateForm {
                                            it.copy(lengthMeters = value.filter(Char::isDigit))
                                        }
                                    },
                                    label = {
                                        FieldLabel(
                                            stringResource(
                                                R.string.yarn_editor_length_meters_label
                                            ),
                                            PhosphorIcons.Ruler,
                                        )
                                    },
                                    suffix = { Text("m") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    keyboardOptions =
                                        KeyboardOptions(
                                            keyboardType = KeyboardType.Number,
                                            imeAction = ImeAction.Next,
                                        ),
                                )
                            }
                            WashingInstructionsCard(
                                value = form.washingInstructions,
                                symbols = form.washingSymbols,
                                onSymbolsChange = { value ->
                                    viewModel.updateForm { it.copy(washingSymbols = value) }
                                },
                                onValueChange = { value ->
                                    viewModel.updateForm { it.copy(washingInstructions = value) }
                                },
                            )
                        }
                    }
                }
                // 3: free text and the shop link.
                item {
                    EditorSectionCard(
                        title = stringResource(R.string.editor_section_content),
                        icon = PhosphorIcons.NotePencil,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MarkdownTextField(
                                value = form.description,
                                onValueChange = { value ->
                                    viewModel.updateForm { it.copy(description = value) }
                                },
                                label = stringResource(R.string.project_detail_description_title),
                                labelIcon = PhosphorIcons.TextAlignLeft,
                                fieldModifier = Modifier.focusRequester(descriptionFocus),
                                minLines = 3,
                            )
                            StickyNoteField(
                                value = form.notes,
                                onValueChange = { value ->
                                    viewModel.updateForm { it.copy(notes = value) }
                                },
                                label = stringResource(R.string.project_detail_notes_title),
                                labelIcon = PhosphorIcons.NotePencil,
                                fieldModifier = Modifier.focusRequester(notesFocus),
                                minLines = 3,
                            )
                            UrlTextField(
                                value = form.link,
                                onValueChange = { value ->
                                    viewModel.updateForm { it.copy(link = value) }
                                },
                                label = stringResource(R.string.project_editor_link_label),
                                labelIcon = PhosphorIcons.Link,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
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

    if (showDeleteDialog) {
        DestructiveDeleteDialog(
            title = stringResource(R.string.yarn_editor_delete_dialog_title, form.name),
            text = stringResource(R.string.project_editor_delete_dialog_text),
            onConfirm = {
                showDeleteDialog = false
                viewModel.delete()
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

/** Yarn editor sections a detail long-press can open. */
internal object YarnEditorFocus {
    const val DETAILS = "details"
    const val DESCRIPTION = "description"
    const val NOTES = "notes"
}

/**
 * LazyColumn position of a focus target in [YarnEditorScreen]. Keep in sync with the items there:
 * details 0, photos 1, specifications 2, description/notes/link 3.
 */
internal fun yarnEditorItemIndex(focus: String): Int? =
    when (focus) {
        YarnEditorFocus.DETAILS -> 0
        YarnEditorFocus.DESCRIPTION,
        YarnEditorFocus.NOTES -> 3
        else -> null
    }
