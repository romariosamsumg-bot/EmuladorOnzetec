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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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

enum class MenuPage { MAIN, SAVE, LOAD, CONTROLS, GAMEPAD, CORE_OPTIONS, HIGHLIGHT, CHOICE }
enum class ShaderChoice(val key: String, val label: Int) {
    DEFAULT("none", R.string.shader_none), CRT("crt", R.string.shader_crt), LCD("lcd", R.string.shader_lcd),
    SHARP("sharp", R.string.shader_sharp), SMOOTH("smooth", R.string.shader_smooth);

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: DEFAULT }
}

/**
 * Proporção da imagem. Aplicada pelo app (não depende do núcleo), em qualquer console:
 * [ORIGINAL] a do console; [PIXEL_PERFECT] pixels quadrados; [R4_3]/[R16_9] fixas; [FILL] tela
 * inteira; [WIDE] (PS2 com ARMSX2) liga os patches de tela larga do jogo e usa 16:9.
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
    val analogToDpad: Boolean = true,
    /** Nomes dos gamepads conectados. */
    val gamepads: List<String> = emptyList(),
    /** Botões remapeados neste escopo (0 = padrão). */
    val remapped: Int = 0,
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
    val aspect: AspectChoice = AspectChoice.ORIGINAL,
    val showFps: Boolean = false,
    val slotCount: Int = 9,
    val coreOptions: List<CoreOption> = emptyList(),
    /** Jogos de vários discos (.m3u): quantidade e disco atual (0 = primeiro). */
    val discs: Int = 1,
    val currentDisc: Int = 0,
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
    /** Salva os últimos [seconds] segundos de jogo (highlight). */
    fun saveHighlight(seconds: Int) {}
    /** Abre uma lista de escolha (ids: aspect, shader, scope, pad_mode, opacity, size, style, dpad). */
    fun openChoice(id: String) {}
    fun choose(id: String, value: String) {}
    /** Liga/desliga (ids: haptics, aim). */
    fun toggle(id: String) {}
    /** Editor de posições do controle na tela, sobre o jogo. */
    fun editPad() {}
    /** Assistente de botões do gamepad e restaurar o padrão. */
    fun remap() {}
    fun resetRemap() {}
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
            Modifier.fillMaxHeight().width(if (wide) 880.dp else 420.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                .padding(horizontal = 32.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(state.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
            PageContent(state, actions, columns = 5)
        }
    }
}

@Composable
private fun PageContent(state: GameMenuState, actions: GameMenuActions, columns: Int) {
    when (state.page) {
        MenuPage.MAIN -> if (state.mobile) MobileMainPage(state, actions) else MainPage(state, actions)
        MenuPage.SAVE -> SlotsPage(state, saving = true, actions, columns)
        MenuPage.LOAD -> SlotsPage(state, saving = false, actions, columns)
        MenuPage.CONTROLS -> ControlsPage(state, actions)
        MenuPage.GAMEPAD -> GamepadPage(state, actions)
        MenuPage.CORE_OPTIONS -> CoreOptionsPage(state, actions)
        MenuPage.HIGHLIGHT -> HighlightPage(state, actions)
        MenuPage.CHOICE -> state.choice?.let { ChoicePage(state, it, actions) }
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
private fun MainPage(state: GameMenuState, a: GameMenuActions) {
    val first = rememberFirst(state)
    val on = stringResource(R.string.on)
    val off = stringResource(R.string.off)
    data class Item(val tag: String, val label: Int, val value: String?, val enabled: Boolean = true, val action: () -> Unit)
    val items = buildList {
        // Sair fica em primeiro; o foco começa em Continuar (evita sair sem querer).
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
        if (state.canChangeGame) add(Item("menu_reset", R.string.menu_reset, null) { a.reset() })
        if (state.system.identification == IdentificationStrategy.ARCADE_ROMSET) {
            add(Item("menu_coin", R.string.menu_coin, null) { a.insertCoin() })
        }
        if (state.solo) add(Item("menu_speed", R.string.menu_speed, if (state.speed == 1) off else "${state.speed}x") { a.cycleSpeed() })
        add(Item("menu_shader", R.string.menu_shader, null) { a.openChoice("shader") })
        add(Item("menu_aspect", R.string.menu_aspect, null) { a.openChoice("aspect") })
        add(Item("menu_controls", R.string.menu_controls, null) { a.openPage(MenuPage.CONTROLS) })
        if (state.solo) add(Item("menu_core", R.string.menu_core_options, null) { a.openPage(MenuPage.CORE_OPTIONS) })
        add(Item("menu_fps", R.string.menu_fps, if (state.showFps) on else off) { a.toggleFps() })
        add(Item("menu_screenshot", R.string.menu_screenshot, null) { a.screenshot() })
        add(Item("menu_highlight", R.string.menu_highlight, null) { a.openPage(MenuPage.HIGHLIGHT) })
    }
    LazyColumn(Modifier.testTag("menu_list"), verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(items, key = { it.tag }) { item ->
            val value = when (item.tag) {
                "menu_shader" -> stringResource(state.shader.label)
                "menu_aspect" -> stringResource(state.aspect.label)
                else -> item.value
            }
            MenuRow(
                label = stringResource(item.label),
                value = value,
                enabled = item.enabled,
                onClick = item.action,
                modifier = (if (item.tag == "menu_resume") Modifier.focusRequester(first) else Modifier).testTag(item.tag),
            )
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
        section("sec_game", R.string.menu_group_game)
        if (state.canChangeGame) row("menu_reset", R.drawable.ic_gm_restart, R.string.menu_reset) { a.reset() }
        if (state.system.identification == IdentificationStrategy.ARCADE_ROMSET) {
            row("menu_coin", R.drawable.ic_gm_coin, R.string.menu_coin) { a.insertCoin() }
        }
        if (state.discs > 1 && state.canChangeGame) row("menu_disc", R.drawable.ic_gm_disc, R.string.menu_disc, value = "${state.currentDisc + 1}/${state.discs}") { a.nextDisc() }
        if (state.solo) {
            row("menu_speed", R.drawable.ic_gm_fast, R.string.menu_speed, value = if (state.speed == 1) off else "${state.speed}x") { a.cycleSpeed() }
            row("menu_rewind", R.drawable.ic_gm_rewind, R.string.menu_rewind, switch = state.rewindEnabled) { a.toggleRewind() }
            if (state.rewindEnabled) row("menu_rewind_back", R.drawable.ic_gm_rewind, R.string.menu_rewind_back, enabled = state.rewindAvailable) { a.rewindSeconds() }
        }
        row("menu_highlight", R.drawable.ic_gm_video, R.string.menu_highlight, chevron = true) { a.openPage(MenuPage.HIGHLIGHT) }
        section("sec_image", R.string.menu_group_image)
        row("menu_aspect", R.drawable.ic_gm_aspect, R.string.menu_aspect, valueRes = state.aspect.label, chevron = true) { a.openChoice("aspect") }
        row("menu_shader", R.drawable.ic_gm_image, R.string.menu_shader, valueRes = state.shader.label, chevron = true) { a.openChoice("shader") }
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
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp).focusProperties { canFocus = enabled },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = Color.Transparent,
        ),
    ) {
        val alpha = if (enabled) 1f else 0.4f
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon == NO_ICON) {
                Spacer(Modifier.width(36.dp)) // alinha com as linhas que têm ícone
            } else if (icon != null) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(22.dp), tint = LocalContentColor.current.copy(alpha = 0.85f * alpha))
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = LocalContentColor.current.copy(alpha = alpha), maxLines = 2)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = 0.7f * alpha), maxLines = 3)
            }
            if (value != null) {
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
        IconRow(icon, label, value, modifier.testTag(tag), switch, chevron, enabled, selected, detail, onClick)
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
private fun ControlsPage(state: GameMenuState, a: GameMenuActions) {
    val c = state.controls
    val first = rememberFirst(state)
    if (!state.mobile) Text(stringResource(R.string.menu_controls), style = MaterialTheme.typography.titleMedium)
    LazyColumn(Modifier.testTag("controls_page"), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "scope") {
            PageRow(state, "ctl_scope", R.drawable.ic_gm_tune, stringResource(R.string.ctl_scope), c.scope, chevron = true, modifier = Modifier.focusRequester(first)) { a.openChoice("scope") }
        }
        if (c.touch) {
            item(key = "h_touch") { Header(state, R.string.ctl_touch) }
            item(key = "pad") { PageRow(state, "ctl_pad", R.drawable.ic_gm_touch, stringResource(R.string.set_touch_pad), c.padMode, chevron = true) { a.openChoice("pad_mode") } }
            item(key = "edit") { PageRow(state, "ctl_edit", R.drawable.ic_gm_edit, stringResource(R.string.ctl_edit), detail = stringResource(R.string.ctl_edit_desc)) { a.editPad() } }
            item(key = "opacity") { PageRow(state, "ctl_opacity", NO_ICON, stringResource(R.string.set_touch_opacity), c.opacity, chevron = true) { a.openChoice("opacity") } }
            item(key = "size") { PageRow(state, "ctl_size", NO_ICON, stringResource(R.string.set_touch_size), c.size, chevron = true) { a.openChoice("size") } }
            item(key = "style") { PageRow(state, "ctl_style", NO_ICON, stringResource(R.string.set_touch_style), c.style, chevron = true) { a.openChoice("style") } }
            item(key = "dpad") { PageRow(state, "ctl_dpad", NO_ICON, stringResource(R.string.set_touch_dpad), c.dpad, chevron = true) { a.openChoice("dpad") } }
            item(key = "haptics") { PageRow(state, "ctl_haptics", NO_ICON, stringResource(R.string.set_touch_haptics), switch = c.haptics) { a.toggle("haptics") } }
            if (c.aimAvailable) {
                item(key = "aim") {
                    PageRow(state, "ctl_aim", R.drawable.ic_gm_aim, stringResource(R.string.set_touch_aim), switch = c.aim, detail = stringResource(R.string.set_touch_aim_desc)) { a.toggle("aim") }
                }
            }
        }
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
            state, "ctl_remap_reset", R.drawable.ic_gm_restart, stringResource(R.string.remap_reset),
            value = if (c.remapped == 0) stringResource(R.string.value_default) else stringResource(R.string.remap_custom, c.remapped),
            enabled = c.remapped > 0,
        ) { a.resetRemap() }
    }
    item(key = "map_h") { Header(state, R.string.controls_title) }
    items(state.system.controllerLayout.buttons, key = { "map_" + it.label }) { b ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)) {
            Text(
                b.label,
                style = MaterialTheme.typography.titleSmall,
                color = if (b.highlighted) MaterialTheme.colorScheme.primary else Color.Unspecified,
                modifier = Modifier.width(92.dp),
            )
            Text(gamepadName(b.retroPad), style = MaterialTheme.typography.bodyMedium)
        }
    }
    item(key = "hotkeys") {
        Text(stringResource(R.string.controls_hotkeys), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp))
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
    LazyVerticalGrid(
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

    /** PS2 com ARMSX2: "wide" liga os patches de tela larga e pede 16:9 ao núcleo. */
    fun ps2Variables(choice: AspectChoice): Map<String, String> =
        if (choice == AspectChoice.WIDE) mapOf("armsx2_widescreen_patches" to "enabled", "armsx2_aspect_ratio" to "16:9")
        else mapOf("armsx2_widescreen_patches" to "disabled", "armsx2_aspect_ratio" to "Auto 4:3/3:2")
}
