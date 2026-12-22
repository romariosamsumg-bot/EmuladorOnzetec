package com.retroplay.feature.magazine

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.R
import com.retroplay.domain.magazine.Article
import com.retroplay.domain.magazine.ArticleBlock
import com.retroplay.feature.play.LaunchGamesEffect
import com.retroplay.ui.components.PlaceholderScreen
import com.retroplay.ui.components.RestoreOrInitialFocus
import com.retroplay.ui.components.rememberFocus
import com.retroplay.ui.components.rememberFocusMemory
import com.retroplay.ui.tv.Button
import com.retroplay.ui.tv.Surface

/** Revista na TV: capa da edição e uma fileira por seção, como a Início. */
@Composable
fun MagazineScreen(onOpenArticle: (String) -> Unit, onOpenYear: (Int) -> Unit = {}, viewModel: MagazineViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val edition = s.edition
    val cover = edition.cover
    if (cover == null) {
        PlaceholderScreen(
            title = stringResource(R.string.magazine_title),
            body = stringResource(R.string.magazine_empty),
            iconRes = R.drawable.ic_nav_magazine,
            testTag = "screen_magazine",
        )
        return
    }
    val memory = rememberFocusMemory()
    val first = remember { FocusRequester() }
    RestoreOrInitialFocus(memory, first)
    LazyColumn(
        Modifier.fillMaxSize().testTag("screen_magazine"),
        contentPadding = PaddingValues(top = 40.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 48.dp)) {
                Text(stringResource(R.string.magazine_title), style = MaterialTheme.typography.displaySmall)
                Text(
                    stringResource(R.string.magazine_edition, edition.number, edition.month),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("magazine_edition"),
                )
                val note = stringResource(R.string.magazine_note)
                if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Surface(
                onClick = { onOpenArticle(cover.id) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(16.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                modifier = Modifier.padding(horizontal = 48.dp).fillMaxWidth().height(240.dp)
                    .focusRequester(first).rememberFocus(memory, "cover").testTag("magazine_cover"),
            ) {
                Row(Modifier.fillMaxSize()) {
                    ArticleHero(cover, s.owned(cover).firstOrNull(), Modifier.weight(1.4f).fillMaxSize(), title = cover.title, yearSize = 140.dp)
                    Column(Modifier.weight(1f).padding(24.dp), verticalArrangement = Arrangement.Center) {
                        Text(cover.dek, style = MaterialTheme.typography.titleMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.magazine_minutes, cover.minutes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
        edition.sections.forEach { section ->
            val list = s.list(section)
            item(key = "row_${section.key}") {
                Column {
                    Text(
                        stringResource(sectionName(section)),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 48.dp, vertical = 4.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.testTag("magazine_row_${section.key}"),
                    ) {
                        items(list, key = { it.id }) { article ->
                            ArticleCard(
                                article, owned = s.owned(article).isNotEmpty(), cover = s.owned(article).firstOrNull(),
                                onClick = { onOpenArticle(article.id) },
                                modifier = Modifier.rememberFocus(memory, "${section.key}_${article.id}"),
                            )
                        }
                    }
                }
            }
        }
        s.archive.forEach { old ->
            item(key = "row_edition_${old.number}") {
                Column {
                    Text(
                        stringResource(R.string.magazine_edition, old.number, old.month),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 48.dp, vertical = 4.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.testTag("magazine_row_edition_${old.number}"),
                    ) {
                        items(s.list(old), key = { it.id }) { article ->
                            ArticleCard(
                                article, owned = s.owned(article).isNotEmpty(), cover = s.owned(article).firstOrNull(),
                                onClick = { onOpenArticle(article.id) },
                                modifier = Modifier.rememberFocus(memory, "edition${old.number}_${article.id}"),
                            )
                        }
                    }
                }
            }
        }
        if (s.years.isNotEmpty()) {
            item(key = "row_years") {
                Column {
                    Text(
                        stringResource(R.string.magazine_years),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 48.dp, vertical = 4.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.testTag("magazine_row_years"),
                    ) {
                        items(s.years, key = { it.year }) { y ->
                            YearCard(y, onClick = { onOpenYear(y.year) }, modifier = Modifier.rememberFocus(memory, "year_${y.year}"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YearCard(y: com.retroplay.domain.magazine.TimelineYear, onClick: () -> Unit, modifier: Modifier) {
    val color = y.articles.firstOrNull()?.let { sectionColor(it.section) } ?: MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        modifier = modifier.width(170.dp).height(120.dp).testTag("year_${y.year}"),
    ) {
        Column(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent))).padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(y.year.toString(), style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Black))
            Text(
                androidx.compose.ui.res.pluralStringResource(R.plurals.magazine_year_items, y.events.size + y.articles.size, y.events.size + y.articles.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Um ano da linha do tempo: os fatos (lidos com o controle) e as matérias daquele ano. */
@Composable
fun YearScreen(year: Int, onOpenArticle: (String) -> Unit, viewModel: MagazineViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val y = s.year(year) ?: return
    val first = remember { FocusRequester() }
    RestoreOrInitialFocus(rememberFocusMemory(), first, ready = s.loaded)
    val color = MaterialTheme.colorScheme.primary
    LazyColumn(
        Modifier.fillMaxSize().testTag("screen_year"),
        contentPadding = PaddingValues(horizontal = 96.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column {
                Text(stringResource(R.string.magazine_years).uppercase(), style = MaterialTheme.typography.labelLarge, color = color)
                Text(year.toString(), style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Black), modifier = Modifier.testTag("year_title"))
            }
        }
        y.events.forEachIndexed { i, event ->
            item { ReadingBlock(ArticleBlock.Bullets(listOf(event)), color, if (i == 0) Modifier.focusRequester(first) else Modifier) }
        }
        if (y.articles.isNotEmpty()) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.testTag("year_articles"),
                ) {
                    items(y.articles, key = { it.id }) { article ->
                        val owned = s.owned(article)
                        ArticleCard(
                            article, owned = owned.isNotEmpty(), cover = owned.firstOrNull(),
                            onClick = { onOpenArticle(article.id) },
                            modifier = if (y.events.isEmpty() && article == y.articles.first()) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleCard(article: Article, owned: Boolean, cover: com.retroplay.domain.library.Game?, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        modifier = modifier.width(340.dp).testTag("article_${article.id}"),
    ) {
        Column {
            ArticleHero(article, cover, Modifier.fillMaxWidth().height(130.dp), yearSize = 72.dp)
            Column(Modifier.padding(14.dp)) {
                Text(article.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.magazine_minutes, article.minutes) + if (owned) " · " + stringResource(R.string.magazine_owned) else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/**
 * Leitura na TV: cada parágrafo recebe o foco, então ↓ e ↑ do controle leem o texto aos poucos
 * (a lista rola sozinha até o trecho em foco). "Jogar" aparece no topo quando o jogador tem o jogo.
 */
@Composable
fun ArticleScreen(id: String, viewModel: MagazineViewModel = hiltViewModel()) {
    LaunchGamesEffect(viewModel.launcher)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val article = s.article(id) ?: return
    val owned = s.owned(article)
    val first = remember { FocusRequester() }
    // Espera os jogos do jogador: com o jogo na biblioteca, o foco começa no "Jogar".
    RestoreOrInitialFocus(rememberFocusMemory(), first, ready = s.loaded)
    val color = sectionColor(article.section)
    LazyColumn(
        Modifier.fillMaxSize().testTag("screen_article"),
        contentPadding = PaddingValues(horizontal = 96.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(Modifier.widthIn(max = 900.dp)) {
                ArticleHero(article, owned.firstOrNull(), Modifier.fillMaxWidth().height(220.dp), yearSize = 150.dp)
                Text(
                    article.title,
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.padding(top = 20.dp).testTag("article_title"),
                )
                if (article.dek.isNotBlank()) {
                    Text(article.dek, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
                Text(
                    stringResource(R.string.magazine_minutes, article.minutes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        if (owned.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("article_play")) {
                    owned.forEachIndexed { i, game ->
                        Button(
                            onClick = { viewModel.play(game) },
                            modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).testTag("article_play_${game.id}"),
                        ) {
                            Icon(painterResource(com.retroplay.core.ui.R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(stringResource(R.string.magazine_play, game.title), modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
        article.body.forEachIndexed { i, block ->
            item {
                ReadingBlock(block, color, if (owned.isEmpty() && i == 0) Modifier.focusRequester(first) else Modifier)
            }
        }
        item {
            val others = article.games.filter { ref -> owned.none { it.systemId == ref.system && com.retroplay.domain.magazine.MagazineLibrary.key(it.title) == com.retroplay.domain.magazine.MagazineLibrary.key(ref.title) } }
            Column(Modifier.widthIn(max = 900.dp).padding(top = 12.dp)) {
                if (others.isNotEmpty() && owned.isNotEmpty()) {
                    Text(stringResource(R.string.magazine_also, others.joinToString { it.title }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (article.sources.isNotEmpty()) {
                    ReadingBlock(
                        ArticleBlock.Paragraph(stringResource(R.string.magazine_sources) + ": " + article.sources.joinToString("; ")),
                        color, Modifier.testTag("article_sources"), small = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadingBlock(block: ArticleBlock, color: Color, modifier: Modifier, small: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Box(
        modifier
            .widthIn(max = 900.dp)
            .focusable(interactionSource = source)
            .border(2.dp, if (focused) color.copy(alpha = 0.7f) else Color.Transparent, RoundedCornerShape(10.dp))
            .background(if (focused) Color.White.copy(alpha = 0.04f) else Color.Transparent, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        when (block) {
            is ArticleBlock.Heading -> Text(block.text, style = MaterialTheme.typography.headlineSmall, color = color)
            is ArticleBlock.Quote -> Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(4.dp).height(48.dp).background(color))
                Text(block.text, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(start = 16.dp))
            }
            is ArticleBlock.Bullets -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                block.items.forEach { item ->
                    Row {
                        Text("•", style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.width(22.dp))
                        Text(item, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            is ArticleBlock.Paragraph -> Text(
                block.text,
                style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.25f),
                color = if (small) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
