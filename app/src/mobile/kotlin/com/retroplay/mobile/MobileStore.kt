package com.retroplay.mobile

import android.text.format.Formatter
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.store.DownloadState
import com.retroplay.feature.store.StoreCover
import com.retroplay.feature.store.StoreItem
import com.retroplay.feature.store.StoreUi
import com.retroplay.feature.store.StoreViewModel
import com.retroplay.feature.store.failText
import com.retroplay.core.ui.R as UiR

/** Loja "Baixar jogos" no celular: busca pelo teclado, filtro por console e lista. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileStore(nav: MobileNav, viewModel: StoreViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val system by viewModel.system.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.store_title)) }, navigationIcon = { BackButton(nav) }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().testTag("screen_store")) {
            when (val s = ui) {
                StoreUi.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp).testTag("store_loading"))
                StoreUi.Soon -> EmptyState(UiR.drawable.ic_download, stringResource(R.string.store_soon_title), stringResource(R.string.store_soon_body), tag = "store_soon")
                StoreUi.Error -> EmptyState(
                    UiR.drawable.ic_download, stringResource(R.string.store_error), null,
                    action = stringResource(R.string.store_retry), onAction = viewModel::refresh, tag = "store_error",
                )
                is StoreUi.List -> {
                    OutlinedTextField(
                        value = query, onValueChange = viewModel::setQuery, singleLine = true,
                        placeholder = { Text(stringResource(R.string.store_search_hint)) },
                        leadingIcon = { Icon(painterResource(UiR.drawable.ic_nav_search), null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { viewModel.setQuery("") }) { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_gm_close), contentDescription = stringResource(R.string.lib_clear)) } },
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("store_search"),
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(system == null, { viewModel.setSystem(null) }, { Text(stringResource(R.string.store_all)) }, Modifier.testTag("store_sys_all"))
                        s.systems.forEach { id ->
                            FilterChip(
                                system == id.value, { viewModel.setSystem(if (system == id.value) null else id.value) },
                                { Text(SystemRegistry.byId(id)?.displayName ?: id.value) }, Modifier.testTag("store_sys_${id.value}"),
                            )
                        }
                    }
                    com.retroplay.feature.store.MetadataFilters(s, viewModel)
                    Caption(androidx.compose.ui.res.pluralStringResource(R.plurals.store_count, s.items.size, s.items.size), Modifier.padding(start = 16.dp, top = 4.dp).testTag("store_count"))
                    if (s.items.isEmpty()) {
                        EmptyState(UiR.drawable.ic_nav_search, stringResource(R.string.store_none), null, tag = "store_none")
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize().testTag("store_list"),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(s.items, key = { it.entry.id }) { item -> StoreCard(item, viewModel, nav) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoreCard(item: StoreItem, vm: StoreViewModel, nav: MobileNav) {
    val e = item.entry
    val system = SystemRegistry.byId(e.system)
    val context = LocalContext.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().testTag("store_item_${e.id}"),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            StoreCover(e, system, Modifier.width(72.dp).height(96.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(e.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(system?.displayName, e.year, e.genre, stringResource(R.string.store_by, e.developer ?: e.author)).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                )
                e.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (!e.browserLink && !e.referenceOnly) Caption(
                    listOfNotNull(
                        Formatter.formatShortFileSize(context, e.sizeBytes),
                        // Licença só quando é um nome curto conhecido (ex.: "MIT", "CC BY 4.0"), não um aviso.
                        e.license.trim().takeIf { it.isNotEmpty() && it.length <= 24 && !it.contains("não", true) && !it.contains("not ", true) },
                    ).joinToString(" · "),
                    Modifier.testTag("store_size_${e.id}"),
                )
                Box(Modifier.padding(top = 4.dp)) { Action(item, vm, nav) }
            }
        }
    }
}

@Composable
private fun Action(item: StoreItem, vm: StoreViewModel, nav: MobileNav) {
    val e = item.entry
    val tag = "store_action_${e.id}"
    item.installedGameId?.let { id ->
        Button(onClick = { nav.game(id) }, modifier = Modifier.testTag(tag)) { ButtonIcon(R.drawable.ic_gm_play); Text(stringResource(R.string.store_play)) }
        return
    }
    if (e.referenceOnly) {
        TextButton(onClick = { nav.library() }) { Text(stringResource(R.string.store_import_disc)) }
        return
    }
    if (e.browserLink) {
        Text("Extraia o RAR e importe o disco em Adicionar jogos.", style = MaterialTheme.typography.bodySmall)
        val context = LocalContext.current
        Button(onClick = {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(e.fileUrl))
            try { context.startActivity(intent) } catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(context, "Instale um navegador para abrir o MediaFire.", android.widget.Toast.LENGTH_LONG).show()
            }
        }, modifier = Modifier.testTag(tag)) { Text("Abrir MediaFire") }
        return
    }
    when (val d = item.download) {
        is DownloadState.Running -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinearProgressIndicator(progress = { d.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caption(stringResource(R.string.store_downloading, d.percent), Modifier.weight(1f))
                TextButton(onClick = { vm.cancel(e) }, modifier = Modifier.testTag(tag)) { Text(stringResource(R.string.store_cancel)) }
            }
        }
        DownloadState.Verifying -> Caption(stringResource(R.string.store_verifying), Modifier.testTag(tag))
        DownloadState.Done -> Caption(stringResource(R.string.store_ready), Modifier.testTag(tag))
        is DownloadState.Failed -> Column {
            Caption(failText(d.reason), Modifier.testTag("store_fail_${e.id}"), color = MaterialTheme.colorScheme.error)
            FilledTonalButton(onClick = { vm.download(e) }, modifier = Modifier.testTag(tag)) { ButtonIcon(R.drawable.ic_ui_download); Text(stringResource(R.string.store_retry)) }
        }
        null -> FilledTonalButton(onClick = { vm.download(e) }, modifier = Modifier.testTag(tag)) { ButtonIcon(R.drawable.ic_ui_download); Text(stringResource(R.string.store_download)) }
    }
}

@Composable
private fun ButtonIcon(icon: Int) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
}
