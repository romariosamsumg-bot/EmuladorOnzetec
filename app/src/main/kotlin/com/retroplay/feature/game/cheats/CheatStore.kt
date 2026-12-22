package com.retroplay.feature.game.cheats

import com.retroplay.domain.cheats.Cheat
import com.retroplay.domain.cheats.CheatSource
import com.retroplay.domain.cheats.ChtFormat
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Trapaças de um jogo: a lista fica guardada no aparelho (com o que está ligado) e só é
 * baixada do banco aberto do libretro quando o jogador pede. Nunca baixa jogos nem nada
 * além do arquivo de texto com os códigos. Chamar fora da thread da tela.
 */
class CheatStore(
    private val http: OkHttpClient,
    private val dir: File,
    private val fileUrl: (folder: String, name: String) -> String = CheatSource::fileUrl,
    private val listUrl: (folder: String) -> String = CheatSource::listUrl,
) {
    /** Lista guardada deste jogo; null = ainda não baixada. */
    fun local(system: String, game: String): List<Cheat>? =
        file(system, game).takeIf { it.isFile }?.let { runCatching { ChtFormat.parse(it.readText()) }.getOrNull() }

    fun save(system: String, game: String, cheats: List<Cheat>) {
        val f = file(system, game)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(ChtFormat.write(cheats))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /**
     * Baixa os códigos do jogo: tenta o nome oficial e o nome do arquivo; se não houver, procura
     * na lista da pasta do console pelo título. Lista vazia = o banco não tem códigos para ele.
     * Sem internet: [IOException].
     */
    fun download(system: String, folder: String, game: String, datName: String?, title: String, fileName: String): List<Cheat> {
        val names = CheatSource.candidates(datName, fileName)
        for (name in names) {
            get(fileUrl(folder, name))?.let { return keep(system, game, it) }
        }
        val listing = get(listUrl(folder)) ?: return keep(system, game, "")
        val best = CheatSource.bestMatch(CheatSource.namesFromListing(listing), datName, title, fileName)
            ?: return keep(system, game, "")
        return keep(system, game, get(fileUrl(folder, best)).orEmpty())
    }

    private fun keep(system: String, game: String, text: String): List<Cheat> =
        ChtFormat.parse(text).also { save(system, game, it) }

    /** Corpo da resposta; null quando o arquivo não existe (ou a lista não está disponível). */
    private fun get(url: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", "OnzetecGames").build()
        http.newCall(request).execute().use { r ->
            if (r.isSuccessful) {
                val body = r.body ?: return null
                // Um .cht tem alguns KB; a lista da pasta, algumas centenas. Limite contra respostas estranhas.
                if (body.contentLength() > MAX_BYTES) return null
                val text = body.source().let { src -> src.request(MAX_BYTES + 1); if (src.buffer.size > MAX_BYTES) null else src.buffer.readUtf8() }
                return text
            }
            if (r.code == 404 || r.code == 403) return null
            throw IOException("HTTP ${r.code}")
        }
    }

    private fun file(system: String, game: String) = File(File(dir, safe(system)), safe(game) + ".cht")

    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9 ._()\\-]"), "_").take(120).ifEmpty { "_" }

    companion object {
        const val MAX_BYTES = 4L * 1024 * 1024
    }
}
