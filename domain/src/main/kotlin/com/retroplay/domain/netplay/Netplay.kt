package com.retroplay.domain.netplay

import com.retroplay.domain.system.SystemId
import com.retroplay.domain.system.SystemRegistry
import kotlin.math.ceil

/**
 * "Jogar com amigos" (netplay no mesmo Wi-Fi).
 *
 * Cada celular roda o mesmo jogo; a cada quadro só os botões viajam pela rede. O anfitrião é o
 * centro: recebe os botões de cada convidado, junta com os seus e devolve a todos o quadro
 * "confirmado" (as entradas das 4 portas). Ninguém roda um quadro sem ele, então os jogos ficam
 * idênticos. O atraso de entrada (alguns quadros) dá tempo para os botões chegarem.
 */
object Netplay {
    /** Portas do controle (jogadores 1 a 4). */
    const val PORTS = 4

    /** Inteiros por porta: botões (bits RETRO_DEVICE_ID_JOYPAD_*), analógico esquerdo, direito. */
    const val INTS = 3
    const val FRAME_INTS = PORTS * INTS
    const val MAX_PLAYERS = 4

    /** Versão do protocolo: celulares com versões diferentes não entram na mesma sala. */
    const val PROTOCOL = 1

    const val LOBBY_PORT = 45710
    const val GAME_PORT = 45711
    const val DISCOVERY_PORT = 45712

    /** De quantos em quantos quadros os celulares comparam a memória do jogo (~2 s). */
    const val CHECK_INTERVAL = 120

    /** Quadros por pacote (o resto vai no próximo; cabe num pacote UDP comum). */
    const val MAX_FRAMES_PER_PACKET = 24

    /** Quadros confirmados guardados (para ressincronizar para trás). */
    const val HISTORY = 1200

    const val MIN_DELAY = 3
    const val MAX_DELAY = 8

    /**
     * Atraso de entrada para o tempo de ida e volta medido: o botão de um convidado vai ao
     * anfitrião e volta confirmado antes de o quadro rodar. Mínimo de 3 quadros (o Wi-Fi oscila).
     */
    fun inputDelayFor(rttMs: Int): Int =
        (ceil((rttMs.coerceAtLeast(0) + 8) / 16.67).toInt() + 1).coerceIn(MIN_DELAY, MAX_DELAY)

    /** Consoles com netplay: os que rodam igual em todos os aparelhos e salvam o estado rápido (o PSP e o PS2 não). */
    fun supports(system: SystemId): Boolean = system != SystemRegistry.Ids.PSP && system != SystemRegistry.Ids.PLAYSTATION_2

    /** Código da sala (4 dígitos) mostrado na tela para os amigos acharem a sala certa. */
    fun roomCode(random: kotlin.random.Random = kotlin.random.Random.Default): String =
        random.nextInt(0, 10_000).toString().padStart(4, '0')
}
