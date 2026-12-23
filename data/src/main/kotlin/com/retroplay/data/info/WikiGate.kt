package com.retroplay.data.info

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Marca uma busca de segundo plano: vai devagar e cede a vez à ficha que a pessoa abriu. */
object QuietLookup : AbstractCoroutineContextElement(QuietLookup.Key) {
    object Key : CoroutineContext.Key<QuietLookup>
}

/**
 * Porta única para a Wikipédia e o Wikidata, que limitam as consultas por minuto: 10 para quem não
 * diz quem é, 200 para quem se identifica com um contato (aqui, o site do app). Quando elas pedem
 * para esperar (429/503 com Retry-After), todas as buscas esperam. As de segundo plano são uma por
 * vez, com folga, e só andam quando não há busca de tela.
 */
class WikiGate(
    private val client: OkHttpClient,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val onScreen = AtomicInteger()
    private val quiet = Mutex()
    @Volatile private var blockedUntil = 0L

    /** Corpo da resposta; null = não existe (404). Lança [IOException] sem internet ou sem vaga. */
    suspend fun get(url: HttpUrl): String? {
        if (currentCoroutineContext()[QuietLookup.Key] != null) return quiet.withLock {
            pause(QUIET_GAP_MS)
            while (onScreen.get() > 0) pause(QUIET_GAP_MS)
            fetch(url)
        }
        onScreen.incrementAndGet()
        try {
            return fetch(url)
        } finally {
            onScreen.decrementAndGet()
        }
    }

    private suspend fun fetch(url: HttpUrl): String? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        repeat(TRIES) {
            val wait = blockedUntil - clock()
            if (wait > 0) pause(wait)
            client.newCall(request).execute().use { r ->
                when {
                    r.code == 404 -> return null
                    r.isSuccessful -> return r.body.string()
                    r.code != 429 && r.code != 503 -> throw IOException("HTTP ${r.code}")
                }
                val seconds = r.header("Retry-After")?.trim()?.toLongOrNull() ?: DEFAULT_WAIT_S
                blockedUntil = clock() + seconds.coerceIn(1, MAX_WAIT_S) * 1000
            }
        }
        throw IOException("sem vaga")
    }

    companion object {
        /** Só o app e o site dele: nada da pessoa nem do aparelho. */
        const val USER_AGENT = "OnzetecGames/1.0 (https://onzetecgames.pages.dev/)"
        private const val TRIES = 4
        private const val DEFAULT_WAIT_S = 5L
        private const val MAX_WAIT_S = 120L
        private const val QUIET_GAP_MS = 1_000L
    }
}
