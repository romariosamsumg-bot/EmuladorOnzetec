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

internal class OfflineGameInfo(private val context: Context, private val online: GameInfoSource) : GameInfoSource {
    private val catalogs = mutableMapOf<String, JSONObject>()
    override suspend fun summary(game: Game, systemName: String): GameSummary? =
        lookup(listOfNotNull(game.datName, game.title, game.fileName.substringBeforeLast('.')).distinct(), game.title, systemName)

    override suspend fun summary(title: String, systemName: String): GameSummary? = lookup(listOf(title), title, systemName)

    private suspend fun lookup(names: List<String>, title: String, systemName: String): GameSummary? {
        if (systemName in setOf("Atari 2600", "PlayStation", "PlayStation 2")) {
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
            if (text != null) return GameSummary(text, "Ficha do jogo", null)
        }
        return online.summary(title, systemName)
    }
}
