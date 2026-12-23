package com.retroplay.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.retroplay.feature.details.*
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.rememberModalBottomSheetState
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.retroplay.R
import com.retroplay.domain.core.CoreInstallState
import com.retroplay.domain.library.CoverType
import com.retroplay.domain.library.CoverUrls
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.IdentStatus
import com.retroplay.domain.system.GameSystem
import com.retroplay.feature.console.coreErrorMessage
import com.retroplay.domain.library.DeleteResult
import com.retroplay.feature.details.DetailsState
import com.retroplay.feature.details.GameDetailsViewModel
import com.retroplay.feature.details.coverLabel
import com.retroplay.feature.details.formatDuration
import com.retroplay.feature.details.openTrailer
import com.retroplay.feature.details.romsetMessage
import com.retroplay.feature.home.genreName
import com.retroplay.feature.play.LaunchGamesEffect
import com.retroplay.feature.settings.PinDialog
import com.retroplay.ui.components.GameCover
import com.retroplay.core.ui.R as UiR

/** Detalhes do jogo em coluna: cena de fundo, capa, "Jogar", informações e opções numa folha inferior. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileDetails(nav: MobileNav, viewModel: GameDetailsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deletePin by viewModel.deletePin.collectAsStateWithLifecycle()
    val download by viewModel.launcher.coreDownload.collectAsStateWithLifecycle()
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val didYouKnow by viewModel.didYouKnow.collectAsStateWithLifecycle()
    val compat by viewModel.compat.collectAsStateWithLifecycle()
    val fetching by viewModel.fetching.collectAsStateWithLifecycle()
    LaunchGamesEffect(viewModel.launcher)
    LaunchedEffect(viewModel) {
        viewModel.coreSwitched.collect { name -> Toast.makeText(context, context.getString(R.string.compat_switched, name), Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(viewModel) {
        viewModel.deleteResults.collect { result ->
            val msg = when (result) {
                DeleteResult.DELETED -> R.string.delete_done
                DeleteResult.NO_PERMISSION -> R.string.delete_no_permission
                DeleteResult.NOT_FOUND -> R.string.delete_not_found
            }
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            if (result != DeleteResult.NO_PERMISSION) nav.back()
        }
    }
    when (val s = state) {
        DetailsState.Loading -> Box(Modifier.fillMaxSize())
        DetailsState.Missing -> LaunchedEffect(Unit) { nav.back() }
        is DetailsState.Ready -> {
            val game = s.game
            var options by rememberSaveable { mutableStateOf(false) }
            var renaming by rememberSaveable { mutableStateOf(false) }
            var copying by rememberSaveable { mutableStateOf(false) }
            var matching by rememberSaveable { mutableStateOf(false) }
            val canMatch = s.system.identification != com.retroplay.domain.system.IdentificationStrategy.ARCADE_ROMSET
            val canCopy = com.retroplay.feature.details.rememberCanCopySave(game, viewModel)
            var askPin by rememberSaveable { mutableStateOf(false) }
            var confirmDelete by rememberSaveable { mutableStateOf(false) }
            var showCompleted by rememberSaveable { mutableStateOf(false) }
            val isDiscGame = s.system.id.value in setOf("psx", "ps2")
            var recovery by rememberSaveable(game.id) { mutableStateOf(false) }
            if (recovery && isDiscGame) {
                var result by androidx.compose.runtime.remember(game.id) { mutableStateOf(R.string.disc_check) }
                var missingBios by androidx.compose.runtime.remember(game.id) { mutableStateOf(false) }
                LaunchedEffect(game.id) { result = viewModel.verifyDisc(game) }
                LaunchedEffect(game.id) { missingBios = viewModel.ps1BiosMissing(game) }
                AlertDialog(
                    onDismissRequest = { recovery = false },
                    title = { Text(stringResource(R.string.disc_help)) },
                    text = {
                        val hint = if (missingBios) stringResource(R.string.disc_bios_hint) + "\n\n" else ""
                        Text(stringResource(result) + "\n\n" + hint + stringResource(R.string.disc_explain))
                    },
                    confirmButton = {
                        TextButton(onClick = { recovery = false; viewModel.recoverDisc(game) }, modifier = Modifier.testTag("disc_recover")) {
                            Text(stringResource(R.string.disc_start))
                        }
                    },
                    dismissButton = { TextButton(onClick = { recovery = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
            DetailsBody(
                game = game,
                system = s.system,
                coreDownload = download,
                latestSave = s.latestSave,
                latestSaveText = s.latestSave?.let {
                    stringResource(
                        if (it.isAuto) R.string.ficha_auto else R.string.ficha_manual,
                        detailsDate(it.savedAt), it.slot,
                    )
                },
                summary = summary,
                didYouKnow = didYouKnow,
                onReadArticle = { nav.article(it) },
                onBack = { nav.back() },
                onContinue = s.latestSave?.let { save -> { viewModel.continueFrom(game, save) } },
                onPlay = { viewModel.play(game) },
                gameMode = {
                    if (com.retroplay.domain.settings.ConsoleSettings.quality(s.system.id) != null) {
                        Ps2ModePicker(game, viewModel)
                    }
                },
                onFriends = if (com.retroplay.domain.netplay.Netplay.supports(s.system.id)) ({ nav.netplay(game.id) }) else null,
                onFavorite = { viewModel.toggleFavorite(game) },
                onCompleted = {
                    if (game.completedAt == null) { com.retroplay.ui.feel.UiFeel.toggle(true); viewModel.setCompleted(game, true) }
                    showCompleted = true
                },
                onOptions = { options = true },
                compat = compat,
                onRate = { viewModel.rate(game, s.system, it) },
                onTrailer = { openTrailer(context, game.title, s.system.displayName) },
                fetching = fetching,
                onMatch = if (canMatch) ({ matching = true }) else null,
            )
            if (options) {
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                val scope = rememberCoroutineScope()
                // Fecha a folha com a animação e só depois abre a próxima janela.
                fun closeThen(action: () -> Unit) {
                    scope.launch { sheetState.hide() }.invokeOnCompletion { options = false; action() }
                }
                ModalBottomSheet(onDismissRequest = { options = false }, sheetState = sheetState, modifier = Modifier.testTag("options_sheet")) {
                    Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                        Text(stringResource(R.string.game_options), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
                        if (s.latestSave != null) SheetItem(stringResource(R.string.play_from_start), "details_play") {
                            closeThen { viewModel.play(game) }
                        }
                        if (isDiscGame) SheetItem(stringResource(R.string.ficha_help), "details_disc_help") {
                            closeThen { recovery = true }
                        }
                        SheetItem(stringResource(R.string.game_settings), "options_settings") { closeThen { nav.gameSettings(game.id) } }
                        SheetItem(stringResource(R.string.rename), "options_rename") { closeThen { renaming = true } }
                        if (canCopy) SheetItem(stringResource(R.string.copy_save), "options_copy_save") { closeThen { copying = true } }
                        if (canMatch) SheetItem(stringResource(R.string.match_game), "options_match") { closeThen { matching = true } }
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text(stringResource(R.string.options_cover), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
                        (listOf<CoverType?>(null) + game.availableCovers).forEach { type ->
                            ListItem(
                                headlineContent = { Text(stringResource(coverLabel(type))) },
                                leadingContent = { RadioButton(selected = !com.retroplay.ui.components.CoverLibrary.hasCustom(game) && game.coverOverride == type, onClick = null) },
                                modifier = Modifier.testTag("cover_${type?.name ?: "AUTO"}").clickableRow { com.retroplay.ui.components.CoverLibrary.save(context,game,null); viewModel.setCover(game, type) },
                            )
                        }
                        com.retroplay.ui.components.CoverPicker(game,s.system){viewModel.setCover(game,null)}
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.ficha_technical), style = MaterialTheme.typography.titleSmall)
                            Caption(stringResource(R.string.ficha_core, s.system.defaultCore.displayName))
                            Text(listOfNotNull(game.region,game.fileName).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            summary?.let { Caption(stringResource(R.string.details_summary_source, it.source)) }
                        }
                        SheetItem(stringResource(R.string.delete), "details_delete", danger = true) {
                            closeThen { if (deletePin != null) askPin = true else confirmDelete = true }
                        }
                    }
                }
            }
            if (showCompleted) {
                // "Eu zerei!": cartão pronto para compartilhar (WhatsApp, Instagram...).
                val card = com.retroplay.feature.completed.rememberCompletedCard(game, s.system)
                com.retroplay.feature.completed.CompletedDialog(card, onDismiss = { showCompleted = false }) {
                    TextButton(onClick = { viewModel.setCompleted(game, false); showCompleted = false }, modifier = Modifier.testTag("completed_undo")) {
                        Text(stringResource(R.string.completed_undo), color = Color.White.copy(alpha = 0.7f))
                    }
                    TextButton(onClick = { showCompleted = false }, modifier = Modifier.testTag("completed_close")) {
                        Text(stringResource(R.string.completed_close), color = Color.White)
                    }
                    Button(
                        onClick = { card?.let { com.retroplay.feature.completed.CompletedCard.share(context, it, game.title) } },
                        enabled = card != null, modifier = Modifier.testTag("completed_share"),
                    ) { Text(stringResource(R.string.completed_share)) }
                }
            }
            if (copying) com.retroplay.feature.details.CopySaveFlow(game, viewModel) { copying = false }
            if (matching) com.retroplay.feature.details.MatchGameFlow(game, viewModel) { matching = false }
            if (renaming) RenameDialog(game.title, onSave = { viewModel.rename(game, it); renaming = false }, onDismiss = { renaming = false })
            if (askPin && deletePin != null) {
                com.retroplay.feature.family.FamilyPinDialog(
                    onOk = { askPin = false; confirmDelete = true },
                    onDismiss = { askPin = false },
                )
            }
            if (confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text(stringResource(R.string.delete_title, game.title)) },
                    text = { Text(stringResource(R.string.delete_body, game.fileName)) },
                    confirmButton = {
                        TextButton(onClick = { confirmDelete = false; viewModel.delete(game) }, modifier = Modifier.testTag("delete_confirm")) {
                            Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }, modifier = Modifier.testTag("delete_cancel")) { Text(stringResource(R.string.cancel)) } },
                    modifier = Modifier.testTag("delete_dialog"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailsBody(
    game: Game,
    system: GameSystem,
    coreDownload: CoreInstallState?,
    latestSave: com.retroplay.domain.saves.SaveSlot?,
    latestSaveText: String?,
    summary: com.retroplay.domain.library.GameSummary?,
    didYouKnow: com.retroplay.domain.magazine.Trivia? = null,
    onReadArticle: (String) -> Unit = {},
    onBack: () -> Unit,
    onContinue: (() -> Unit)?,
    onPlay: () -> Unit,
    gameMode: @Composable () -> Unit = {},
    onFavorite: () -> Unit,
    onOptions: () -> Unit,
    onCompleted: () -> Unit = {},
    compat: com.retroplay.domain.library.CompatBadge? = null,
    onRate: (com.retroplay.domain.library.CompatLevel) -> Unit = {},
    onTrailer: () -> Unit,
    onFriends: (() -> Unit)? = null,
    fetching: Boolean = false,
    onMatch: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var favorite by remember(game.id, game.isFavorite) { mutableStateOf(game.isFavorite) }
    var scene by remember(game.id) { mutableStateOf<CoverType?>(null) }
    val scenes = listOf(CoverType.TITLE, CoverType.SNAP).filter { it in game.availableCovers }
    scene?.let { selected ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { scene = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { scene = null },contentAlignment=Alignment.Center) {
                AsyncImage(CoverUrls.url(system,game,selected), game.title, Modifier.fillMaxSize(), contentScale=ContentScale.Fit)
                TextButton(onClick={ scene=null }, modifier=Modifier.align(Alignment.TopEnd).background(Color.Black.copy(.75f))) {
                    Text(stringResource(R.string.ficha_close),color=Color.White)
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
      val spaceWidth = maxWidth
      val wide = spaceWidth > 580.dp
      val short = maxHeight < 445.dp
      val header = if (short) 80.dp else if (wide) 192.dp else 152.dp
      Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("screen_details")) {
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.matchParentSize()) { DetailArt(game,system,colors.background,false) }
            RoundIcon(R.drawable.ic_gm_back, stringResource(R.string.menu_back), "back", onClick = onBack)
            Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=header,bottom=14.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val coverWidth = if (wide) 156.dp else (spaceWidth * .29f).coerceAtMost(128.dp)
                Box(Modifier.width(coverWidth),contentAlignment=Alignment.CenterStart) {
                    DetailCover(game,system,coverWidth,if (short) 95.dp else 156.dp,latestSave?.thumbnailPath) {
                        Text("✓ " + stringResource(R.string.completed_done),style=type.labelSmall,color=Color.Black)
                    }
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Text(system.displayName, style=type.labelLarge,color=colors.primary)
                    Text(game.title,style=type.headlineSmall,fontWeight=FontWeight.Bold,modifier=Modifier.testTag("details_title"))
                    val players=game.players?.let { pluralStringResource(R.plurals.players,it,it) }
                    val meta=listOfNotNull(game.year,game.genre?.let { genreName(it) },players).joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta,style=type.bodySmall,color=colors.onSurfaceVariant)
                    game.developer?.let { Text(it,style=type.bodySmall,color=colors.onSurfaceVariant) }
                }
            }
        }
        Column(Modifier.fillMaxWidth().widthIn(max=780.dp).padding(horizontal=20.dp).padding(bottom=30.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
            game.basedOn?.let { original ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("details_based_on")) {
                    Text(
                        stringResource(R.string.details_variant),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primary).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    Caption(stringResource(R.string.details_based_on, original))
                }
            }
            Button(onClick={ com.retroplay.ui.feel.UiFeel.select(); (onContinue ?: onPlay)() },
                modifier=Modifier.fillMaxWidth().heightIn(min=54.dp).testTag(if(onContinue==null) "details_play" else "details_continue")) {
                Icon(painterResource(UiR.drawable.ic_play),null,Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if(onContinue==null) R.string.play else R.string.ficha_continue),style=type.titleMedium)
            }
            when (coreDownload) {
                is CoreInstallState.Downloading -> Caption(
                    stringResource(R.string.details_core_downloading, ((coreDownload.fraction ?: 0f) * 100).toInt()),
                    Modifier.testTag("details_core"), color = MaterialTheme.colorScheme.primary,
                )
                CoreInstallState.Queued -> Caption(stringResource(R.string.core_queued), Modifier.testTag("details_core"))
                is CoreInstallState.Failed -> Caption(stringResource(coreErrorMessage(coreDownload.error)), Modifier.testTag("details_core"), color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                if(onFriends!=null) Quick(R.drawable.ic_ui_group,R.string.ficha_friends,"details_friends",false,onFriends)
                Quick(if(favorite) R.drawable.ic_ui_star else R.drawable.ic_ui_star_outline,
                    if(favorite) R.string.ficha_saved else R.string.ficha_favorite,"details_favorite",favorite) {
                    favorite=!favorite
                    com.retroplay.ui.feel.UiFeel.toggle(favorite)
                    onFavorite()
                }
                Quick(R.drawable.ic_gm_check,if(game.completedAt==null) R.string.ficha_won else R.string.completed_done,
                    "details_completed",game.completedAt!=null,onCompleted)
                Quick(R.drawable.ic_ui_more,R.string.ficha_options,"details_options",false,onOptions)
            }
            if (latestSaveText != null || game.lastPlayedAt != null || game.completedAt != null || game.playTimeMs>0) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surfaceVariant.copy(.42f)).padding(14.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.ficha_progress),style=type.titleSmall)
                        latestSaveText?.let { Text(it,style=type.bodySmall,color=colors.primary,modifier=Modifier.testTag("details_save")) }
                        game.lastPlayedAt?.let { Caption(stringResource(R.string.ficha_last,detailsDate(it)),Modifier.testTag("details_played")) }
                        if(game.playTimeMs>0) Caption(stringResource(R.string.ficha_time,formatDuration(game.playTimeMs)))
                        game.completedAt?.let { Caption(stringResource(R.string.completed_on,detailsDate(it))) }
                        firstPlayedLine(game)?.let { Text(it,style=type.bodySmall,color=colors.onSurfaceVariant,modifier=Modifier.testTag("details_first_played")) }
                    }
                    SavePreview(latestSave,Modifier.width(if(spaceWidth<365.dp) 76.dp else 102.dp).aspectRatio(4f/3f))
                }
            }
            gameMode()
            romsetMessage(game)?.let { Caption(it, Modifier.testTag("details_romset"), color = MaterialTheme.colorScheme.error) }
            if (game.status == IdentStatus.UNIDENTIFIED) {
                Caption(stringResource(R.string.details_unidentified))
                if (onMatch != null) OutlinedButton(onClick = onMatch, modifier = Modifier.testTag("details_find_match")) {
                    Text(stringResource(R.string.details_find_match))
                }
            }
            // Três linhas reservadas: as cenas, logo abaixo, não descem quando o texto chega.
            val about = com.retroplay.feature.details.aboutText(game, system, summary, fetching)
            Text(listOfNotNull(stringResource(R.string.ficha_about), about.source).joinToString(" · "),style=type.titleMedium,modifier=Modifier.padding(top=8.dp))
            Text(about.text,style=type.bodyMedium,color=colors.onSurfaceVariant,minLines=3,modifier=Modifier.testTag("details_summary"))
            Text(stringResource(R.string.details_scenes),style=type.titleMedium,modifier=Modifier.padding(top=8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).testTag("details_scenes"),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(182.dp,112.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant)
                    .clickable(onClick=onTrailer).testTag("details_trailer"),contentAlignment=Alignment.Center) {
                    scenes.firstOrNull()?.let { AsyncImage(CoverUrls.url(system,game,it),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(.58f)))
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Icon(painterResource(UiR.drawable.ic_play),null,Modifier.size(36.dp),tint=Color.White)
                        Text(stringResource(R.string.ficha_trailer),style=type.labelLarge,color=Color.White)
                    }
                }
                scenes.forEach { t ->
                    AsyncImage(model=CoverUrls.url(system,game,t),contentDescription=stringResource(R.string.ficha_scene),contentScale=ContentScale.Fit,
                        modifier=Modifier.height(112.dp).aspectRatio(4f/3f).clip(RoundedCornerShape(10.dp)).background(Color.Black).clickable { scene=t })
                }
            }
            // "Você sabia?": curiosidade da Revista, com a matéria que conta mais.
            if (didYouKnow != null) {
                androidx.compose.material3.Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("details_trivia"),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(stringResource(R.string.magazine_did_you_know), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text(didYouKnow.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                        didYouKnow.articleId?.let { id ->
                            androidx.compose.material3.TextButton(onClick = { onReadArticle(id) }, modifier = Modifier.testTag("details_trivia_read")) {
                                Text(stringResource(R.string.magazine_read_more))
                            }
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top=8.dp))
            // Selo de compatibilidade e "Como rodou?" (o relato do jogador vira o selo do jogo).
            Text(
                listOfNotNull(stringResource(R.string.compat_title), compat?.let { com.retroplay.feature.details.compatText(it) }).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp).testTag("compat_badge"),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().testTag("compat_rate")) {
                com.retroplay.domain.library.CompatLevel.entries.forEach { level ->
                    val mine = compat?.source == com.retroplay.domain.library.CompatSource.MINE && compat.level == level
                    androidx.compose.material3.FilterChip(
                        selected = mine,
                        onClick = { com.retroplay.ui.feel.UiFeel.select(); onRate(level) },
                        label = { Text(stringResource(com.retroplay.feature.details.compatLabel(level))) },
                        modifier = Modifier.testTag("compat_${level.key}"),
                    )
                }
            }
        }
      }
    }
}

@Composable
private fun RowScope.Quick(icon:Int, label:Int, tag:String, active:Boolean, action:()->Unit) {
    val color=if(active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(Modifier.weight(1f).heightIn(min=64.dp).clip(RoundedCornerShape(12.dp)).testTag(tag)
        .clickable(onClick=action).padding(vertical=8.dp), horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(icon),null,Modifier.size(23.dp),tint=color)
        Text(stringResource(label),style=MaterialTheme.typography.labelMedium,color=color,textAlign=TextAlign.Center)
    }
}

@Composable
private fun RoundIcon(icon: Int, description: String, tag: String, tint: Color = Color.White, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.statusBarsPadding().padding(6.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.4f)).testTag(tag)) {
        Icon(painterResource(icon), contentDescription = description, tint = tint)
    }
}

@Composable
private fun SheetItem(text: String, tag: String, danger: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(text, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
        modifier = Modifier.testTag(tag).clickableRow { com.retroplay.ui.feel.UiFeel.select(); onClick() },
    )
}

/** Renomear com o teclado do celular; "Nome original" volta ao nome do banco de dados. */
@Composable
private fun RenameDialog(current: String, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            OutlinedTextField(text, { text = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("rename_field"))
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim().ifEmpty { null }) }, modifier = Modifier.testTag("rename_save")) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.rename_reset)) } },
    )
}

internal fun Modifier.clickableRow(onClick: () -> Unit) = this.clickable(onClick = onClick)
