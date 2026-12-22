package com.retroplay.feature.family

import androidx.compose.runtime.staticCompositionLocalOf
import com.retroplay.domain.profile.PinAttempts
import com.retroplay.domain.profile.PinCheck
import com.retroplay.domain.profile.PinHash
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.profile.RecoveryCode
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.settings.SettingsRepository
import com.retroplay.domain.settings.SettingsSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Porteiro do modo família: confere o PIN do responsável e o PIN dos perfis, conta os erros
 * (espera depois de 5 seguidos, mesmo fechando o app) e grava o PIN sempre protegido.
 *
 * As conferências são síncronas (o teclado do PIN responde na hora): usam a última leitura das
 * configurações, mantida aqui. Uma mudança feita aqui vale na hora; enquanto ela não chega ao
 * disco, leituras antigas que ainda estejam a caminho são ignoradas.
 */
@Singleton
class FamilyGate(
    private val settings: SettingsRepository,
    private val clock: () -> Long,
) {
    @Inject constructor(settings: SettingsRepository) : this(settings, System::currentTimeMillis)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private data class State(val pinHash: String = "", val recoveryHash: String = "", val attempts: PinAttempts = PinAttempts())

    private val lock = Any()
    @Volatile private var state = State()
    /** Gravações reservadas e ainda não terminadas (feitas em ordem, uma de cada vez). */
    private var pending = 0
    /** Muda a cada mudança local: uma leitura começada antes dela é descartada. */
    private var generation = 0L
    private val writes = Mutex()

    init {
        scope.launch {
            settings.snapshots.collect {
                // A leitura entregue pode já estar velha: vale sempre a mais recente.
                val gen = synchronized(lock) { generation }
                sync(settings.current(), gen)
            }
        }
    }

    private fun sync(snap: SettingsSnapshot, gen: Long) = synchronized(lock) {
        if (pending > 0 || gen != generation) return@synchronized
        state = State(
            snap.value(AppSettings.PARENTAL_PIN),
            snap.value(AppSettings.PARENTAL_RECOVERY),
            PinAttempts.decode(snap.value(AppSettings.PARENTAL_ATTEMPTS)),
        )
    }

    /** O responsável já criou um PIN. */
    val hasPin: Boolean get() = state.pinHash.isNotEmpty()

    /** Há código de recuperação (PINs criados antes da 1.2.65 não têm). */
    val hasRecovery: Boolean get() = state.recoveryHash.isNotEmpty()

    /** Até quando nenhum PIN é aceito (0 = liberado). */
    fun lockedUntil(): Long = state.attempts.lockedUntil().takeIf { it > clock() } ?: 0

    /** Confere um PIN. Com [profile], vale o PIN dele ou o do responsável (que abre tudo). */
    fun check(pin: String, profile: Profile? = null): PinCheck {
        val now = clock()
        val current = state
        if (current.attempts.isLocked(now)) return PinCheck.Locked(current.attempts.lockedUntil())
        val responsible = PinHash.verify(current.pinHash, pin)
        val own = profile?.pinHash?.let { PinHash.verify(it, pin) } == true
        if (!responsible && !own) return failed(now)
        if (current.attempts.fails > 0) persistAttempts(reserve { it.copy(attempts = PinAttempts()) })
        // PIN gravado puro por uma versão anterior: regrava protegido no primeiro acerto.
        if (responsible && PinHash.isLegacy(current.pinHash)) {
            val hashed = PinHash.create(pin)
            reserve { it.copy(pinHash = hashed) }
            write { settings.set(AppSettings.PARENTAL_PIN, ScopeRef.Global, hashed) }
        }
        return PinCheck.Ok
    }

    /** Confere o código de recuperação (também conta como tentativa). */
    fun checkRecovery(code: String): PinCheck {
        val now = clock()
        val current = state
        if (current.attempts.isLocked(now)) return PinCheck.Locked(current.attempts.lockedUntil())
        if (!PinHash.verify(current.recoveryHash, RecoveryCode.normalize(code))) return failed(now)
        persistAttempts(reserve { it.copy(attempts = PinAttempts()) })
        return PinCheck.Ok
    }

    private fun failed(now: Long): PinCheck {
        val next = reserve { it.copy(attempts = it.attempts.failed(now)) }
        persistAttempts(next)
        return if (next.attempts.isLocked(now)) PinCheck.Locked(next.attempts.lockedUntil()) else PinCheck.Wrong
    }

    /** Cria ou troca o PIN do responsável. Devolve o novo código de recuperação (mostrar uma vez). */
    suspend fun setPin(pin: String): String {
        val code = RecoveryCode.generate()
        val hashed = PinHash.create(pin)
        val recovery = PinHash.create(code)
        reserve { State(hashed, recovery, PinAttempts()) }
        writeNow {
            settings.set(AppSettings.PARENTAL_PIN, ScopeRef.Global, hashed)
            settings.set(AppSettings.PARENTAL_RECOVERY, ScopeRef.Global, recovery)
            settings.set(AppSettings.PARENTAL_ATTEMPTS, ScopeRef.Global, null)
        }
        return code
    }

    /** Novo código de recuperação para o PIN atual (o antigo deixa de valer). */
    suspend fun newRecoveryCode(): String {
        val code = RecoveryCode.generate()
        val recovery = PinHash.create(code)
        reserve { it.copy(recoveryHash = recovery) }
        writeNow { settings.set(AppSettings.PARENTAL_RECOVERY, ScopeRef.Global, recovery) }
        return code
    }

    /** Tira o PIN do responsável e, com ele, as proteções que dependem dele. */
    suspend fun removePin() {
        reserve { State() }
        writeNow {
            listOf(AppSettings.PARENTAL_PIN, AppSettings.PARENTAL_RECOVERY, AppSettings.PARENTAL_ATTEMPTS).forEach {
                settings.set(it, ScopeRef.Global, null)
            }
            settings.set(AppSettings.PARENTAL_SETTINGS, ScopeRef.Global, null)
            settings.set(AppSettings.PARENTAL_DELETE, ScopeRef.Global, null)
        }
    }

    /**
     * Muda o estado local na hora e reserva uma gravação (a [write]/[writeNow] seguinte a
     * consome). Na mesma trava da leitura: uma leitura antiga não desfaz a mudança.
     */
    private fun reserve(block: (State) -> State): State = synchronized(lock) {
        pending++
        generation++
        state = block(state)
        state
    }

    @Suppress("UNUSED_PARAMETER")
    private fun persistAttempts(next: State) {
        // Grava o estado mais recente (não o do momento do pedido): a ordem das gravações não importa.
        write {
            val value = synchronized(lock) { state }.attempts.encode().ifEmpty { null }
            settings.set(AppSettings.PARENTAL_ATTEMPTS, ScopeRef.Global, value)
        }
    }

    private fun write(block: suspend () -> Unit) {
        scope.launch { writeNow(block) }
    }

    private suspend fun writeNow(block: suspend () -> Unit) {
        try { writes.withLock { block() } } finally { synchronized(lock) { pending-- } }
    }
}

/** Porteiro da família para as telas (fornecido pela MainActivity). */
val LocalFamilyGate = staticCompositionLocalOf<FamilyGate?> { null }
