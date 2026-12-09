package blue.anika.wolle.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import blue.anika.wolle.R

/** How many of the filters behind the "Filters" button are on (the owner and the category). */
fun activeListFilterCount(ownerChoice: OwnerChoice?, selectedCategory: String?): Int =
    (if (ownerChoice != null) 1 else 0) + (if (selectedCategory != null) 1 else 0)

/**
 * The "Filters" chip at the end of a list's status chips: "Filters", or "Filters · 2" with the
 * number of owner and category filters that are on. It opens [ListFiltersSheet].
 */
@Composable
fun FiltersChip(activeCount: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilterChip(
        selected = activeCount > 0,
        onClick = onClick,
        label = {
            Text(
                if (activeCount > 0) stringResource(R.string.list_filters_with_count, activeCount)
                else stringResource(R.string.list_filters)
            )
        },
        modifier = modifier,
    )
}

/**
 * The owner and category filters of the project and yarn lists, out of the scrolling chip row (the
 * same as the website's "Filters" panel): an Owner section (Mine, Shared with me, one chip per
 * other owner) and, when [categories] is given, a Category section. [onClear] turns both off.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ListFiltersSheet(
    onDismiss: () -> Unit,
    ownerChoice: OwnerChoice?,
    owners: List<OwnerBadgeData>,
    onOwnerSelect: (OwnerChoice?) -> Unit,
    onClear: () -> Unit,
    testTagPrefix: String,
    categories: List<String>? = null,
    selectedCategory: String? = null,
    onCategorySelect: (String?) -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("$testTagPrefix-filters-sheet"),
    ) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    stringResource(R.string.list_filters),
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(
                    onClick = onClear,
                    enabled = activeListFilterCount(ownerChoice, selectedCategory) > 0,
                    modifier = Modifier.testTag("$testTagPrefix-filters-clear"),
                ) {
                    Text(stringResource(R.string.list_filters_clear))
                }
            }

            Text(
                stringResource(R.string.list_filters_owner),
                style = MaterialTheme.typography.titleSmall,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = ownerChoice == OwnerChoice.Mine,
                    onClick = {
                        onOwnerSelect(
                            if (ownerChoice == OwnerChoice.Mine) null else OwnerChoice.Mine
                        )
                    },
                    label = { Text(stringResource(R.string.owner_filter_mine)) },
                    modifier = Modifier.testTag("$testTagPrefix-owner-mine"),
                )
                FilterChip(
                    selected = ownerChoice == OwnerChoice.Shared,
                    onClick = {
                        onOwnerSelect(
                            if (ownerChoice == OwnerChoice.Shared) null else OwnerChoice.Shared
                        )
                    },
                    label = { Text(stringResource(R.string.owner_filter_shared)) },
                    modifier = Modifier.testTag("$testTagPrefix-owner-shared"),
                )
                owners.forEach { owner ->
                    val selected = ownerChoice == OwnerChoice.User(owner.ownerId)
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onOwnerSelect(if (selected) null else OwnerChoice.User(owner.ownerId))
                        },
                        label = {
                            UserLabel(
                                ownerRef(owner),
                                size = UserLabelSize.Inline,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        },
                        modifier = Modifier.testTag("$testTagPrefix-owner-chip"),
                    )
                }
            }

            if (categories != null) {
                Text(
                    stringResource(R.string.list_filters_category),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (categories.isNotEmpty()) {
                    Text(
                        pluralStringResource(
                            R.plurals.list_filters_category_count,
                            categories.size,
                            categories.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    categories.forEach { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = {
                                onCategorySelect(
                                    if (selectedCategory == category) null else category
                                )
                            },
                            label = { Text(category) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
