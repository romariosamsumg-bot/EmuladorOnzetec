package com.retroplay.feature.game

import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Destaque sem barras pretas e mais nítido: só o retângulo do jogo, no formato do console. */
@RunWith(AndroidJUnit4::class)
class HighlightCropTest {

    @Test
    fun celular_20_9_grava_so_o_jogo_4_3_sem_as_barras() {
        // Tela de celular 2400×1080 (20:9), jogo de SNES em 4:3: 1440×1080 no meio.
        assertEquals(Rect(480, 0, 1920, 1080), HighlightRecorder.gameRect(2400, 1080, 4f / 3f))
        // Jogo mais largo que a tela (16:9 numa tela 4:3): barras em cima e embaixo ficam de fora.
        assertEquals(Rect(0, 210, 1440, 1020), HighlightRecorder.gameRect(1440, 1230, 16f / 9f))
        // "Preencher" (proporção <= 0) ou sem informação: a tela toda.
        assertEquals(Rect(0, 0, 2400, 1080), HighlightRecorder.gameRect(2400, 1080, -1f))
        assertEquals(Rect(0, 0, 2400, 1080), HighlightRecorder.gameRect(2400, 1080, Float.NaN))
        // Jogo vertical do Arcade (3:4) na TV 16:9: uma faixa no meio.
        val v = HighlightRecorder.gameRect(1920, 1080, 3f / 4f)
        assertEquals(810, v.width())
        assertEquals(1080, v.height())
        assertEquals(555, v.left)
    }

    @Test
    fun video_mais_nitido_no_formato_do_console() {
        // 4:3 em 480p e 720p; 16:9 em 720p; larguras múltiplas de 16 (o codificador exige).
        assertEquals(640 to 480, HighlightRecorder.outputSize(4f / 3f, 480))
        assertEquals(960 to 720, HighlightRecorder.outputSize(4f / 3f, 720))
        assertEquals(1280 to 720, HighlightRecorder.outputSize(16f / 9f, 720))
        val (w, h) = HighlightRecorder.outputSize(8f / 7f, 480) // SNES "pixels quadrados"
        assertEquals(480, h)
        assertTrue(w % 16 == 0 && w in 544..560)
        // Mais pixels, mais bits: 480p ~3 Mbit/s, 720p 6 Mbit/s (limites de 2 a 6).
        assertEquals(2_949_120, HighlightRecorder.bitrateFor(640, 480))
        assertEquals(6_000_000, HighlightRecorder.bitrateFor(960, 720))
        assertEquals(2_000_000, HighlightRecorder.bitrateFor(320, 240))
        assertEquals(6_000_000, HighlightRecorder.bitrateFor(1920, 1080))
    }

    /** Imagem [w]×[h] cinza com faixas pretas de [t]/[b] linhas e [l]/[r] colunas. */
    private fun image(w: Int, h: Int, t: Int = 0, b: Int = 0, l: Int = 0, r: Int = 0, inside: Int = 0xFF808080.toInt()) =
        IntArray(w * h) { i ->
            val x = i % w
            val y = i / w
            if (y < t || y >= h - b || x < l || x >= w - r) 0xFF050505.toInt() else inside
        }

    @Test
    fun reserva_acha_faixas_pretas_dos_dois_lados() {
        // Núcleo que desenha faixas pretas em cima e embaixo (10% de cada lado).
        val tb = HighlightRecorder.blackBorders(image(200, 100, t = 10, b = 10), 200, 100)!!
        assertEquals(0.1f, tb.top, 0.001f)
        assertEquals(0.1f, tb.bottom, 0.001f)
        assertEquals(0f, tb.left, 0.001f)
        // Laterais pretas.
        val lr = HighlightRecorder.blackBorders(image(200, 100, l = 20, r = 20), 200, 100)!!
        assertEquals(0.1f, lr.left, 0.001f)
        assertEquals(0.1f, lr.right, 0.001f)
    }

    @Test
    fun reserva_nao_se_engana_com_cena_escura() {
        // Sem faixas.
        assertNull(HighlightRecorder.blackBorders(image(200, 100), 200, 100))
        // Só em cima (céu escuro): não é faixa de vídeo.
        assertNull(HighlightRecorder.blackBorders(image(200, 100, t = 20), 200, 100))
        // Tela toda preta (carregando).
        assertNull(HighlightRecorder.blackBorders(image(200, 100, inside = 0xFF000000.toInt()), 200, 100))
        // Faixas grandes demais (mais de 25%).
        assertNull(HighlightRecorder.blackBorders(image(200, 100, t = 30, b = 30), 200, 100))
        // Fiozinho de 1% (normal em muitos jogos): fica.
        assertNull(HighlightRecorder.blackBorders(image(200, 100, t = 1, b = 1), 200, 100))
    }

    @Test
    fun bordas_novas_somam_as_ja_cortadas() {
        val first = HighlightRecorder.Companion.Borders(0f, 0.1f, 0f, 0.1f)
        val more = first.plus(HighlightRecorder.Companion.Borders(0.1f, 0f, 0.1f, 0f))
        assertEquals(0.1f, more.left, 0.001f)
        assertEquals(0.1f, more.top, 0.001f)
        assertTrue(more.near(HighlightRecorder.Companion.Borders(0.1f, 0.1f, 0.1f, 0.1f)))
    }
}
