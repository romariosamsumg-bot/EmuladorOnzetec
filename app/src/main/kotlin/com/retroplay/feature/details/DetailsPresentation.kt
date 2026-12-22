package com.retroplay.feature.details

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.retroplay.R
import com.retroplay.domain.library.*
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.system.GameSystem
import com.retroplay.ui.components.GameCover
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@Composable
internal fun detailsDate(time: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    return when (ChronoUnit.DAYS.between(day, LocalDate.now(zone))) {
        0L -> stringResource(R.string.ficha_today)
        1L -> stringResource(R.string.ficha_yesterday)
        else -> DateUtils.formatDateTime(LocalContext.current, time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }
}

@Composable
internal fun DetailCover(game: Game, system: GameSystem, maxW: Dp, maxH: Dp, screenshot:String?=null, modifier: Modifier = Modifier, badge: @Composable () -> Unit) {
    val context=androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(game.id,game.uri){
        com.retroplay.ui.components.CoverLibrary.inspect(context,game)
    }
    var aspect by remember(game.id, game.coverOverride, game.thumbName, game.thumbs) { mutableStateOf(.78f) }
    val width = minOf(maxW, maxH * aspect)
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.size(width, width / aspect).testTag("details_cover").clip(shape).border(1.dp, Color.White.copy(.14f), shape)) {
        GameCover(system, game, game.title, modifier = Modifier.fillMaxSize(), screenshot=screenshot, onAspect = {
            if (it.isFinite() && it > 0f && it != aspect) aspect = it
        })
        if (game.completedAt != null) Box(Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(6.dp))
            .background(Color(0xFFff8124)).padding(horizontal = 7.dp, vertical = 3.dp).testTag("details_badge")) { badge() }
    }
}

@Composable
internal fun SavePreview(slot: SaveSlot?, modifier: Modifier) {
    val path = slot?.thumbnailPath ?: return
    val context = LocalContext.current
    val request = remember(path, slot.savedAt) {
        ImageRequest.Builder(context).data(File(path)).memoryCacheKey("save:$path:${slot.savedAt}").size(360,270).build()
    }
    var failed by remember(request) { mutableStateOf(false) }
    if (!failed) AsyncImage(model = request, contentDescription = stringResource(R.string.ficha_preview),
        contentScale = ContentScale.Fit, onError = { failed = true },
        modifier = modifier.clip(RoundedCornerShape(7.dp)).background(Color.Black).testTag("details_preview"))
}

// A cena dá cor ao fundo. O degradê preserva o contraste, inclusive sem imagem.
@Composable
internal fun DetailArt(game: Game, system: GameSystem, background: Color, tv: Boolean) {
    val type = listOf(CoverType.SNAP, CoverType.TITLE).firstOrNull { it in game.availableCovers }
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(system.accentColor).copy(.65f),background)))) {
        AsyncImage(type?.let { CoverUrls.url(system,game,it) } ?: com.retroplay.ui.components.CoverLibrary.first(system,game),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        // TV, estilo cinema: escuro do lado do texto (esquerda) e a arte aparecendo do lado da capa.
        if (tv) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to background.copy(.95f), .42f to background.copy(.84f), .72f to background.copy(.5f), 1f to background.copy(.38f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to background.copy(if (tv) .18f else .52f), .32f to background.copy(.06f), 1f to background)))
    }
}
