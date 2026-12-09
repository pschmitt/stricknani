package blue.anika.wolle.ui.projects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import blue.anika.wolle.R
import blue.anika.wolle.data.api.dto.ImageDto
import blue.anika.wolle.data.api.dto.ProjectDto
import blue.anika.wolle.data.api.dto.WashingSymbols
import blue.anika.wolle.data.repository.ItemAccess
import blue.anika.wolle.data.repository.access
import blue.anika.wolle.data.repository.galleryImages
import blue.anika.wolle.ui.common.ArchiveEntity
import blue.anika.wolle.ui.common.DestructiveDeleteIcon
import blue.anika.wolle.ui.common.DetailCardReorderState
import blue.anika.wolle.ui.common.DetailTitle
import blue.anika.wolle.ui.common.MdiIcons
import blue.anika.wolle.ui.common.PhosphorIcons
import blue.anika.wolle.ui.common.ProjectStatusBadge
import blue.anika.wolle.ui.common.ReorderableDetailCard
import blue.anika.wolle.ui.common.SectionActions
import blue.anika.wolle.ui.common.SourceRows
import blue.anika.wolle.ui.common.TextSizeMenuSection
import blue.anika.wolle.ui.common.WashingInstructionsCard
import blue.anika.wolle.ui.common.copyLines
import blue.anika.wolle.ui.common.dryingLabel
import blue.anika.wolle.ui.projects.print.PrintLabels
import coil3.compose.AsyncImage

/** The top bar's actions: a running timer chip and the More menu. */
@Composable
internal fun ProjectDetailActions(
    isFavorite: Boolean,
    isDone: Boolean,
    access: ItemAccess,
    timerAvailable: Boolean,
    timerRunning: Boolean,
    timerSeconds: Long,
    timerReminderDue: Boolean,
    textStep: Int,
    sharingOffered: Boolean,
    onOpenTimer: () -> Unit,
    onEdit: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleStatus: () -> Unit,
    onTextStepChange: (Int) -> Unit,
    onPrint: () -> Unit,
    onShare: () -> Unit,
    onLeave: () -> Unit,
    onDelete: () -> Unit,
) {

    var menuExpanded by remember { mutableStateOf(false) }
    // The bar keeps only a running timer and More; Edit, Favorite, an idle
    // timer, Share and Delete sit in the menu.
    if (timerAvailable && timerRunning) {
        ProjectTimerChip(
            totalSeconds = timerSeconds,
            running = timerRunning,
            attention = timerReminderDue,
            onClick = { onOpenTimer() },
        )
    }
    IconButton(onClick = { menuExpanded = true }) {
        Icon(
            Icons.Filled.MoreVert,
            contentDescription = stringResource(R.string.project_detail_more_actions_description),
        )
    }
    DropdownMenu(
        expanded = menuExpanded,
        onDismissRequest = { menuExpanded = false },
    ) {
        if (access.canEdit) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_edit)) },
                leadingIcon = {
                    Icon(Icons.Filled.Edit, contentDescription = null)
                },
                onClick = {
                    menuExpanded = false
                    onEdit()
                },
            )
        }
        DropdownMenuItem(
            text = {
                Text(
                    stringResource(
                        if (isFavorite) R.string.common_unfavorite else R.string.common_favorite
                    )
                )
            },
            leadingIcon = {
                Icon(
                    if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = null,
                    tint =
                        if (isFavorite) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = {
                menuExpanded = false
                onToggleFavorite()
            },
        )
        if (access.canEdit) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(
                            if (isDone) R.string.project_mark_in_progress
                            else R.string.project_mark_done
                        )
                    )
                },
                leadingIcon = {
                    Icon(Icons.Filled.Check, contentDescription = null)
                },
                onClick = {
                    menuExpanded = false
                    onToggleStatus()
                },
            )
        }
        if (timerAvailable && !timerRunning) {
            DropdownMenuItem(
                text = {
                    Text(stringResource(R.string.project_timer_title))
                },
                leadingIcon = {
                    Icon(Icons.Filled.Timer, contentDescription = null)
                },
                onClick = {
                    menuExpanded = false
                    onOpenTimer()
                },
            )
        }
        HorizontalDivider()
        TextSizeMenuSection(
            step = textStep,
            onStepChange = onTextStepChange,
        )
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(stringResource(R.string.print_action)) },
            leadingIcon = {
                Icon(PhosphorIcons.Printer, contentDescription = null)
            },
            onClick = {
                menuExpanded = false
                onPrint()
            },
        )
        if (sharingOffered) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sharing_share)) },
                leadingIcon = {
                    Icon(
                        PhosphorIcons.ShareNetwork,
                        contentDescription = null,
                    )
                },
                onClick = {
                    menuExpanded = false
                    onShare()
                },
            )
        }
        if (access.canLeave || access.canManage) HorizontalDivider()
        if (access.canLeave) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sharing_leave)) },
                leadingIcon = {
                    Icon(
                        PhosphorIcons.UsersThree,
                        contentDescription = null,
                    )
                },
                onClick = {
                    menuExpanded = false
                    onLeave()
                },
            )
        }
        if (access.canManage) {
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.common_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = {
                    DestructiveDeleteIcon(contentDescription = null)
                },
                onClick = {
                    menuExpanded = false
                    onDelete()
                },
            )
        }
    }
}

/** The labels of the printed project page, in the app's language. */
@Composable
internal fun rememberProjectPrintLabels(): PrintLabels {
    return PrintLabels(
        details = stringResource(R.string.project_detail_details_title),
        category = stringResource(R.string.common_field_category),
        needles = stringResource(R.string.common_field_needles),
        yarn = stringResource(R.string.project_detail_field_yarn),
        otherMaterials = stringResource(R.string.common_field_other_materials),
        tags = stringResource(R.string.project_editor_tags_label),
        stitchSample = stringResource(R.string.common_field_stitch_sample),
        linkedYarns = stringResource(R.string.project_detail_linked_yarns_title),
        description = stringResource(R.string.project_detail_description_title),
        steps = stringResource(R.string.project_detail_steps_title),
        notes = stringResource(R.string.project_detail_notes_title),
        washingInstructions = stringResource(R.string.washing_instructions),
        handWashOnly = stringResource(R.string.washing_hand_wash_only),
        washingDryingLabels =
            blue.anika.wolle.data.api.dto.Drying.entries.associateWith {
                stringResource(dryingLabel(it))
            },
    )
}

/** Details: needles, stitch sample, source and the update date. */
@Composable
internal fun ProjectDetailsCard(
    detail: ProjectDto,
    slot: ProjectCardSlot,
    edit: ((String) -> Unit)?,
    stitchSampleImages: List<ImageDto>,
    canArchive: Boolean,
    onArchived: () -> Unit,
    resolveMediaUrl: (String?) -> String?,
    onOpenImage: (String) -> Unit,
) {
    ProjectSlottedCard(
        slot = slot,
        title = stringResource(R.string.project_detail_details_title),
        icon = PhosphorIcons.Info,
        onEdit = edit?.let { e -> { e(ProjectEditorFocus.DETAILS) } },
        copyText =
            (copyLines(
                    stringResource(R.string.common_field_needles) to detail.needles,
                    stringResource(R.string.common_field_stitch_sample) to detail.stitchSample,
                ) +
                    listOfNotNull(detail.link?.takeIf { it.isNotBlank() }).joinToString("") {
                        "\n$it"
                    })
                .trimStart('\n'),
    ) {
        // The yarn is listed under Materials only.
        detail.needles?.let {
            DetailRow(
                stringResource(R.string.common_field_needles),
                it,
                icon = PhosphorIcons.Needle,
            )
        }
        if (detail.stitchSample != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Icon(
                    PhosphorIcons.Ruler,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.common_field_stitch_sample),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ProjectMarkdown(
                value = detail.stitchSample.orEmpty(),
                resolveMediaUrl = resolveMediaUrl,
                onImageClick = onOpenImage,
                keepLineBreaks = true,
            )
            StitchSampleImages(
                stitchSampleImages,
                resolveMediaUrl,
                onOpenImage,
            )
        }
        SourceRows(
            entity = ArchiveEntity.PROJECT,
            id = detail.id,
            link = detail.link,
            linkArchive = detail.linkArchive,
            openLabel = stringResource(R.string.project_detail_source_open),
            archiveLabel = stringResource(R.string.project_detail_source_archive),
            canArchive = canArchive,
            onArchived = onArchived,
        )
        updatedDate(detail.updatedAt)?.let {
            DetailRow(stringResource(R.string.common_field_updated), it)
        }
    }
}

/** Materials: linked yarns, other materials and the care instructions; collapsible. */
@Composable
internal fun ProjectMaterialsCard(
    detail: ProjectDto,
    linkedYarns: List<LinkedYarn>,
    careText: String?,
    careSymbols: WashingSymbols?,
    slot: ProjectCardSlot,
    edit: ((String) -> Unit)?,
    onYarnClick: (Int) -> Unit,
    resolveMediaUrl: (String?) -> String?,
    onOpenImage: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    ProjectSlottedCard(
        slot = slot,
        title = stringResource(R.string.project_detail_materials_title),
        icon = MdiIcons.YarnBall,
        onEdit = edit?.let { e -> { e(ProjectEditorFocus.LINKED_YARNS) } },
        copyText =
            (linkedYarns.map { it.name }.ifEmpty { listOfNotNull(detail.yarn) } +
                    listOfNotNull(detail.otherMaterials))
                .joinToString("\n"),
        // The heading's chevron opens and closes it, like the web's section.
        headerAction = {
            IconButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("e2e-materials-toggle"),
            ) {
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription =
                        stringResource(
                            if (expanded) R.string.project_detail_materials_hide
                            else R.string.project_detail_materials_show
                        ),
                )
            }
        },
    ) {
        if (expanded) {
            // One tile per yarn: its row, and its notes (the amount)
            // aligned under the name, like the web.
            linkedYarns.forEachIndexed { index, yarn ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border =
                        BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                        ),
                    modifier = Modifier.fillMaxWidth().padding(top = if (index > 0) 8.dp else 0.dp),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        LinkedEntityRow(
                            name = yarn.name,
                            previewUrl = yarn.previewUrl?.let(resolveMediaUrl),
                            fallbackIcon = MdiIcons.YarnBall,
                            onClick = { onYarnClick(yarn.id) },
                            subtitle = yarn.subtitle,
                        )
                        // The yarn's notes; no yarn source link here, the
                        // yarn page has it.
                        yarn.notes?.let {
                            ProjectMarkdown(
                                value = it,
                                resolveMediaUrl = resolveMediaUrl,
                                onImageClick = onOpenImage,
                                // The picture (48dp) and its gap (12dp).
                                modifier = Modifier.padding(start = 60.dp),
                            )
                        }
                    }
                }
            }
            // An older project's yarn text, when no yarn is linked (as on
            // the web).
            if (linkedYarns.isEmpty()) {
                DetailRow(
                    stringResource(R.string.project_detail_field_yarn),
                    detail.yarn ?: stringResource(R.string.project_detail_not_recorded),
                    icon = PhosphorIcons.Yarn,
                )
            }
            detail.otherMaterials?.let {
                if (linkedYarns.isNotEmpty() || detail.yarn != null) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
                DetailRow(
                    stringResource(R.string.common_field_other_materials),
                    it,
                    icon = PhosphorIcons.Scissors,
                )
            }
            if (!careText.isNullOrBlank() || careSymbols?.isEmpty() == false) {
                WashingInstructionsCard(
                    value = careText.orEmpty(),
                    symbols = careSymbols,
                )
            }
        }
    }
}

/** Pattern notes. */
@Composable
internal fun ProjectPatternCard(
    detail: ProjectDto,
    slot: ProjectCardSlot,
    edit: ((String) -> Unit)?,
    resolveMediaUrl: (String?) -> String?,
    onOpenImage: (String) -> Unit,
) {
    ProjectSlottedCard(
        slot = slot,
        title = stringResource(R.string.project_detail_pattern_notes_title),
        icon = PhosphorIcons.NotePencil,
        onEdit = edit?.let { e -> { e(ProjectEditorFocus.DESCRIPTION) } },
        copyText = detail.description,
    ) {
        Text(
            stringResource(R.string.project_detail_pattern_reference),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("project-pattern-reference"),
        )
        val description = detail.description
        if (description != null) {
            ProjectMarkdown(
                value = description,
                resolveMediaUrl = resolveMediaUrl,
                onImageClick = onOpenImage,
            )
        } else {
            Text(
                stringResource(R.string.project_detail_no_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** The steps, each with its own Edit / Copy menu. */
@Composable
internal fun ProjectStepsCard(
    detail: ProjectDto,
    slot: ProjectCardSlot,
    edit: ((String) -> Unit)?,
    resolveMediaUrl: (String?) -> String?,
    onOpenImage: (String) -> Unit,
) {
    ProjectSlottedCard(
        slot = slot,
        title = stringResource(R.string.project_detail_steps_title),
        icon = PhosphorIcons.ListNumbers,
    ) {
        val sortedSteps = remember(detail.steps) { detail.steps.sortedBy { it.stepNumber } }
        sortedSteps.forEachIndexed { index, step ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 12.dp))
            // Each step has its own Edit / Copy text menu; Edit opens that
            // step.
            val stepHeading = "${step.stepNumber}. ${step.title}"
            SectionActions(
                what = stepHeading,
                copyText = listOfNotNull(stepHeading, step.description).joinToString("\n\n"),
                onEdit = edit?.let { e -> { e(ProjectEditorFocus.step(step.id)) } },
            ) {
                Text(
                    "${step.stepNumber}. ${step.title}",
                    style = MaterialTheme.typography.titleSmall,
                )
                step.description?.let {
                    ProjectMarkdown(
                        value = it,
                        resolveMediaUrl = resolveMediaUrl,
                        onImageClick = onOpenImage,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** Name, category, status and tags. */
@Composable
internal fun ProjectDetailHeader(detail: ProjectDto) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DetailTitle(detail.name)
        detail.category?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ProjectStatusBadge(detail.status, Modifier.padding(vertical = 2.dp))
        if (detail.tags.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                detail.tags.forEach { tag ->
                    AssistChip(onClick = {}, label = { Text(tag) })
                }
            }
        }
    }
}

/** The photo strip under the title. */
@Composable
internal fun ProjectGalleryRow(
    detail: ProjectDto,
    resolveMediaUrl: (String?) -> String?,
    onOpenImage: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(detail.galleryImages(), key = { _, image -> image.id }) { _, image ->
            val url = resolveMediaUrl(image.url)
            AsyncImage(
                // SNA-36: reuse the already-remembered imageUrls instead of
                // recomputing resolveMediaUrl per item.
                model = url,
                contentDescription = image.altText,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier.size(160.dp).clip(RoundedCornerShape(16.dp)).clickable {
                        url?.let(onOpenImage)
                    },
            )
        }
    }
}

/** Where a card sits in the reorderable list; passed to the shared reorderable card. */
internal class ProjectCardSlot(
    val cardKey: String,
    val cardIndex: Int,
    val listState: LazyListState,
    val orderedKeys: List<String>,
    val itemIndexOffset: Int,
    val reorderState: DetailCardReorderState,
    val onMove: (Int, Int) -> Unit,
)

@Composable
private fun ProjectSlottedCard(
    slot: ProjectCardSlot,
    title: String,
    icon: ImageVector? = null,
    onEdit: (() -> Unit)? = null,
    copyText: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ReorderableDetailCard(
        title = title,
        cardKey = slot.cardKey,
        cardIndex = slot.cardIndex,
        listState = slot.listState,
        orderedKeys = slot.orderedKeys,
        itemIndexOffset = slot.itemIndexOffset,
        reorderState = slot.reorderState,
        onMove = slot.onMove,
        icon = icon,
        onEdit = onEdit,
        copyText = copyText,
        headerAction = headerAction,
        content = content,
    )
}
