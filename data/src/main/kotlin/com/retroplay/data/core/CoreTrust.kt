package com.retroplay.data.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Lista de núcleos aprovados publicada no nosso site (`nucleos.json`): a impressão digital
 * (SHA-256) de cada versão testada, e as que têm defeito conhecido ("bloqueados").
 * Gerada por `tools/cores/gerar_nucleos.py`.
 */
data class ApprovedCores(
    /** núcleo → ABI → SHA-256 aprovados. */
    val approved: Map<String, Map<String, Set<String>>>,
    val blocked: Set<String>,
    /** núcleo → ABI → versão fixa hospedada no nosso site (a mais nova que tem "url"). */
    val pinned: Map<String, Map<String, Pin>> = emptyMap(),
) {
    /** Versão fixa de um núcleo: o zip guardado no site e a impressão digital do .so dentro dele. */
    data class Pin(val url: String, val sha256: String)

    fun pinned(coreId: String, abi: String): Pin? = pinned[coreId]?.get(abi)

    enum class Verdict { VERIFIED, UNVERIFIED, REJECTED }

    /**
     * - Bloqueado: nunca instala.
     * - Na lista: verificado.
     * - Fora da lista: numa atualização, recusa se a lista conhece este núcleo (o que já funciona
     *   continua); na primeira instalação, instala como "não verificado" (o jogador não fica sem jogar).
     */
    fun verdict(coreId: String, abi: String, sha256: String, updating: Boolean): Verdict {
        val sha = sha256.lowercase()
        if (sha in blocked) return Verdict.REJECTED
        val known = approved[coreId]?.get(abi)
        return when {
            known != null && sha in known -> Verdict.VERIFIED
            updating && !known.isNullOrEmpty() -> Verdict.REJECTED
            else -> Verdict.UNVERIFIED
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** @param base endereço do nucleos.json, para resolver os "url" relativos (ex.: "nucleos/armsx2-….zip"). */
        fun parse(text: String, base: String? = null): ApprovedCores? = runCatching {
            val file = json.decodeFromString(File.serializer(), text)
            if (file.format != 1) return null
            val blocked = file.blocked.map { it.lowercase() }.toSet()
            ApprovedCores(
                file.cores.mapValues { (_, abis) -> abis.mapValues { (_, list) -> list.map { it.sha256.lowercase() }.toSet() } },
                blocked,
                file.cores.mapValues { (_, abis) ->
                    abis.mapNotNull { (abi, list) ->
                        val e = list.firstOrNull { !it.url.isNullOrBlank() && it.sha256.lowercase() !in blocked } ?: return@mapNotNull null
                        val url = resolve(base, e.url!!) ?: return@mapNotNull null
                        abi to Pin(url, e.sha256.lowercase())
                    }.toMap()
                }.filterValues { it.isNotEmpty() },
            )
        }.getOrNull()

        /** Só HTTPS; relativo = ao lado do nucleos.json. */
        private fun resolve(base: String?, url: String): String? = when {
            url.startsWith("https://") -> url
            url.contains("://") -> null
            base == null -> null
            else -> base.substringBeforeLast('/') + "/" + url.trimStart('/')
        }

        /** Sem lista (site fora do ar ou ainda não publicada): nada é verificado nem recusado. */
        val NONE = ApprovedCores(emptyMap(), emptySet())
    }

    @Serializable
    private data class File(
        @SerialName("formato") val format: Int = 0,
        @SerialName("nucleos") val cores: Map<String, Map<String, List<Entry>>> = emptyMap(),
        @SerialName("bloqueados") val blocked: List<String> = emptyList(),
    )

    @Serializable
    private data class Entry(val sha256: String, val url: String? = null)
}

/** Busca a lista no site (com cache de 1 hora). [url] null = não verifica (testes). */
class CoreTrust(
    client: OkHttpClient,
    private val url: String?,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val client = client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private var cached: ApprovedCores? = null
    private var cachedAt = 0L

    @Synchronized
    fun load(): ApprovedCores {
        val now = clock()
        cached?.let { if (now - cachedAt < CACHE_MS) return it }
        val list = url?.let { u ->
            runCatching {
                client.newCall(Request.Builder().url(u).build()).execute().use { resp ->
                    if (resp.isSuccessful) ApprovedCores.parse(resp.body.string(), u) else null
                }
            }.getOrNull()
        }
        // Falhou: não guarda em cache (tenta de novo na próxima instalação).
        if (list != null) { cached = list; cachedAt = now }
        return list ?: ApprovedCores.NONE
    }

    private companion object {
        const val CACHE_MS = 60 * 60_000L
    }
}
