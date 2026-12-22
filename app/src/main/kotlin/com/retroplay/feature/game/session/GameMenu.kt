package com.retroplay.feature.game.session

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.R
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.settings.CoreOption
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.IdentificationStrategy
import com.retroplay.domain.system.RetroPadButton
import com.retroplay.ui.components.requestFocusWhenReady
import com.retroplay.ui.tv.Surface

enum class MenuPage { MAIN, SAVE, LOAD, CONTROLS, GAMEPAD, CORE_OPTIONS, HIGHLIGHT, CHOICE, CHEATS, ACHIEVEMENTS }
enum class ShaderChoice(val key: String, val label: Int) {
    DEFAULT("none", R.string.shader_none), CRT("crt", R.string.shader_crt), TV("tv", R.string.shader_tv), LCD("lcd", R.string.shader_lcd),
    SHARP("sharp", R.string.shader_sharp), SMOOTH("smooth", R.string.shader_smooth);

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: DEFAULT }
}

/**
 * Proporção da imagem. Aplicada pelo app (não depende do núcleo), em qualquer console:
 * [ORIGINAL] a do console; [PIXEL_PERFECT] pixels quadrados; [R4_3]/[R16_9] fixas; [FILL] tela
 * inteira; [WIDE] (sem núcleo que o ofereça hoje) vale como 16:9.
 */
enum class AspectChoice(val key: String, val label: Int) {
    ORIGINAL("original", R.string.aspect_original),
    PIXEL_PERFECT("pixel", R.string.aspect_pixel),
    R4_3("4_3", R.string.aspect_4_3),
    R16_9("16_9", R.string.aspect_16_9),
    FILL("fill", R.string.aspect_fill),
    WIDE("wide", R.string.aspect_wide);

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: ORIGINAL }
}

/** Uma lista de escolha dentro do menu (proporção, direcional, transparência...). */
@Immutable
data class MenuChoice(
    val id: String,
    val title: String,
    /** (valor, rótulo) */
    val options: List<Pair<String, String>>,
    val selected: String?,
    /** Página para onde Voltar leva. */
    val back: MenuPage,
    /** Explicação curta de cada opção (opcional). */
    val details: Map<String, String> = emptyMap(),
    /** Aviso embaixo do título (ex.: "vale ao reabrir o jogo"). */
    val note: String? = null,
)

/** Central de controles (rótulos já prontos, no idioma do app). */
@Immutable
data class ControlsState(
    /** Aparelho com tela de toque: mostra as opções do controle na tela. */
    val touch: Boolean = false,
    /** "Este jogo" / "Este console" / "Todos os jogos". */
    val scope: String = "",
    val padMode: String = "",
    val opacity: String = "",
    val size: String = "",
    val style: String = "",
    val dpad: String = "",
    val haptics: Boolean = true,
    /** Mira arrastando (consoles com dois analógicos). */
    val aimAvailable: Boolean = false,
    val aim: Boolean = false,
    /** Modelo do controle (Automático, Clássico, Corrida) e as opções do Corrida. */
    val preset: String = "",
    val racing: Boolean = false,
    val steerMode: String = "",
    val steer: String = "",
    val autoGas: Boolean = false,
    val gas: String = "",
    val brake: String = "",
    /** Modelo Tiro e as suas opções. */
    val shooter: Boolean = false,
    val fire: String = "",
    val aimTarget: String = "",
    val aimSens: String = "",
    val aimInvert: Boolean = false,
    val autofire: Boolean = false,
    /** Futebol: correr com o analógico na borda (null = não é Futebol ou o console não tem correr). */
    val soccerSprint: Boolean? = null,
    /** Mira com giroscópio (só aparece se o aparelho tem giroscópio e a mira está ligada). */
    val hasGyroscope: Boolean = false,
    val wheelAvailable: Boolean = false,
    val tiltOn: Boolean = false,
    val motionZone: String = "",
    val gyroAvailable: Boolean = false,
    val gyroAim: String = "",
    val gyroOn: Boolean = false,
    val gyroSens: String = "",
    /** Área de mira da direita, botão "Mirar e atirar" e o botão que ele segura. */
    val aimArea: String = "",
    val aimFire: String = "",
    /** O console tem ombro para segurar a mira (o NES não tem). */
    val aimFireAvailable: Boolean = false,
    val aimFireOn: Boolean = false,
    val aimFireHold: String = "",
    /** Botão "a pé / no carro" (Tiro e Corrida). */
    val vehicle: Boolean = false,
    /** Botões presos com um toque ("R, L2"), vazio = nenhum. */
    val hold: String = "",
    /** Botões escondidos da tela ("Select, L"), vazio = nenhum. */
    val hidden: String = "",
    val analogToDpad: Boolean = true,
    /** Botões combinados deste escopo ("LR, □△"), vazio = nenhum. */
    val combos: String = "",
    /** Nomes dos gamepads conectados. */
    val gamepads: List<String> = emptyList(),
    /** Botões remapeados neste escopo (0 = padrão). */
    val remapped: Int = 0,
)

/** Trapaças do jogo: a lista guardada (ou o que falta para tê-la). */
@Immutable
data class CheatsState(
    val status: CheatsStatus = CheatsStatus.NOT_DOWNLOADED,
    val list: List<com.retroplay.domain.cheats.Cheat> = emptyList(),
) {
    val on: Int get() = list.count { it.enabled }
}

enum class CheatsStatus { NOT_DOWNLOADED, LOADING, READY, OFFLINE }

/** Conquistas do RetroAchievements neste jogo (null no menu = conta desconectada ou console sem conquistas). */
@Immutable
data class AchievementsState(
    val summary: com.retroplay.domain.achievements.RetroAchievements.Summary? = null,
    val list: List<com.retroplay.domain.achievements.RetroAchievements.Achievement> = emptyList(),
    val loading: Boolean = true,
    val hardcore: Boolean = false,
)

@Immutable
data class GameMenuState(
    val title: String,
    val system: GameSystem,
    val page: MenuPage = MenuPage.MAIN,
    val slots: List<SaveSlot> = emptyList(),
    val speed: Int = 1,
    val rewindEnabled: Boolean = false,
    val rewindAvailable: Boolean = false,
    val shader: ShaderChoice = ShaderChoice.DEFAULT,
    /** Gráficos em uso, já com o nome (ex.: "Automático (HD)"). */
    val graphicsLabel: String = "",
    val qualityLabel: String? = null,
    val aspect: AspectChoice = AspectChoice.ORIGINAL,
    val showFps: Boolean = false,
    val slotCount: Int = 9,
    val coreOptions: List<CoreOption> = emptyList(),
    /** Jogos de vários discos (.m3u): quantidade e disco atual (0 = primeiro). */
    val discs: Int = 1,
    val currentDisc: Int = 0,
    /** PS1: DualShock ligado (analógicos), como o botão Analog do controle; null = outro console. */
    val dualShock: Boolean? = null,
    /** Highlights: segundos já gravados e se a gravação está ligada. */
    val highlightSeconds: Int = 0,
    val highlightsOn: Boolean = false,
    /** Layout de celular (toque): cabeçalho com Voltar, ações rápidas e grupos com ícones. */
    val mobile: Boolean = false,
    /** Foco inicial num item (TV e gamepad). No toque, sem foco (não acende nada sozinho). */
    val focusFirst: Boolean = true,
    val choice: MenuChoice? = null,
    val controls: ControlsState = ControlsState(),
    /** Jogando com amigos: sem voltar no tempo/acelerar; o convidado não salva, carrega nem reinicia. */
    val netplay: NetplayRole = NetplayRole.NONE,
    /** Trapaças (null = indisponível: fliperama ou jogando com amigos). */
    val cheats: CheatsState? = null,
    /** Conquistas (null = sem conquistas nesta partida). */
    val achievements: AchievementsState? = null,
) {
    val solo: Boolean get() = netplay == NetplayRole.NONE
    val canChangeGame: Boolean get() = netplay != NetplayRole.GUEST
}

enum class NetplayRole { NONE, HOST, GUEST }

/** Ações do menu (implementadas pela GameActivity). */
interface GameMenuActions {
    fun resume()
    fun openPage(page: MenuPage)
    fun save(slot: Int)
    fun load(slot: Int)
    fun reset()
    fun insertCoin()
    fun cycleSpeed()
    fun toggleRewind()
    fun rewindSeconds()
    fun toggleFps()
    fun screenshot()
    fun exit()
    fun setCoreOption(key: String, value: String) {}
    /** Troca para o próximo disco (como abrir a tampa e trocar o CD). */
    fun nextDisc() {}
    /** PS1: liga/desliga os analógicos do DualShock (como o botão Analog). */
    fun toggleDualShock() {}
    /** Salva os últimos [seconds] segundos de jogo (highlight). */
    fun saveHighlight(seconds: Int) {}
    /** Abre uma lista de escolha (ids: aspect, shader, scope, pad_mode, opacity, size, style, dpad). */
    fun openChoice(id: String) {}
    fun choose(id: String, value: String) {}
    /** Liga/desliga (ids: haptics, aim). */
    fun toggle(id: String) {}
    /** Editor de posições do controle na tela, sobre o jogo. */
    fun editPad() {}
    /** Criar/remover botões combinados (vários botões num só). */
    fun editCombos() {}
    fun editHold() {}
    fun editHidden() {}
    /** Assistente de botões do gamepad e restaurar o padrão. */
    fun remap() {}
    fun resetRemap() {}
    /** Trapaças: baixar a lista do jogo, ligar/desligar uma e desligar todas. */
    fun downloadCheats() {}
    fun toggleCheat(index: Int) {}
    fun cheatsAllOff() {}
}

/** Menu rápido sobre o jogo pausado. Voltar fecha a página atual ou o menu. */
@Composable
fun GameMenu(state: GameMenuState, actions: GameMenuActions) {
    BackHandler { goBack(state, actions) }
    // Cor de texto clara: o menu fica sobre o jogo, fora de uma Surface do tema.
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        if (state.mobile) MobileMenu(state, actions) else TvMenu(state, actions)
    }
}

private fun goBack(state: GameMenuState, a: GameMenuActions) = when (state.page) {
    MenuPage.MAIN -> a.resume()
    MenuPage.CHOICE -> a.openPage(state.choice?.back ?: MenuPage.MAIN)
    MenuPage.GAMEPAD -> a.openPage(MenuPage.CONTROLS)
    else -> a.openPage(MenuPage.MAIN)
}

// =================================================================== TV

@Composable
private fun TvMenu(state: GameMenuState, actions: GameMenuActions) {
    val wide = state.page == MenuPage.SAVE || state.page == MenuPage.LOAD
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).testTag("game_menu")) {
        Column(
            Modifier.fillMaxHeight().width(if (wide) 880.dp else 462.dp)
                .clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp))
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.98f))
                .padding(start = 48.dp, end = 24.dp, top = 28.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(state.system.displayName, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
                Text(state.title, style = MaterialTheme.typography.titleLarge, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            PageContent(state, actions, columns = 5)
        }
    }
}

@Composable
private fun PageContent(state: GameMenuState, actions: GameMenuActions, columns: Int) {
    val lastAction = remember { androidx.compose.runtime.mutableStateOf("menu_resume") }
    val tab = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val positions = remember { List(3) { androidx.compose.foundation.lazy.LazyListState() } }
    when (state.page) {
        MenuPage.MAIN -> if (state.mobile) MobileMainPage(state, actions) else MainPage(state, actions, lastAction)
        MenuPage.SAVE -> SlotsPage(state, saving = true, actions, columns)
        MenuPage.LOAD -> SlotsPage(state, saving = false, actions, columns)
        MenuPage.CONTROLS -> ControlsPage(state, actions, tab, positions)
        MenuPage.GAMEPAD -> GamepadPage(state, actions)
        MenuPage.CORE_OPTIONS -> CoreOptionsPage(state, actions)
        MenuPage.HIGHLIGHT -> HighlightPage(state, actions)
        MenuPage.CHOICE -> state.choice?.let { ChoicePage(state, it, actions) }
        MenuPage.CHEATS -> state.cheats?.let { CheatsPage(state, it, actions) }
        MenuPage.ACHIEVEMENTS -> state.achievements?.let { AchievementsPage(state, it) }
    }
}

/** Foco inicial (TV e gamepad); no toque, nada fica aceso sozinho. */
@Composable
private fun rememberFirst(state: GameMenuState, key: Any? = Unit): FocusRequester {
    val first = remember { FocusRequester() }
    LaunchedEffect(key) { if (state.focusFirst) first.requestFocusWhenReady() }
    return first
}

@Composable
private fun MainPage(state: GameMenuState, a: GameMenuActions, lastAction: androidx.compose.runtime.MutableState<String>) {
    val on = stringResource(R.string.on)
    val off = stringResource(R.string.off)
    val cheatsValue = cheatsValue(state)
    data class Item(val tag: String, val label: Int, val value: String?, val enabled: Boolean = true, val action: () -> Unit)
    val items = buildList {
        add(Item("menu_exit", R.string.menu_exit, null) { a.exit() })
        add(Item("menu_resume", R.string.menu_resume, null) { a.resume() })
        if (state.canChangeGame) {
            add(Item("menu_save", R.string.menu_save, null) { a.openPage(MenuPage.SAVE) })
            add(Item("menu_load", R.string.menu_load, null, enabled = state.slots.isNotEmpty()) { a.openPage(MenuPage.LOAD) })
        }
        if (state.solo) {
            add(Item("menu_rewind", R.string.menu_rewind, if (state.rewindEnabled) on else off) { a.toggleRewind() })
            if (state.rewindEnabled) add(Item("menu_rewind_back", R.string.menu_rewind_back, null, enabled = state.rewindAvailable) { a.rewindSeconds() })
        }
        if (state.discs > 1 && state.canChangeGame) {
            add(Item("menu_disc", R.string.menu_disc, "${state.currentDisc + 1}/${state.discs}") { a.nextDisc() })
        }
        state.dualShock?.takeIf { state.solo }?.let { ds -> add(Item("menu_dualshock", R.string.menu_dualshock, if (ds) on else off) { a.toggleDualShock() }) }
        if (state.canChangeGame) add(Item("menu_reset", R.string.menu_reset, null) { a.reset() })
        if (state.system.identification == IdentificationStrategy.ARCADE_ROMSET) {
            add(Item("menu_coin", R.string.menu_coin, null) { a.insertCoin() })
        }
        if (state.solo) add(Item("menu_speed", R.string.menu_speed, if (state.speed == 1) off else "${state.speed}x") { a.cycleSpeed() })
        if (state.cheats != null) add(Item("menu_cheats", R.string.menu_cheats, cheatsValue) { a.openPage(MenuPage.CHEATS) })
        state.achievements?.let { ra -> add(Item("menu_achievements", R.string.ra_menu, achievementsValue(ra)) { a.openPage(MenuPage.ACHIEVEMENTS) }) }
        state.qualityLabel?.let { add(Item("menu_quality", R.string.set_ps2_quality, it) { a.openChoice("quality") }) }
        add(Item("menu_graphics", R.string.menu_graphics, null) { a.openChoice("graphics") })
        add(Item("menu_aspect", R.string.menu_aspect, null) { a.openChoice("aspect") })
        add(Item("menu_controls", R.string.menu_controls, null) { a.openPage(MenuPage.CONTROLS) })
        if (state.solo) add(Item("menu_core", R.string.menu_core_options, null) { a.openPage(MenuPage.CORE_OPTIONS) })
        add(Item("menu_fps", R.string.menu_fps, if (state.showFps) on else off) { a.toggleFps() })
        add(Item("menu_screenshot", R.string.menu_screenshot, null) { a.screenshot() })
        add(Item("menu_highlight", R.string.menu_highlight, null) { a.openPage(MenuPage.HIGHLIGHT) })
    }
    val icons = remember { mapOf(
        "menu_reset" to R.drawable.ic_gm_restart,
        "menu_coin" to R.drawable.ic_gm_coin,
        "menu_disc" to R.drawable.ic_gm_disc,
        "menu_dualshock" to R.drawable.ic_gm_gamepad,
        "menu_speed" to R.drawable.ic_gm_fast,
        "menu_rewind" to R.drawable.ic_gm_rewind,
        "menu_rewind_back" to R.drawable.ic_gm_rewind,
        "menu_cheats" to R.drawable.ic_gm_cheat,
        "menu_achievements" to R.drawable.ic_gm_trophy,
        "menu_highlight" to R.drawable.ic_gm_video,
        "menu_aspect" to R.drawable.ic_gm_aspect,
        "menu_quality" to R.drawable.ic_gm_tune,
        "menu_graphics" to R.drawable.ic_gm_image,
        "menu_fps" to R.drawable.ic_gm_fps,
        "menu_controls" to R.drawable.ic_gm_gamepad,
        "menu_core" to R.drawable.ic_gm_tune,
        "menu_resume" to R.drawable.ic_gm_play,
        "menu_save" to R.drawable.ic_gm_save,
        "menu_load" to R.drawable.ic_gm_load,
        "menu_screenshot" to R.drawable.ic_gm_camera,
        "menu_exit" to R.drawable.ic_gm_exit,
    ) }
    val groups = listOf(
        R.string.menu_group_game to listOf("menu_resume", "menu_save", "menu_load", "menu_coin", "menu_disc", "menu_achievements", "menu_screenshot", "menu_highlight"),
        R.string.menu_group_controls to listOf("menu_controls", "menu_dualshock", "menu_speed", "menu_rewind", "menu_rewind_back", "menu_cheats"),
        R.string.menu_group_image to listOf("menu_quality", "menu_graphics", "menu_aspect", "menu_fps", "menu_core"),
        R.string.tv_finish to listOf("menu_reset", "menu_exit")
    )
    val byTag = items.associateBy { it.tag }
    // "Sair" é a primeira opção, sozinha no topo; o foco começa em "Continuar" (sem saída sem querer).
    val rows = listOfNotNull(byTag["menu_exit"]?.let { null to it }) + groups.flatMap { (heading, tags) ->
        tags.filter { it != "menu_exit" }.mapNotNull { byTag[it] }.mapIndexed { i, item -> (if (i == 0) heading else null) to item }
    }
    val initial = remember { rows.indexOfFirst { it.second.tag == lastAction.value && it.second.enabled }.coerceAtLeast(0) }
    val first = rememberFirst(state)
    // Abrindo em "Continuar" (logo abaixo de "Sair"), a lista começa do topo para "Sair" aparecer.
    val list = androidx.compose.foundation.lazy.rememberLazyListState(if (initial <= 1) 0 else initial)
    LazyColumn(Modifier.testTag("menu_list"), state = list, verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(bottom = 16.dp)) {
        items(rows, key = { it.second.tag }) { (heading, item) ->
            if (heading != null) Text(stringResource(heading).uppercase(),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp))
            val value = when (item.tag) {
                "menu_graphics" -> state.graphicsLabel
                "menu_aspect" -> stringResource(state.aspect.label)
                else -> item.value
            }
            IconRow(icons[item.tag], stringResource(item.label), value,
                modifier = (if (item.tag == rows.getOrNull(initial)?.second?.tag) Modifier.focusRequester(first) else Modifier)
                    .onFocusChanged { if (it.isFocused) lastAction.value = item.tag }.testTag(item.tag),
                chevron = item.tag in listOf("menu_controls","menu_highlight","menu_save","menu_load","menu_quality","menu_core","menu_cheats","menu_achievements","menu_aspect","menu_graphics"),
                card = true, enabled = item.enabled,
                onClick = { lastAction.value = item.tag; item.action() })
        }
    }
}

// =================================================================== celular

/**
 * Menu do celular: painel lateral com cabeçalho (✕ no menu principal, ← nas telas internas),
 * ações rápidas grandes e a lista agrupada com ícones. Funciona por toque e por gamepad.
 */
@Composable
private fun MobileMenu(state: GameMenuState, a: GameMenuActions) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.40f)).testTag("game_menu")) {
        val full = state.page == MenuPage.SAVE || state.page == MenuPage.LOAD
        val columns = if (maxWidth > 700.dp) 5 else 4
        val panel = if (full) maxWidth else (maxWidth * 0.5f).coerceIn(340.dp, 460.dp).coerceAtMost(maxWidth)
        Column(
            Modifier.fillMaxHeight().width(panel)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f))
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("mobile_menu"),
        ) {
            MobileHeader(state, a)
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PageContent(state, a, columns = columns)
                }
            }
        }
    }
}

@Composable
private fun MobileHeader(state: GameMenuState, a: GameMenuActions) {
    val main = state.page == MenuPage.MAIN
    val title = when (state.page) {
        MenuPage.MAIN -> state.title
        MenuPage.SAVE -> stringResource(R.string.menu_save_title)
        MenuPage.LOAD -> stringResource(R.string.menu_load_title)
        MenuPage.CONTROLS -> stringResource(R.string.menu_controls)
        MenuPage.GAMEPAD -> stringResource(R.string.ctl_gamepad)
        MenuPage.CORE_OPTIONS -> stringResource(R.string.menu_core_options)
        MenuPage.HIGHLIGHT -> stringResource(R.string.menu_highlight_title)
        MenuPage.CHOICE -> state.choice?.title.orEmpty()
        MenuPage.CHEATS -> stringResource(R.string.menu_cheats)
        MenuPage.ACHIEVEMENTS -> stringResource(R.string.ra_menu)
    }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(
            icon = if (main) R.drawable.ic_gm_close else R.drawable.ic_gm_back,
            description = stringResource(if (main) R.string.menu_close else R.string.menu_back),
            tag = if (main) "menu_close" else "menu_back",
        ) { goBack(state, a) }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (main) Text(state.system.displayName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun RoundIcon(icon: Int, description: String, tag: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(44.dp).testTag(tag),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        Icon(painterResource(icon), contentDescription = description, modifier = Modifier.align(Alignment.Center).size(22.dp))
    }
}

@Composable
private fun MobileMainPage(state: GameMenuState, a: GameMenuActions) {
    val first = rememberFirst(state)
    val off = stringResource(R.string.off)
    val cheatsValue = cheatsValue(state)
    LazyColumn(Modifier.testTag("menu_list"), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "quick") {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickAction(R.drawable.ic_gm_play, R.string.menu_resume_short, "menu_resume", Modifier.weight(1f).focusRequester(first)) { a.resume() }
                if (state.canChangeGame) {
                    QuickAction(R.drawable.ic_gm_save, R.string.menu_quick_save, "menu_save", Modifier.weight(1f)) { a.openPage(MenuPage.SAVE) }
                    QuickAction(R.drawable.ic_gm_load, R.string.menu_quick_load, "menu_load", Modifier.weight(1f), enabled = state.slots.isNotEmpty()) { a.openPage(MenuPage.LOAD) }
                }
                QuickAction(R.drawable.ic_gm_camera, R.string.menu_print_short, "menu_screenshot", Modifier.weight(1f)) { a.screenshot() }
                QuickAction(R.drawable.ic_gm_exit, R.string.menu_exit_short, "menu_exit", Modifier.weight(1f), danger = true) { a.exit() }
            }
        }
        val c = state.controls
        if (c.touch) {
            row("quick_motion", if (c.racing) R.drawable.ic_motion_wheel else R.drawable.ic_gm_aim,
                R.string.motion_toggle,
                switch = if (c.shooter) c.gyroOn else c.tiltOn) { a.toggle("motion") }
        }
        section("sec_game", R.string.menu_group_game)
        if (state.canChangeGame) row("menu_reset", R.drawable.ic_gm_restart, R.string.menu_reset) { a.reset() }
        if (state.system.identification == IdentificationStrategy.ARCADE_ROMSET) {
            row("menu_coin", R.drawable.ic_gm_coin, R.string.menu_coin) { a.insertCoin() }
        }
        if (state.discs > 1 && state.canChangeGame) row("menu_disc", R.drawable.ic_gm_disc, R.string.menu_disc, value = "${state.currentDisc + 1}/${state.discs}") { a.nextDisc() }
        state.achievements?.let { ra -> row("menu_achievements", R.drawable.ic_gm_trophy, R.string.ra_menu, value = achievementsValue(ra), chevron = true) { a.openPage(MenuPage.ACHIEVEMENTS) } }
        state.dualShock?.takeIf { state.solo }?.let { ds -> row("menu_dualshock", R.drawable.ic_gm_gamepad, R.string.menu_dualshock, switch = ds) { a.toggleDualShock() } }
        if (state.solo) {
            row("menu_speed", R.drawable.ic_gm_fast, R.string.menu_speed, value = if (state.speed == 1) off else "${state.speed}x") { a.cycleSpeed() }
            row("menu_rewind", R.drawable.ic_gm_rewind, R.string.menu_rewind, switch = state.rewindEnabled) { a.toggleRewind() }
            if (state.rewindEnabled) row("menu_rewind_back", R.drawable.ic_gm_rewind, R.string.menu_rewind_back, enabled = state.rewindAvailable) { a.rewindSeconds() }
        }
        if (state.cheats != null) row("menu_cheats", R.drawable.ic_gm_cheat, R.string.menu_cheats, value = cheatsValue, chevron = true) { a.openPage(MenuPage.CHEATS) }
        row("menu_highlight", R.drawable.ic_gm_video, R.string.menu_highlight, chevron = true) { a.openPage(MenuPage.HIGHLIGHT) }
        section("sec_image", R.string.menu_group_image)
        row("menu_aspect", R.drawable.ic_gm_aspect, R.string.menu_aspect, valueRes = state.aspect.label, chevron = true) { a.openChoice("aspect") }
        state.qualityLabel?.let { row("menu_quality", R.drawable.ic_gm_tune, R.string.set_ps2_quality, value = it, chevron = true) { a.openChoice("quality") } }
        row("menu_graphics", R.drawable.ic_gm_image, R.string.menu_graphics, value = state.graphicsLabel, chevron = true) { a.openChoice("graphics") }
        row("menu_fps", R.drawable.ic_gm_fps, R.string.menu_fps, switch = state.showFps) { a.toggleFps() }
        section("sec_controls", R.string.menu_group_controls)
        row("menu_controls", R.drawable.ic_gm_gamepad, R.string.menu_controls_long, chevron = true) { a.openPage(MenuPage.CONTROLS) }
        if (state.solo) {
            section("sec_advanced", R.string.menu_group_advanced)
            row("menu_core", R.drawable.ic_gm_tune, R.string.menu_core_options, chevron = true) { a.openPage(MenuPage.CORE_OPTIONS) }
        }
        item(key = "spacer") { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun QuickAction(icon: Int, label: Int, tag: String, modifier: Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val tint = if (danger) Color(0xFFFF8A80) else LocalContentColor.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 68.dp).focusProperties { canFocus = enabled }.testTag(tag),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.03f),
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val alpha = if (enabled) 1f else 0.35f
            Icon(painterResource(icon), contentDescription = null, tint = tint.copy(alpha = alpha), modifier = Modifier.size(24.dp))
            Text(stringResource(label), modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelMedium, maxLines = 1, color = tint.copy(alpha = alpha))
        }
    }
}

private fun LazyListScope.section(key: String, label: Int) {
    item(key = key) {
        Text(
            stringResource(label).uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp),
        )
    }
}

private fun LazyListScope.row(
    tag: String,
    icon: Int?,
    label: Int,
    value: String? = null,
    valueRes: Int? = null,
    switch: Boolean? = null,
    chevron: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    item(key = tag) {
        IconRow(
            icon = icon,
            label = stringResource(label),
            value = value ?: valueRes?.let { stringResource(it) },
            switch = switch,
            chevron = chevron,
            enabled = enabled,
            onClick = onClick,
            modifier = Modifier.testTag(tag),
        )
    }
}

/** Linha do celular: ícone, rótulo, valor (ou chave liga/desliga) e seta quando abre outra tela. */
@Composable
private fun IconRow(
    icon: Int?,
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    switch: Boolean? = null,
    chevron: Boolean = false,
    enabled: Boolean = true,
    selected: Boolean = false,
    detail: String? = null,
    onClick: () -> Unit,
    card: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.padding(vertical = if (card) 2.dp else 0.dp).fillMaxWidth().heightIn(min = 52.dp).focusProperties { canFocus = enabled },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else if (card) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f) else Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = Color.Transparent,
        ),
    ) {
        val alpha = if (enabled) 1f else 0.4f
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (card && icon == NO_ICON) {
                // Usa toda a largura para as opções sem ícone.
            } else if (icon == NO_ICON) {
                Spacer(Modifier.width(36.dp)) // alinha com as linhas que têm ícone
            } else if (icon != null) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp), tint = LocalContentColor.current.copy(alpha = 0.85f * alpha))
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = LocalContentColor.current.copy(alpha = alpha), maxLines = if (card) Int.MAX_VALUE else 2)
                if (card && !value.isNullOrBlank()) {
                    Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp),
                        color = if (LocalContentColor.current == MaterialTheme.colorScheme.onPrimary) LocalContentColor.current
                            else MaterialTheme.colorScheme.primary.copy(alpha = alpha))
                }
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = 0.7f * alpha), maxLines = 3)
            }
            if (!card && value != null) {
                Text(
                    value, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = LocalContentColor.current.copy(alpha = 0.75f * alpha),
                    modifier = Modifier.padding(start = 8.dp).width(IntrinsicValueWidth),
                )
            }
            if (switch != null) Switch(switch, Modifier.padding(start = 8.dp))
            if (selected) Icon(painterResource(R.drawable.ic_gm_check), null, modifier = Modifier.padding(start = 8.dp).size(20.dp))
            if (chevron) Icon(painterResource(R.drawable.ic_gm_chevron), null, modifier = Modifier.padding(start = 4.dp).size(20.dp), tint = LocalContentColor.current.copy(alpha = 0.6f))
        }
    }
}

private val IntrinsicValueWidth = 110.dp

/** Linha sem ícone, mas com o recuo das que têm. */
private const val NO_ICON = 0

/** Chave liga/desliga desenhada (o tema de TV não tem Switch). */
@Composable
private fun Switch(on: Boolean, modifier: Modifier = Modifier) {
    // Contorno na cor do texto: continua visível com a linha destacada (fundo na cor do tema).
    val content = LocalContentColor.current
    val track = if (on) MaterialTheme.colorScheme.primary else content.copy(alpha = 0.25f)
    Box(
        modifier.size(width = 40.dp, height = 22.dp).clip(CircleShape).background(track)
            .border(1.5.dp, content.copy(alpha = if (on) 0.9f else 0f), CircleShape),
    ) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).padding(3.dp).size(16.dp)
                .clip(CircleShape).background(if (on) content else Color.White),
        )
    }
}

// =================================================================== páginas comuns

/** Linha da página: no celular com ícone; na TV, a linha simples. */
@Composable
private fun PageRow(
    state: GameMenuState,
    tag: String,
    icon: Int?,
    label: String,
    value: String? = null,
    switch: Boolean? = null,
    chevron: Boolean = false,
    enabled: Boolean = true,
    selected: Boolean = false,
    detail: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    if (state.mobile) {
        val controls = state.page == MenuPage.CONTROLS || state.page == MenuPage.GAMEPAD ||
            (state.page == MenuPage.CHOICE && state.choice?.back in setOf(MenuPage.CONTROLS, MenuPage.GAMEPAD))
        IconRow(icon, label, value, modifier.testTag(tag), switch, chevron, enabled, selected, detail, onClick, controls)
    } else {
        val on = stringResource(R.string.on)
        val off = stringResource(R.string.off)
        val shown = when {
            switch != null -> if (switch) on else off
            selected -> "✓"
            else -> value
        }
        MenuRow(label, shown, enabled, onClick, modifier.testTag(tag), detail)
    }
}

/** Lista de escolha: a opção atual marcada; tocar escolhe e volta. */
@Composable
private fun ChoicePage(state: GameMenuState, choice: MenuChoice, a: GameMenuActions) {
    val first = rememberFirst(state, choice.id)
    if (!state.mobile) Text(choice.title, style = MaterialTheme.typography.titleMedium)
    choice.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    LazyColumn(Modifier.testTag("choice_${choice.id}"), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(choice.options, key = { it.first }) { (value, label) ->
            val isSelected = value == choice.selected
            val focusFirst = if (choice.selected != null) isSelected else value == choice.options.first().first
            PageRow(
                state, "opt_${choice.id}_$value", null, label,
                selected = isSelected, detail = choice.details[value],
                modifier = if (focusFirst) Modifier.focusRequester(first) else Modifier,
            ) { a.choose(choice.id, value) }
        }
    }
}

/** Central de controles: controle na tela (toque) e gamepad físico, com "vale para". */
@Composable
private fun ControlsPage(state: GameMenuState, a: GameMenuActions,
    tab: androidx.compose.runtime.MutableIntState, positions: List<androidx.compose.foundation.lazy.LazyListState>) {
    val c = state.controls
    val first = rememberFirst(state)
    if (!state.mobile) Text(stringResource(R.string.menu_controls), style = MaterialTheme.typography.titleMedium)
    val tabs = state.mobile && c.touch
    val index = if (tabs) tab.intValue else 0
    if (tabs) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
            RoundedCornerShape(18.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(R.string.motion_general, R.string.motion_tab, R.string.motion_buttons).forEachIndexed { i, label ->
                val active = index == i
                Surface(
                    onClick = { tab.intValue = i },
                    modifier = Modifier.weight(if (i == 1) 1.36f else 1f).heightIn(min = 48.dp).testTag("controls_tab_$i")
                        .then(if (active && i != 0) Modifier.focusRequester(first) else Modifier),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        focusedContainerColor = MaterialTheme.colorScheme.onSurface,
                        focusedContentColor = MaterialTheme.colorScheme.surface,
                    )
                ) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(label), style = MaterialTheme.typography.labelLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
    LazyColumn(Modifier.testTag("controls_page"), state = positions[index],
        verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        if (index == 0) {
        item(key = "scope") {
            PageRow(state, "ctl_scope", R.drawable.ic_gm_tune, stringResource(R.string.ctl_scope), c.scope, chevron = true, modifier = Modifier.focusRequester(first)) { a.openChoice("scope") }
        }
        }
        if (c.touch) {
            if (index == 0) {
            item(key = "h_touch") { Header(state, R.string.ctl_touch) }
            item(key = "pad") { PageRow(state, "ctl_pad", R.drawable.ic_gm_touch, stringResource(R.string.set_touch_pad), c.padMode, chevron = true) { a.openChoice("pad_mode") } }
            item(key = "preset") { PageRow(state, "ctl_preset", NO_ICON, stringResource(R.string.set_touch_preset), c.preset, chevron = true) { a.openChoice("preset") } }
            }
            if (index == 1) {
                item(key = "motion_toggle") { PageRow(state, "motion_toggle", R.drawable.ic_gm_touch,
                    stringResource(R.string.motion_toggle), switch = if (c.shooter) c.gyroOn else c.tiltOn) { a.toggle("motion") } }
                item(key = "motion_help") {
                    val help = when {
                        c.racing && !c.wheelAvailable -> R.string.motion_unavailable
                        c.racing -> R.string.motion_drive_help
                        c.shooter && !c.hasGyroscope -> R.string.motion_no_gyro
                        c.shooter && !c.gyroAvailable -> R.string.motion_target_help
                        c.shooter -> R.string.motion_shoot_help
                        else -> R.string.motion_preset_help
                    }
                    Text(stringResource(help), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(10.dp))
                }
                if (!c.racing && !c.shooter) {
                    item(key = "motion_preset") { PageRow(state, "motion_preset", R.drawable.ic_gm_touch,
                        stringResource(R.string.set_touch_preset), c.preset, chevron = true) { a.openChoice("preset") } }
                }
            }
            if (!tabs || index == 1) {
                if (c.racing) {
                    if (!tabs || c.wheelAvailable) {
                        item(key = "steer_mode") { PageRow(state, "ctl_steer_mode", NO_ICON, stringResource(R.string.set_steer_mode), c.steerMode, chevron = true) { a.openChoice("steer_mode") } }
                    }
                    item(key = "steer") { PageRow(state, "ctl_steer", NO_ICON, stringResource(R.string.set_steer), c.steer, chevron = true) { a.openChoice("steer") } }
                }
                if (c.shooter) {
                    item(key = "aim_target") { PageRow(state, "ctl_aim_target", NO_ICON, stringResource(R.string.set_aim_target), c.aimTarget, chevron = true) { a.openChoice("aim_target") } }
                    if (c.gyroAvailable) {
                        item(key = "gyro_aim") { PageRow(state, "ctl_gyro_aim", NO_ICON, stringResource(R.string.set_gyro_aim), c.gyroAim, chevron = true) { a.openChoice("gyro_aim") } }
                        if (c.gyroOn) item(key = "gyro_sens") { PageRow(state, "ctl_gyro_sens", NO_ICON, stringResource(R.string.set_gyro_sens), c.gyroSens, chevron = true) { a.openChoice("gyro_sens") } }
                    }
                    item(key = "aim_invert") { PageRow(state, "ctl_aim_invert", NO_ICON, stringResource(R.string.set_aim_invert), switch = c.aimInvert) { a.toggle("aim_invert") } }
                }
                if (tabs && ((c.racing && c.tiltOn) || (c.shooter && c.gyroOn))) {
                    item(key = "motion_zone") { PageRow(state, "ctl_motion_zone", R.drawable.ic_gm_tune,
                        stringResource(R.string.motion_zone), c.motionZone, chevron = true) { a.openChoice("motion_zone") } }
                }
            }
            if (!tabs || index == 2) {
            if (c.racing) {
                if (tabs) item(key = "pedals") { Header(state, R.string.motion_pedals) }
                item(key = "auto_gas") { PageRow(state, "ctl_auto_gas", NO_ICON, stringResource(R.string.set_auto_gas), switch = c.autoGas, detail = stringResource(R.string.set_auto_gas_desc)) { a.toggle("auto_gas") } }
                item(key = "gas") { PageRow(state, "ctl_gas", NO_ICON, stringResource(R.string.set_gas), c.gas, chevron = true) { a.openChoice("gas") } }
                item(key = "brake") { PageRow(state, "ctl_brake", NO_ICON, stringResource(R.string.set_brake), c.brake, chevron = true) { a.openChoice("brake") } }
            }
            if (c.shooter) {
                if (tabs) item(key = "shoot") { Header(state, R.string.motion_shoot) }
                item(key = "fire") { PageRow(state, "ctl_fire", NO_ICON, stringResource(R.string.set_fire), c.fire, chevron = true) { a.openChoice("fire") } }
                item(key = "aim_sens") { PageRow(state, "ctl_aim_sens", NO_ICON, stringResource(R.string.set_aim_sens), c.aimSens, chevron = true) { a.openChoice("aim_sens") } }
                item(key = "aim_area") { PageRow(state, "ctl_aim_area", NO_ICON, stringResource(R.string.set_aim_area), c.aimArea, chevron = true) { a.openChoice("aim_area") } }
                if (c.aimFireAvailable) item(key = "aim_fire") { PageRow(state, "ctl_aim_fire", NO_ICON, stringResource(R.string.set_aimfire), c.aimFire, chevron = true) { a.openChoice("aim_fire") } }
                if (c.aimFireAvailable && c.aimFireOn) item(key = "aim_fire_hold") { PageRow(state, "ctl_aim_fire_hold", NO_ICON, stringResource(R.string.set_aimfire_hold), c.aimFireHold, chevron = true) { a.openChoice("aim_fire_hold") } }
                item(key = "autofire") { PageRow(state, "ctl_autofire", NO_ICON, stringResource(R.string.set_autofire), switch = c.autofire, detail = stringResource(R.string.set_autofire_desc)) { a.toggle("autofire") } }
            }
            c.soccerSprint?.let { on ->
                item(key = "soccer_sprint") { PageRow(state, "ctl_soccer_sprint", NO_ICON, stringResource(R.string.set_soccer_sprint), switch = on, detail = stringResource(R.string.set_soccer_sprint_desc)) { a.toggle("soccer_sprint") } }
            }
            if (c.racing || c.shooter) {
                item(key = "vehicle") { PageRow(state, "ctl_vehicle", NO_ICON, stringResource(R.string.set_vehicle), switch = c.vehicle, detail = stringResource(R.string.set_vehicle_desc)) { a.toggle("vehicle") } }
            }
            if (tabs) item(key = "layout") { Header(state, R.string.motion_layout) }
            item(key = "edit") { PageRow(state, "ctl_edit", R.drawable.ic_gm_edit, stringResource(R.string.ctl_edit), detail = stringResource(R.string.ctl_edit_desc)) { a.editPad() } }
            item(key = "hidden") {
                PageRow(
                    state, "ctl_hidden", NO_ICON, stringResource(R.string.hidden_title),
                    if (c.hidden.isEmpty()) stringResource(R.string.hidden_none) else stringResource(R.string.hidden_summary, c.hidden),
                    chevron = true, detail = stringResource(R.string.hidden_desc),
                ) { a.editHidden() }
            }
            item(key = "combos") {
                PageRow(state, "ctl_combos", NO_ICON, stringResource(R.string.combo_title), c.combos.ifEmpty { stringResource(R.string.combo_none) }, chevron = true, detail = stringResource(R.string.combo_desc)) { a.editCombos() }
            }
            item(key = "hold") {
                PageRow(state, "ctl_hold", NO_ICON, stringResource(R.string.hold_title), c.hold.ifEmpty { stringResource(R.string.combo_none) }, chevron = true, detail = stringResource(R.string.hold_desc)) { a.editHold() }
            }
            if (tabs) item(key = "appearance") { Header(state, R.string.motion_appearance) }
            item(key = "opacity") { PageRow(state, "ctl_opacity", NO_ICON, stringResource(R.string.set_touch_opacity), c.opacity, chevron = true) { a.openChoice("opacity") } }
            item(key = "size") { PageRow(state, "ctl_size", NO_ICON, stringResource(R.string.set_touch_size), c.size, chevron = true) { a.openChoice("size") } }
            item(key = "style") { PageRow(state, "ctl_style", NO_ICON, stringResource(R.string.set_touch_style), c.style, chevron = true) { a.openChoice("style") } }
            if (!c.racing && !c.shooter) item(key = "dpad") { PageRow(state, "ctl_dpad", NO_ICON, stringResource(R.string.set_touch_dpad), c.dpad, chevron = true) { a.openChoice("dpad") } }
            item(key = "haptics") { PageRow(state, "ctl_haptics", NO_ICON, stringResource(R.string.set_touch_haptics), switch = c.haptics) { a.toggle("haptics") } }
            if (c.aimAvailable && !c.shooter) {
                item(key = "aim") {
                    PageRow(state, "ctl_aim", R.drawable.ic_gm_aim, stringResource(R.string.set_touch_aim), switch = c.aim, detail = stringResource(R.string.set_touch_aim_desc)) { a.toggle("aim") }
                }
            }
        }
        }
        if (index == 0) {
        item(key = "analogToDpad") { PageRow(state, "analogToDpad", NO_ICON, stringResource(R.string.set_analog), switch = c.analogToDpad) { a.toggle("analogToDpad") } }
        item(key = "h_gamepad") { Header(state, R.string.ctl_gamepad) }
        if (state.mobile) {
            item(key = "gamepad") {
                PageRow(state, "ctl_gamepad", R.drawable.ic_gm_gamepad, stringResource(R.string.ctl_gamepad_buttons), gamepadsLabel(c), chevron = true) { a.openPage(MenuPage.GAMEPAD) }
            }
        } else {
            gamepadContent(state, a)
        }
        }
    }
}

@Composable
private fun gamepadsLabel(c: ControlsState): String =
    if (c.gamepads.isEmpty()) stringResource(R.string.ctl_no_gamepad) else c.gamepads.size.let { if (it == 1) c.gamepads.first() else stringResource(R.string.ctl_gamepads_n, it) }

@Composable
private fun GamepadPage(state: GameMenuState, a: GameMenuActions) {
    LazyColumn(Modifier.testTag("gamepad_page"), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        gamepadContent(state, a)
    }
}

/** Gamepad físico: conectados, configurar botões, restaurar e o mapa atual. */
private fun LazyListScope.gamepadContent(state: GameMenuState, a: GameMenuActions) {
    val c = state.controls
    item(key = "connected") {
        Text(
            if (c.gamepads.isEmpty()) stringResource(R.string.ctl_no_gamepad_hint) else stringResource(R.string.ctl_connected, c.gamepads.joinToString(", ")),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
    item(key = "remap") {
        PageRow(state, "ctl_remap", R.drawable.ic_gm_gamepad, stringResource(R.string.ctl_remap), detail = stringResource(R.string.ctl_remap_desc)) { a.remap() }
    }
    item(key = "remap_reset") {
        PageRow(
            state, "ctl_remap_reset", R.drawable.ic_gm_restart, "Restaurar mapa compartilhado",
            value = if (c.remapped == 0) stringResource(R.string.value_default) else stringResource(R.string.remap_custom, c.remapped),
            enabled = c.remapped > 0,
        ) { a.resetRemap() }
    }
    item(key = "pad_help") {
        Text("Para ver o mapa real, testar botões ou calibrar, abra a Central e escolha um controle.",
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun Header(state: GameMenuState, label: Int) {
    Text(
        if (state.mobile) stringResource(label).uppercase() else stringResource(label),
        style = if (state.mobile) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** Highlight: escolhe quantos segundos salvar (só os que já foram gravados ficam ativos). */
@Composable
private fun HighlightPage(state: GameMenuState, a: GameMenuActions) {
    val first = rememberFirst(state)
    if (!state.mobile) Text(stringResource(R.string.menu_highlight_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(if (state.highlightsOn) R.string.highlight_note else R.string.highlight_off),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(HIGHLIGHT_OPTIONS, key = { it }) { seconds ->
            PageRow(
                state, "highlight_$seconds", R.drawable.ic_gm_video,
                label = stringResource(R.string.menu_highlight_seconds, seconds),
                // Menos gravado do que o pedido: salva o que tem (mostra quanto).
                value = if (state.highlightsOn && state.highlightSeconds in 1 until seconds) "${state.highlightSeconds}s" else null,
                enabled = state.highlightsOn && state.highlightSeconds > 0,
                modifier = if (seconds == HIGHLIGHT_OPTIONS.first()) Modifier.focusRequester(first) else Modifier,
            ) { a.saveHighlight(seconds) }
        }
    }
}

/** "2 ligadas" (nada quando nenhuma está ligada). */
@Composable
private fun cheatsValue(state: GameMenuState): String? =
    state.cheats?.on?.takeIf { it > 0 }?.let { androidx.compose.ui.res.pluralStringResource(R.plurals.cheats_on, it, it) }

/** Trapaças: baixar a lista uma vez; depois cada código liga e desliga na hora. */
@Composable
private fun CheatsPage(state: GameMenuState, cheats: CheatsState, a: GameMenuActions) {
    val first = rememberFirst(state, cheats.status)
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    if (!state.mobile) Text(stringResource(R.string.menu_cheats), style = MaterialTheme.typography.titleMedium)
    val ready = cheats.status == CheatsStatus.READY && cheats.list.isNotEmpty()
    Text(
        stringResource(
            when {
                ready -> R.string.cheats_note
                cheats.status == CheatsStatus.LOADING -> R.string.cheats_loading
                cheats.status == CheatsStatus.OFFLINE -> R.string.cheats_offline
                cheats.status == CheatsStatus.READY -> R.string.cheats_none
                else -> R.string.cheats_intro
            },
        ),
        style = MaterialTheme.typography.bodySmall,
        color = hint,
        modifier = Modifier.testTag("cheats_message"),
    )
    LazyColumn(Modifier.testTag("cheats_list"), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        if (!ready) {
            item(key = "download") {
                val label = if (cheats.status == CheatsStatus.NOT_DOWNLOADED) R.string.cheats_download else R.string.cheats_retry
                PageRow(
                    state, "cheats_download", R.drawable.ic_gm_load, stringResource(label),
                    enabled = cheats.status != CheatsStatus.LOADING,
                    modifier = Modifier.focusRequester(first),
                ) { a.downloadCheats() }
            }
        } else {
            if (cheats.on > 0) item(key = "all_off") {
                PageRow(state, "cheats_all_off", R.drawable.ic_gm_close, stringResource(R.string.cheats_all_off)) { a.cheatsAllOff() }
            }
            itemsIndexed(cheats.list, key = { i, _ -> i }) { i, c ->
                PageRow(
                    state, "cheat_$i", NO_ICON, c.description,
                    switch = c.enabled,
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                ) { a.toggleCheat(i) }
            }
            item(key = "update") {
                PageRow(state, "cheats_update", R.drawable.ic_gm_restart, stringResource(R.string.cheats_update)) { a.downloadCheats() }
            }
        }
    }
}

/** "3/20" no item do menu (nada enquanto carrega ou se o jogo não tem conquistas). */
private fun achievementsValue(ra: AchievementsState): String? =
    ra.summary?.takeIf { it.total > 0 }?.let { "${it.unlocked}/${it.total}" }

/** Conquistas: resumo e a lista (ganhas primeiro). Só para ver; nada aqui muda o jogo. */
@Composable
private fun AchievementsPage(state: GameMenuState, ra: AchievementsState) {
    val first = rememberFirst(state, ra.loading)
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    if (!state.mobile) Text(stringResource(R.string.ra_menu), style = MaterialTheme.typography.titleMedium)
    val s = ra.summary
    Text(
        when {
            s != null && s.total > 0 -> stringResource(R.string.ra_menu_summary, s.unlocked, s.total, s.pointsUnlocked, s.pointsTotal) +
                if (ra.hardcore) " · " + stringResource(R.string.ra_hardcore_short) else ""
            ra.loading -> stringResource(R.string.ra_menu_loading)
            else -> stringResource(R.string.ra_menu_empty)
        },
        style = MaterialTheme.typography.bodySmall,
        color = hint,
        modifier = Modifier.testTag("ra_message"),
    )
    LazyColumn(Modifier.testTag("ra_list"), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        itemsIndexed(ra.list, key = { _, a -> a.id }) { i, a ->
            val detail = buildString {
                append(a.description)
                if (!a.unlocked && a.progress.isNotBlank()) append(" · ").append(a.progress)
            }
            PageRow(
                state, "ra_${a.id}", if (a.unlocked) R.drawable.ic_gm_trophy else NO_ICON, a.title,
                value = if (a.unlocked) "✓ ${a.points}" else "${a.points}",
                detail = detail.ifBlank { null },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            ) {}
        }
    }
}

/** Durações do highlight (segundos). */
val HIGHLIGHT_OPTIONS = listOf(5, 10, 15)

@Composable
private fun MenuRow(label: String, value: String?, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        // Itens desabilitados são pulados pelo D-pad.
        modifier = modifier.focusProperties { canFocus = enabled }.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = Color.Transparent,
        ),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = 0.7f))
            }
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

@Composable
private fun SlotsPage(state: GameMenuState, saving: Boolean, a: GameMenuActions, columns: Int) {
    val first = rememberFirst(state, saving)
    val bySlot = state.slots.associateBy { it.slot }
    if (!state.mobile) Text(stringResource(if (saving) R.string.menu_save_title else R.string.menu_load_title), style = MaterialTheme.typography.titleMedium)
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState(
        initialFirstVisibleItemIndex = if (saving || state.mobile) 0 else (state.slots.minOfOrNull { it.slot } ?: 0).coerceIn(0, state.slotCount))
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.testTag(if (saving) "slots_save" else "slots_load"),
    ) {
        // O automático só pode ser carregado (é gravado sozinho ao sair).
        val manual = (1..state.slotCount).toList()
        val slots = if (saving) manual else listOf(SaveSlot.AUTO) + manual
        items(slots, key = { it }) { slot ->
            val info = bySlot[slot]
            val enabled = saving || info != null
            val isFirst = if (saving) slot == 1 else slot == state.slots.minOfOrNull { it.slot }
            SlotCard(
                slot = slot,
                info = info,
                enabled = enabled,
                onClick = { if (saving) a.save(slot) else a.load(slot) },
                modifier = (if (isFirst) Modifier.focusRequester(first) else Modifier).testTag("slot_$slot"),
            )
        }
    }
}

@Composable
private fun SlotCard(slot: Int, info: SaveSlot?, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.focusProperties { canFocus = enabled },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape = shape)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        ),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Color.Black), contentAlignment = Alignment.Center) {
                val bitmap = remember(info?.thumbnailPath, info?.savedAt) {
                    info?.thumbnailPath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
                }
                if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text(if (info == null) stringResource(R.string.slot_empty) else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.padding(8.dp)) {
                Text(if (slot == SaveSlot.AUTO) stringResource(R.string.slot_auto) else stringResource(R.string.slot_n, slot), style = MaterialTheme.typography.labelLarge)
                Text(
                    info?.let { DateUtils.getRelativeTimeSpanString(it.savedAt).toString() } ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun gamepadName(button: RetroPadButton): String = when (button) {
    RetroPadButton.B -> stringResource(R.string.pad_bottom)
    RetroPadButton.A -> stringResource(R.string.pad_right)
    RetroPadButton.Y -> stringResource(R.string.pad_left)
    RetroPadButton.X -> stringResource(R.string.pad_top)
    RetroPadButton.L -> "L1 / LB"
    RetroPadButton.R -> "R1 / RB"
    RetroPadButton.L2 -> "L2 / LT"
    RetroPadButton.R2 -> "R2 / RT"
    RetroPadButton.L3 -> "L3"
    RetroPadButton.R3 -> "R3"
    RetroPadButton.START -> "Start / Menu"
    RetroPadButton.SELECT -> "Select / View"
    else -> button.name
}

/** Opções do núcleo: OK passa para o próximo valor; vale na hora e fica salvo para este jogo. */
@Composable
private fun CoreOptionsPage(state: GameMenuState, a: GameMenuActions) {
    val options = state.coreOptions
    val first = remember { FocusRequester() }
    LaunchedEffect(options.isEmpty()) { if (options.isNotEmpty() && state.focusFirst) first.requestFocusWhenReady() }
    Text(stringResource(R.string.core_options_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.testTag("core_options"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (options.isEmpty()) item { Text(stringResource(R.string.core_options_empty), style = MaterialTheme.typography.bodyLarge) }
        items(options, key = { it.key }) { o ->
            PageRow(
                state, "coreopt_${o.key}", null,
                label = o.description,
                value = o.current,
                enabled = o.values.size > 1,
                modifier = if (o == options.first()) Modifier.focusRequester(first) else Modifier,
            ) {
                val i = o.values.indexOf(o.current)
                a.setCoreOption(o.key, o.values[(i + 1) % o.values.size])
            }
        }
    }
}

/** Opções de proporção de cada núcleo (variáveis libretro), para "pixels quadrados". */
object CoreAspect {
    data class Option(val key: String, val original: String, val pixelPerfect: String)

    fun forCore(coreId: String): Option? = when (coreId) {
        "snes9x2010" -> Option("snes9x_2010_aspect", "4:3", "uncorrected")
        "snes9x" -> Option("snes9x_aspect", "4:3", "uncorrected")
        "genesis_plus_gx" -> Option("genesis_plus_gx_aspect_ratio", "4:3", "Uncorrected")
        "picodrive" -> Option("picodrive_aspect", "4/3", "PAR")
        else -> null
    }

    /**
     * Como o app aplica cada escolha no LibretroDroid: (modo, proporção).
     * Modos: 0 = a do núcleo, 1 = fixa, 2 = preencher, 3 = pixels quadrados.
     */
    fun override(choice: AspectChoice): Pair<Int, Float> = when (choice) {
        AspectChoice.ORIGINAL -> 0 to 0f
        AspectChoice.PIXEL_PERFECT -> 3 to 0f
        AspectChoice.R4_3 -> 1 to 4f / 3f
        AspectChoice.R16_9, AspectChoice.WIDE -> 1 to 16f / 9f
        AspectChoice.FILL -> 2 to 0f
    }
}
