package com.retroplay.mobile

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.settings.AppSettings
import com.retroplay.feature.profiles.ProfileAvatar
import com.retroplay.feature.settings.GAME_CATEGORIES
import com.retroplay.feature.settings.LocalSettingValueWidth
import com.retroplay.feature.settings.LockedSettings
import com.retroplay.feature.settings.ScopeSelector
import com.retroplay.feature.settings.SettingsCategory
import com.retroplay.feature.settings.SettingsPane
import com.retroplay.feature.settings.SettingsViewModel
import com.retroplay.feature.settings.SimplePage
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.ui.components.PhoneRow
import com.retroplay.ui.components.PhoneSectionHeader
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource

/**
 * Ajustes no celular: lista de categorias → página da categoria (as mesmas opções da TV, com toque).
 * Também é por aqui que se troca de perfil e se adicionam jogos.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileSettings(
    nav: MobileNav,
    profile: Profile?,
    onSwitchProfile: (() -> Unit)?,
    onExit: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val snapshot by viewModel.snapshot.collectAsStateWithLifecycle()
    val game by viewModel.game.collectAsStateWithLifecycle()
    val scope by viewModel.scope.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() } }
    LaunchedEffect(viewModel) {
        viewModel.formattedMessages.collect { (res, args) -> Toast.makeText(context, resources.getString(res, *args.toTypedArray()), Toast.LENGTH_LONG).show() }
    }
    // Pilha de telas: "simple:X" (ajustes simples), "advanced" (lista técnica), "cat:X" (categoria).
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    var unlocked by rememberSaveable { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    val snap = snapshot ?: run { Box(Modifier.fillMaxSize().testTag("screen_settings")); return }
    val pin = snap.value(AppSettings.PARENTAL_PIN)
    if (!unlocked && pin.isNotEmpty() && snap.value(AppSettings.PARENTAL_SETTINGS)) {
        LockedSettings(pin) { unlocked = true }
        return
    }
    val top = stack.lastOrNull()
    val category = top?.takeIf { it.startsWith("cat:") }?.removePrefix("cat:")?.let { n -> SettingsCategory.entries.firstOrNull { it.name == n } }
    val simple = top?.takeIf { it.startsWith("simple:") }?.removePrefix("simple:")?.let { n -> SimplePage.entries.firstOrNull { it.name == n } }
    val advanced = top == "advanced"
    fun push(page: String) { stack = stack + page }
    fun pop() { stack = stack.dropLast(1) }
    BackHandler(enabled = stack.isNotEmpty()) { pop() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            category != null -> stringResource(category.title)
                            simple != null -> stringResource(simple.title)
                            advanced -> stringResource(R.string.settings_advanced)
                            game != null -> stringResource(R.string.game_settings)
                            else -> stringResource(R.string.settings_title)
                        },
                    )
                },
                navigationIcon = {
                    if (stack.isNotEmpty()) {
                        IconButton(onClick = ::pop, modifier = Modifier.testTag("settings_back")) {
                            Icon(painterResource(R.drawable.ic_gm_back), contentDescription = stringResource(R.string.menu_back))
                        }
                    } else if (game != null) {
                        BackButton(nav)
                    }
                },
            )
        },
    ) { padding ->
        val listModifier = Modifier.padding(padding).fillMaxSize()
        when {
            category != null || simple != null -> {
                val pane = SettingsPane(
                    snap = snap,
                    scope = if (simple != null) ScopeRef.Global else scope,
                    system = if (simple != null) null else viewModel.scopeSystem(),
                    gameKey = if (simple != null) null else viewModel.scopeGameKey(),
                    vm = viewModel,
                    openDialog = { dialog = it },
                    closeDialog = { dialog = null },
                    onOpenTransfer = nav::library,
                )
                val listState = rememberLazyListState()
                LaunchedEffect(top, scope) { listState.scrollToItem(0) }
                Column(listModifier) {
                    if (category?.scoped == true) Column(Modifier.padding(horizontal = 16.dp)) { ScopeSelector(viewModel, scope, game) }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().weight(1f).testTag("settings_list"),
                        contentPadding = PaddingValues(bottom = 48.dp),
                    ) {
                        with(pane) {
                            if (simple != null) simple(simple) else content(category!!)
                        }
                    }
                }
            }
            advanced -> LazyColumn(listModifier.testTag("settings_advanced"), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "hint") {
                    Text(
                        stringResource(R.string.settings_advanced_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(ADVANCED, key = { it.first.name }) { (c, icon, desc) ->
                    PhoneRow(stringResource(c.title), stringResource(desc), "cat_${c.name}", icon = icon) {
                        viewModel.selectCategory(c)
                        push("cat:${c.name}")
                    }
                }
            }
            game != null -> LazyColumn(listModifier.testTag("screen_settings"), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "game") { Caption(stringResource(R.string.scope_game, game!!.title), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                items(GAME_CATEGORIES, key = { it.name }) { c ->
                    val (_, icon, desc) = ADVANCED.first { it.first == c }
                    PhoneRow(stringResource(c.title), stringResource(desc), "cat_${c.name}", icon = icon) {
                        viewModel.selectCategory(c)
                        push("cat:${c.name}")
                    }
                }
            }
            else -> LazyColumn(listModifier.testTag("screen_settings"), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (profile != null && onSwitchProfile != null) {
                    item(key = "profile") { ProfileCard(profile, onSwitchProfile) }
                }
                item(key = "h_games") { PhoneSectionHeader(stringResource(R.string.settings_group_games)) }
                item(key = "add") {
                    PhoneRow(stringResource(R.string.mobile_add_games), stringResource(R.string.mobile_add_games_desc), "settings_add_games", icon = R.drawable.ic_ui_file_add, onClick = nav::library)
                }
                item(key = "media") {
                    PhoneRow(
                        stringResource(R.string.media_title), stringResource(R.string.settings_media_desc),
                        "settings_media", icon = R.drawable.ic_gm_image, onClick = nav::media,
                    )
                }
                item(key = "netplay") {
                    PhoneRow(
                        stringResource(R.string.np_play_with_friends), stringResource(R.string.np_settings_desc),
                        "settings_netplay", icon = R.drawable.ic_ui_group, onClick = { nav.netplay() },
                    )
                }
                item(key = "h_prefs") { PhoneSectionHeader(stringResource(R.string.settings_group_prefs)) }
                items(SIMPLE, key = { it.first.name }) { (page, icon, desc) ->
                    PhoneRow(stringResource(page.title), stringResource(desc), "page_${page.name}", icon = icon) {
                        viewModel.selectScope(ScopeRef.Global)
                        push("simple:${page.name}")
                    }
                }
                item(key = "parental") {
                    PhoneRow(stringResource(R.string.cat_parental), stringResource(R.string.simple_parental_desc), "cat_PARENTAL", icon = R.drawable.ic_ui_lock) {
                        viewModel.selectCategory(SettingsCategory.PARENTAL)
                        push("cat:PARENTAL")
                    }
                }
                item(key = "h_more") { PhoneSectionHeader(stringResource(R.string.settings_group_more)) }
                item(key = "advanced") {
                    PhoneRow(stringResource(R.string.settings_advanced), stringResource(R.string.settings_advanced_desc), "settings_advanced_open", icon = R.drawable.ic_ui_wrench) {
                        viewModel.selectScope(ScopeRef.Global)
                        push("advanced")
                    }
                }
                item(key = "about") {
                    PhoneRow(stringResource(R.string.cat_about), stringResource(R.string.simple_about_desc), "cat_ABOUT", icon = R.drawable.ic_ui_info) {
                        viewModel.selectCategory(SettingsCategory.ABOUT)
                        push("cat:ABOUT")
                    }
                }
                if (onExit != null) {
                    item(key = "exit") {
                        PhoneRow(stringResource(R.string.nav_exit), null, "settings_exit", icon = R.drawable.ic_gm_exit, onClick = onExit)
                    }
                }
            }
        }
    }
    dialog?.invoke()
}

/** Cartão do perfil no topo dos Ajustes: avatar, nome e trocar. */
@Composable
private fun ProfileCard(profile: Profile, onSwitch: () -> Unit) {
    androidx.compose.material3.Card(
        onClick = onSwitch,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("settings_profile"),
    ) {
        androidx.compose.foundation.layout.Row(Modifier.padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            ProfileAvatar(profile, 52.dp)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(profile.name, style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.mobile_switch_profile), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Ajustes simples: página, ícone e resumo. */
private val SIMPLE = listOf(
    Triple(SimplePage.IMAGE_SOUND, R.drawable.ic_gm_image, R.string.simple_image_sound_desc),
    Triple(SimplePage.CONTROLS, R.drawable.ic_gm_gamepad, R.string.simple_controls_desc),
    Triple(SimplePage.PLAY, R.drawable.ic_gm_save, R.string.simple_play_desc),
    Triple(SimplePage.APPEARANCE, R.drawable.ic_ui_palette, R.string.simple_appearance_desc),
)

/** Avançado: as categorias completas (com ajustes por console). */
private val ADVANCED = listOf(
    Triple(SettingsCategory.VIDEO, R.drawable.ic_gm_aspect, R.string.adv_video_desc),
    Triple(SettingsCategory.AUDIO, R.drawable.ic_ui_volume, R.string.adv_audio_desc),
    Triple(SettingsCategory.CONTROLS, R.drawable.ic_gm_gamepad, R.string.adv_controls_desc),
    Triple(SettingsCategory.EMULATION, R.drawable.ic_gm_tune, R.string.adv_emulation_desc),
    Triple(SettingsCategory.BIOS, R.drawable.ic_ui_key, R.string.adv_bios_desc),
    Triple(SettingsCategory.LIBRARY, R.drawable.ic_ui_library, R.string.adv_library_desc),
    Triple(SettingsCategory.CORES, R.drawable.ic_ui_chip, R.string.adv_cores_desc),
    Triple(SettingsCategory.INTERFACE, R.drawable.ic_ui_tv, R.string.adv_interface_desc),
    Triple(SettingsCategory.NETWORK, R.drawable.ic_ui_wifi, R.string.adv_network_desc),
    Triple(SettingsCategory.STORAGE, R.drawable.ic_ui_storage, R.string.adv_storage_desc),
)
