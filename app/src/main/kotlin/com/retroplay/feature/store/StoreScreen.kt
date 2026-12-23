package com.retroplay.feature.store

import android.text.format.Formatter
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.retroplay.R
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.feature.library.Chip
import com.retroplay.ui.components.CenteredDialog
import com.retroplay.ui.components.RestoreOrInitialFocus
import com.retroplay.ui.components.rememberFocus
import com.retroplay.ui.components.rememberFocusMemory
import com.retroplay.ui.components.rememberInitialFocus
import com.retroplay.core.ui.R as UiR

/** Loja "Baixar jogos" da TV: busca, filtro por console e lista com Baixar/Jogar. */
@Composable
fun StoreScreen(onOpenGame: (Long) -> Unit, viewModel: StoreViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val system by viewModel.system.collectAsStateWithLifecycle()
    var typing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(top = 28.dp).testTag("screen_store")) {
        Text(stringResource(R.string.store_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 48.dp))
        when (val s = ui) {
            StoreUi.Loading -> Text("…", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, top = 24.dp).testTag("store_loading"))
            StoreUi.Soon -> Soon()
            StoreUi.Error -> {
                val focus = rememberInitialFocus()
                Column(Modifier.padding(start = 48.dp, top = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(R.string.store_error), style = MaterialTheme.typography.titleLarge, modifier = Modifier.testTag("store_error"))
                    Chip(stringResource(R.string.store_retry), "store_retry", modifier = Modifier.focusRequester(focus)) { viewModel.refresh() }
                }
            }
            is StoreUi.List -> StoreList(s, query, system, viewModel, onOpenGame) { typing = true }
        }
    }
    if (typing) SearchKeyboard(query, viewModel) { typing = false }
}

/** Catálogo vazio. */
@Composable
private fun Soon() {
    Row(
        Modifier.padding(start = 48.dp, end = 48.dp, top = 48.dp).testTag("store_soon"),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(120.dp).clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(UiR.drawable.ic_download), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp)) }
        Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.store_soon_title), style = MaterialTheme.typography.displaySmall)
            Text(stringResource(R.string.store_soon_body), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StoreList(s: StoreUi.List, query: String, system: String?, vm: StoreViewModel, onOpenGame: (Long) -> Unit, onSearch: () -> Unit) {
    val memory = rememberFocusMemory()
    val first = remember { FocusRequester() }
    RestoreOrInitialFocus(memory, first)
    LazyRow(
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 14.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.testTag("store_filters"),
    ) {
        item(key = "search") {
            Chip(
                "🔍 " + query.ifEmpty { stringResource(R.string.store_search) }, "store_search", active = query.isNotEmpty(),
                modifier = Modifier.focusRequester(first).rememberFocus(memory, "search"), onClick = onSearch,
            )
        }
        item(key = "all") { Chip(stringResource(R.string.store_all), "store_sys_all", active = system == null, modifier = Modifier.rememberFocus(memory, "all")) { vm.setSystem(null) } }
        items(s.systems, key = { it.value }) { id ->
            Chip(SystemRegistry.byId(id)?.displayName ?: id.value, "store_sys_${id.value}", active = system == id.value, modifier = Modifier.rememberFocus(memory, "sys_${id.value}")) {
                vm.setSystem(if (system == id.value) null else id.value)
            }
        }
    }
    MetadataFilters(s, vm)
    Text(
        androidx.compose.ui.res.pluralStringResource(R.plurals.store_count, s.items.size, s.items.size),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 48.dp).testTag("store_count"),
    )
    if (s.items.isEmpty()) {
        Text(stringResource(R.string.store_none), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, top = 32.dp).testTag("store_none"))
        return
    }
    LazyColumn(
        Modifier.fillMaxWidth().testTag("store_list"),
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 10.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(s.items, key = { it.entry.id }) { item ->
            StoreRow(item, memory, vm, onOpenGame)
        }
    }
}

@Composable
private fun StoreRow(item: StoreItem, memory: com.retroplay.ui.components.FocusMemory, vm: StoreViewModel, onOpenGame: (Long) -> Unit) {
    val e = item.entry
    val system = SystemRegistry.byId(e.system)
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(12.dp)
            .testTag("store_item_${e.id}"),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StoreCover(e, system, Modifier.width(90.dp).height(120.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(system?.displayName, e.year, e.genre, stringResource(R.string.store_by, e.developer ?: e.author)).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1,
            )
            e.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (!e.referenceOnly) Text(
                stringResource(R.string.store_size, Formatter.formatShortFileSize(context, e.sizeBytes)) + "  ·  " + stringResource(R.string.store_license, e.license),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                modifier = Modifier.testTag("store_size_${e.id}"),
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StoreAction(item, Modifier.rememberFocus(memory, "item_${e.id}"), vm, onOpenGame)
        }
    }
}

/** Botão de cada jogo: Baixar → Baixando 45% (OK cancela) → Conferindo → Jogar. */
@Composable
private fun StoreAction(item: StoreItem, modifier: Modifier, vm: StoreViewModel, onOpenGame: (Long) -> Unit) {
    val e = item.entry
    val tag = "store_action_${e.id}"
    val installed = item.installedGameId
    if (e.referenceOnly && installed == null) {
        Text(stringResource(R.string.store_disc_info), modifier = modifier.focusable(), style = MaterialTheme.typography.labelMedium)
        return
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val permission = android.Manifest.permission.POST_NOTIFICATIONS
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { vm.download(e) }
    val start = {
        val prefs = context.getSharedPreferences("store_permissions", android.content.Context.MODE_PRIVATE)
        if (android.os.Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED && !prefs.getBoolean("asked", false)) {
            prefs.edit().putBoolean("asked", true).apply()
            launcher.launch(permission)
        } else vm.download(e)
    }
    val d = item.download
    if (installed == null && d is DownloadState.Failed) {
        Text(failText(d.reason), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("store_fail_${e.id}"))
    }
    // Um só botão em todos os estados: ao apertar Baixar ele vira o progresso (e depois Jogar)
    // sem sair da tela, então o foco continua nele (antes o botão era trocado por outro, o foco
    // se perdia e caía no menu lateral).
    val label = when {
        installed != null -> "▶ " + stringResource(R.string.store_play)
        d is DownloadState.Running -> stringResource(R.string.store_downloading, d.percent) + "  ·  " + stringResource(R.string.store_cancel)
        d == DownloadState.Verifying -> stringResource(R.string.store_verifying)
        d == DownloadState.Done -> stringResource(R.string.store_ready)
        d is DownloadState.Failed -> "⬇ " + stringResource(R.string.store_retry)
        else -> "⬇ " + stringResource(R.string.store_download)
    }
    val active = installed != null || d is DownloadState.Running
    val action: () -> Unit = when {
        installed != null -> { { onOpenGame(installed) } }
        d is DownloadState.Running -> { { vm.cancel(e) } }
        d == DownloadState.Verifying || d == DownloadState.Done -> { {} }
        else -> start
    }
    Chip(label, tag, active = active, modifier = modifier, onClick = action)
}

@Composable
internal fun failText(r: DownloadState.Reason): String = stringResource(
    when (r) {
        DownloadState.Reason.NO_SPACE -> R.string.store_fail_space
        DownloadState.Reason.NETWORK -> R.string.store_fail_network
        DownloadState.Reason.CORRUPT -> R.string.store_fail_corrupt
        DownloadState.Reason.NOT_A_GAME -> R.string.store_fail_notgame
    },
)

/** Capa do catálogo; sem capa (ou enquanto carrega), um bloco com a cor e o nome do console. */
@Composable
internal fun StoreCover(e: StoreEntry, system: GameSystem?, modifier: Modifier) {
    val accent = system?.let { Color(it.accentColor) } ?: MaterialTheme.colorScheme.primary
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.35f)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(system?.shortName ?: "", style = MaterialTheme.typography.labelLarge, color = Color.White)
        com.retroplay.ui.components.StorePoster(e,Modifier.fillMaxSize())
    }
}

/** Teclado em grade para pesquisar pelo controle remoto. */
@Composable
private fun SearchKeyboard(query: String, vm: StoreViewModel, onDone: () -> Unit) {
    val first = rememberInitialFocus()
    CenteredDialog(onDismissRequest = onDone) {
        Column(
            Modifier.widthIn(max = 640.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).padding(24.dp).testTag("store_keyboard"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.store_search), style = MaterialTheme.typography.headlineSmall)
            Box(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    query.ifEmpty { stringResource(R.string.store_search_hint) },
                    color = if (query.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("store_query"),
                )
            }
            "abcdefghijklmnopqrstuvwxyz0123456789".chunked(10).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { i, c ->
                        Chip(c.uppercase(), "store_key_$c", compact = true, modifier = if (r == 0 && i == 0) Modifier.focusRequester(first) else Modifier) { vm.type(c.toString()) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("␣", "store_key_space") { vm.type(" ") }
                Chip("⌫", "store_key_back") { vm.backspace() }
                Chip(stringResource(R.string.search_clear), "store_key_clear") { vm.setQuery("") }
                Chip(stringResource(R.string.store_done), "store_key_ok", active = true, onClick = onDone)
            }
        }
    }
}
