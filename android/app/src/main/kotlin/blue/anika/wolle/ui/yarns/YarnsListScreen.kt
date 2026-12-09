package blue.anika.wolle.ui.yarns

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import blue.anika.wolle.R
import blue.anika.wolle.data.api.v2.ImportJobDto
import blue.anika.wolle.data.imports.ImportTarget
import blue.anika.wolle.ui.common.AllFilterChip
import blue.anika.wolle.ui.common.EmptyState
import blue.anika.wolle.ui.common.FilterSearchField
import blue.anika.wolle.ui.common.FiltersChip
import blue.anika.wolle.ui.common.LibraryCardData
import blue.anika.wolle.ui.common.ListFiltersSheet
import blue.anika.wolle.ui.common.activeListFilterCount
import blue.anika.wolle.ui.common.LibraryCollection
import blue.anika.wolle.ui.common.LibraryDomain
import blue.anika.wolle.ui.common.LocalOwnerContext
import blue.anika.wolle.ui.common.MdiIcons
import blue.anika.wolle.ui.common.RefreshFeedbackEffect
import blue.anika.wolle.ui.common.StricknaniSnackbarHost
import blue.anika.wolle.ui.common.SuggestionKind
import blue.anika.wolle.ui.common.buildFilterSuggestions
import blue.anika.wolle.ui.common.isWideLibraryLayout
import blue.anika.wolle.ui.common.ownerBadge
import blue.anika.wolle.ui.common.ownerBadgeOf
import blue.anika.wolle.ui.common.rememberEveryoneFilter
import blue.anika.wolle.ui.common.rememberFixedFilterLabels
import blue.anika.wolle.ui.common.rememberIsAdmin
import blue.anika.wolle.ui.common.trashDaysLeft
import blue.anika.wolle.ui.common.trashedUpdatedAt
import blue.anika.wolle.ui.common.yarnChips
import blue.anika.wolle.ui.common.yarnMetaLine
import blue.anika.wolle.ui.imports.WaitingForReview
import blue.anika.wolle.ui.trash.TrashedListBody

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YarnsListScreen(
    onYarnClick: (Int) -> Unit,
    onAddYarnClick: () -> Unit,
    /** Opens the new-yarn editor on an import draft that waits for review. */
    onOpenDraft: (ImportJobDto) -> Unit = {},
    /** Shown as a back arrow when Yarns is not a visible tab (opened from Home's stash card). */
    onBack: (() -> Unit)? = null,
    /** Preselects the owner filter: `me`, `shared` or a user id (the `?owner=` of the web page). */
    initialOwner: String? = null,
    /** Preselects the Trash filter: `only` (the `?trashed=only` of the web page). */
    initialTrashed: String? = null,
    /** Opens a trashed yarn's read-only page (the Trash filter's cards). */
    onTrashedYarnClick: (Int) -> Unit = {},
    viewModel: YarnsListViewModel = hiltViewModel(),
) {
    val yarns by viewModel.yarns.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val favoritesOnly by viewModel.favoritesOnly.collectAsStateWithLifecycle()
    val ownerChoice by viewModel.ownerChoice.collectAsStateWithLifecycle()
    val trashedOnly by viewModel.trashedOnly.collectAsStateWithLifecycle()
    val trashedYarns by viewModel.trashedYarns.collectAsStateWithLifecycle()
    val owners by viewModel.owners.collectAsStateWithLifecycle()
    val currentUserId = LocalOwnerContext.current.currentUserId
    LaunchedEffect(currentUserId) { viewModel.setCurrentUserId(currentUserId) }
    LaunchedEffect(initialOwner, initialTrashed) {
        viewModel.applyInitialOwner(initialOwner, initialTrashed)
    }
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val refreshState by viewModel.refreshState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val wide = isWideLibraryLayout()

    RefreshFeedbackEffect(refreshState, snackbarHostState, viewModel::dismissRefreshFeedback)

    Scaffold(
        // Same title bar as the project list, so both libraries start the same way.
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.yarns_list_title)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.common_back),
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { StricknaniSnackbarHost(snackbarHostState) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddYarnClick,
                modifier = Modifier.testTag("e2e-new-yarn"),
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.yarns_list_new_yarn_fab)) },
                expanded =
                    !(if (wide) gridState.canScrollBackward else listState.canScrollBackward),
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
        ) {
            Column(Modifier.fillMaxSize()) {
                val isAdmin = rememberIsAdmin()
                val fixedLabels = rememberFixedFilterLabels()
                val suggestionOwners by viewModel.suggestionOwners.collectAsStateWithLifecycle()
                val suggestions =
                    remember(searchQuery, suggestionOwners, isAdmin, fixedLabels) {
                        buildFilterSuggestions(
                            query = searchQuery,
                            kind = SuggestionKind.Yarns,
                            tags = emptyList(),
                            categories = emptyList(),
                            owners = suggestionOwners,
                            isAdmin = isAdmin,
                            labels = fixedLabels,
                        )
                    }
                FilterSearchField(
                    value = searchQuery,
                    onValueChange = viewModel::onSearchQueryChange,
                    placeholder = stringResource(R.string.yarns_list_search_placeholder),
                    suggestions = suggestions,
                    onSuggestion = { viewModel.onSuggestionPicked(it.action) },
                    modifier = Modifier.fillMaxWidth(),
                )
                val (everyoneFilter, selectEveryone) = rememberEveryoneFilter()
                var showFilters by remember { mutableStateOf(false) }
                if (showFilters) {
                    ListFiltersSheet(
                        onDismiss = { showFilters = false },
                        ownerChoice = ownerChoice,
                        owners = owners,
                        onOwnerSelect = viewModel::onOwnerSelected,
                        onClear = { viewModel.onOwnerSelected(null) },
                        testTagPrefix = "yarns-list",
                    )
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier.testTag("yarns-list-filters"),
                ) {
                    item {
                        AllFilterChip(
                            selected =
                                !favoritesOnly &&
                                    ownerChoice == null &&
                                    !trashedOnly &&
                                    !everyoneFilter.mineSelected,
                            onClick = {
                                viewModel.clearFilters()
                                if (everyoneFilter.mineSelected) selectEveryone(true)
                            },
                        )
                    }
                    item(key = "favorites-only") {
                        FilterChip(
                            selected = favoritesOnly,
                            onClick = { viewModel.onFavoritesOnlyChange(!favoritesOnly) },
                            label = { Text(stringResource(R.string.yarns_list_favorites_only)) },
                        )
                    }
                    // The owner filter lives behind one button, as on the project list.
                    item(key = "filters") {
                        FiltersChip(
                            activeCount = activeListFilterCount(ownerChoice, null),
                            onClick = { showFilters = true },
                            modifier = Modifier.testTag("yarns-list-filters"),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))

                if (viewModel.importsOffered) {
                    WaitingForReview(
                        target = ImportTarget.Yarn,
                        onOpen = onOpenDraft,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    )
                }
                val filtered =
                    searchQuery.isNotBlank() ||
                        favoritesOnly ||
                        ownerChoice != null ||
                        trashedOnly ||
                        (everyoneFilter.available && !everyoneFilter.enabled)
                val emptyList: @Composable () -> Unit = {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().testTag("e2e-yarns-list"),
                    ) {
                        item {
                            EmptyState(
                                icon = MdiIcons.YarnBall,
                                title =
                                    stringResource(
                                        if (filtered) R.string.yarns_list_empty_filtered_title
                                        else R.string.yarns_list_empty_title
                                    ),
                                subtitle =
                                    stringResource(
                                        if (filtered) R.string.yarns_list_empty_filtered_subtitle
                                        else R.string.yarns_list_empty_subtitle
                                    ),
                                modifier = Modifier.fillMaxWidth().height(400.dp),
                            )
                        }
                    }
                }
                val detailsToAdd = stringResource(R.string.library_card_details_to_add)
                if (trashedOnly) {
                    TrashedListBody(
                        state = trashedYarns,
                        onRetry = viewModel::retryTrash,
                        onLeave = { viewModel.onTrashedOnlyChange(false) },
                    ) { trashed ->
                        if (trashed.isEmpty()) {
                            emptyList()
                        } else {
                            LibraryCollection(
                                items = trashed,
                                key = { it.id },
                                toCard = { yarn ->
                                    val me = LocalOwnerContext.current.currentUserId
                                    remember(yarn, detailsToAdd, me) {
                                        LibraryCardData(
                                            domain = LibraryDomain.Yarn,
                                            title = yarn.name,
                                            meta =
                                                yarnMetaLine(
                                                    yarn.brand,
                                                    yarn.colorway,
                                                    detailsToAdd,
                                                ),
                                            updatedAt = trashedUpdatedAt(yarn.updatedAt),
                                            imageUrl = viewModel.previewUrl(yarn),
                                            isFavorite = yarn.isFavorite,
                                            chips = yarnChips(yarn.weightCategory),
                                            trashDaysLeft =
                                                trashDaysLeft(
                                                    yarn.trashedAt,
                                                    yarn.purgeAt,
                                                    System.currentTimeMillis(),
                                                ),
                                            owner =
                                                ownerBadgeOf(
                                                    yarn.owner?.id,
                                                    yarn.owner?.name,
                                                    yarn.owner?.avatarUrl,
                                                    me,
                                                ),
                                            // Trashed items are read-only: no heart to toggle.
                                            favoriteToggleable = false,
                                        )
                                    }
                                },
                                onClick = { onTrashedYarnClick(it.id) },
                                onFavoriteClick = {},
                                listState = listState,
                                gridState = gridState,
                                modifier = Modifier.testTag("e2e-yarns-list"),
                            )
                        }
                    }
                } else if (yarns.isEmpty()) {
                    emptyList()
                } else {
                    LibraryCollection(
                        items = yarns,
                        key = { it.id },
                        toCard = { yarn ->
                            val me = LocalOwnerContext.current.currentUserId
                            remember(yarn, detailsToAdd, me) {
                                LibraryCardData(
                                    domain = LibraryDomain.Yarn,
                                    title = yarn.name,
                                    meta = yarnMetaLine(yarn.brand, yarn.colorway, detailsToAdd),
                                    updatedAt = yarn.updatedAt,
                                    imageUrl = viewModel.previewUrl(yarn),
                                    isFavorite = yarn.isFavorite,
                                    chips = yarnChips(yarn.weightCategory),
                                    owner = yarn.ownerBadge(me),
                                )
                            }
                        },
                        onClick = { onYarnClick(it.id) },
                        onFavoriteClick = viewModel::toggleFavorite,
                        listState = listState,
                        gridState = gridState,
                        modifier = Modifier.testTag("e2e-yarns-list"),
                    )
                }
            }
        }
    }
}
