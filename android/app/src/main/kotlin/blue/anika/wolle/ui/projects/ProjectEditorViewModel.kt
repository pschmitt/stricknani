package blue.anika.wolle.ui.projects

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import blue.anika.wolle.R
import blue.anika.wolle.data.api.ApiCapabilities
import blue.anika.wolle.data.api.ApiGeneration
import blue.anika.wolle.data.api.dto.ACCESS_EDITOR
import blue.anika.wolle.data.api.dto.ImageDto
import blue.anika.wolle.data.api.dto.ImportAssetDto
import blue.anika.wolle.data.api.dto.ProjectStatus
import blue.anika.wolle.data.api.dto.ProjectWriteRequest
import blue.anika.wolle.data.api.dto.StepWriteRequest
import blue.anika.wolle.data.api.dto.WashingSymbols
import blue.anika.wolle.data.api.dto.YarnCandidateDto
import blue.anika.wolle.data.api.importAvailability
import blue.anika.wolle.data.api.v2.ImportJobDto
import blue.anika.wolle.data.api.v2.toV1
import blue.anika.wolle.data.db.entity.CategoryEntity
import blue.anika.wolle.data.db.entity.ProjectEntity
import blue.anika.wolle.data.db.entity.YarnEntity
import blue.anika.wolle.data.drafts.EditorDraftController
import blue.anika.wolle.data.drafts.EditorDraftStore
import blue.anika.wolle.data.drafts.editorDraftKey
import blue.anika.wolle.data.imports.ImportDrafts
import blue.anika.wolle.data.imports.ImportTarget
import blue.anika.wolle.data.media.MediaUrlResolver
import blue.anika.wolle.data.repository.CategoryRepository
import blue.anika.wolle.data.repository.ImportedProjectPreview
import blue.anika.wolle.data.repository.ProjectRepository
import blue.anika.wolle.data.repository.SharingError
import blue.anika.wolle.data.repository.SharingException
import blue.anika.wolle.data.repository.SharingRepository
import blue.anika.wolle.data.repository.TrashKind
import blue.anika.wolle.data.repository.TrashRef
import blue.anika.wolle.data.repository.YarnRepository
import blue.anika.wolle.data.repository.access
import blue.anika.wolle.data.repository.movedItem
import blue.anika.wolle.data.repository.reorderedIdsOrNull
import blue.anika.wolle.data.repository.stepImages
import blue.anika.wolle.data.repository.titleImages
import blue.anika.wolle.data.repository.toPreview
import blue.anika.wolle.data.settings.SettingsRepository
import blue.anika.wolle.data.uploads.PendingUpload
import blue.anika.wolle.data.uploads.PendingUploadStore
import blue.anika.wolle.sync.SyncScheduler
import blue.anika.wolle.sync.isQuotaExceededFailure
import blue.anika.wolle.ui.common.DeleteConfirmation
import blue.anika.wolle.ui.common.MutationFeedback
import blue.anika.wolle.ui.common.OwnedKind
import blue.anika.wolle.ui.common.OwnerBannerData
import blue.anika.wolle.ui.common.PhotoRemoval
import blue.anika.wolle.ui.common.importImagePath
import blue.anika.wolle.ui.common.ownerBadge
import blue.anika.wolle.ui.common.ownerBannerOf
import blue.anika.wolle.ui.common.urlHostOrNull
import blue.anika.wolle.ui.common.yarnsOwnedBy
import blue.anika.wolle.ui.imports.EditorImportState
import blue.anika.wolle.ui.imports.ImportNotice
import blue.anika.wolle.ui.imports.LinkImportSession
import blue.anika.wolle.ui.imports.PickedFileResult
import blue.anika.wolle.ui.navigation.Route
import blue.anika.wolle.ui.trash.restoredInOrder
import blue.anika.wolle.ui.trash.trashedByProjectSave
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProjectEditorFormState(
    val name: String = "",
    val category: String = "",
    val needles: String = "",
    val stitchSample: String = "",
    val description: String = "",
    val notes: String = "",
    val washingInstructions: String = "",
    val washingSymbols: WashingSymbols = WashingSymbols(),
    val otherMaterials: String = "",
    /** The finished tags, shown as chips. */
    val tags: List<String> = emptyList(),
    /** The text still being typed after the last chip; [committedTags] turns it into tags. */
    val tagInput: String = "",
    val link: String = "",
    val isAiEnhanced: Boolean = false,
    /** `in_progress` or `done`; a new project starts in progress. */
    val status: String = ProjectStatus.IN_PROGRESS,
    val selectedYarnIds: Set<Int> = emptySet(),
    val steps: List<ProjectEditorStep> = emptyList(),
    val existingTitleImages: List<ImageDto> = emptyList(),
    val titleImages: List<PendingUpload> = emptyList(),
    val removedImageIds: List<Int> = emptyList(),
    val attachments: List<PendingUpload> = emptyList(),
    /** Pictures found on the imported page; [selectedImportImages] of them are attached on save. */
    val importImageUrls: List<String> = emptyList(),
    val selectedImportImages: Set<String> = emptySet(),
    /** Diagrams and PDFs found on the imported page; [selectedImportAssets] are attached. */
    val importAssets: List<ImportAssetDto> = emptyList(),
    val selectedImportAssets: Set<String> = emptySet(),
    /** The yarns the pattern needs, each with the user's decision (stash, new, leave out). */
    val importYarns: List<ImportYarnReview> = emptyList(),
)

data class ProjectEditorStep(
    val id: Int? = null,
    val title: String = "",
    val description: String = "",
    val existingImages: List<ImageDto> = emptyList(),
    val images: List<PendingUpload> = emptyList(),
    /** Pictures of the imported page that belong to this step; the server fetches them on save. */
    val importImageUrls: List<String> = emptyList(),
)

/**
 * The form with what an import found. A field the import has nothing for keeps what the user typed
 * (a note they wrote stays above the imported ones); steps, pictures, files and yarns come from the
 * import. [notes] are the imported notes including the facts that have no field of their own.
 */
internal fun ProjectEditorFormState.withImport(
    preview: ImportedProjectPreview,
    notes: String?,
): ProjectEditorFormState {
    val imported = preview.request
    fun pick(value: String?, current: String) = value?.takeIf { it.isNotBlank() } ?: current
    return copy(
        name = pick(imported.name, name),
        category = pick(imported.category, category),
        needles = pick(imported.needles, needles),
        stitchSample = pick(imported.stitchSample, stitchSample),
        description = pick(imported.description, description),
        otherMaterials = pick(imported.otherMaterials, otherMaterials),
        notes = listOf(this.notes, notes.orEmpty()).filter { it.isNotBlank() }.joinToString("\n"),
        tags = imported.tags.ifEmpty { tags },
        link = pick(imported.link, link),
        washingInstructions = pick(imported.washingInstructions, washingInstructions),
        washingSymbols = imported.washingSymbols ?: washingSymbols,
        isAiEnhanced = imported.isAiEnhanced,
        steps =
            if (imported.steps.isEmpty()) steps
            else
                imported.steps.map {
                    ProjectEditorStep(
                        title = it.title,
                        description = it.description.orEmpty(),
                        importImageUrls = it.imageUrls,
                    )
                },
        importImageUrls = preview.imageUrls,
        selectedImportImages = imported.imageUrls.toSet(),
        importAssets = preview.assets,
        selectedImportAssets = preview.assets.map { it.url }.toSet(),
        importYarns = ProjectImportReview.from(preview, "").yarns,
    )
}

@HiltViewModel
class ProjectEditorViewModel
@Inject
constructor(
    savedStateHandle: SavedStateHandle,
    private val projectRepository: ProjectRepository,
    categoryRepository: CategoryRepository,
    yarnRepository: YarnRepository,
    private val mediaUrlResolver: MediaUrlResolver,
    private val syncScheduler: SyncScheduler,
    private val mutationFeedback: MutationFeedback,
    private val pendingUploadStore: PendingUploadStore,
    private val capabilities: ApiCapabilities,
    private val sharingRepository: SharingRepository,
    private val settingsRepository: SettingsRepository,
    private val draftStore: EditorDraftStore,
    importDrafts: ImportDrafts,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<Route.ProjectEditor>()
    val isEditing: Boolean = route.projectId != null

    /** The server's import of a link, for a new project; its result fills the form. */
    private val importSession =
        LinkImportSession(viewModelScope, importDrafts, ImportTarget.Project) {
            savedStateHandle[DRAFT_ID_KEY] = it
        }
    val importState: StateFlow<EditorImportState> = importSession.state

    private val _importNotice = MutableStateFlow<ImportNotice?>(null)
    /** Where the filled-in fields came from, once an import has been applied. */
    val importNotice: StateFlow<ImportNotice?> = _importNotice.asStateFlow()

    /** A link shared to the app: the import starts when the editor opens, the card shows it. */
    val sharedLink: String? = route.importUrl

    /** Imports the pattern behind [url]: the card shows progress, the result fills the form. */
    fun startImport(url: String) = importSession.start(url)

    /**
     * Fills the form from a finished import [draft]; [notesFor] writes the imported notes (with the
     * facts that have no field of their own) in the app's language.
     */
    fun applyImport(draft: ImportJobDto, notesFor: (ImportedProjectPreview) -> String?) {
        val dto = draft.preview
        if (dto == null) {
            importSession.applied()
            return
        }
        val source = draft.sourceUrl ?: dto.draft.sourceUrl.orEmpty()
        val preview = dto.toV1().toPreview(source)
        _form.value = _form.value.withImport(preview, notesFor(preview))
        _importNotice.value =
            ImportNotice(
                host = urlHostOrNull(source)?.removePrefix("www.") ?: source,
                warnings = preview.warnings,
                aiFilled = preview.aiFields.isNotEmpty(),
                aiFallback = preview.aiFallback,
            )
        importSession.applied()
    }

    fun toggleImportImage(url: String) {
        updateForm {
            it.copy(
                selectedImportImages =
                    if (url in it.selectedImportImages) it.selectedImportImages - url
                    else it.selectedImportImages + url
            )
        }
    }

    fun toggleImportAsset(url: String) {
        updateForm {
            it.copy(
                selectedImportAssets =
                    if (url in it.selectedImportAssets) it.selectedImportAssets - url
                    else it.selectedImportAssets + url
            )
        }
    }

    fun removeStepImportImage(stepIndex: Int, url: String) {
        updateStep(stepIndex) { it.copy(importImageUrls = it.importImageUrls - url) }
    }

    fun setImportYarns(yarns: List<ImportYarnReview>) {
        updateForm { it.copy(importYarns = yarns) }
    }

    /** The server's thumbnail proxy for a picture of the imported page. */
    fun importThumbnailUrl(url: String): String? = mediaUrlResolver.resolve(importImagePath(url))

    /**
     * Whether a link typed into a new project can be imported instead: link imports are on and the
     * app talks to a server (not local-only mode). [aiImports]: the server imports with AI.
     */
    fun offersLinkImport(): Boolean =
        !isEditing &&
            !settingsRepository.isLocalMode &&
            capabilities.current.importAvailability().url

    /**
     * Whether the new-project import card is offered: a link, a file or pasted text can be imported
     * (the document imports need no link import, as on the web).
     */
    fun offersImport(): Boolean =
        !isEditing &&
            !settingsRepository.isLocalMode &&
            (capabilities.current.importAvailability().url ||
                capabilities.current.generation == ApiGeneration.V2)

    fun allowsLinkImport(): Boolean = capabilities.current.importAvailability().url

    /** Imports pasted [text]: the card shows progress, the result fills the form. */
    fun startTextImport(text: String) = importSession.startText(text)

    /** Imports the picked document (read by the screen): same path as a link's result. */
    fun startFileImport(picked: PickedFileResult) =
        when (picked) {
            is PickedFileResult.Read -> importSession.startFile(picked.file)
            is PickedFileResult.Failed -> importSession.fail(picked.failure)
        }

    fun aiImports(): Boolean = capabilities.current.importAvailability().ai

    /** Section or step to open the editor at, from a long-press on the detail page. */
    val initialFocus: String? = route.focus

    init {
        if (!isEditing) {
            val draftId = savedStateHandle.get<String>(DRAFT_ID_KEY) ?: route.draftId
            val link = route.importUrl
            when {
                draftId != null -> importSession.resume(draftId)
                link != null -> importSession.start(link)
            }
        }
    }

    private val _isLoaded = MutableStateFlow(!isEditing)
    /** True once an edited project's fields are in the form (immediately for a new one). */
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    private val _form = MutableStateFlow(ProjectEditorFormState())
    val form: StateFlow<ProjectEditorFormState> = _form.asStateFlow()

    /** The form as loaded (or empty for a new record); [isDirty] compares against it. */
    private val _initialForm = MutableStateFlow(ProjectEditorFormState())

    /** The form as loaded: the server images removed in [form] are still listed here. */
    val initialForm: StateFlow<ProjectEditorFormState> = _initialForm.asStateFlow()

    /** Unsaved text kept for this account and record; offered again when the editor reopens. */
    private val drafts =
        EditorDraftController(
            viewModelScope,
            draftStore,
            // An import review has its own server-side draft.
            if (route.draftId != null || route.importUrl != null) null
            else
                settingsRepository.accountUserId.value?.let {
                    editorDraftKey(it, "project", route.projectId)
                },
            ProjectEditorDraft.serializer(),
        )

    /** The stored draft waiting for Restore or Discard; null when there is none. */
    val restorableDraft: StateFlow<ProjectEditorDraft?> = drafts.pending

    init {
        drafts.track(
            _form.map { it.toDraft() },
            _initialForm.map { it.toDraft() },
            _isLoaded,
        )
        if (!isEditing) drafts.offerStored(_initialForm.value.toDraft())
    }

    fun restoreDraft() {
        drafts.takePending()?.let { draft -> updateForm { it.withDraft(draft) } }
    }

    fun discardDraft() = drafts.discard()

    /** The editor is left for good (the discard was confirmed): the draft goes. */
    fun discardDraftOnLeave() = drafts.finish()

    /** True once anything differs from what was loaded - leaving then asks before discarding. */
    val isDirty: StateFlow<Boolean> =
        combine(_form, _initialForm) { current, initial -> current != initial }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    private val _deleted = MutableStateFlow(false)
    val deleted: StateFlow<Boolean> = _deleted.asStateFlow()

    /** Reordering images needs the v2 API; the controls stay hidden on a server without it. */
    val reorderAvailable: StateFlow<Boolean> =
        capabilities.state
            .map { it.generation == ApiGeneration.V2 }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                capabilities.current.generation == ApiGeneration.V2,
            )

    /**
     * The tags the user already uses, counted from the locally cached projects (their own and the
     * ones shared with them, like the web's `GET /api/v2/projects/tags`), so the suggestions also
     * work offline.
     */
    val knownTags: StateFlow<List<TagCount>> =
        projectRepository
            .observeAll()
            .map { rows ->
                tagCounts(
                    rows.map { row ->
                        runCatching { projectRepository.decodeTags(row) }.getOrDefault(emptyList())
                    }
                )
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                emptyList(),
            )

    val categories: StateFlow<List<CategoryEntity>> =
        categoryRepository
            .observeAll()
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                emptyList(),
            )

    private val editedProject: Flow<ProjectEntity?> =
        route.projectId?.let { projectRepository.observeById(it) } ?: flowOf(null)

    private val currentUserId: Flow<Long?> =
        capabilities.state.map { it.user?.id }.distinctUntilChanged()

    /**
     * An editor of somebody else's shared project links only the owner's yarns, which the editor's
     * device does not hold (it only has the ones already linked): the picker asks the server
     * (`yarn-candidates`). The owner and administrators pick from the local stash as before.
     */
    val picksFromOwner: StateFlow<Boolean> =
        editedProject
            .map { project ->
                project?.access()?.let { it.role == ACCESS_EDITOR && !it.canManage } == true
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    private val _candidates = MutableStateFlow(YarnCandidates())

    /** What the picker of an editor shows besides the note: the fetched candidates and status. */
    val candidates: StateFlow<YarnCandidates> = _candidates.asStateFlow()

    private var candidateJob: Job? = null

    /** The picker opened (or its search changed): fetches the owner's yarns, online only. */
    fun searchYarnCandidates(query: String = "") {
        val projectId = route.projectId ?: return
        candidateJob?.cancel()
        candidateJob = viewModelScope.launch {
            if (query.isNotBlank()) delay(CANDIDATE_SEARCH_DEBOUNCE_MILLIS)
            _candidates.update { it.copy(loading = true) }
            try {
                val page = sharingRepository.yarnCandidates(projectId, query)
                _candidates.value = YarnCandidates(items = page.items, loaded = true)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: SharingException) {
                _candidates.update {
                    it.copy(
                        loading = false,
                        offline = failure.error == SharingError.Offline,
                        failed = failure.error != SharingError.Offline,
                    )
                }
            }
        }
    }

    /**
     * The yarns that can be linked: the project owner's. On someone else's project (an
     * administrator editing it) that is the owner's stash, not the editor's, because the server
     * only links yarns of the project's owner. An editor sees the owner's yarns the server offers
     * plus the ones already linked.
     */
    val yarns: StateFlow<List<YarnEntity>> =
        combine(
                yarnRepository.observeAllIncludingForeign(),
                editedProject.map { it?.ownerId }.distinctUntilChanged(),
                currentUserId,
                picksFromOwner,
                _candidates,
            ) { all, ownerId, me, fromOwner, fetched ->
                val owned = yarnsOwnedBy(all, ownerId, me)
                if (fromOwner) {
                    val known = owned.map { it.id }.toSet()
                    owned + fetched.items.filter { it.id !in known }.map { it.toEntity(ownerId) }
                } else owned
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                emptyList(),
            )

    /** False when the user may only read this project (a viewer): the editor is not for them. */
    val canEdit: StateFlow<Boolean> =
        editedProject
            .map { it?.access()?.canEdit ?: true }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), true)

    /** Whether the editor may delete the project: owners and administrators only. */
    val canDelete: StateFlow<Boolean> =
        editedProject
            .map { it?.access()?.canManage ?: true }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), true)

    /** Banner for an administrator editing someone else's project; null for the user's own. */
    val ownerBanner: StateFlow<OwnerBannerData?> =
        combine(editedProject, currentUserId) { project, me ->
                ownerBannerOf(project?.ownerBadge(me), OwnedKind.Project)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun previewUrl(yarn: YarnEntity): String? = mediaUrlResolver.resolve(yarn.previewUrl)

    init {
        val id = route.projectId
        if (id != null) {
            viewModelScope.launch {
                val entity = projectRepository.observeById(id).first()
                if (entity != null) {
                    val detail = projectRepository.decodeDetail(entity)
                    _form.value =
                        ProjectEditorFormState(
                            name = detail.name,
                            category = detail.category ?: "",
                            needles = detail.needles ?: "",
                            stitchSample = detail.stitchSample ?: "",
                            description = detail.description ?: "",
                            notes = detail.notes ?: "",
                            washingInstructions = detail.washingInstructions.orEmpty(),
                            washingSymbols = detail.washingSymbols ?: WashingSymbols(),
                            otherMaterials = detail.otherMaterials ?: "",
                            tags = detail.tags,
                            link = detail.link ?: "",
                            isAiEnhanced = detail.isAiEnhanced,
                            status = detail.status,
                            selectedYarnIds = detail.yarnIds.toSet(),
                            steps =
                                detail.steps.map { step ->
                                    ProjectEditorStep(
                                        id = step.id,
                                        title = step.title,
                                        description = step.description ?: "",
                                        existingImages = detail.stepImages(step.id),
                                    )
                                },
                            existingTitleImages = detail.titleImages(),
                        )
                }
                _initialForm.value = _form.value
                _isLoaded.value = true
                drafts.offerStored(_form.value.toDraft())
            }
        }
    }

    /** The project being edited; null while creating one. */
    val projectId: Int?
        get() = route.projectId

    /**
     * A saved photo was cropped or rotated on the server: show its new picture in the form (and in
     * the baseline, so the edit does not count as an unsaved change).
     */
    fun imageEdited(imageId: Int, url: String, thumbnailUrl: String, altText: String? = null) {
        fun ImageDto.swap() =
            if (id == imageId) {
                copy(url = url, thumbnailUrl = thumbnailUrl, altText = altText ?: this.altText)
            } else this
        fun ProjectEditorFormState.swap() =
            copy(
                existingTitleImages = existingTitleImages.map { it.swap() },
                steps =
                    steps.map { step ->
                        step.copy(existingImages = step.existingImages.map { it.swap() })
                    },
            )
        _form.value = _form.value.swap()
        _initialForm.value = _initialForm.value.swap()
    }

    fun updateForm(transform: (ProjectEditorFormState) -> ProjectEditorFormState) {
        _form.value = transform(_form.value)
    }

    fun toggleYarnSelected(yarnId: Int) {
        _form.value =
            _form.value.let { f ->
                f.copy(
                    selectedYarnIds =
                        if (yarnId in f.selectedYarnIds) f.selectedYarnIds - yarnId
                        else f.selectedYarnIds + yarnId
                )
            }
    }

    fun updateStep(index: Int, transform: (ProjectEditorStep) -> ProjectEditorStep) {
        updateForm { form ->
            form.copy(
                steps =
                    form.steps.mapIndexed { position, step ->
                        if (position == index) transform(step) else step
                    }
            )
        }
    }

    fun addStep() {
        updateForm { it.copy(steps = it.steps + ProjectEditorStep()) }
    }

    fun imageUrl(path: String): String? = mediaUrlResolver.resolve(path)

    fun removeStep(index: Int) {
        updateForm { it.copy(steps = it.steps.filterIndexed { position, _ -> position != index }) }
    }

    /** Puts a removed step back where it was (the Undo of [removeStep]). */
    fun insertStep(index: Int, step: ProjectEditorStep) {
        updateForm {
            val steps = it.steps.toMutableList()
            steps.add(index.coerceIn(0, steps.size), step)
            it.copy(steps = steps)
        }
    }

    fun moveStep(index: Int, direction: Int) {
        updateForm { it.copy(steps = moveProjectEditorStep(it.steps, index, direction)) }
    }

    /** A photo that was just uploaded: the screen opens the photo editor on it, once. */
    private val _photoToEdit = MutableStateFlow<ImageDto?>(null)
    val photoToEdit: StateFlow<ImageDto?> = _photoToEdit.asStateFlow()

    fun photoEditShown() {
        _photoToEdit.value = null
    }

    /**
     * On an existing project the photo is uploaded at once, so it is a saved image with Edit and
     * its editor opens; without a connection (or for a new project) it waits in the queue as
     * before.
     */
    fun addTitleImage(uri: Uri) {
        viewModelScope.launch {
            val upload =
                try {
                    pendingUploadStore.copy(uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mutationFeedback.show(R.string.editor_image_select_failed)
                    return@launch
                }
            val projectId = route.projectId
            val saved =
                if (projectId != null && _isLoaded.value) {
                    try {
                        projectRepository.uploadTitleImageNow(projectId, upload)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e.isQuotaExceededFailure()) {
                            mutationFeedback.show(R.string.error_quota_exceeded)
                            return@launch
                        }
                        null
                    }
                } else null
            if (saved != null) {
                fun ProjectEditorFormState.withImage() =
                    copy(existingTitleImages = existingTitleImages + saved)
                _form.value = _form.value.withImage()
                _initialForm.value = _initialForm.value.withImage()
                if (_photoToEdit.value == null) _photoToEdit.value = saved
            } else {
                updateForm { it.copy(titleImages = it.titleImages + upload) }
            }
        }
    }

    fun removeTitleImage(index: Int): PhotoRemoval? {
        val upload = _form.value.titleImages.getOrNull(index) ?: return null
        updateForm {
            it.copy(titleImages = it.titleImages.filterIndexed { position, _ -> position != index })
        }
        return PhotoRemoval(
            undo = {
                updateForm {
                    it.copy(titleImages = it.titleImages.inserted(index, upload))
                }
            },
            finalize = { viewModelScope.launch { pendingUploadStore.delete(upload) } },
        )
    }

    fun removeExistingTitleImage(imageId: Int): PhotoRemoval? {
        val index = _form.value.existingTitleImages.indexOfFirst { it.id == imageId }
        if (index < 0) return null
        val image = _form.value.existingTitleImages[index]
        updateForm {
            it.copy(
                existingTitleImages =
                    it.existingTitleImages.filterNot { existing -> existing.id == imageId },
                removedImageIds = it.removedImageIds + imageId,
            )
        }
        return PhotoRemoval(
            undo = {
                updateForm {
                    it.copy(
                        existingTitleImages = it.existingTitleImages.inserted(index, image),
                        removedImageIds = it.removedImageIds - imageId,
                    )
                }
            },
            toTrash = true,
        )
    }

    /** Puts a removed server title image back at its original place (the persistent Undo). */
    fun restoreTitleImage(imageId: Int) {
        val initial = _initialForm.value.existingTitleImages
        updateForm {
            it.copy(
                existingTitleImages =
                    restoredInOrder(it.existingTitleImages, initial, imageId) { image -> image.id },
                removedImageIds = it.removedImageIds - imageId,
            )
        }
    }

    /** Puts a removed server step image back at its original place (the persistent Undo). */
    fun restoreStepImage(stepIndex: Int, imageId: Int) {
        val stepId = _form.value.steps.getOrNull(stepIndex)?.id ?: return
        val initial =
            _initialForm.value.steps.firstOrNull { it.id == stepId }?.existingImages ?: return
        updateStep(stepIndex) {
            it.copy(
                existingImages =
                    restoredInOrder(it.existingImages, initial, imageId) { image -> image.id }
            )
        }
        updateForm { it.copy(removedImageIds = it.removedImageIds - imageId) }
    }

    /** Moves a server title image to another place; the first one is the project cover. */
    fun moveTitleImage(from: Int, to: Int) {
        updateForm {
            it.copy(existingTitleImages = it.existingTitleImages.movedItem(from, to))
        }
    }

    fun moveStepImage(stepIndex: Int, from: Int, to: Int) {
        updateStep(stepIndex) { it.copy(existingImages = it.existingImages.movedItem(from, to)) }
    }

    fun addAttachment(uri: Uri) {
        viewModelScope.launch {
            runCatching { pendingUploadStore.copy(uri) }
                .onSuccess { upload ->
                    updateForm { it.copy(attachments = it.attachments + upload) }
                }
                .onFailure { mutationFeedback.show(R.string.editor_file_select_failed) }
        }
    }

    fun removeAttachment(index: Int) {
        val upload = _form.value.attachments.getOrNull(index) ?: return
        updateForm {
            it.copy(attachments = it.attachments.filterIndexed { position, _ -> position != index })
        }
        viewModelScope.launch { pendingUploadStore.delete(upload) }
    }

    fun addStepImage(index: Int, uri: Uri) {
        viewModelScope.launch {
            runCatching { pendingUploadStore.copy(uri, stepIndex = index) }
                .onSuccess { upload -> updateStep(index) { it.copy(images = it.images + upload) } }
                .onFailure { mutationFeedback.show(R.string.editor_image_select_failed) }
        }
    }

    fun removeStepImage(stepIndex: Int, imageIndex: Int): PhotoRemoval? {
        val upload =
            _form.value.steps.getOrNull(stepIndex)?.images?.getOrNull(imageIndex) ?: return null
        updateStep(stepIndex) {
            it.copy(images = it.images.filterIndexed { position, _ -> position != imageIndex })
        }
        return PhotoRemoval(
            undo = {
                updateStep(stepIndex) { it.copy(images = it.images.inserted(imageIndex, upload)) }
            },
            finalize = { viewModelScope.launch { pendingUploadStore.delete(upload) } },
        )
    }

    fun removeExistingStepImage(stepIndex: Int, imageId: Int): PhotoRemoval? {
        val index =
            _form.value.steps.getOrNull(stepIndex)?.existingImages?.indexOfFirst {
                it.id == imageId
            } ?: -1
        if (index < 0) return null
        val image = _form.value.steps[stepIndex].existingImages[index]
        updateStep(stepIndex) { step ->
            step.copy(
                existingImages =
                    step.existingImages.filterNot { existing -> existing.id == imageId }
            )
        }
        updateForm { it.copy(removedImageIds = it.removedImageIds + imageId) }
        return PhotoRemoval(
            undo = {
                updateStep(stepIndex) {
                    it.copy(existingImages = it.existingImages.inserted(index, image))
                }
                updateForm { it.copy(removedImageIds = it.removedImageIds - imageId) }
            },
            toTrash = true,
        )
    }

    /** [amountLabel] names the "Amount" line of a yarn the import creates ("Amount: 3 skeins"). */
    fun save(amountLabel: String = "") {
        val current = _form.value
        if (current.name.isBlank()) {
            mutationFeedback.show(R.string.error_name_required)
            return
        }
        val importReview = ProjectImportReview(current.importYarns)
        viewModelScope.launch {
            _isSaving.value = true
            try {
                val request =
                    ProjectWriteRequest(
                        name = current.name.trim(),
                        category = current.category.trim().ifBlank { null },
                        needles = current.needles.trim().ifBlank { null },
                        stitchSample = current.stitchSample.trim().ifBlank { null },
                        description = current.description.trim().ifBlank { null },
                        notes = current.notes.trim().ifBlank { null },
                        washingInstructions = current.washingInstructions.trim(),
                        washingSymbols = current.washingSymbols,
                        otherMaterials = current.otherMaterials.trim().ifBlank { null },
                        tags = current.committedTags(),
                        link = current.link.trim().ifBlank { null },
                        isAiEnhanced = current.isAiEnhanced,
                        status = current.status,
                        yarnIds = (current.selectedYarnIds + importReview.linkedStashIds).toList(),
                        newYarns = importReview.newYarns(amountLabel),
                        steps =
                            current.steps.mapIndexed { index, step ->
                                StepWriteRequest(
                                    id = step.id,
                                    title = step.title.trim().ifBlank { "Step ${index + 1}" },
                                    description = step.description.trim().ifBlank { null },
                                    stepNumber = index + 1,
                                    imageUrls = step.importImageUrls,
                                )
                            },
                        imageUrls =
                            current.importImageUrls.filter { it in current.selectedImportImages },
                        attachmentUrls =
                            current.importAssets.filter { it.url in current.selectedImportAssets },
                    )
                val id = route.projectId
                val projectId =
                    if (id != null) {
                        projectRepository.updateProject(id, request)
                        id
                    } else {
                        projectRepository.createProject(request)
                    }
                current.removedImageIds.distinct().forEach { imageId ->
                    projectRepository.queueImageDelete(projectId, imageId)
                }
                // Orders go before the uploads: a new image has no server id yet, so an order
                // queued after it would be rejected as incomplete.
                if (id != null) queueImageOrders(id, current)
                current.titleImages.forEach { upload ->
                    projectRepository.queueTitleImageUpload(projectId, upload)
                }
                current.steps.forEachIndexed { index, step ->
                    step.images.forEach { upload ->
                        projectRepository.queueStepImageUpload(
                            projectId,
                            upload.copy(stepIndex = index),
                        )
                    }
                }
                current.attachments.forEach { upload ->
                    projectRepository.queueAttachmentUpload(projectId, upload)
                }
                // The import is used up: its draft no longer waits for review.
                if (id == null) importSession.finish()
                syncScheduler.replayThenSyncNow()
                val trashed =
                    if (id == null) emptyList()
                    else
                        trashedByProjectSave(
                            initialStepIds = _initialForm.value.steps.map { it.id },
                            currentStepIds = current.steps.map { it.id },
                            removedImageIds = current.removedImageIds,
                        )
                if (trashed.isEmpty()) {
                    mutationFeedback.showSaved(
                        if (id == null) R.string.mutation_project_created
                        else R.string.mutation_project_updated
                    )
                } else {
                    mutationFeedback.showTrashedBySave(
                        R.string.mutation_saved_removed_to_trash,
                        trashed,
                    )
                }
                drafts.finish()
                _saved.value = true
            } catch (e: Exception) {
                mutationFeedback.show(
                    if (e.isQuotaExceededFailure()) R.string.error_quota_exceeded
                    else R.string.error_save_failed
                )
            } finally {
                _isSaving.value = false
            }
        }
    }

    private suspend fun queueImageOrders(projectId: Int, current: ProjectEditorFormState) {
        val initial = _initialForm.value
        val removed = current.removedImageIds.toSet()
        reorderedIdsOrNull(
                initial.existingTitleImages.map { it.id },
                current.existingTitleImages.map { it.id },
                removed,
            )
            ?.let { projectRepository.queueTitleImageOrder(projectId, it) }
        current.steps.forEach { step ->
            val stepId = step.id ?: return@forEach
            val initialStep = initial.steps.firstOrNull { it.id == stepId } ?: return@forEach
            reorderedIdsOrNull(
                    initialStep.existingImages.map { it.id },
                    step.existingImages.map { it.id },
                    removed,
                )
                ?.let { projectRepository.queueStepImageOrder(projectId, stepId, it) }
        }
    }

    /** Deletes the project, but only for a confirmation that was given for this exact project. */
    fun delete(confirmedProjectId: Int) {
        val confirmed =
            DeleteConfirmation.confirm(
                requestedId = confirmedProjectId,
                currentId = route.projectId,
                loaded = _isLoaded.value,
            ) ?: return
        viewModelScope.launch {
            _isSaving.value = true
            try {
                projectRepository.deleteProject(confirmed)
                syncScheduler.replayThenSyncNow()
                mutationFeedback.showTrashed(
                    R.string.mutation_moved_to_trash,
                    TrashRef(TrashKind.Project, confirmed.id),
                )
                drafts.finish()
                _deleted.value = true
            } catch (e: Exception) {
                mutationFeedback.show(R.string.error_delete_failed)
            } finally {
                _isSaving.value = false
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val CANDIDATE_SEARCH_DEBOUNCE_MILLIS = 300L
        const val DRAFT_ID_KEY = "import_draft_id"
    }
}

private fun <T> List<T>.inserted(index: Int, item: T): List<T> =
    toMutableList().apply { add(index.coerceIn(0, size), item) }

/** The owner's yarns an editor may link, as the server offers them (`yarn-candidates`). */
data class YarnCandidates(
    val items: List<YarnCandidateDto> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val offline: Boolean = false,
    val failed: Boolean = false,
)

/** A picker row for a candidate: only what the server lists (no photos before the link exists). */
internal fun YarnCandidateDto.toEntity(ownerId: Long?): YarnEntity =
    YarnEntity(
        id = id,
        name = name,
        brand = brand,
        colorway = colorway,
        weightCategory = weightCategory,
        isFavorite = false,
        updatedAt = 0,
        previewUrl = null,
        detailJson = "{}",
        ownerId = ownerId,
    )
