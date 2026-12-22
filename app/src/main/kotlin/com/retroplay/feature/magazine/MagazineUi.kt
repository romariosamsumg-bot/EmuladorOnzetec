package com.retroplay.feature.magazine

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.retroplay.R
import com.retroplay.domain.library.Game
import com.retroplay.domain.magazine.Article
import com.retroplay.domain.magazine.MagazineSection
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.ui.components.GameCover

@StringRes
fun sectionName(section: MagazineSection): Int = when (section) {
    MagazineSection.REPORTAGEM -> R.string.magazine_section_reportagem
    MagazineSection.CURIOSIDADE -> R.string.magazine_section_curiosidade
    MagazineSection.NUMEROS -> R.string.magazine_section_numeros
    MagazineSection.NOTICIA -> R.string.magazine_section_noticia
}

@StringRes
fun kickerName(section: MagazineSection): Int = when (section) {
    MagazineSection.REPORTAGEM -> R.string.magazine_kicker_reportagem
    MagazineSection.CURIOSIDADE -> R.string.magazine_kicker_curiosidade
    MagazineSection.NUMEROS -> R.string.magazine_kicker_numeros
    MagazineSection.NOTICIA -> R.string.magazine_kicker_noticia
}

/** Cor de cada seção (como as tarjas das revistas da época). */
fun sectionColor(section: MagazineSection): Color = when (section) {
    MagazineSection.REPORTAGEM -> Color(0xFFFF7A1A)
    MagazineSection.CURIOSIDADE -> Color(0xFF7C5CFF)
    MagazineSection.NUMEROS -> Color(0xFF1FA97A)
    MagazineSection.NOTICIA -> Color(0xFFE5484D)
}

/** "REPORTAGEM · 1991". */
@Composable
fun kickerText(article: Article): String =
    (stringResource(kickerName(article.section)).uppercase() + (article.year?.let { " · $it" } ?: ""))

/**
 * Arte da matéria, sem imagens de terceiros: faixa na cor da seção com o ano grande ao fundo e,
 * se o jogador tem um jogo da matéria com capa, a capa dele (a mesma que o app já mostra).
 * Com [title], o título vai por cima (capa da edição).
 */
@Composable
fun ArticleHero(
    article: Article,
    cover: Game?,
    modifier: Modifier = Modifier,
    title: String? = null,
    yearSize: Dp = 96.dp,
    /** Tarja "REPORTAGEM · 1991" (some nas miniaturas, que já têm o texto ao lado). */
    showKicker: Boolean = true,
) {
    val color = sectionColor(article.section)
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(color, color.copy(alpha = 0.55f).compositeOverDark(), Color(0xFF15131C)))),
    ) {
        article.year?.let { year ->
            BasicText(
                year.toString(),
                style = TextStyle(color = Color.White.copy(alpha = 0.16f), fontSize = yearSize.value.sp, fontWeight = FontWeight.Black),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp),
                maxLines = 1,
            )
        }
        Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Bottom) {
                Spacer(Modifier.weight(1f))
                if (showKicker) BasicText(
                    kickerText(article),
                    style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp),
                    maxLines = 1,
                )
                if (title != null) {
                    BasicText(
                        title,
                        style = TextStyle(color = Color.White, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Black),
                        modifier = Modifier.padding(top = 6.dp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val system = cover?.systemId?.let { SystemRegistry.byId(it) }
            if (cover != null && system != null && cover.thumbs != 0) {
                Box(Modifier.fillMaxHeight().aspectRatio(0.75f).padding(start = 12.dp).clip(RoundedCornerShape(8.dp))) {
                    GameCover(system, cover, cover.title, Modifier.fillMaxSize(), compact = true)
                }
            } else {
                Spacer(Modifier.width(0.dp))
            }
        }
    }
}

private fun Color.compositeOverDark(): Color {
    val base = Color(0xFF15131C)
    val a = alpha
    return Color(red * a + base.red * (1 - a), green * a + base.green * (1 - a), blue * a + base.blue * (1 - a))
}
