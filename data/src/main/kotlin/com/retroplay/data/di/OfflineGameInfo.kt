package com.retroplay.data.di

import android.content.Context
import com.retroplay.domain.library.Game
import com.retroplay.domain.library.GameInfoSource
import com.retroplay.domain.library.GameSummary
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class OfflineGameInfo(
    private val context: Context,
    private val online: GameInfoSource,
    private val wikidata: com.retroplay.data.info.WikidataGameFacts? = null,
) : GameInfoSource {
    private val catalogs = mutableMapOf<String, JSONObject>()
    override suspend fun summary(game: Game, systemName: String): GameSummary? =
        lookup(listOfNotNull(game.datName, game.basedOn, game.title, game.fileName.substringBeforeLast('.')).distinct(), game.basedOn ?: game.title, systemName)

    override suspend fun summary(title: String, systemName: String): GameSummary? = lookup(listOf(title), title, systemName)

    override suspend fun facts(title: String, system: com.retroplay.domain.system.SystemId): com.retroplay.domain.library.GameFacts? =
        wikidata?.facts(title, system)

    private suspend fun lookup(names: List<String>, title: String, systemName: String): GameSummary? {
        if (systemName in setOf("Atari 2600", "PlayStation")) {
            val text = withContext(Dispatchers.IO) {
                val data = synchronized(catalogs) {
                    catalogs.getOrPut(systemName) {
                        context.assets.open("fichas/$systemName.json").bufferedReader().use { JSONObject(it.readText()) }
                    }
                }
                names.firstNotNullOfOrNull { name ->
                val clean = name.substringBefore('(').substringBefore('[').trim().lowercase(Locale.ROOT)
                    .replace(Regex("^(the|a|an) (.*)"), "$2 $1")
                val key = Normalizer.normalize(clean, Normalizer.Form.NFKD).replace(Regex("[^a-z0-9]"), "")
                data.optString(key).takeIf { it.isNotBlank() }
                }
            }
            if (text != null) {
                // "Corrida · Eutechnyx · 2000" não é um resumo: a tela já mostra esses dados numa frase.
                if (systemName == "PlayStation" && " · " in text) return online.summary(title, systemName)
                return GameSummary(text, "Ficha do jogo", null)
            }
        }
        return online.summary(title, systemName)
    }
}
