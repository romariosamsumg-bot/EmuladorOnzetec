package com.retroplay.mobile

import com.retroplay.R
import com.retroplay.domain.magazine.Article

/** O índice usa os IDs editoriais, sem depender de internet, capas baixadas ou jogos instalados. */
internal data class Foto(
    val image: Int,
    val caption: String,
    val file: String = "",
    val author: String = "Evan-Amos",
    val shareAlike: String = "",
) {
    val art get() = file.isEmpty()
    val url get() = "https://commons.wikimedia.org/wiki/File:$file"
    val license get() = "https://creativecommons.org/licenses/by-sa/$shareAlike/"
}

private val arcade = Foto(R.drawable.mag_a0, "Fim de tarde no fliperama. Crônica ilustrada.")
private val ficha = Foto(R.drawable.mag_a1, "A alavanca, os botões e uma ficha de reserva.")
private val luta = Foto(R.drawable.mag_a2, "Duelo ao pôr do sol. Cena original em pixel art.")
private val voo = Foto(R.drawable.mag_a3, "O espaço entre os aviões também faz parte da fase. Ilustração inspirada em jogos de tiro vertical.")
private val era = Foto(R.drawable.mag_b0, "A geração do PlayStation 2.")
private val disputa = Foto(R.drawable.mag_b1, "Dois controles, duas maneiras de encarar os 16 bits.")
private val pista = Foto(R.drawable.mag_b2, "Uma corrida noturna inspirada nos jogos da geração PS2.")
private val gigante = Foto(R.drawable.mag_b3, "Uma figura minúscula dá escala à paisagem. Estudo de composição.")
private val sala = Foto(R.drawable.mag_arc2, "Uma fileira de máquinas de fliperama, fotografada em 2014.", "Arcade_machines.jpg", "Staffan Vilcans", "2.0")
private val mvs = Foto(R.drawable.mag_cab, "Neo Geo MVS. No alto, seis espaços para anunciar os jogos.", "Neo_Geo_6_port_arcade_cabinet.jpg", "Bryan Kreutz", "3.0")
private val aes = Foto(R.drawable.mag_aes, "Neo Geo AES e o controle de mesa com quatro botões de ação.", "Neo-Geo-AES-Console-Set.png", shareAlike = "3.0")
private val ps2 = Foto(R.drawable.mag_ps2, "PlayStation 2 com o DualShock 2 e um cartão de memória na entrada frontal.", "Sony-PlayStation-2-30001-wController-L.jpg")
private val ps1 = Foto(R.drawable.mag_ps1, "O PlayStation original, com a tampa circular do leitor de CD.", "PSX-Console-wController.png")
private val pad = Foto(R.drawable.mag_pad, "DualShock 2. Repare no botão central entre os dois analógicos.", "PlayStation2-DualShock2.png")
private val psp = Foto(R.drawable.mag_psp, "O primeiro modelo do portátil da Sony, o PSP-1000.", "Sony-PSP-1000-Body.jpg")
private val snes = Foto(R.drawable.mag_snes, "Super Nintendo norte-americano com as alavancas roxas.", "SNES-Console.jpg")
private val mega = Foto(R.drawable.mag_gen, "Genesis, o nome do Mega Drive nos Estados Unidos. Aqui, com o controle de três botões.", "Sega-Genesis-Mod1-Set.jpg")
private val master = Foto(R.drawable.mag_sms, "O primeiro modelo do Master System, com acabamento preto e vermelho.", "Sega-Master-System-Set.png")
private val atari = Foto(R.drawable.mag_atari, "Atari 2600 de quatro chaves com o painel imitando madeira.", "Atari-2600-Wood-4Sw-Set.jpg")
private val nes = Foto(R.drawable.mag_nes, "Nintendo Entertainment System com a entrada frontal para cartuchos.", "NES-Console-Set.jpg")
private val n64 = Foto(R.drawable.mag_n64, "Nintendo 64. O analógico ganhou espaço no braço central do controle.", "N64-Console-Set.png")

internal val imagensRevista = mapOf(
    "ultima-ficha" to listOf(arcade, sala, ficha),
    "seis-em-um" to listOf(mvs, aes),
    "tempo-do-golpe" to listOf(luta, ficha),
    "ceu-1942" to listOf(voo, sala),
    "desafio-ficha" to listOf(ficha, voo, luta),
    "ps2-recordista" to listOf(era, ps2, ps1),
    "ps2-em-numeros" to listOf(ps2, era),
    "dualshock-2-pressao" to listOf(pad, ps2),
    "ps1-dentro-do-ps2" to listOf(ps1, ps2),
    "gta-san-andreas" to listOf(era, pad),
    "ico-colossus" to listOf(gigante, ps2),
    "pcsx2-emulacao" to listOf(ps2, pad),
    "gran-turismo-ps2" to listOf(pista, pad),
    "guerra-16-bits" to listOf(disputa, mega, snes),
    "tectoy-master-system" to listOf(master, mega),
    "sonic-mascote" to listOf(mega, master),
    "et-1983" to listOf(atari, sala),
    "nintendinho-brasil" to listOf(nes, master),
    "playstation-nintendo" to listOf(ps1, snes),
    "salto-3d" to listOf(n64, ps1),
    "segredos-classicos" to listOf(nes, atari),
    "psp-umd" to listOf(psp, ps2),
    "consoles-mais-vendidos" to listOf(ps2, nes, snes),
    "jogos-mais-vendidos" to listOf(snes, n64),
    "fliperama-sf2" to listOf(luta, sala),
)
internal fun Article.fotos() = imagensRevista[id] ?: listOf(ficha)

internal data class Pergunta(val texto: String, val opcoes: List<String>, val correta: Int, val detalhe: String)
internal val perguntas = mapOf(
    "ultima-ficha" to Pergunta("O que entregava a vez de cada jogador na crônica?", listOf("A cor do uniforme", "As fichas na beirada do vidro", "O placar"), 1, "A fileira de fichas guardava o lugar dos próximos desafiantes."),
    "seis-em-um" to Pergunta("Onde ficava a seleção de jogos na máquina da foto?", listOf("Nos cartuchos do MVS", "No controle da sala", "Em um disco de DVD"), 0, "A placa aceitava vários cartuchos. O modelo da foto tinha espaço para seis."),
    "tempo-do-golpe" to Pergunta("Quando começa o segundo golpe em um cancelamento?", listOf("Antes de acabar a animação anterior", "Depois que o personagem volta à guarda"), 0, "A animação é interrompida para dar lugar ao comando seguinte."),
    "ceu-1942" to Pergunta("O que vale guardar para um cerco?", listOf("O disparo comum", "A manobra de evasão"), 1, "Há um número limitado de manobras por avião."),
    "ps2-recordista" to Pergunta("Além dos jogos, o que muita gente via no PS2?", listOf("Filmes em Blu-ray", "Fitas VHS", "Filmes em DVD"), 2, "O aparelho também funcionava como reprodutor de DVD."),
    "guerra-16-bits" to Pergunta("Qual era o nome do Mega Drive nos Estados Unidos?", listOf("Genesis", "Master System", "Saturn"), 0, "O mesmo console ganhou outro nome no mercado norte-americano."),
)
