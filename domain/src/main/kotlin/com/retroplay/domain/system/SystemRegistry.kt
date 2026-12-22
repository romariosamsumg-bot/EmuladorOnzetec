package com.retroplay.domain.system

import com.retroplay.domain.system.RetroPadButton.A
import com.retroplay.domain.system.RetroPadButton.B
import com.retroplay.domain.system.RetroPadButton.L
import com.retroplay.domain.system.RetroPadButton.R
import com.retroplay.domain.system.RetroPadButton.SELECT
import com.retroplay.domain.system.RetroPadButton.START
import com.retroplay.domain.system.RetroPadButton.X
import com.retroplay.domain.system.RetroPadButton.Y

/** Catálogo de sistemas suportados. Injetado via DI para facilitar testes. */
interface SystemCatalog {
    val all: List<GameSystem>
    fun byId(id: SystemId): GameSystem? = all.firstOrNull { it.id == id }
}

/**
 * Registro dos consoles suportados. Para adicionar um console, crie um [GameSystem]
 * aqui e inclua-o em [all] — nenhuma tela precisa ser alterada.
 */
object SystemRegistry : SystemCatalog {

    object Ids {
        val SNES = SystemId("snes")
        val MEGA_DRIVE = SystemId("megadrive")
        val MASTER_SYSTEM = SystemId("mastersystem")
        /** Fliperama (MAME/FBNeo), inclusive Neo Geo. Antes da versão 1.2 era "neogeo". */
        val ARCADE = SystemId("arcade")
        val PLAYSTATION = SystemId("psx")
        val NES = SystemId("nes")
        val GBA = SystemId("gba")
        val ATARI_2600 = SystemId("atari2600")
        val NINTENDO_64 = SystemId("n64")
        val PSP = SystemId("psp")
        /** Só no app de celular, em aparelhos de 64 bits (ver [SystemRegistry.withExperimental]). */
        val PLAYSTATION_2 = SystemId("ps2")
    }

    private val genesisPlusGx = CoreDescriptor(
        id = "genesis_plus_gx",
        displayName = "Genesis Plus GX",
        description = "Preciso e leve. Recomendado.",
    )
    private val picodrive = CoreDescriptor(
        id = "picodrive",
        displayName = "PicoDrive",
        description = "Muito rápido; menos preciso no áudio.",
    )

    val SNES = GameSystem(
        id = Ids.SNES,
        displayName = "Super Nintendo",
        shortName = "SNES",
        releaseYear = 1990,
        extensions = setOf("sfc", "smc", "fig", "swc", "zip", "7z"),
        cores = listOf(
            CoreDescriptor("snes9x2010", "Snes9x 2010", "Rápido, ideal para TVs. Recomendado."),
            CoreDescriptor("snes9x", "Snes9x", "Mais preciso, porém mais pesado."),
        ),
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("B", B), ConsoleButton("A", A),
                ConsoleButton("Y", Y), ConsoleButton("X", X),
                ConsoleButton("L", L), ConsoleButton("R", R),
                ConsoleButton("Select", SELECT), ConsoleButton("Start", START),
            ),
        ),
        accentColor = 0xFF7E6BD6,
        iconKey = "pad_16bit_rounded",
        coverAspect = 1.38f,
        libretroDatabaseName = "Nintendo - Super Nintendo Entertainment System",
        folderAliases = setOf("snes", "sfc", "supernintendo", "superfamicom", "supernes", "supernintendoentertainmentsystem"),
    )

    val MEGA_DRIVE = GameSystem(
        id = Ids.MEGA_DRIVE,
        displayName = "Mega Drive",
        shortName = "MD",
        releaseYear = 1988,
        extensions = setOf("md", "gen", "smd", "bin", "zip", "7z"),
        cores = listOf(genesisPlusGx, picodrive),
        // Layout de 6 botões do genesis_plus_gx (no modo 3 botões só A, B, C são usados).
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("A", Y), ConsoleButton("B", B), ConsoleButton("C", A),
                ConsoleButton("X", L), ConsoleButton("Y", X), ConsoleButton("Z", R),
                ConsoleButton("Mode", SELECT), ConsoleButton("Start", START),
            ),
        ),
        accentColor = 0xFF2F6FDE,
        iconKey = "pad_16bit_crescent",
        coverAspect = 0.70f,
        libretroDatabaseName = "Sega - Mega Drive - Genesis",
        folderAliases = setOf("megadrive", "genesis", "md", "segagenesis", "segamegadrive", "megadrivegenesis"),
    )

    val MASTER_SYSTEM = GameSystem(
        id = Ids.MASTER_SYSTEM,
        displayName = "Master System",
        shortName = "SMS",
        releaseYear = 1985,
        extensions = setOf("sms", "zip", "7z"),
        cores = listOf(genesisPlusGx, picodrive),
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("1", B), ConsoleButton("2", A),
                // O botão Pause fica no console; por padrão é mapeado no Start.
                ConsoleButton("Pause", START, highlighted = true),
            ),
        ),
        accentColor = 0xFFD9413B,
        iconKey = "pad_8bit",
        coverAspect = 0.70f,
        libretroDatabaseName = "Sega - Master System - Mark III",
        folderAliases = setOf("mastersystem", "sms", "segamastersystem", "markiii", "mark3"),
    )

    val ARCADE = GameSystem(
        id = Ids.ARCADE,
        displayName = "Arcade",
        shortName = "ARC",
        releaseYear = 1978,
        extensions = setOf("zip", "7z"),
        cores = listOf(
            // Romsets do MAME 0.37 (b5 a b11): leve, ideal para TV de 2 GB e celular.
            CoreDescriptor("mame2000", "MAME 2000 (0.37)", "Para romsets do MAME 0.37. Leve, ideal para TVs."),
            CoreDescriptor("fbneo", "FinalBurn Neo", "Para romsets do FBNeo. Ótimo em Neo Geo, CPS1, CPS2 e CPS3."),
            CoreDescriptor("mame2003_plus", "MAME 2003-Plus", "Para romsets do MAME 0.78. Mais jogos, mais pesado."),
        ),
        // Só os jogos de Neo Geo exigem a BIOS (o app confere jogo a jogo).
        bios = listOf(
            BiosRequirement("neogeo.zip", "BIOS do Neo Geo (para os jogos de Neo Geo)", required = false),
        ),
        identification = IdentificationStrategy.ARCADE_ROMSET,
        // Botões 1–6 do fliperama, na ordem que MAME e FBNeo esperam (B, A, Y, X, L, R).
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("A", B), ConsoleButton("B", A),
                ConsoleButton("C", Y), ConsoleButton("D", X),
                ConsoleButton("E", L), ConsoleButton("F", R),
                ConsoleButton("Ficha", SELECT, highlighted = true),
                ConsoleButton("Start", START),
            ),
        ),
        accentColor = 0xFFE2A93B,
        iconKey = "arcade_stick",
        coverAspect = 0.72f,
        libretroDatabaseName = "MAME",
        folderAliases = setOf("arcade", "arcades", "fliperama", "mame", "mame2000", "mame037", "mame037b11", "fbneo", "fba", "finalburn",
            "neogeo", "neo", "mvs", "aes", "cps1", "cps2", "cps3"),
    )

    /** BIOS que o PCSX ReARMed procura na pasta do sistema (qualquer uma serve; a 5501 é a mais compatível). */
    val PLAYSTATION_BIOS = listOf("scph5501.bin", "scph5500.bin", "scph5502.bin", "scph1001.bin", "scph7001.bin", "scph101.bin")

    val PLAYSTATION = GameSystem(
        id = Ids.PLAYSTATION,
        displayName = "PlayStation",
        shortName = "PS1",
        releaseYear = 1994,
        // .bin fica de fora: é a trilha do .cue (e a extensão das ROMs de Mega Drive).
        // .zip/.7z: o app extrai o disco na hora de jogar (o núcleo não lê compactados).
        extensions = setOf("cue", "chd", "pbp", "m3u", "iso", "zip", "7z"),
        cores = listOf(
            // O mais leve: feito para processadores ARM (TVs e celulares), com recompilador dinâmico.
            CoreDescriptor("pcsx_rearmed", "PCSX ReARMed", "Leve e rápido, ideal para TVs e celulares. Recomendado."),
        ),
        // Opcional: sem BIOS o núcleo usa uma imitação embutida; com ela, a compatibilidade é maior.
        bios = PLAYSTATION_BIOS.map { BiosRequirement(it, "BIOS do PlayStation (recomendada)", required = false) },
        identification = IdentificationStrategy.DISC_SERIAL,
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("✕", B), ConsoleButton("○", A),
                ConsoleButton("□", Y), ConsoleButton("△", X),
                ConsoleButton("L1", L), ConsoleButton("R1", R),
                ConsoleButton("L2", RetroPadButton.L2), ConsoleButton("R2", RetroPadButton.R2),
                ConsoleButton("Select", SELECT), ConsoleButton("Start", START),
                // DualShock: apertar os analógicos.
                ConsoleButton("L3", RetroPadButton.L3), ConsoleButton("R3", RetroPadButton.R3),
            ),
        ),
        accentColor = 0xFF3E64B8,
        iconKey = "pad_dual_grip",
        // Capas de CD são quase quadradas.
        coverAspect = 1.0f,
        libretroDatabaseName = "Sony - PlayStation",
        folderAliases = setOf("playstation", "psx", "ps1", "psone", "playstation1", "sonyplaystation", "ps"),
    )

    private fun twoButtons() = ControllerLayout(
        listOf(ConsoleButton("B", B), ConsoleButton("A", A), ConsoleButton("Select", SELECT), ConsoleButton("Start", START)),
    )

    val NES = GameSystem(
        id = Ids.NES,
        displayName = "Nintendinho",
        shortName = "NES",
        releaseYear = 1983,
        extensions = setOf("nes", "unf", "unif", "zip", "7z"),
        cores = listOf(
            CoreDescriptor("fceumm", "FCEUmm", "Leve e compatível. Recomendado."),
            CoreDescriptor("nestopia", "Nestopia UE", "Muito preciso; um pouco mais pesado."),
        ),
        controllerLayout = twoButtons(),
        accentColor = 0xFFC8202A,
        iconKey = "pad_8bit",
        coverAspect = 0.73f,
        libretroDatabaseName = "Nintendo - Nintendo Entertainment System",
        folderAliases = setOf("nes", "nintendinho", "famicom", "nintendo", "nintendoentertainmentsystem", "fc"),
    )

    val GBA = GameSystem(
        id = Ids.GBA,
        displayName = "Game Boy Advance",
        shortName = "GBA",
        releaseYear = 2001,
        extensions = setOf("gba", "zip", "7z"),
        cores = listOf(
            CoreDescriptor("mgba", "mGBA", "Preciso; roda sem BIOS. Recomendado."),
            CoreDescriptor("vba_next", "VBA Next", "Mais leve, para TVs e celulares fracos."),
        ),
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("B", B), ConsoleButton("A", A),
                ConsoleButton("L", L), ConsoleButton("R", R),
                ConsoleButton("Select", SELECT), ConsoleButton("Start", START),
            ),
        ),
        accentColor = 0xFF4A3FA8,
        iconKey = "handheld_wide",
        coverAspect = 1.0f,
        libretroDatabaseName = "Nintendo - Game Boy Advance",
        folderAliases = setOf("gba", "gameboyadvance", "advance", "agb"),
    )

    val ATARI_2600 = GameSystem(
        id = Ids.ATARI_2600,
        displayName = "Atari 2600",
        shortName = "2600",
        releaseYear = 1977,
        // .bin também é Mega Drive: o tamanho desempata (cartuchos de Atari têm no máximo 64 KB).
        extensions = setOf("a26", "bin", "zip", "7z"),
        cores = listOf(
            CoreDescriptor("stella2014", "Stella 2014", "Muito leve. Recomendado."),
            CoreDescriptor("stella", "Stella", "Versão atual; mais compatível."),
        ),
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("Fogo", B),
                ConsoleButton("Select", SELECT), ConsoleButton("Reset", START, highlighted = true),
            ),
        ),
        accentColor = 0xFFB5651D,
        iconKey = "joystick_atari",
        coverAspect = 0.72f,
        libretroDatabaseName = "Atari - 2600",
        folderAliases = setOf("atari", "atari2600", "2600", "a2600", "vcs", "ataricvs", "atarivcs"),
        maxRomBytes = 64L * 1024,
    )

    /**
     * Nintendo 64. Os núcleos desenham com OpenGL ES 3 (o LibretroDroid já oferece).
     * Os botões C ficam no analógico direito (padrão do Mupen64Plus-Next e do ParaLLEl).
     */
    val NINTENDO_64 = GameSystem(
        id = Ids.NINTENDO_64,
        displayName = "Nintendo 64",
        shortName = "N64",
        releaseYear = 1996,
        // .z64 (ordem certa), .v64 (bytes trocados) e .n64 (invertida): o app acerta a ordem para identificar.
        extensions = setOf("z64", "n64", "v64", "zip", "7z"),
        cores = listOf(
            CoreDescriptor("mupen64plus_next_gles3", "Mupen64Plus-Next", "O mais compatível e rápido. Recomendado."),
            CoreDescriptor("parallel_n64", "ParaLLEl N64", "Alternativa para jogos que não abrem no Mupen64Plus."),
        ),
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("A", B), ConsoleButton("B", Y),
                ConsoleButton("Z", RetroPadButton.L2),
                ConsoleButton("L", L), ConsoleButton("R", R),
                ConsoleButton("Start", START),
            ),
        ),
        accentColor = 0xFF2E9E57,
        iconKey = "pad_trident",
        // Caixas de N64 são deitadas, como as de SNES.
        coverAspect = 1.38f,
        libretroDatabaseName = "Nintendo - Nintendo 64",
        folderAliases = setOf("n64", "nintendo64", "ultra64", "nintendo64n64"),
        maxRomBytes = 64L * 1024 * 1024,
    )

    /**
     * PSP (PlayStation Portable) com o PPSSPP. Desenha com OpenGL ES 3. Não precisa de BIOS:
     * o núcleo só usa os arquivos de sistema dele (fontes e ícones), que o app baixa na 1ª vez.
     */
    val PSP = GameSystem(
        id = Ids.PSP,
        displayName = "PSP",
        shortName = "PSP",
        releaseYear = 2004,
        // .iso/.chd também são de PlayStation: o app lê o disco para separar (PSP tem a pasta PSP_GAME).
        // .pbp também pode ser um jogo de PS1 da PSN: o PARAM.SFO desempata.
        // .zip/.7z: jogo baixado compactado; o app extrai ao abrir (como no PlayStation).
        extensions = setOf("iso", "cso", "pbp", "chd", "zip", "7z"),
        cores = listOf(
            CoreDescriptor("ppsspp", "PPSSPP", "O emulador de PSP de referência. Recomendado."),
        ),
        identification = IdentificationStrategy.DISC_SERIAL,
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("✕", B), ConsoleButton("○", A),
                ConsoleButton("□", Y), ConsoleButton("△", X),
                ConsoleButton("L", L), ConsoleButton("R", R),
                ConsoleButton("Select", SELECT), ConsoleButton("Start", START),
            ),
        ),
        accentColor = 0xFF5B6B7F,
        iconKey = "handheld_wide",
        // Caixas de UMD são altas e estreitas.
        coverAspect = 0.58f,
        libretroDatabaseName = "Sony - PlayStation Portable",
        folderAliases = setOf("psp", "playstationportable", "sonypsp", "sonyplaystationportable"),
    )

    /**
     * PlayStation 2: pesado, só para celulares de 64 bits. Dois núcleos:
     * - ARMSX2 (do PCSX2, feito para ARM): o mais compatível; precisa da BIOS do PS2 (`<system>/pcsx2/bios`).
     * - Play!: roda sem BIOS (imita o sistema do console), mas menos jogos funcionam.
     * Com a BIOS na biblioteca, o app usa o ARMSX2; sem ela, o Play! (a não ser que o usuário escolha outro).
     * As opções de cada núcleo saem da configuração automática pelo aparelho ([com.retroplay.domain.settings.Ps2Tuning]).
     */
    val PLAYSTATION_2 = GameSystem(
        id = Ids.PLAYSTATION_2,
        displayName = "PlayStation 2",
        shortName = "PS2",
        releaseYear = 2000,
        // Sem .zip/.7z: os discos têm de 1 a 4 GB (extrair a cada partida não é viável). CHD é o recomendado.
        extensions = setOf("iso", "chd", "cso", "zso"),
        cores = listOf(
            CoreDescriptor("armsx2", "ARMSX2", "O mais compatível (baseado no PCSX2). Precisa da BIOS do PS2. Recomendado."),
            CoreDescriptor("play", "Play!", "Roda sem BIOS; menos jogos funcionam."),
        ),
        identification = IdentificationStrategy.DISC_SERIAL,
        controllerLayout = ControllerLayout(
            listOf(
                ConsoleButton("✕", B), ConsoleButton("○", A),
                ConsoleButton("□", Y), ConsoleButton("△", X),
                ConsoleButton("L1", L), ConsoleButton("R1", R),
                ConsoleButton("L2", RetroPadButton.L2), ConsoleButton("R2", RetroPadButton.R2),
                ConsoleButton("L3", RetroPadButton.L3), ConsoleButton("R3", RetroPadButton.R3),
                ConsoleButton("Select", SELECT), ConsoleButton("Start", START),
            ),
        ),
        accentColor = 0xFF2B4FA3,
        iconKey = "pad_dual_grip",
        // Caixas de DVD são em pé.
        coverAspect = 0.71f,
        libretroDatabaseName = "Sony - PlayStation 2",
        folderAliases = setOf("playstation2", "ps2", "sonyplaystation2", "pstwo"),
    )

    override val all: List<GameSystem> =
        listOf(SNES, MEGA_DRIVE, MASTER_SYSTEM, ARCADE, PLAYSTATION, NES, GBA, ATARI_2600, NINTENDO_64, PSP)

    /** Consoles só de alguns aparelhos (fora de [all]): o PS2, no celular de 64 bits. */
    val experimental: List<GameSystem> = listOf(PLAYSTATION_2)

    /** Acha também os experimentais (jogos de PS2 já na biblioteca continuam com nome e capa). */
    override fun byId(id: SystemId): GameSystem? = all.firstOrNull { it.id == id } ?: experimental.firstOrNull { it.id == id }

    /** Catálogo com os experimentais (app de celular em aparelhos de 64 bits). */
    val withExperimental: SystemCatalog = object : SystemCatalog {
        override val all: List<GameSystem> = SystemRegistry.all + experimental
    }

    /** Tamanho das BIOS do PS2 (4 MB). */
    const val PS2_BIOS_SIZE = 4L * 1024 * 1024
}
