package com.retroplay.domain.settings

import com.retroplay.domain.settings.SettingDef.Bool
import com.retroplay.domain.settings.SettingDef.Choice
import com.retroplay.domain.settings.SettingDef.Text

/**
 * Todas as configurações do app. scoped = true aceita valor por console e por jogo.
 * Os textos (nome e descrição) ficam na UI, em strings.xml.
 */
object AppSettings {
    // ---- Vídeo
    /** Filtro de imagem avançado; "auto" = o dos Gráficos. */
    val SHADER = Choice("video.shader", "auto", listOf("auto", "none", "crt", "tv", "lcd", "sharp", "smooth"), scoped = true)
    /** TV de tubo: animação de ligar ao abrir o jogo ("retro" = só com imagem de TV de tubo). */
    val TV_POWER_ON = Choice("video.tv_power_on", "retro", listOf("retro", "always", "off"))
    /** "TV da sala": o Retrô ganha tela curvada e brilho de tubo. */
    val TV_ROOM = Bool("video.tv_room", false, scoped = true)
    /** Gráficos: "auto" (pela força do aparelho), Original, Nítido, HD ou Retrô. */
    val GRAPHICS = Choice("video.graphics", "original", listOf("auto", "original", "sharp", "hd", "retro"), scoped = true)
    /**
     * Proporção da imagem: a do console, pixels quadrados, 4:3, 16:9 (esticada), tela cheia e
     * "wide" (vale como 16:9).
     */
    val ASPECT = Choice("video.aspect", "original", listOf("original", "pixel", "4_3", "16_9", "fill", "wide"), scoped = true)
    val SHOW_FPS = Bool("video.fps", false)
    val LOW_POWER = Bool("video.low_power", false)
    /** Highlights: grava continuamente os últimos 15 s do jogo (vídeo) para salvar pelo menu. */
    val HIGHLIGHTS = Bool("video.highlights", true)

    // ---- Áudio
    val AUDIO_ENABLED = Bool("audio.enabled", true, scoped = true)
    val AUDIO_LATENCY = Choice("audio.latency", "low", listOf("low", "normal"))
    val MUTE_IN_MENU = Bool("audio.mute_menu", true)

    // ---- Controles
    /** Mapeamento "tecla Android=BOTÃO_RETROPAD,..." (vazio = padrão posicional). */
    val MAPPING = Text("controls.mapping", "", scoped = true)
    /** Botões do RetroPad com turbo, separados por vírgula. */
    val TURBO = Text("controls.turbo", "", scoped = true)
    val REMOTE_AS_GAMEPAD = Bool("controls.remote", true)
    /** TV: aceitar celulares (app Onzetec no mesmo Wi-Fi) como controle. */
    val PHONE_PAD = Bool("controls.phone_pad", true)
    val ANALOG_TO_DPAD = Bool("controls.analog_dpad", true)
    val DEADZONE = Choice("controls.deadzone", "50", listOf("10", "20", "30", "40", "50", "60", "70"))
    val NINTENDO_LAYOUT = Bool("controls.nintendo_layout", false)
    val HOTKEYS = Bool("controls.hotkeys", true)
    val HOTKEY_MODIFIER = Choice("controls.hotkey_modifier", "select", listOf("select", "l3"))
    /** Botões do controle que abrem o menu do jogo juntos (em qualquer ordem). */
    val MENU_COMBO = Choice("controls.menu_combo", "start_select", listOf("start_select", "l3_r3", "l1_r1_start", "off"))
    /** Controle na tela (celular): automático (some com controle físico), sempre ou nunca. */
    val TOUCH_PAD = Choice("controls.touch_pad", "auto", listOf("auto", "always", "never"), scoped = true)
    val TOUCH_PAD_OPACITY = Choice("controls.touch_opacity", "60", listOf("30", "45", "60", "80", "100"), scoped = true)
    val TOUCH_HAPTICS = Bool("controls.touch_haptics", true, scoped = true)
    /** Controle na tela: "classic" (parecido com o original do console), "onzetec" (visual do app) ou "minimal" (translúcido). */
    val TOUCH_STYLE = Choice("controls.touch_style", "classic", listOf("classic", "onzetec", "minimal"), scoped = true)
    /** Tipo de direcional na tela (global, por console ou por jogo); "auto" = o do console. */
    val TOUCH_DPAD = Choice(
        "controls.touch_dpad", "auto",
        listOf("auto", "cross", "cross4", "arcade", "analog", "floating", "arrows", "numpad", "disc", "swipe", "tilt"),
        scoped = true,
    )
    /** Tamanho dos botões na tela (%). */
    val TOUCH_SIZE = Choice("controls.touch_size", "100", listOf("80", "90", "100", "115", "130"), scoped = true)
    /** Posições personalizadas dos botões (por console ou jogo): "A:12.0,-30.0;dpad:0.0,10.0". */
    val TOUCH_LAYOUT = Text("controls.touch_layout", "", scoped = true)
    /**
     * Mira arrastando na tela (consoles com dois analógicos, como o N64): arrastar o dedo na
     * área livre da direita move o analógico direito (câmera/mira).
     */
    val TOUCH_AIM = Bool("controls.touch_aim", true, scoped = true)
    /** Sem escolha manual, o modelo é o clássico do console. */
    val TOUCH_PRESET = Choice("controls.touch_preset", "classic", com.retroplay.domain.input.TouchPreset.KEYS - "auto", scoped = true)
    /** Posições personalizadas do modelo Corrida (separadas das do clássico). */
    val TOUCH_LAYOUT_RACING = Text("controls.touch_layout_racing", "", scoped = true)
    /** Corrida: virar deslizando o dedo ("slide") ou inclinando o aparelho ("tilt"). */
    val TOUCH_STEER_MODE = Choice("controls.touch_steer_mode", "slide", listOf("slide", "tilt"), scoped = true)
    /** Corrida: sensibilidade do volante. */
    val TOUCH_STEER = Choice("controls.touch_steer", "medium", com.retroplay.domain.input.SteerSensitivity.KEYS, scoped = true)
    /** Corrida: acelera sozinho (o pedal só freia). */
    val TOUCH_AUTO_GAS = Bool("controls.touch_auto_gas", false, scoped = true)
    /** Corrida: botões do acelerador e do freio ("auto" = o comum do console). */
    val TOUCH_GAS = Choice("controls.touch_gas", "auto", com.retroplay.domain.input.RacingControls.GAS_OPTIONS, scoped = true)
    val TOUCH_BRAKE = Choice("controls.touch_brake", "auto", com.retroplay.domain.input.RacingControls.BRAKE_OPTIONS, scoped = true)
    /** Botões combinados na tela (vários botões num só): "L+R;Y+X". */
    val TOUCH_COMBOS = Text("controls.touch_combos", "", scoped = true)
    /** Tiro: botão de tiro, para onde vai a mira, sensibilidade, inverter o vertical e tiro automático. */
    val TOUCH_FIRE = Choice("controls.touch_fire", "auto", com.retroplay.domain.input.ShooterControls.FIRE_OPTIONS, scoped = true)
    val TOUCH_AIM_TARGET = Choice("controls.touch_aim_target", "auto", com.retroplay.domain.input.AimTarget.KEYS, scoped = true)
    val TOUCH_AIM_SENS = Choice("controls.touch_aim_sens", "medium", com.retroplay.domain.input.AimSensitivity.KEYS, scoped = true)
    val TOUCH_AIM_INVERT = Bool("controls.touch_aim_invert", false, scoped = true)
    /** Ajustes finos da mira (avançado): sensibilidade por eixo (%), aceleração, inverter o horizontal e compensação da zona morta do jogo (%). */
    val TOUCH_AIM_SENS_X = Choice("controls.touch_aim_sens_x", "100", com.retroplay.domain.input.AimTuning.SCALE_KEYS, scoped = true)
    val TOUCH_AIM_SENS_Y = Choice("controls.touch_aim_sens_y", "100", com.retroplay.domain.input.AimTuning.SCALE_KEYS, scoped = true)
    val TOUCH_AIM_ACCEL = Choice("controls.touch_aim_accel", "off", com.retroplay.domain.input.AimAccel.KEYS, scoped = true)
    val TOUCH_AIM_INVERT_X = Bool("controls.touch_aim_invert_x", false, scoped = true)
    val TOUCH_AIM_ANTI_DZ = Choice("controls.touch_aim_anti_dz", "0", com.retroplay.domain.input.AimTuning.ANTI_DZ_KEYS, scoped = true)
    val TOUCH_AUTOFIRE = Bool("controls.touch_autofire", false, scoped = true)
    /** Mira com giroscópio no modelo Tiro: desligada, só atirando ou sempre. */
    val TOUCH_TILT = Choice("controls.touch_tilt", "default", listOf("default", "on", "off"), scoped = true)
    val TOUCH_GYRO_AIM = Choice("controls.touch_gyro_aim", "off", com.retroplay.domain.input.GyroAimMode.KEYS, scoped = true)
    val MOTION_ZONE = Choice("controls.motion_zone", "medium", com.retroplay.domain.input.MotionZone.entries.map { it.key }, scoped = true)
    val TOUCH_GYRO_SENS = Choice("controls.touch_gyro_sens", "medium", com.retroplay.domain.input.GyroSensitivity.KEYS, scoped = true)
    /** Modelo Tiro: o lado direito fora dos botões também mira (touchpad, analógico ou desligado). */
    val TOUCH_AIM_AREA = Choice("controls.touch_aim_area", "touchpad", com.retroplay.domain.input.AimArea.KEYS, scoped = true)
    /** Modelo Tiro: botão "Mirar e atirar" (desligado, tiro sozinho ou com toque extra) e o botão que segura a mira. */
    val TOUCH_AIM_FIRE = Choice("controls.touch_aim_fire", "off", com.retroplay.domain.input.AimFireMode.KEYS, scoped = true)
    /** Modelos Tiro e Corrida: botão na tela que troca entre "a pé" (Tiro) e "no carro" (Corrida). */
    val TOUCH_VEHICLE = Bool("controls.touch_vehicle", false, scoped = true)
    val TOUCH_AIM_FIRE_HOLD = Choice("controls.touch_aim_fire_hold", "r", com.retroplay.domain.input.AimFireControls.HOLD_OPTIONS, scoped = true)
    /** Posições personalizadas do modelo Tiro. */
    val TOUCH_LAYOUT_SHOOTER = Text("controls.touch_layout_shooter", "", scoped = true)
    /** Posições personalizadas do modelo Futebol. */
    val TOUCH_SOCCER_SPRINT = Bool("controls.touch_soccer_sprint", true, scoped = true)
    val TOUCH_LAYOUT_SOCCER = Text("controls.touch_layout_soccer", "", scoped = true)
    /** Botões escondidos da tela, por modelo (clássico, Corrida, Tiro): ids "Select,L". */
    val TOUCH_HIDDEN = Text("controls.touch_hidden", "", scoped = true)
    /** Ficha de cada botão (tamanho, formato, transparência, nome), por modelo: "A:s=1.2,f=square". */
    val TOUCH_LOOKS = Text("controls.touch_looks", "", scoped = true)
    val TOUCH_LOOKS_RACING = Text("controls.touch_looks_racing", "", scoped = true)
    val TOUCH_LOOKS_SHOOTER = Text("controls.touch_looks_shooter", "", scoped = true)
    val TOUCH_LOOKS_SOCCER = Text("controls.touch_looks_soccer", "", scoped = true)
    /** Botões criados no editor (normal, segurar, turbo, sequência, analógico extra), por modelo. */
    val TOUCH_CUSTOM = Text("controls.touch_custom", "", scoped = true)
    val TOUCH_CUSTOM_RACING = Text("controls.touch_custom_racing", "", scoped = true)
    val TOUCH_CUSTOM_SHOOTER = Text("controls.touch_custom_shooter", "", scoped = true)
    val TOUCH_CUSTOM_SOCCER = Text("controls.touch_custom_soccer", "", scoped = true)
    val TOUCH_HIDDEN_RACING = Text("controls.touch_hidden_racing", "", scoped = true)
    val TOUCH_HIDDEN_SHOOTER = Text("controls.touch_hidden_shooter", "", scoped = true)
    val TOUCH_HIDDEN_SOCCER = Text("controls.touch_hidden_soccer", "", scoped = true)
    /** Botões que ficam presos com um toque (toca = segura, toca de novo = solta): "L,R2". */
    val TOUCH_HOLD = Text("controls.touch_hold", "", scoped = true)
    /** A dica do modelo Tiro já apareceu. */
    val TOUCH_HINT_SHOOTER = Bool("controls.hint_shooter", false)
    /** Laboratório do controle (avançado): mostra dedos, valores enviados e o atraso medido. */
    val TOUCH_LAB = Bool("controls.touch_lab", false)
    /** A dica do modelo Corrida já apareceu (mostra uma vez só). */
    val TOUCH_HINT_RACING = Bool("controls.hint_racing", false)
    /**
     * Controle pronto por jogo: o que o jogador escolheu na primeira vez com um jogo de corrida /
     * de tiro ("ask" = ainda não perguntou). Vale para os próximos jogos do mesmo estilo.
     */
    val TOUCH_STYLE_RACING = Choice("controls.style_racing", com.retroplay.domain.input.StyleChoice.ASK, listOf("ask", "racing", "classic"))
    val TOUCH_STYLE_SHOOTER = Choice("controls.style_shooter", com.retroplay.domain.input.StyleChoice.ASK, listOf("ask", "shooter", "classic"))
    val TOUCH_STYLE_SOCCER = Choice("controls.style_soccer", com.retroplay.domain.input.StyleChoice.ASK, listOf("ask", "soccer", "classic"))

    /** Portas dos controles: "descritor=porta;..." */
    val PORTS = Text("controls.ports", "")

    // ---- Emulação
    val FF_SPEED = Choice("emu.ff_speed", "2", listOf("2", "3", "4", "6", "8"), scoped = true)
    val FF_MODE = Choice("emu.ff_mode", "toggle", listOf("toggle", "hold"))
    val REWIND = Bool("emu.rewind", false, scoped = true)
    /** Resposta instantânea (run-ahead): quadros adiantados; só nos consoles de [RunAhead.SYSTEMS]. */
    val RUN_AHEAD = Choice("emu.run_ahead", "off", listOf("off", "1", "2"), scoped = true)
    val REWIND_MB = Choice("emu.rewind_mb", "32", listOf("16", "32", "64", "128"))
    val AUTO_SAVE = Bool("emu.auto_save", true, scoped = true)
    val AUTO_LOAD = Bool("emu.auto_load", false, scoped = true)
    val SLOTS = Choice("emu.slots", "9", listOf("3", "6", "9"))
    /** Núcleo escolhido (vazio = o padrão do console). */
    val CORE = Text("emu.core", "", scoped = true)
    /** "Como rodou?": o relato do jogador para o jogo (selo de compatibilidade). */
    val COMPAT_MINE = Choice("game.compat", "none", listOf("none", "perfect", "playable", "issues"), scoped = true)

    // ---- Biblioteca
    val SCAN_ON_START = Bool("library.scan_on_start", true)
    val HIDE_UNIDENTIFIED = Bool("library.hide_unidentified", false)

    // ---- Núcleos
    val CORE_CHANNEL = Choice("cores.channel", "stable", listOf("stable", "nightly"))
    val CORE_LAST_CHECK = Text("cores.last_check", "0")

    // ---- Interface
    val LANGUAGE = Choice("ui.language", "system", listOf("system", "pt-BR", "en", "es"))
    val THEME = Choice("ui.theme", "dark", listOf("dark", "oled"))
    val ACCENT = Choice("ui.accent", "LARANJA", listOf("LARANJA", "VIOLETA", "CIANO", "AMBAR", "VERDE", "CORAL"))
    val ANIMATIONS = Choice("ui.animations", "COMPLETAS", listOf("COMPLETAS", "REDUZIDAS", "DESLIGADAS"))
    val HERO_ANIMATED = Bool("ui.hero_animated", true)
    /** Sons da interface (navegar, selecionar, voltar...). */
    val NAV_SOUND = Bool("ui.sounds", true)
    val UI_VOLUME = Choice("ui.sounds_volume", "50", listOf("25", "50", "75", "100"))
    /** Vinheta de abertura (toca antes de escolher o perfil: é do aparelho, não de um perfil). */
    val INTRO_SOUND = Bool("ui.intro_sound", true)
    /** TV: cartões "Continuar jogando" na tela inicial do Android TV / Google TV. */
    val TV_CONTINUE = Bool("ui.tv_continue", true)
    /** Música de fundo nos menus. */
    val MUSIC = Bool("ui.music", true)
    val MUSIC_VOLUME = Choice("ui.music_volume", "20", listOf("10", "20", "35", "50", "75"))
    /** Vibração do celular e tremor do controle nas interações. */
    val HAPTICS = Bool("ui.haptics", true)

    // ---- Atualizações (fora da Play Store: version.json do site)
    val SHARE_COUNTS = Bool("usage.share", false)
    val UPDATE_NOTIFY = Bool("update.notify", true)
    /** Última versão já avisada por notificação (avisa uma vez só). */
    val UPDATE_NOTIFIED = Text("update.notified", "")
    /** O app de celular já pediu a permissão de notificação. */
    val NOTIF_ASKED = Bool("update.notif_asked", false)
    val CARD_SIZE = Choice("ui.card_size", "medium", listOf("small", "medium", "large"))
    /** Fileiras da Home ocultas (chaves separadas por vírgula). */
    val HIDDEN_ROWS = Text("ui.hidden_rows", "")
    /** Ordem das fileiras da Home (chaves de grupo separadas por vírgula). */
    val ROW_ORDER = Text("ui.row_order", HomeRowGroups.DEFAULT_ORDER.joinToString(","))

    // ---- Rede
    val TRANSFER_PORT = Choice("net.port", "8080", listOf("8080", "8081", "8888", "9000"))
    val TRANSFER_FIXED_PIN = Text("net.fixed_pin", "")
    val COVERS_DOWNLOAD = Bool("net.covers", true)
    val COVERS_WIFI_ONLY = Bool("net.covers_wifi_only", false)

    // ---- Perfis
    val ACTIVE_PROFILE = Text("profile.active", "1")
    val PROFILE_ASK = Bool("profile.ask", true)

    // ---- Controle parental (modo família)
    /** PIN do responsável, protegido (PinHash). Antes da 1.2.65 era gravado puro. */
    val PARENTAL_PIN = Text("parental.pin", "")
    /** Código de recuperação do PIN, protegido (PinHash). */
    val PARENTAL_RECOVERY = Text("parental.recovery", "")
    /** Erros seguidos de PIN ("erros:instante"), para a espera sobreviver ao fechar o app. */
    val PARENTAL_ATTEMPTS = Text("parental.attempts", "")
    val PARENTAL_SETTINGS = Bool("parental.settings", false)
    val PARENTAL_DELETE = Bool("parental.delete", false)

    /** Prefixo das opções de núcleo: "coreopt.<núcleo>.<chave libretro>". */
    fun coreOptionKey(coreId: String, optionKey: String) = "coreopt.$coreId.$optionKey"
    fun coreOptionPrefix(coreId: String) = "coreopt.$coreId."
}

/** Grupos de fileiras da Home que o usuário pode ocultar/reordenar. */
object HomeRowGroups {
    const val CONTINUE = "continue"
    const val FAVORITES = "favorites"
    const val RECENT = "recent"
    const val SYSTEMS = "systems"
    const val MOST_PLAYED = "most_played"
    const val POPULAR = "popular"
    const val GENRES = "genres"
    const val SHELF = "shelf"
    /** Fileiras com nome editorial ("Porque você jogou…", "Para jogar junto"...). */
    const val EDITORIAL = "editorial"
    val DEFAULT_ORDER = listOf(CONTINUE, FAVORITES, SHELF, POPULAR, MOST_PLAYED, EDITORIAL, RECENT, SYSTEMS, GENRES)
}

/** Opção de núcleo libretro (formato legado "Descrição; padrão|valor2|valor3"). */
data class CoreOption(val key: String, val description: String, val values: List<String>, val current: String) {
    val default: String get() = values.firstOrNull() ?: current

    companion object {
        fun parse(key: String, legacy: String, current: String?): CoreOption {
            val desc = legacy.substringBefore(';').trim()
            val values = legacy.substringAfter(';', "").split('|').map { it.trim() }.filter { it.isNotEmpty() }
            return CoreOption(key, desc.ifEmpty { key }, values, current?.takeIf { it.isNotEmpty() } ?: values.firstOrNull().orEmpty())
        }
    }
}
