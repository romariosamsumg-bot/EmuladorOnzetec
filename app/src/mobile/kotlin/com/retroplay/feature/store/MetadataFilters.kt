package com.retroplay.feature.store

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.retroplay.R
import com.retroplay.core.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataFilters(state: StoreUi.List, vm: StoreViewModel) {
    var field by rememberSaveable { mutableStateOf<String?>(null) }
    val developer = stringResource(R.string.store_developer_filter)
    val genre = stringResource(R.string.store_genre_filter)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterTrigger(state.developer, developer, Modifier.weight(1f)) { field = "developer" }
        FilterTrigger(state.genre, genre, Modifier.weight(1f)) { field = "genre" }
    }
    if (field == null) return
    val dev = field == "developer"
    val selected = if (dev) state.developer else state.genre
    var query by rememberSaveable(field) { mutableStateOf("") }
    val options = if (dev) state.developers else state.genres
    val matches = remember(options, query) { options.filter { it.contains(query.trim(), ignoreCase = true) } }
    val scroll = rememberLazyListState()
    LaunchedEffect(query) { scroll.scrollToItem(0) }
    fun choose(value: String?) {
        if (dev) vm.setDeveloper(value) else vm.setGenre(value)
        field = null
    }
    ModalBottomSheet(
        onDismissRequest = { field = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (dev) developer else genre, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = { field = null }) {
                    Icon(painterResource(R.drawable.ic_gm_close), stringResource(R.string.media_close))
                }
            }
            OutlinedTextField(query, { query = it }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                shape = RoundedCornerShape(24.dp),
                placeholder = { Text(stringResource(R.string.nav_search)) },
                leadingIcon = { Icon(painterResource(UiR.drawable.ic_nav_search), null) })
            LazyColumn(state = scroll, modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                item { FilterChoice(stringResource(if (dev) R.string.store_all_developers else R.string.store_all_genres), selected == null) { choose(null) } }
                items(matches, key = { it }) { value -> FilterChoice(value, value == selected) { choose(value) } }
                if (matches.isEmpty()) item { Text(stringResource(R.string.store_filter_no_matches), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun FilterTrigger(value: String?, title: String, modifier: Modifier, open: () -> Unit) {
    FilterChip(selected = value != null, onClick = open, modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        label = { Text(value ?: title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = { Text("▾", color = MaterialTheme.colorScheme.primary) })
}

@Composable
private fun FilterChoice(text: String, selected: Boolean, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(if (selected) colors.primary.copy(alpha = 0.13f) else colors.surface,
        RoundedCornerShape(12.dp)).selectable(selected, role = Role.RadioButton, onClick = choose)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = if (selected) colors.primary else colors.onSurface,
            style = MaterialTheme.typography.bodyLarge)
        if (selected) Icon(painterResource(R.drawable.ic_gm_check), null, Modifier.size(20.dp), tint = colors.primary)
    }
}
