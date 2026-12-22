package com.retroplay.feature.magazine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class)
class MagazineDbTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun todas_as_edicoes_carregam_da_mais_nova_para_a_mais_antiga() {
        val all = MagazineDb.all(context)
        val mobile = !com.retroplay.BuildConfig.TV_APP
        assertEquals(if (mobile) listOf(3, 2, 1) else listOf(2, 1), all.map { it.number })
        assertEquals(if (mobile) 3 else 2, MagazineDb.get(context).number)
        assertEquals(if (mobile) "ultima-ficha" else "ps2-recordista", MagazineDb.get(context).cover?.id)
        // Ids únicos entre as edições: a matéria abre pelo id.
        val ids = all.flatMap { e -> e.articles.map { it.id } }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun voce_sabia_aponta_para_materias_que_existem() {
        val ids = MagazineDb.all(context).flatMap { e -> e.articles.map { it.id } }.toSet()
        val trivia = MagazineDb.trivia(context)
        assertTrue(trivia.any { it.game.system == com.retroplay.domain.system.SystemRegistry.Ids.PLAYSTATION_2 })
        trivia.mapNotNull { it.articleId }.forEach { assertTrue("matéria $it", it in ids) }
    }
}
