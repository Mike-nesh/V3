package com.thapp.gamebooster.ui.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSearchBar
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogFilters(
    query: String,
    onQueryChanged: (String) -> Unit,
    selectedFilter: ActionLevelFilter,
    onFilterChanged: (ActionLevelFilter) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.Space12)) {
            ObsidianSearchBar(
                query = query,
                onQueryChange = onQueryChanged,
                placeholder = stringResource(R.string.ui_search_tool),
                onClear = { onQueryChanged("") },
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalArrangement = Arrangement.spacedBy(dimens.Space4),
            ) {
                ActionLevelFilter.entries.forEach { level ->
                    ObsidianFilterChip(
                        label = stringResource(level.labelRes),
                        selected = selectedFilter == level,
                        onClick = { onFilterChanged(level) },
                    )
                }
            }
        }
    }
}
