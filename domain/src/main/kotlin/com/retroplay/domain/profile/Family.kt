package com.retroplay.domain.profile

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Tipo de perfil do modo família. */
enum class ProfileKind {
    /** Acesso completo. */
    ADULT,

    /** Segue as regras do modo família (jogos bloqueados, ações com PIN, limite de tempo). */
    CHILD,

    /** Joga sem deixar rastro: histórico e saves são apagados ao sair. */
    GUEST;

    companion object {
        fun of(key: String?): ProfileKind = entries.firstOrNull { it.name == key } ?: ADULT
    }
}

/**
 * PIN guardado protegido: só um resumo com sal (PBKDF2), nunca os números. Um PIN de 4 dígitos
 * tem poucas combinações; quem protege de verdade é a espera depois de vários erros ([PinAttempts]).
 * Formato: "v1$iterações$sal$resumo" (Base64). Valores antigos (o PIN puro, antes da 1.2.65)
 * continuam valendo até serem regravados.
 */
object PinHash {
    private const val PREFIX = "v1"
    private const val SEP = "$"
    private const val ITERATIONS = 4_000
    private const val BITS = 256

    fun create(pin: String, random: SecureRandom = SecureRandom()): String {
        val salt = ByteArray(16).also(random::nextBytes)
        return encode(salt, ITERATIONS, derive(pin, salt, ITERATIONS))
    }

    fun verify(stored: String?, pin: String): Boolean {
        if (stored.isNullOrEmpty() || pin.isEmpty()) return false
        if (isLegacy(stored)) return constantEquals(stored.toByteArray(), pin.toByteArray())
        val parts = stored.split(SEP)
        if (parts.size != 4 || parts[0] != PREFIX) return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it in 1..1_000_000 } ?: return false
        val salt = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(parts[3]) }.getOrNull() ?: return false
        return constantEquals(derive(pin, salt, iterations), expected)
    }

    /** PIN gravado puro (versões anteriores): precisa ser regravado protegido. */
    fun isLegacy(stored: String?): Boolean = !stored.isNullOrEmpty() && !stored.startsWith(PREFIX + SEP)

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(salt: ByteArray, iterations: Int, hash: ByteArray): String {
        val b64 = Base64.getEncoder()
        return listOf(PREFIX, iterations.toString(), b64.encodeToString(salt), b64.encodeToString(hash)).joinToString(SEP)
    }

    private fun constantEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

/**
 * Código de recuperação do PIN do responsável: mostrado uma vez, ao criar o PIN, para anotar.
 * 8 letras e números sem os que se confundem (0/O, 1/I/L), em dois grupos: "K7M2-Q9XP".
 */
object RecoveryCode {
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 8

    fun generate(random: SecureRandom = SecureRandom()): String {
        val chars = (1..LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        return chars.take(4) + "-" + chars.drop(4)
    }

    /** Aceita minúsculas, espaços e com ou sem o traço; troca O→0 e I/L→1 digitados por engano. */
    fun normalize(input: String): String {
        val clean = input.uppercase().filter { it.isLetterOrDigit() }
            .map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }.joinToString("")
        return if (clean.length == LENGTH) clean.take(4) + "-" + clean.drop(4) else clean
    }
}

/**
 * Erros seguidos de PIN. Os 5 primeiros são livres; depois cada novo erro faz esperar
 * 30 s, 1 min, 2 min... até 5 min. Um acerto zera. Gravado nas configurações ("erros:instante")
 * para que fechar e abrir o app não zere a espera.
 */
data class PinAttempts(val fails: Int = 0, val lastFailAt: Long = 0) {
    /** Até quando o PIN não é aceito (0 = liberado). */
    fun lockedUntil(): Long {
        if (fails < FREE) return 0
        val wait = (FIRST_WAIT_MS shl (fails - FREE).coerceAtMost(4)).coerceAtMost(MAX_WAIT_MS)
        return lastFailAt + wait
    }

    fun isLocked(now: Long) = now < lockedUntil()
    fun failed(now: Long) = PinAttempts(fails + 1, now)
    fun encode() = if (fails == 0) "" else "$fails:$lastFailAt"

    companion object {
        const val FREE = 5
        const val FIRST_WAIT_MS = 30_000L
        const val MAX_WAIT_MS = 5 * 60_000L

        fun decode(raw: String?): PinAttempts {
            val parts = raw.orEmpty().split(':')
            val fails = parts.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(0) ?: return PinAttempts()
            return PinAttempts(fails, parts.getOrNull(1)?.toLongOrNull() ?: 0)
        }
    }
}

/** Resultado de uma tentativa de PIN. */
sealed interface PinCheck {
    data object Ok : PinCheck
    data object Wrong : PinCheck

    /** Muitas tentativas: só aceita de novo depois de [untilMs]. */
    data class Locked(val untilMs: Long) : PinCheck
}
