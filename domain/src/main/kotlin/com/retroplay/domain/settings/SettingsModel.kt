package com.retroplay.domain.settings

import com.retroplay.domain.system.SystemId
import kotlinx.coroutines.flow.Flow

/**
 * Nível de uma configuração: o jogo sobrescreve o console, que sobrescreve o global.
 * PROFILE guarda as preferências pessoais ([PersonalSettings]) de cada perfil: para elas, o
 * "global" lido e gravado é o do perfil ativo.
 */
enum class Scope { GLOBAL, SYSTEM, GAME, PROFILE }

/** Onde um valor está gravado. */
data class ScopeRef(val scope: Scope, val id: String? = null) {
    /** Prefixo da chave no armazenamento. */
    val prefix: String get() = when (scope) {
        Scope.GLOBAL -> "g|"
        Scope.SYSTEM -> "s|$id|"
        Scope.GAME -> "j|$id|"
        Scope.PROFILE -> "p|$id|"
    }

    companion object {
        val Global = ScopeRef(Scope.GLOBAL)
        fun system(id: SystemId) = ScopeRef(Scope.SYSTEM, id.value)
        fun game(key: String) = ScopeRef(Scope.GAME, key)
        fun profile(id: Long) = ScopeRef(Scope.PROFILE, id.toString())
    }
}

/**
 * Preferências pessoais: cada perfil tem as suas (controles, layout de toque, animações, sons,
 * música, tamanho dos cartões, tema). Ficam em "p|<perfil>|chave"; o nível global delas passa a
 * ser o do perfil ativo, e o console e o jogo continuam valendo por cima (jogo > console > perfil > padrão).
 */
object PersonalSettings {
    private val SHARED_CONTROLS = setOf("controls.ports", "controls.phone_pad", "controls.remote")
    private val UI = setOf(
        "ui.animations", "ui.hero_animated", "ui.sounds", "ui.sounds_volume", "ui.music",
        "ui.music_volume", "ui.haptics", "ui.card_size", "ui.theme",
    )

    fun isPersonal(key: String): Boolean =
        (key.startsWith("controls.") && key !in SHARED_CONTROLS) || key in UI

    /** Chave gravada para [key] no nível [scope], com o perfil ativo [activeProfile]. */
    fun storedKey(scope: ScopeRef, key: String, activeProfile: String?): String =
        if (scope.scope == Scope.GLOBAL && activeProfile != null && isPersonal(key)) "p|$activeProfile|$key" else scope.prefix + key

    /** Perfil ativo gravado nas configurações (as mesmas usadas pelo processo do jogo). */
    fun activeProfile(raw: Map<String, String>): String = raw["g|profile.active"]?.takeIf { it.isNotBlank() } ?: "1"
}

/** Identificador estável de um jogo para configurações e saves: "snes/Super Mario World (USA)". */
object GameKey {
    private val FORBIDDEN = Regex("[\\\\/:*?\"<>|]")

    fun of(system: SystemId, fileName: String): String =
        system.value + "/" + fileName.substringAfterLast('/').substringBeforeLast('.').replace(FORBIDDEN, "_")
}

/** Definição de uma configuração (tipo, padrão e se aceita console/jogo). */
sealed class SettingDef<T : Any>(val key: String, val default: T, val scoped: Boolean) {
    abstract fun encode(value: T): String
    abstract fun decode(raw: String): T?

    class Bool(key: String, default: Boolean, scoped: Boolean = false) : SettingDef<Boolean>(key, default, scoped) {
        override fun encode(value: Boolean) = value.toString()
        override fun decode(raw: String) = raw.toBooleanStrictOrNull()
    }

    /** Escolha entre valores fixos (gravados como texto estável). */
    class Choice(key: String, default: String, val options: List<String>, scoped: Boolean = false) : SettingDef<String>(key, default, scoped) {
        init { require(default in options) { "padrão fora das opções: $key" } }
        override fun encode(value: String) = value
        override fun decode(raw: String) = raw.takeIf { it in options }
    }

    class Text(key: String, default: String = "", scoped: Boolean = false) : SettingDef<String>(key, default, scoped) {
        override fun encode(value: String) = value
        override fun decode(raw: String) = raw
    }
}

/** Valor resolvido e o nível de onde veio (para o indicador de "personalizado"). */
data class Resolved<T>(val value: T, val source: Scope?) {
    /** null = valor padrão (nunca foi alterado). */
    val isDefault: Boolean get() = source == null
}

/** Foto de todas as configurações gravadas, com a resolução hierárquica. */
data class SettingsSnapshot(val raw: Map<String, String> = emptyMap()) {

    fun <T : Any> resolve(def: SettingDef<T>, system: SystemId? = null, gameKey: String? = null): Resolved<T> {
        stored(def, system, gameKey)?.let { return it }
        // Os dois padrões originais só se aplicam juntos quando ainda não há preferência.
        // Se um dos seletores foi ajustado, não anule a escolha pelo padrão do outro.
        if (system != null && (def === AppSettings.GRAPHICS || def.key.endsWith("_quality"))) {
            val mode = ConsoleSettings.quality(system)
            if (mode != null) {
                val followGraphics = def === mode &&
                    stored(AppSettings.GRAPHICS, system, gameKey)?.value?.let { it != "original" } == true
                val followMode = def === AppSettings.GRAPHICS && stored(mode, system, gameKey)?.value == "auto"
                if (followGraphics || followMode) def.decode("auto")?.let { return Resolved(it, null) }
            }
        }
        return Resolved(def.default, null)
    }

    private fun <T : Any> stored(def: SettingDef<T>, system: SystemId?, gameKey: String?): Resolved<T>? {
        if (def.scoped) {
            gameKey?.let { get(def, ScopeRef.game(it)) }?.let { return Resolved(it, Scope.GAME) }
            system?.let { get(def, ScopeRef.system(it)) }?.let { return Resolved(it, Scope.SYSTEM) }
        }
        get(def, ScopeRef.Global)?.let { return Resolved(it, Scope.GLOBAL) }
        return null
    }

    fun <T : Any> value(def: SettingDef<T>, system: SystemId? = null, gameKey: String? = null): T = resolve(def, system, gameKey).value

    /** Perfil ativo (para as preferências pessoais). */
    val activeProfile: String get() = PersonalSettings.activeProfile(raw)

    /**
     * Valor gravado exatamente neste nível (sem herança). No global, uma preferência pessoal é a
     * do perfil ativo (e, sem ela, a global antiga, de antes dos perfis terem as suas).
     */
    fun <T : Any> get(def: SettingDef<T>, scope: ScopeRef): T? = rawValue(scope, def.key)?.let(def::decode)

    private fun rawValue(scope: ScopeRef, key: String): String? {
        if (scope == ScopeRef.Global && PersonalSettings.isPersonal(key)) raw["p|$activeProfile|$key"]?.let { return it }
        return raw[scope.prefix + key]
    }

    /** Chaves (sem prefixo) gravadas num nível, ex.: opções de núcleo personalizadas. */
    fun keysIn(scope: ScopeRef, keyPrefix: String = ""): Map<String, String> {
        val own = raw.filterKeys { it.startsWith(scope.prefix + keyPrefix) }.mapKeys { it.key.removePrefix(scope.prefix) }
        if (scope != ScopeRef.Global) return own
        val mine = "p|$activeProfile|"
        val personal = raw.filterKeys { it.startsWith(mine + keyPrefix) }.mapKeys { it.key.removePrefix(mine) }.filterKeys(PersonalSettings::isPersonal)
        return own + personal
    }
}

interface SettingsRepository {
    val snapshots: Flow<SettingsSnapshot>
    suspend fun current(): SettingsSnapshot

    /** Grava (ou, com null, remove a personalização deste nível). */
    suspend fun <T : Any> set(def: SettingDef<T>, scope: ScopeRef, value: T?)

    /** Chave livre (ex.: opções de núcleo "coreopt.snes9x2010.snes9x_2010_aspect"). */
    suspend fun setRaw(key: String, scope: ScopeRef, value: String?)

    /** Remove todas as chaves de um nível que começam com [keyPrefix]. */
    suspend fun clear(scope: ScopeRef, keyPrefix: String = "")

    /**
     * Importa chaves já com prefixo de nível ("g|...", "s|snes|...", "j|snes/jogo|..."), como no
     * backup. Com [replace], o que não está em [raw] é apagado.
     */
    suspend fun importRaw(raw: Map<String, String>, replace: Boolean = true) {
        if (replace) current().raw.keys.filter { it !in raw }.forEach { k -> SettingsKeys.parse(k)?.let { (scope, key) -> setRaw(key, scope, null) } }
        raw.forEach { (k, v) -> SettingsKeys.parse(k)?.let { (scope, key) -> setRaw(key, scope, v) } }
    }
}

/** Decodifica a chave gravada ("g|chave", "s|console|chave", "j|jogo|chave"). */
object SettingsKeys {
    fun parse(stored: String): Pair<ScopeRef, String>? {
        val parts = stored.split('|')
        return when {
            parts.size == 2 && parts[0] == "g" && parts[1].isNotEmpty() -> ScopeRef.Global to parts[1]
            parts.size == 3 && parts[0] == "s" && parts[1].isNotEmpty() -> ScopeRef(Scope.SYSTEM, parts[1]) to parts[2]
            parts.size == 3 && parts[0] == "j" && parts[1].isNotEmpty() -> ScopeRef(Scope.GAME, parts[1]) to parts[2]
            parts.size == 3 && parts[0] == "p" && parts[1].isNotEmpty() -> ScopeRef(Scope.PROFILE, parts[1]) to parts[2]
            else -> null
        }
    }
}
