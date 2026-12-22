package com.retroplay.mobile

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.R
import com.retroplay.core.ui.R as UiR
import com.retroplay.domain.magazine.*
import com.retroplay.feature.magazine.*
import com.retroplay.feature.play.LaunchGamesEffect
import kotlinx.coroutines.launch
import kotlin.math.abs

private val amber = Color(0xffff8b37)
private val paper = Color(0xfffff4df)
private val ink = Color(0xff101017)
private fun Int.folio() = toString().padStart(2, '0')
private val shortTitles = mapOf(3 to "A última ficha", 2 to "A era PlayStation 2", 1 to "A guerra dos 16 bits")

@Composable
private fun prefs() = LocalContext.current.getSharedPreferences("leitura_revista", Context.MODE_PRIVATE)

@Composable
fun MobileMagazine(nav: MobileNav, viewModel: MagazineViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings = prefs()
    var filter by rememberSaveable { mutableStateOf("all") }
    val s = state
    Box(Modifier.fillMaxSize().background(ink).testTag("screen_magazine")) {
        when {
            s == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            s.edition.cover == null -> EmptyState(R.drawable.ic_nav_magazine, stringResource(R.string.magazine_title),
                stringResource(R.string.magazine_empty), tag = "magazine_empty")
            else -> {
                val issues = listOf(s.edition) + s.archive
                val covers = rememberPagerState { issues.size }
                val selected = issues[covers.settledPage]
                val scope = rememberCoroutineScope()
                var last by remember { mutableStateOf(settings.getString("last", null)) }
                androidx.lifecycle.compose.LifecycleResumeEffect(settings) {
                    last = settings.getString("last", null)
                    onPauseOrDispose { }
                }
                val lastArticle = last?.let(s::article)
                LazyColumn(Modifier.fillMaxSize().testTag("magazine_list"), contentPadding = PaddingValues(bottom = 32.dp)) {
                    item("masthead") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.nav_magazine), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text("ONZETEC", color = amber, fontWeight = FontWeight.Black, letterSpacing = 2.sp, fontSize = 13.sp)
                        }
                        val note = stringResource(R.string.magazine_note)
                        if (note.isNotBlank()) Text(note, color = paper, modifier = Modifier.padding(horizontal = 18.dp))
                    }
                    item("issues") {
                        HorizontalPager(covers, pageSpacing = 4.dp,
                            modifier = Modifier.fillMaxWidth().testTag("shelf")) { index ->
                            val issue = issues[index]
                            val article = issue.cover ?: return@HorizontalPager
                            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).heightIn(min = 260.dp).clip(RoundedCornerShape(5.dp))
                                .clickable { nav.article(article.id) }
                                .testTag(if (index == covers.settledPage) "magazine_cover" else "cover_${issue.number}")) {
                                Photo(article.fotos().first(), Modifier.matchParentSize(), fullBleed = true)
                                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(.56f),
                                    .28f to Color.Transparent, .55f to Color.Black.copy(.10f), 1f to Color(0xf9060711))))
                                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to Color.Black.copy(.46f),
                                    .018f to Color.Transparent, .024f to Color.White.copy(.20f), .035f to Color.Transparent)))
                                Column(Modifier.padding(start = 19.dp, end = 14.dp, top = 13.dp, bottom = 17.dp)) {
                                    Text(stringResource(R.string.magazine_edition, issue.number, issue.month), color = Color.White,
                                        fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag(if (index == covers.settledPage) "magazine_edition" else "issue_${issue.number}"))
                                    Spacer(Modifier.height(125.dp))
                                    Text(shortTitles[issue.number] ?: article.title, fontWeight = FontWeight.Black, fontSize = 33.sp,
                                        lineHeight = 35.sp, letterSpacing = (-1).sp, color = paper)
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 7.dp)) {
                                        Text("Ler a capa", color = amber, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        Icon(painterResource(R.drawable.ic_gm_chevron), null, tint = amber)
                                    }
                                }
                            }
                        }
                    }
                    item("edition_controls") {
                        Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            issues.forEachIndexed { i, e ->
                                val active = i == covers.settledPage
                                Text("Nº "+e.number.folio(), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                    color = if (active) amber else Color(0xffc2c0ce),
                                    modifier = Modifier.testTag("issue_button_${e.number}").clickable {
                                        filter = "all"
                                        scope.launch { covers.animateScrollToPage(i) }
                                    }.padding(end = 18.dp, top = 15.dp, bottom = 15.dp))
                            }
                        }
                    }
                    if (lastArticle != null) item("resume") {
                        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(.07f)).testTag("resume_article").clickable { nav.article(lastArticle.id) }
                            .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Continuar lendo", color = amber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(lastArticle.title, color = paper, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(painterResource(R.drawable.ic_gm_chevron), null, tint = amber)
                        }
                    }
                    item("filters") {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val tabs = listOf("all" to R.string.magazine_all) + issues.flatMap { it.sections }.distinct().map { it.key to sectionName(it) } +
                                if (s.years.isEmpty()) emptyList() else listOf("years" to R.string.magazine_years)
                            tabs.forEach { (key, label) ->
                                FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(stringResource(label)) },
                                    colors = FilterChipDefaults.filterChipColors(labelColor = paper, selectedContainerColor = amber, selectedLabelColor = ink),
                                    shape = RoundedCornerShape(20.dp), modifier = Modifier.testTag("magazine_tab_$key"))
                            }
                        }
                    }
                    if (filter == "years") {
                        s.years.forEach { y ->
                            item("year_${y.year}") {
                                Column(Modifier.padding(18.dp).testTag("year_${y.year}")) {
                                    Text(y.year.toString(), fontSize = 27.sp, fontWeight = FontWeight.Black, color = amber)
                                    y.events.forEach { Text("• $it", color = paper, fontSize = 16.sp, lineHeight = 23.sp) }
                                }
                            }
                            items(y.articles, key = { "y${y.year}_${it.id}" }) { a -> ArticleRow(a, s) { nav.article(a.id) } }
                        }
                    } else {
                        (listOf(selected) + issues.filter { it.number != selected.number }).forEach { issue ->
                            val rows = s.list(issue).filter { filter == "all" || it.section.key == filter }
                            if (rows.isNotEmpty()) item("edition_${issue.number}") {
                                Text(stringResource(R.string.magazine_edition, issue.number, issue.month), color = paper, fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold, modifier = Modifier.testTag("magazine_edition_${issue.number}").padding(horizontal = 18.dp, vertical = 10.dp))
                            }
                            items(rows, key = { it.id }) { a -> ArticleRow(a, s) { nav.article(a.id) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArticleRow(a: Article, s: MagazineState, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("article_${a.id}").clickable(onClick = open).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Photo(a.fotos().first(), Modifier.width(104.dp).height(88.dp).clip(RoundedCornerShape(7.dp)))
        Column(Modifier.padding(start = 14.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(kickerText(a), fontSize = 11.sp, color = amber, fontWeight = FontWeight.Bold)
            Text(a.title, color = Color.White, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.magazine_minutes, a.minutes) +
                if (s.owned(a).isEmpty()) "" else " · " + stringResource(R.string.magazine_owned), fontSize = 12.sp, color = Color(0xffbcbcc9))
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Color.White.copy(.10f))
}

@Composable
private fun Photo(f: Foto, modifier: Modifier, fullBleed: Boolean = f.art || f.image == R.drawable.mag_arc2) {
    Image(painterResource(f.image), f.caption, modifier.background(if (fullBleed) ink else Color.White),
        contentScale = if (fullBleed) ContentScale.Crop else ContentScale.Fit)
}

@Composable
fun MobileArticle(nav: MobileNav, id: String, viewModel: MagazineViewModel = hiltViewModel()) {
    LaunchGamesEffect(viewModel.launcher)
    val s = viewModel.state.collectAsStateWithLifecycle().value ?: return
    val issue = (listOf(s.edition) + s.archive).firstOrNull { it.article(id) != null }
    if (issue == null) { BackButton(nav); return }
    val settings = prefs()
    val pager = rememberPagerState(initialPage = issue.articles.indexOfFirst { it.id == id }) { issue.articles.size }
    val scope = rememberCoroutineScope()
    var large by rememberSaveable { mutableStateOf(settings.getBoolean("large", false)) }
    val current = pager.settledPage
    LaunchedEffect(current) { settings.edit().putString("last", issue.articles[current].id).apply() }
    Column(Modifier.fillMaxSize().background(ink).testTag("screen_article")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(nav)
            Text("Nº ${issue.number.folio()}   ·   ${(current + 1).folio()} / ${issue.articles.size.folio()}", color = paper, fontSize = 14.sp,
                modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { large = !large; settings.edit().putBoolean("large", large).apply() }, modifier = Modifier.testTag("article_font").semantics { contentDescription = if (large) "Restaurar tamanho do texto" else "Aumentar tamanho do texto" }) {
                Text("Aa", fontSize = if (large) 22.sp else 17.sp, color = amber)
            }
            for (step in listOf(-1,1)) {
                val next = current + step
                val forward = step == 1
                IconButton(enabled = next in issue.articles.indices, onClick = { scope.launch { pager.animateScrollToPage(next) } },
                    modifier = Modifier.testTag(if (forward) "next_article" else "previous_article")) {
                    Icon(painterResource(R.drawable.ic_gm_chevron), if (forward) "Próxima matéria" else "Matéria anterior",
                        Modifier.rotate(if (forward) 0f else 180f), tint = if (next in issue.articles.indices) paper else paper.copy(.3f))
                }
            }
        }
        LinearProgressIndicator(progress = { (pager.currentPage + 1 + pager.currentPageOffsetFraction) / pager.pageCount },
            modifier = Modifier.fillMaxWidth().height(3.dp), color = amber, trackColor = Color.White.copy(.16f))
        HorizontalPager(pager, pageSpacing = 4.dp, key = { issue.articles[it].id }, modifier = Modifier.weight(1f).fillMaxWidth().testTag("article_pages")) { index ->
            val a = issue.articles[index]
            Box(Modifier.fillMaxSize().graphicsLayer {
                val d = (pager.currentPage - index + pager.currentPageOffsetFraction).coerceIn(-1f,1f)
                transformOrigin = TransformOrigin(if (d > 0f) 0f else 1f, .5f)
                rotationY = -d * 28f
                cameraDistance = 15 * density
            }.background(paper).drawWithContent {
                drawContent()
                val d = pager.currentPage - index + pager.currentPageOffsetFraction
                if (d != 0f) {
                    val shade = Color.Black.copy(alpha = abs(d).coerceAtMost(1f) * .42f)
                    drawRect(Brush.horizontalGradient(if (d > 0) listOf(Color.Transparent, shade) else listOf(shade, Color.Transparent)))
                }
            }, contentAlignment = Alignment.TopCenter) {
                Story(a, s, current == index, large, viewModel)
            }
        }
    }
}

@Composable
private fun Story(a: Article, state: MagazineState, active: Boolean, large: Boolean, vm: MagazineViewModel) {
    val settings = prefs()
    val pos = rememberLazyListState(settings.getInt("index_${a.id}", 0), settings.getInt("offset_${a.id}", 0))
    DisposableEffect(active, a.id, pos) {
        onDispose {
            if (active) settings.edit().putInt("index_${a.id}", pos.firstVisibleItemIndex)
                .putInt("offset_${a.id}", pos.firstVisibleItemScrollOffset).apply()
        }
    }
    LaunchedEffect(active, pos) {
        if (active) snapshotFlow { if (!pos.isScrollInProgress && pos.layoutInfo.totalItemsCount > 0)
            pos.firstVisibleItemIndex to pos.firstVisibleItemScrollOffset else null }.collect { saved ->
            if (saved != null) settings.edit().putInt("index_${a.id}", saved.first).putInt("offset_${a.id}", saved.second).apply()
        }
    }
    val owned = state.owned(a)
    val photos = a.fotos()
    val textSize = if (large) 22.sp else 18.sp
    val leading = if (large) 33.sp else 28.sp
    val rust = Color(0xff9a380e)
    val side = Modifier.padding(horizontal = 21.dp)
    var expanded by remember { mutableStateOf<Foto?>(null) }
    val uri = LocalUriHandler.current
    LazyColumn(Modifier.fillMaxHeight().widthIn(max = 720.dp).fillMaxWidth().testTag("story_${a.id}"),
        state = pos, contentPadding = PaddingValues(bottom = 36.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        item("hero") { Figure(photos.first(), true) { expanded = it } }
        item("title") {
            Column(side, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(kickerText(a) + "   /   " + stringResource(R.string.magazine_minutes, a.minutes), color = rust, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(a.title, fontFamily = FontFamily.Serif, color = ink, fontSize = if (large) 37.sp else 32.sp, lineHeight = if (large) 42.sp else 36.sp,
                    fontWeight = FontWeight.Black, letterSpacing = (-.65).sp, modifier = Modifier.testTag("article_title"))
                if (a.dek.isNotBlank()) Text(a.dek, fontSize = if (large) 20.sp else 17.sp, lineHeight = if (large) 28.sp else 24.sp, color = Color(0xff54463e))
                HorizontalDivider(Modifier.padding(top = 7.dp), color = ink.copy(.28f))
            }
        }
        item("games") {
            if (owned.isNotEmpty()) Column(side.testTag("article_play"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                owned.forEach { game ->
                    Button(onClick = { vm.play(game) }, colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = paper),
                        modifier = Modifier.fillMaxWidth().testTag("article_play_${game.id}")) {
                        Icon(painterResource(UiR.drawable.ic_play), null, Modifier.size(20.dp), tint = amber)
                        Text(stringResource(R.string.magazine_play, game.title), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
        a.body.forEachIndexed { i, block ->
            item("text_$i") {
                when (block) {
                    is ArticleBlock.Heading -> Text(block.text, side.padding(top = 4.dp), fontWeight = FontWeight.Bold,
                        color = rust, fontSize = if (large) 26.sp else 22.sp, lineHeight = 30.sp)
                    is ArticleBlock.Quote -> Column(side.fillMaxWidth().background(ink).padding(18.dp)) {
                        Box(Modifier.width(42.dp).height(4.dp).background(amber))
                        Text(block.text, Modifier.padding(top = 10.dp), fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                            fontSize = if (large) 25.sp else 21.sp, lineHeight = if (large) 33.sp else 29.sp, color = paper)
                    }
                    is ArticleBlock.Bullets -> Column(side, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        block.items.forEach { text ->
                            Row { Text("•  ", color = rust, fontSize = textSize); Text(text, color = ink, fontSize = textSize, lineHeight = leading) }
                        }
                    }
                    is ArticleBlock.Paragraph -> Text(block.text, side, color = ink, fontFamily = FontFamily.Serif,
                        fontSize = textSize, lineHeight = leading)
                }
            }
            photos.drop(1).forEachIndexed { k, f ->
                val after = ((k + 1) * a.body.size / photos.size).coerceIn(1, a.body.size)
                if (after == i + 1) item("figure_$k") { Figure(f, false) { expanded = it } }
            }
        }
        perguntas[a.id]?.let { q -> item("quiz") { Quiz(q) } }
        val others = a.games.filter { ref -> owned.none { it.systemId == ref.system && MagazineLibrary.key(it.title) == MagazineLibrary.key(ref.title) } }
        if (others.isNotEmpty()) item("also") {
            Text(stringResource(R.string.magazine_also, others.joinToString { it.title }), side, color = ink, fontWeight = FontWeight.Medium)
        }
        if (a.sources.isNotEmpty()) item("sources") {
            Column(side.fillMaxWidth().testTag("article_sources")) {
                HorizontalDivider(color = ink.copy(.3f))
                Text(stringResource(R.string.magazine_sources), Modifier.padding(vertical = 8.dp), color = rust, fontWeight = FontWeight.Bold)
                a.sources.forEach { source ->
                    if (source.startsWith("https://")) {
                        Text("↗ " + source.substringAfter("https://").substringBefore('/'),
                            Modifier.clickable { runCatching { uri.openUri(source) } }.padding(vertical = 10.dp),
                            color = rust, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    } else Text(source, color = ink, fontSize = 14.sp, lineHeight = 21.sp)
                }
            }
        }
    }
    expanded?.let { ZoomFoto(it) { expanded = null } }
}

@Composable
private fun Figure(f: Foto, hero: Boolean, open: (Foto) -> Unit) {
    val uri = LocalUriHandler.current
    Column(if (hero) Modifier else Modifier.padding(horizontal = 18.dp)) {
        Box(Modifier.fillMaxWidth().clickable(onClickLabel = "Ampliar imagem") { open(f) }.testTag(if (hero) "hero_photo" else "inline_photo_${f.image}")) {
            Photo(f, Modifier.fillMaxWidth().aspectRatio(if (hero) 1.8f else 1.5f))
            Text("＋", Modifier.align(Alignment.BottomEnd).padding(10.dp).background(ink.copy(.78f), RoundedCornerShape(20.dp))
                .padding(horizontal = 9.dp, vertical = 3.dp), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        Column(Modifier.padding(horizontal = if (hero) 21.dp else 0.dp, vertical = 5.dp)) {
            Text(f.caption, color = Color(0xff55483f), fontSize = 13.sp, lineHeight = 18.sp, fontStyle = FontStyle.Italic)
            if (f.art) Text("Ilustração digital · Onzetec", fontSize = 11.sp, color = Color(0xff69594f))
            else {
                Text("Foto de ${f.author} · Wikimedia Commons ↗", Modifier.clickable { runCatching { uri.openUri(f.url) } }.padding(vertical = 4.dp),
                    color = Color(0xff8a340d), fontSize = 12.sp)
                if (f.shareAlike.isNotEmpty()) Text("CC BY-SA ${f.shareAlike} · foto reduzida em WebP ↗",
                    Modifier.clickable { runCatching { uri.openUri(f.license) } }.padding(bottom = 4.dp), color = Color(0xff8a340d), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ZoomFoto(f: Foto, close: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(ink).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { scale = if (scale > 1f) 1f else 2f; offset = Offset.Zero }) { Text(if (scale > 1f) "Restaurar" else "Ampliar", color = amber) }
                TextButton(onClick = close, modifier = Modifier.testTag("close_photo")) { Text("Fechar", color = paper) }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val width = constraints.maxWidth.toFloat()
                val height = constraints.maxHeight.toFloat()
                val transform = rememberTransformableState { zoom, pan, _ ->
                    scale = (scale * zoom).coerceIn(1f, 4f)
                    val x = width * (scale - 1) / 2
                    val y = height * (scale - 1) / 2
                    offset = Offset((offset.x + pan.x).coerceIn(-x, x), (offset.y + pan.y).coerceIn(-y, y))
                }
                Image(painterResource(f.image), f.caption, Modifier.fillMaxSize().transformable(transform).graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                }.background(if (!f.art && f.image != R.drawable.mag_arc2) Color.White else ink), contentScale = ContentScale.Fit)
            }
            Text(f.caption, Modifier.padding(18.dp), color = paper, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun Quiz(q: Pergunta) {
    var picked by rememberSaveable(q) { mutableIntStateOf(-1) }
    Column(Modifier.padding(horizontal = 18.dp).fillMaxWidth().background(ink, RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("QUIZ  /  ONZETEC", color = amber, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, fontSize = 13.sp)
        Text(q.texto, color = paper, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
        q.opcoes.forEachIndexed { index, option ->
            val active = index == picked
            Text(option, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (active) amber else Color.White.copy(.11f))
                .clickable { picked = index }.testTag("quiz_$index").padding(14.dp), color = if (active) ink else Color.White)
        }
        if (picked >= 0) Text(if (picked == q.correta) "Acertou! ${q.detalhe}" else "Tente outra vez.",
            Modifier.testTag("answer"), color = if (picked == q.correta) Color(0xff84eac2) else amber)
    }
}
