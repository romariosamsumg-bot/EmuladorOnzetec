package com.retroplay.feature.profiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.profile.ProfileStats
import com.retroplay.feature.details.formatDuration
import com.retroplay.feature.family.kindLabel
import com.retroplay.ui.components.GameCard
import com.retroplay.ui.components.rememberInitialFocus
import java.text.DateFormat
import java.util.Date

/** "Meu perfil" na TV: aberto pelo avatar do menu lateral. */
@Composable
fun MyProfileEntry(
    onSwitchProfile: () -> Unit,
    onOpenGame: (Game) -> Unit,
    onOpenMedia: () -> Unit,
    viewModel: MyProfileViewModel = hiltViewModel(),
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val media by viewModel.mediaCounts.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refreshMedia() }
    val p = profile ?: return
    MyProfileScreen(p, stats ?: ProfileStats.EMPTY, media, viewModel::system, onSwitchProfile, onOpenGame, onOpenMedia)
}

@Composable
fun MyProfileScreen(
    profile: Profile,
    stats: ProfileStats,
    media: Pair<Int, Int>,
    systemOf: (Game) -> com.retroplay.domain.system.GameSystem?,
    onSwitchProfile: () -> Unit,
    onOpenGame: (Game) -> Unit,
    onOpenMedia: () -> Unit,
) {
    val first = rememberInitialFocus()
    LazyColumn(
        Modifier.fillMaxSize().testTag("screen_my_profile"),
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                ProfileAvatar(profile, 120.dp)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(profile.name, style = MaterialTheme.typography.displaySmall, modifier = Modifier.testTag("my_profile_name"))
                    val since = stats.playingSince?.let { stringResource(R.string.my_profile_since, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))) }
                    Text(
                        listOfNotNull(stringResource(kindLabel(profile.kind)), since).joinToString(" · "),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Button(onClick = onSwitchProfile, modifier = Modifier.focusRequester(first).testTag("my_profile_switch")) {
                            Text(stringResource(R.string.my_profile_switch))
                        }
                        OutlinedButton(onClick = onOpenMedia, modifier = Modifier.testTag("my_profile_media")) {
                            Text(stringResource(R.string.my_profile_open_media))
                        }
                    }
                }
            }
        }
        item(key = "tiles") {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth().testTag("my_profile_stats")) {
                StatTile(stringResource(R.string.my_profile_time), formatDuration(stats.playTimeMs), "stat_time", Modifier.weight(1f))
                StatTile(stringResource(R.string.my_profile_games), stats.gamesPlayed.toString(), "stat_games", Modifier.weight(1f))
                StatTile(stringResource(R.string.my_profile_completed), stats.completedCount.toString(), "stat_completed", Modifier.weight(1f))
                StatTile(stringResource(R.string.my_profile_favorites), stats.favorites.toString(), "stat_favorites", Modifier.weight(1f))
                StatTile(stringResource(R.string.my_profile_media), (media.first + media.second).toString(), "stat_media", Modifier.weight(1f))
            }
        }
        item(key = "note") {
            Text(
                stringResource(if (profile.isGuest) R.string.my_profile_guest_note else R.string.my_profile_prefs_note),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (stats.isEmpty) {
            item(key = "empty") {
                Text(stringResource(R.string.my_profile_empty), style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("my_profile_empty"))
            }
        }
        if (stats.mostPlayed.isNotEmpty()) item(key = "most") {
            GameShelf(stringResource(R.string.my_profile_most_played), "my_profile_most_played", stats.mostPlayed, systemOf, onOpenGame) { g ->
                formatDuration(g.playTimeMs)
            }
        }
        if (stats.completed.isNotEmpty()) item(key = "completed") {
            GameShelf(stringResource(R.string.my_profile_completed_list), "my_profile_completed", stats.completed, systemOf, onOpenGame) { g ->
                g.completedAt?.let { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it)) } ?: ""
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, tag: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 18.dp, vertical = 14.dp).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GameShelf(
    title: String,
    tag: String,
    games: List<Game>,
    systemOf: (Game) -> com.retroplay.domain.system.GameSystem?,
    onOpenGame: (Game) -> Unit,
    caption: @Composable (Game) -> String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp),
            modifier = Modifier.fillMaxWidth().testTag(tag),
        ) {
            items(games, key = { it.id }) { g ->
                val system = systemOf(g) ?: return@items
                Column(Modifier.width(150.dp)) {
                    GameCard(system = system, game = g, title = g.title, onClick = { onOpenGame(g) }, width = 150.dp, testTag = "${tag}_${g.id}")
                    Spacer(Modifier.height(6.dp))
                    Text(caption(g), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}
