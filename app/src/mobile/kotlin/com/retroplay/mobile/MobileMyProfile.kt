package com.retroplay.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.profile.ProfileStats
import com.retroplay.feature.details.formatDuration
import com.retroplay.feature.family.kindLabel
import com.retroplay.feature.profiles.MyProfileViewModel
import com.retroplay.feature.profiles.ProfileAvatar
import java.text.DateFormat
import java.util.Date

/** "Meu perfil" no celular: aberto pelo cartão do perfil nos Ajustes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileMyProfile(nav: MobileNav, onSwitchProfile: (() -> Unit)?, viewModel: MyProfileViewModel = hiltViewModel()) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val statsOrNull by viewModel.stats.collectAsStateWithLifecycle()
    val media by viewModel.mediaCounts.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshMedia() }
    val stats = statsOrNull ?: ProfileStats.EMPTY
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.my_profile)) }, navigationIcon = { BackButton(nav) }) },
    ) { padding ->
        val p = profile ?: return@Scaffold
        LazyColumn(
            Modifier.padding(padding).fillMaxSize().testTag("screen_my_profile"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "header") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ProfileAvatar(p, 84.dp)
                    Column {
                        Text(p.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("my_profile_name"))
                        val since = stats.playingSince?.let { stringResource(R.string.my_profile_since, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))) }
                        Caption(listOfNotNull(stringResource(kindLabel(p.kind)), since).joinToString(" · "))
                    }
                }
            }
            item(key = "actions") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (onSwitchProfile != null) Button(onClick = onSwitchProfile, modifier = Modifier.testTag("my_profile_switch")) {
                        Text(stringResource(R.string.my_profile_switch))
                    }
                    OutlinedButton(onClick = { nav.media() }, modifier = Modifier.testTag("my_profile_media")) {
                        Text(stringResource(R.string.my_profile_open_media))
                    }
                }
            }
            item(key = "tiles") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("my_profile_stats")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tile(stringResource(R.string.my_profile_time), formatDuration(stats.playTimeMs), "stat_time", Modifier.weight(1f))
                        Tile(stringResource(R.string.my_profile_games), stats.gamesPlayed.toString(), "stat_games", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tile(stringResource(R.string.my_profile_completed), stats.completedCount.toString(), "stat_completed", Modifier.weight(1f))
                        Tile(stringResource(R.string.my_profile_favorites), stats.favorites.toString(), "stat_favorites", Modifier.weight(1f))
                    }
                    Tile(stringResource(R.string.my_profile_media), (media.first + media.second).toString(), "stat_media", Modifier.fillMaxWidth())
                }
            }
            item(key = "note") {
                Caption(stringResource(if (p.isGuest) R.string.my_profile_guest_note else R.string.my_profile_prefs_note))
            }
            if (stats.isEmpty) item(key = "empty") {
                Text(stringResource(R.string.my_profile_empty), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("my_profile_empty"))
            }
            if (stats.mostPlayed.isNotEmpty()) item(key = "most") {
                Shelf(stringResource(R.string.my_profile_most_played), "my_profile_most_played", stats.mostPlayed, viewModel, nav) { formatDuration(it.playTimeMs) }
            }
            if (stats.completed.isNotEmpty()) item(key = "completed") {
                Shelf(stringResource(R.string.my_profile_completed_list), "my_profile_completed", stats.completed, viewModel, nav) { g ->
                    g.completedAt?.let { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it)) } ?: ""
                }
            }
        }
    }
}

@Composable
private fun Tile(label: String, value: String, tag: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp).testTag(tag),
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Caption(label)
    }
}

@Composable
private fun Shelf(title: String, tag: String, games: List<Game>, viewModel: MyProfileViewModel, nav: MobileNav, caption: @Composable (Game) -> String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().testTag(tag)) {
            items(games, key = { it.id }) { g ->
                val system = viewModel.system(g) ?: return@items
                Column(Modifier.padding(bottom = 4.dp)) {
                    GameTile(g, system, onClick = { nav.game(g.id) }, modifier = Modifier.testTag("${tag}_${g.id}"), width = 116.dp)
                    Caption(caption(g))
                }
            }
        }
    }
}
