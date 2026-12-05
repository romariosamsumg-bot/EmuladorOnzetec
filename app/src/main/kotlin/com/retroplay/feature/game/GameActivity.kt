package com.retroplay.feature.game

import com.retroplay.data.scan.FileAccess
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ContentValues
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.tv.material3.Text
import com.retroplay.R
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.data.rom.RomPrepareException
import com.retroplay.data.rom.RomPreparer
import com.retroplay.data.saves.SaveStateStore
import com.retroplay.domain.core.CoreRepository
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.data.settings.CoreOptionsCache
import com.retroplay.domain.settings.AppSettings
import com.retroplay.core.common.DeviceKind
import com.retroplay.ui.components.TvCanvas
import com.retroplay.ui.components.applyPhoneWindow
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableFloatStateOf
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.settings.ConsoleCoreOptions
import android.app.ActivityManager
import com.retroplay.domain.settings.CoreOption
import com.retroplay.domain.settings.GameKey
import com.retroplay.domain.settings.ScopeRef
import com.retroplay.domain.settings.SettingsRepository
import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.feature.game.input.MappingCodec
import com.retroplay.feature.game.input.RetroPadKeys
import com.retroplay.domain.saves.FpsCounter
import com.retroplay.domain.saves.RewindBuffer
import com.retroplay.domain.saves.SaveSlot
import com.retroplay.domain.system.GameSystem
import com.retroplay.domain.system.SystemRegistry
import com.retroplay.domain.system.IdentificationStrategy
import com.retroplay.domain.system.SystemCatalog
import com.retroplay.domain.system.SystemId
import com.retroplay.feature.game.input.Hotkey
import com.retroplay.feature.game.input.HotkeyDetector
import com.retroplay.feature.game.input.MenuCombo
import com.retroplay.ui.feel.FeelPrefs
import com.retroplay.ui.feel.UiFeel
import com.retroplay.feature.game.input.InputAction
import com.retroplay.feature.game.input.InputRouter
import com.retroplay.feature.game.input.PortAssigner
import com.retroplay.feature.game.input.StickToDpad
import com.retroplay.feature.game.session.AspectChoice
import com.retroplay.feature.game.session.CoreAspect
import com.retroplay.feature.game.session.GameMenu
import com.retroplay.feature.game.session.GameMenuActions
import com.retroplay.feature.game.session.GameMenuState
import com.retroplay.feature.game.session.MenuPage
import com.retroplay.feature.game.session.ShaderChoice
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.retroplay.feature.netplay.NetplayOverlay
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

/**
 * Tela de jogo: GLRetroView em tela cheia + menu rápido (Compose) por cima.
 * Voltar (controle remoto), Guide ou Select+Start abrem o menu; o jogo fica congelado e mudo
 * enquanto ele está aberto. Salva SRAM e o save automático ao sair e ao perder o foco (Home).
 */
@AndroidEntryPoint
class GameActivity : ComponentActivity(), GameMenuActions {

    @Inject lateinit var catalog: SystemCatalog
    @Inject lateinit var coreRepository: CoreRepository
    @Inject lateinit var romPreparer: RomPreparer
    @Inject lateinit var library: LibraryRepository
    @Inject lateinit var allSaves: SaveStateStore

    /** Saves do perfil ativo, fixado ao abrir o jogo. */
    private lateinit var saves: SaveStateStore
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var coreOptionsCache: CoreOptionsCache
    @Inject lateinit var dat: com.retroplay.domain.library.DatLookup

    /** Escopo que sobrevive ao finish(): grava estatísticas e saves mesmo ao sair do jogo. */
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var container: FrameLayout
    private var retroView: GLRetroView? = null
    private lateinit var system: GameSystem
    private lateinit var fileName: String
    private var coreId = ""
    private var gameRunning = false
    private var sramFile: File? = null
    private var gameId: Long = -1
    private var sessionStart = 0L
    private var exiting = false
    private var isArcade = false
    private var arcadeNeoGeo = false

    // ---- controle na tela (celular)
    private var padSpec by mutableStateOf<com.retroplay.feature.game.touch.VirtualPadSpec?>(null)
    private var padVisible by mutableStateOf(false)
    private var padMode = "auto"
    private var padOpacity by mutableFloatStateOf(0.6f)
    private var padSkin by mutableStateOf<com.retroplay.feature.game.touch.PadSkin?>(null)
    private var padDirection by mutableStateOf(com.retroplay.feature.game.touch.DirectionStyle.CROSS)
    private var padScale by mutableFloatStateOf(1f)
    private var padOffsets by mutableStateOf<Map<String, Pair<Float, Float>>>(emptyMap())
    private var padHaptics = true
    private var padState = com.retroplay.feature.game.touch.PadState()
    private var padType: com.retroplay.domain.settings.PadType? = null

    // Entrada (reconfigurada pelas Configurações em start()).
    private var router = InputRouter()
    private val ports = PortAssigner()
    private var hotkeys = HotkeyDetector()
    private var menuCombo = MenuCombo.forSetting(MenuCombo.START_SELECT)
    private var hotkeysEnabled = true
    private var analogToDpad = true
    private var deadzone = 0.5f
    private var turboButtons: Set<Int> = emptySet()
    private val turboJobs = HashMap<Pair<Int, Int>, Job>()
    private var portsByDescriptor: Map<String, Int> = emptyMap()
    private var gameKey = ""

    // Preferências da sessão
    private var autoSave = true
    private var muteInMenu = true
    private var audioOn = true
    private var ffHoldMode = false
    private var slotCount = 9

    // ---- estado observado pela UI Compose sobre o jogo
    private var menu by mutableStateOf<GameMenuState?>(null)

    /** Highlights: últimos segundos gravados continuamente (null = desligado ou sem codificador). */
    private var highlights: HighlightRecorder? = null
    private var highlightsOn = true
    private val media by lazy { com.retroplay.feature.media.MediaLibrary(applicationContext) }
    private var fps by mutableIntStateOf(0)
    private var showFps by mutableStateOf(false)
    private var toast by mutableStateOf<String?>(null)

    // ---- jogar com amigos (netplay)
    private var netplayLaunch: com.retroplay.feature.netplay.NetplayLaunch? = null
    private var netplay: com.retroplay.feature.netplay.NetplayGameSession? = null
    private var netplayStatus by mutableStateOf<com.retroplay.feature.netplay.NetplayStatus?>(null)
    private val isGuest: Boolean get() = netplayLaunch?.isHost == false

    private var speed = 1
    private var lastFastSpeed = 2
    private var shader = ShaderChoice.DEFAULT
    private var aspect = AspectChoice.ORIGINAL

    // ---- central de controles (menu do jogo)
    /** Onde as mudanças de controle são gravadas: este jogo, este console (padrão) ou todos. */
    private var controlsScope: ScopeRef = ScopeRef.Global
    private var controlsSnap = SettingsSnapshot()
    private var padAim by mutableStateOf(false)
    private var editingPad by mutableStateOf(false)
    private var editOffsets by mutableStateOf<Map<String, Pair<Float, Float>>>(emptyMap())
    private var remapping by mutableStateOf(false)
    private val fpsCounter = FpsCounter()

    // ---- rewind
    private var rewindEnabled = false
    private var rewind = RewindBuffer(REWIND_BUDGET_BYTES)
    private var rewindJob: Job? = null
    private var rewinding = false

    /** Última miniatura capturada (ao abrir o menu), usada nos saves. */
    @Volatile private var lastThumbnail: ByteArray? = null

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.retroplay.diagnostics.AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiFeel.init(this)
        container = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        setContentView(container)
        hideSystemBars()
        applyPhoneWindow()

        val sys = intent.getStringExtra(GameLauncher.EXTRA_SYSTEM)?.let { catalog.byId(SystemId(it)) }
        val core = sys?.cores?.firstOrNull { it.id == intent.getStringExtra(GameLauncher.EXTRA_CORE) }
        val romUri = intent.getStringExtra(GameLauncher.EXTRA_ROM_PATH)
        if (sys == null || core == null || romUri == null) {
            showErrorAndExit(getString(R.string.game_error_generic))
            return
        }
        system = sys
        coreId = core.id
        gameKey = GameKey.of(sys.id, intent.getStringExtra(GameLauncher.EXTRA_FILE_NAME) ?: romUri.substringAfterLast('/'))
        fileName = intent.getStringExtra(GameLauncher.EXTRA_FILE_NAME) ?: romUri.substringAfterLast('/')
        gameId = intent.getLongExtra(GameLauncher.EXTRA_GAME_ID, -1)
        controlsScope = ScopeRef.system(sys.id)
        netplayLaunch = com.retroplay.feature.netplay.NetplayLaunch.decode(intent.getStringExtra(com.retroplay.feature.netplay.NetplayLaunch.EXTRA))
        // Convidado: o jogo vem do anfitrião (estado dele); não carrega save próprio.
        val loadSlot = if (isGuest) -1 else intent.getIntExtra(GameLauncher.EXTRA_LOAD_SLOT, -1)
        lifecycleScope.launch { start(romUri, loadSlot) }
    }

    private suspend fun start(romUri: String, loadSlot: Int) {
        val core = system.cores.first { it.id == coreId }
        val installed = coreRepository.installed(core)
        if (installed == null) {
            showErrorAndExit(getString(R.string.game_error_core_missing, core.displayName))
            return
        }
        // PS2: o ARMSX2 não roda sem a BIOS do console (fechava o app). Avisa em vez de abrir.
        if (system.id == SystemRegistry.Ids.PLAYSTATION_2 && coreId == "armsx2" &&
            withContext(Dispatchers.IO) { library.observeBios().first().none { it.system == system.id } }
        ) {
            showErrorAndExit(getString(R.string.ps2_bios_needed))
            return
        }
        val systemDir = File(filesDir, "system").apply { mkdirs() }
        isArcade = system.identification == IdentificationStrategy.ARCADE_ROMSET
        val warnings = mutableListOf<ArcadeWarning>()
        val prepared = try {
            if (isArcade) {
                // Neo Geo: BIOS e romset "pai" precisam estar onde o FBNeo procura.
                val check = withContext(Dispatchers.IO) {
                    ArcadeLaunch.check(system, fileName, dat, library.observeGames(system.id).first(), library.observeBios().first(), coreId)
                }
                when (check) {
                    ArcadeCheck.BiosMissing -> { showErrorAndExit(getString(R.string.neogeo_bios_missing)); return }
                    is ArcadeCheck.BiosWrongVersion -> {
                        val name = system.cores.firstOrNull { it.id == check.core }?.displayName ?: check.core
                        showErrorAndExit(
                            getString(
                                if (check.core == "fbneo") R.string.neogeo_bios_wrong_fbneo else R.string.neogeo_bios_wrong_version,
                                check.biosFile, name,
                            ),
                        )
                        return
                    }
                    is ArcadeCheck.ParentMissing -> { showErrorAndExit(getString(R.string.neogeo_parent_missing, check.parent + ".zip")); return }
                    is ArcadeCheck.Ready -> withContext(Dispatchers.IO) {
                        warnings += check.warnings
                        arcadeNeoGeo = check.neoGeo
                        check.bios?.let { romPreparer.stageBios(it.uri, systemDir) }
                        val rom = romPreparer.prepareArcade(romUri, fileName, check.companions)
                        // Os companheiros ficam sempre ao lado do romset (mesma pasta ou pasta montada no cache).
                        val needed = romPreparer.uncompressedBytes(listOf(rom) + check.companions.map { File(rom.parentFile, it.fileName) })
                        val mem = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
                        if (ArcadeLaunch.isLowMemory(needed, mem.availMem)) warnings += ArcadeWarning.LOW_MEMORY
                        rom
                    }
                }
            } else if (system.identification == IdentificationStrategy.DISC_SERIAL) {
                withContext(Dispatchers.IO) {
                    // BIOS encontradas na biblioteca (ex.: Jogos/BIOS/scph5501.bin) vão para a pasta do sistema.
                    // PS2: o ARMSX2 procura em <system>/pcsx2/bios.
                    val biosDir = if (system.id == SystemRegistry.Ids.PLAYSTATION_2) File(systemDir, "pcsx2/bios").apply { mkdirs() } else systemDir
                    library.observeBios().first().filter { it.system == system.id }.forEach { b ->
                        runCatching { romPreparer.stageSystemFile(b.uri, biosDir, b.setName + ".bin") }
                    }
                    if (fileName.substringAfterLast('.').lowercase() in setOf("zip", "7z")) {
                        prepareDiscArchive(romUri)
                    } else {
                        romPreparer.prepareDisc(romUri, fileName)
                    }
                }
            } else {
                withContext(Dispatchers.IO) {
                    romPreparer.prepare(romUri, fileName, system.extensions, extractArchives = true)
                }
            }
        } catch (e: RomPrepareException) {
            showErrorAndExit(
                getString(
                    when (e.reason) {
                        RomPrepareException.Reason.NOT_FOUND -> R.string.rom_error_not_found
                        RomPrepareException.Reason.CORRUPTED -> R.string.rom_error_corrupted
                        RomPrepareException.Reason.NO_ROM_INSIDE -> R.string.rom_error_no_rom_inside
                        RomPrepareException.Reason.NO_SPACE -> R.string.error_no_space
                    },
                ),
            )
            return
        }
        warnings.forEach { w ->
            flash(getString(if (w == ArcadeWarning.LOW_MEMORY) R.string.neogeo_low_memory else R.string.neogeo_bios_incomplete))
        }
        // Cada perfil tem seus saves (de bateria e save states); o perfil 1 usa as pastas originais.
        val profileId = settings.current().value(AppSettings.ACTIVE_PROFILE).toLongOrNull() ?: Profile.DEFAULT_ID
        saves = allSaves.forProfile(profileId)
        val savesDir = File(filesDir, listOfNotNull("saves", Profile.dirName(profileId), system.id.value).joinToString("/")).apply { mkdirs() }
        val sram = File(savesDir, fileName.substringBeforeLast('.') + ".srm").also { sramFile = it }
        val sramBytes = withContext(Dispatchers.IO) { sram.takeIf { it.isFile }?.readBytes() }
        val snap = settings.current()
        applySettings(snap)

        // Registro do fechamento: se o núcleo cair, o motivo e as mensagens dele vão para o registro de erros.
        withContext(Dispatchers.IO) {
            com.retroplay.diagnostics.GameCrashLog.collect(this@GameActivity)
            com.retroplay.diagnostics.GameCrashLog.startGame(
                this@GameActivity,
                "${system.displayName} · núcleo ${core.displayName} (${coreId}) · ${fileName} · ${prepared.length() / (1024 * 1024)} MB",
            )
        }
        netplayLaunch?.let { launch ->
            // Netplay: cada quadro só roda com os botões de todos (gancho no motor).
            val session = withContext(Dispatchers.IO) {
                runCatching { com.retroplay.feature.netplay.NetplayGameSession(launch) { name -> getString(R.string.np_left, name) } }.getOrNull()
            }
            if (session == null) {
                showErrorAndExit(getString(R.string.np_port_busy))
                return
            }
            netplay = session
            com.swordfish.libretrodroid.LibretroDroid.setNetplayHook(session)
            lifecycleScope.launch { session.status.collect { netplayStatus = it } }
        }
        val data = GLRetroViewData(this).apply {
            coreFilePath = installed.libraryPath
            gameFilePath = prepared.absolutePath
            systemDirectory = systemDir.absolutePath
            savesDirectory = savesDir.absolutePath
            saveRAMState = sramBytes
            shader = shaderConfig(this@GameActivity.shader)
            preferLowLatencyAudio = snap.value(AppSettings.AUDIO_LATENCY) == "low"
            rumbleEventsEnabled = false
            // "Modo de baixo consumo": não redesenha quadros repetidos.
            skipDuplicateFrames = snap.value(AppSettings.LOW_POWER)
            variables = coreVariables(snap)
        }
        val view = GLRetroView(this, data).apply { isFocusable = false }
        // Proporção escolhida pelo jogador (vale em qualquer núcleo).
        CoreAspect.override(aspect).let { (mode, value) -> view.setAspectOverride(mode, value) }
        retroView = view
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        container.addView(overlay(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        lifecycle.addObserver(view)

        lifecycleScope.launch {
            view.getGLRetroErrors().collect { code -> showErrorAndExit(getString(errorMessage(code))) }
        }
        lifecycleScope.launch {
            view.getGLRetroEvents().filterIsInstance<GLRetroView.GLRetroEvents.FrameRendered>().first()
            gameRunning = true
            ioScope.launch { runCatching {
                com.retroplay.Usage.record(this@GameActivity, settings.current().value(AppSettings.SHARE_COUNTS), "play", system.id.value, fileName)
            } }
            sessionStart = SystemClock.elapsedRealtime()
            if (highlightsOn) highlights = HighlightRecorder(view).also { if (menu == null) it.start() }
            // Jogos de vários discos (.m3u): o menu ganha "Trocar disco".
            // (Consulta a thread de emulação: fora da thread da tela.)
            if (system.identification == IdentificationStrategy.DISC_SERIAL) ioScope.launch {
                val info = runCatching { view.getAvailableDisks() to view.getCurrentDisk() }.getOrNull()
                withContext(Dispatchers.Main) { info?.let { (n, c) -> discs = n.coerceAtLeast(1); currentDisc = c.coerceAtLeast(0) } }
            }
            padType?.let { applyPadType(view, it) }
            view.audioEnabled = audioOn
            // Guarda a lista de opções do núcleo para a tela de Configurações.
            ioScope.launch { runCatching { coreOptionsCache.save(coreId, currentCoreOptions()) } }
            if (gameId > 0) ioScope.launch { library.recordPlayStarted(gameId, System.currentTimeMillis()) }
            // "Continuar do save": carrega o estado pedido; senão, auto-load (se ligado).
            when {
                loadSlot >= 0 -> loadState(loadSlot, showMessage = false)
                !isGuest && snap.value(AppSettings.AUTO_LOAD, system.id, gameKey) && saves.read(system.id, fileName, SaveSlot.AUTO) != null ->
                    loadState(SaveSlot.AUTO, showMessage = false)
            }
        }
        lifecycleScope.launch {
            var lastUpdate = 0L
            view.getGLRetroEvents().filterIsInstance<GLRetroView.GLRetroEvents.FrameRendered>().collect {
                val now = System.nanoTime()
                val value = fpsCounter.onFrame(now)
                if (showFps && now - lastUpdate > 500_000_000L) {
                    fps = value
                    lastUpdate = now
                }
            }
        }
    }

    /** Aplica as configurações (global → console → jogo) a esta sessão. */
    private fun applySettings(snap: SettingsSnapshot) {
        FeelPrefs.apply(FeelPrefs.of(snap))
        val sys = system.id
        shader = when (snap.value(AppSettings.SHADER, sys, gameKey)) {
            "crt" -> ShaderChoice.CRT
            "lcd" -> ShaderChoice.LCD
            "sharp" -> ShaderChoice.SHARP
            "smooth" -> ShaderChoice.SMOOTH
            else -> ShaderChoice.DEFAULT
        }
        aspect = AspectChoice.of(snap.value(AppSettings.ASPECT, sys, gameKey))
        showFps = snap.value(AppSettings.SHOW_FPS)
        highlightsOn = snap.value(AppSettings.HIGHLIGHTS)
        audioOn = snap.value(AppSettings.AUDIO_ENABLED, sys, gameKey)
        muteInMenu = snap.value(AppSettings.MUTE_IN_MENU)
        val custom = MappingCodec.decode(snap.value(AppSettings.MAPPING, sys, gameKey))
        router = InputRouter(
            gamepadMap = MappingCodec.gamepadMap(custom, snap.value(AppSettings.NINTENDO_LAYOUT)),
            remoteMap = if (snap.value(AppSettings.REMOTE_AS_GAMEPAD)) InputRouter.DEFAULT_REMOTE else emptyMap(),
        )
        turboButtons = MappingCodec.decodeTurbo(snap.value(AppSettings.TURBO, sys, gameKey)).map { RetroPadKeys.keyCodeFor(it) }.toSet()
        analogToDpad = snap.value(AppSettings.ANALOG_TO_DPAD)
        deadzone = snap.value(AppSettings.DEADZONE).toInt() / 100f
        hotkeysEnabled = snap.value(AppSettings.HOTKEYS)
        menuCombo = MenuCombo.forSetting(snap.value(AppSettings.MENU_COMBO))
        hotkeys = HotkeyDetector(
            modifier = if (snap.value(AppSettings.HOTKEY_MODIFIER) == "l3") KeyEvent.KEYCODE_BUTTON_THUMBL else KeyEvent.KEYCODE_BUTTON_SELECT,
        )
        portsByDescriptor = MappingCodec.decodePorts(snap.value(AppSettings.PORTS))
        lastFastSpeed = snap.value(AppSettings.FF_SPEED, sys, gameKey).toInt()
        ffHoldMode = snap.value(AppSettings.FF_MODE) == "hold"
        rewindEnabled = snap.value(AppSettings.REWIND, sys, gameKey)
        rewind = RewindBuffer(snap.value(AppSettings.REWIND_MB).toLong() * 1024 * 1024)
        autoSave = snap.value(AppSettings.AUTO_SAVE, sys, gameKey)
        slotCount = snap.value(AppSettings.SLOTS).toInt()
        if (netplayLaunch != null) {
            // Em grupo: sem voltar no tempo; o convidado não grava o jogo do anfitrião nos saves dele.
            rewindEnabled = false
            if (isGuest) autoSave = false
        }
        applyTouch(snap)
    }

    /** Controle na tela (lido por console e por jogo; muda pela central de controles). */
    private fun applyTouch(snap: SettingsSnapshot) {
        val sys = system.id
        controlsSnap = snap
        padMode = snap.value(AppSettings.TOUCH_PAD, sys, gameKey)
        padOpacity = snap.value(AppSettings.TOUCH_PAD_OPACITY, sys, gameKey).toInt() / 100f
        padSkin = if (com.retroplay.feature.game.touch.PadStyle.of(snap.value(AppSettings.TOUCH_STYLE, sys, gameKey)) == com.retroplay.feature.game.touch.PadStyle.CLASSIC) {
            com.retroplay.feature.game.touch.PadSkins.forSystem(sys)
        } else null
        padScale = snap.value(AppSettings.TOUCH_SIZE, sys, gameKey).toInt() / 100f
        padDirection = com.retroplay.feature.game.touch.DirectionStyle.resolve(
            snap.value(AppSettings.TOUCH_DPAD, sys, gameKey),
            stick = com.retroplay.feature.game.touch.PadSkins.forSystem(sys)?.stick == true,
        )
        padOffsets = com.retroplay.feature.game.touch.PadLayoutCodec.decode(snap.value(AppSettings.TOUCH_LAYOUT, sys, gameKey))
        padHaptics = snap.value(AppSettings.TOUCH_HAPTICS, sys, gameKey)
        padAim = snap.value(AppSettings.TOUCH_AIM, sys, gameKey)
        val sixButtons = snap.value(com.retroplay.domain.settings.ConsoleSettings.MD_PAD, sys, gameKey) == "6"
        padSpec = com.retroplay.feature.game.touch.VirtualPadSpecs.forSystem(system, sixButtons, arcadeNeoGeo)
        padVisible = when (padMode) {
            "always" -> true
            "never" -> false
            else -> !DeviceKind.isTv(this) && DeviceKind.hasTouchscreen(this) && !DeviceKind.hasGamepad()
        }
    }

    /** Estado novo do controle na tela: aperta/solta só o que mudou e vibra ao apertar. */
    private fun onPadState(next: com.retroplay.feature.game.touch.PadState) {
        val view = retroView ?: return
        val prev = padState
        padState = next
        var pressedNew = false
        (next.buttons - prev.buttons).forEach { view.sendKeyEvent(KeyEvent.ACTION_DOWN, RetroPadKeys.keyCodeFor(it), 0); pressedNew = true }
        (prev.buttons - next.buttons).forEach { view.sendKeyEvent(KeyEvent.ACTION_UP, RetroPadKeys.keyCodeFor(it), 0) }
        if (next.dx != prev.dx || next.dy != prev.dy) {
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, next.dx.toFloat(), next.dy.toFloat(), 0)
            if (next.dx != 0 || next.dy != 0) pressedNew = true
        }
        if (padSpec?.dualAnalog == true) {
            // Dois analógicos (PS2): cada um vai para o seu lado; o direcional fica separado.
            if (next.lx != prev.lx || next.ly != prev.ly) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, next.lx, next.ly, 0)
            if (next.rx != prev.rx || next.ry != prev.ry) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, next.rx, next.ry, 0)
        } else if (system.id == SystemRegistry.Ids.PLAYSTATION_2) {
            // PS2 sem os dois analógicos: o direcional da tela vira também o analógico esquerdo.
            fun stick(s: com.retroplay.feature.game.touch.PadState): Pair<Float, Float> {
                if (s.kx != 0f || s.ky != 0f) return s.kx to s.ky
                val d = if (s.dx != 0 && s.dy != 0) 0.7071f else 1f // diagonal: mesmo alcance que reto
                return s.dx * d to s.dy * d
            }
            val (ax, ay) = stick(next)
            if ((ax to ay) != stick(prev)) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, ax, ay, 0)
        }
        if (pressedNew && padHaptics) container.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        if (next.menu && !prev.menu) {
            releasePad()
            openMenu()
        }
    }

    /** Solta tudo (ao abrir o menu, esconder o controle ou sair). */
    private fun releasePad() {
        val view = retroView
        if (view != null) {
            padState.buttons.forEach { view.sendKeyEvent(KeyEvent.ACTION_UP, RetroPadKeys.keyCodeFor(it), 0) }
            if (padState.dx != 0 || padState.dy != 0) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f, 0)
            if (::system.isInitialized && system.id == SystemRegistry.Ids.PLAYSTATION_2) {
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0f, 0f, 0)
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, 0f, 0f, 0)
            }
        }
        padState = com.retroplay.feature.game.touch.PadState()
    }

    /** Modo automático: controle físico em uso esconde o da tela. */
    private fun onPhysicalInput() {
        if (padMode == "auto" && padVisible) {
            releasePad()
            padVisible = false
        }
    }

    /**
     * Variáveis do núcleo: opções do console (modo do Neo Geo, região, FM...), depois as opções
     * de núcleo editadas à mão (global < console < jogo), que prevalecem, e a proporção.
     */
    private fun coreVariables(snap: SettingsSnapshot): Array<Variable> {
        val prefix = AppSettings.coreOptionPrefix(coreId)
        val setup = ConsoleCoreOptions.setup(system.id, coreId, snap, gameKey, if (isArcade) ArcadeLaunch.romsetName(fileName) else null)
        padType = setup.padType
        val merged = LinkedHashMap<String, String>(setup.variables)
        listOf(ScopeRef.Global, ScopeRef.system(system.id), ScopeRef.game(gameKey)).forEach { scope ->
            snap.keysIn(scope, prefix).forEach { (k, v) -> merged[k.removePrefix(prefix)] = v }
        }
        CoreAspect.forCore(coreId)?.let { opt ->
            if (aspect == AspectChoice.PIXEL_PERFECT) merged[opt.key] = opt.pixelPerfect
        }
        // PS2 (ARMSX2): "Widescreen real" liga os patches de tela larga do jogo.
        if (wideAvailable() && aspect == AspectChoice.WIDE) merged.putAll(CoreAspect.ps2Variables(aspect))
        return merged.map { (k, v) -> Variable(k, v) }.toTypedArray()
    }

    /** Mega Drive no genesis_plus_gx: controle de 3 ou 6 botões nas portas 1 e 2. */
    private fun applyPadType(view: GLRetroView, type: com.retroplay.domain.settings.PadType) {
        val wanted = ConsoleCoreOptions.padDescription(type)
        val controllers = runCatching { view.getControllers() }.getOrNull().orEmpty()
        for (port in 0 until minOf(2, maxOf(controllers.size, 2))) {
            val id = controllers.getOrNull(port)?.firstOrNull { it.description == wanted }?.id ?: ConsoleCoreOptions.padFallbackId(type)
            runCatching { view.setControllerType(port, id) }
        }
    }

    private fun currentCoreOptions(): List<CoreOption> =
        retroView?.getVariables().orEmpty().mapNotNull { v ->
            val key = v.key ?: return@mapNotNull null
            CoreOption.parse(key, v.description.orEmpty(), v.value)
        }

    private fun shaderConfig(choice: ShaderChoice): ShaderConfig = when (choice) {
        ShaderChoice.DEFAULT -> ShaderConfig.Default
        ShaderChoice.CRT -> ShaderConfig.CRT
        ShaderChoice.LCD -> ShaderConfig.LCD
        ShaderChoice.SHARP -> ShaderConfig.Sharp
        ShaderChoice.SMOOTH -> ShaderConfig.CUT2()
    }

    /** Camada Compose: menu, FPS e avisos curtos. */
    private fun overlay() = ComposeView(this).apply {
        setContent {
            RetroPlayTheme {
                TvCanvas {
                Box(Modifier.fillMaxSize()) {
                    val spec = padSpec
                    if (spec != null && menu == null) {
                        if (padVisible) {
                            com.retroplay.feature.game.touch.VirtualPadOverlay(
                                spec, padOpacity, androidx.tv.material3.MaterialTheme.colorScheme.primary, ::onPadState,
                                skin = padSkin, scale = padScale, offsets = padOffsets, style = padDirection, aim = padAim,
                            )
                        } else if (padMode == "auto" && DeviceKind.hasTouchscreen(this@GameActivity)) {
                            // Tocou na tela com o controle escondido: ele volta.
                            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onPress = { padVisible = true }) })
                        }
                    }
                    if (showFps && menu == null) {
                        Text("$fps FPS", color = Color.Yellow, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp))
                    }
                    toast?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp)) }
                    netplayStatus?.let { st ->
                        NetplayOverlay(st, menuOpen = menu != null, onExit = ::exit)
                    }
                    when {
                        editingPad -> PadEditorOverlay()
                        else -> menu?.let { GameMenu(it, this@GameActivity) }
                    }
                    if (remapping) {
                        com.retroplay.feature.settings.RemapWizardDialog(
                            target = system.displayName,
                            buttons = system.controllerLayout.buttons.filter { it.retroPad !in com.retroplay.feature.game.touch.VirtualPadSpecs.DIRECTIONS },
                            initial = MappingCodec.decode(controlsSnap.value(AppSettings.MAPPING, system.id, gameKey)),
                            onDone = { map ->
                                remapping = false
                                saveControl(AppSettings.MAPPING, MappingCodec.encode(map).ifEmpty { null })
                                flash(getString(R.string.remap_done))
                            },
                            onDismiss = { remapping = false },
                        )
                    }
                }
                }
            }
        }
    }

    /** Som de sucesso/erro (e vibração) no resultado de salvar, carregar, print e highlight. */
    private fun feedback(ok: Boolean) = if (ok) UiFeel.success() else UiFeel.error()

    private fun flash(message: String) {
        toast = message
        lifecycleScope.launch {
            delay(2_000)
            if (toast == message) toast = null
        }
    }

    private fun errorMessage(code: Int): Int = when (code) {
        GLRetroView.ERROR_LOAD_LIBRARY -> R.string.game_error_load_library
        // Neo Geo: quase sempre romset incompleto ou de outra versão (não é a do FBNeo).
        GLRetroView.ERROR_LOAD_GAME -> if (isArcade) R.string.neogeo_load_failed else R.string.game_error_load_game
        GLRetroView.ERROR_GL_NOT_COMPATIBLE -> R.string.game_error_gl
        else -> R.string.game_error_generic
    }

    // ================================================================== menu

    /**
     * PlayStation em .zip/.7z: extrai (só na primeira vez) mostrando o progresso na tela.
     * Roda fora da thread da tela.
     */
    private suspend fun prepareDiscArchive(romUri: String): File {
        val label = withContext(Dispatchers.Main) {
            android.widget.TextView(this@GameActivity).apply {
                setTextColor(android.graphics.Color.WHITE)
                textSize = 20f
                text = getString(R.string.disc_extracting, 0)
                container.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }
        }
        var shown = -1
        return try {
            val size = if (FileAccess.needsCopy(romUri)) 0L else File(romUri).length()
            romPreparer.prepareDiscArchive(romUri, fileName, size) { f ->
                val pct = (f * 100).toInt()
                if (pct != shown) {
                    shown = pct
                    label.post { label.text = getString(R.string.disc_extracting, pct) }
                }
            }
        } finally {
            withContext(Dispatchers.Main) { container.removeView(label) }
        }
    }

    /** Discos do jogo (.m3u) e o disco em uso. */
    private var discs = 1
    private var currentDisc = 0

    private fun openMenu() {
        val view = retroView ?: return
        if (menu != null || !gameRunning) return
        releasePad()
        stopRewind()
        // Captura a tela do jogo antes de pausar (vira a miniatura dos saves).
        captureThumbnail { lastThumbnail = it }
        setPaused(true)
        hotkeys.reset()
        menuCombo.reset()
        val mobile = !DeviceKind.isTv(this)
        menu = GameMenuState(
            title = intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName,
            system = system,
            mobile = mobile,
            // No toque nada fica aceso sozinho; com gamepad (ou na TV), o foco começa em Continuar.
            focusFirst = !mobile || DeviceKind.hasGamepad(),
            netplay = when {
                netplayLaunch == null -> com.retroplay.feature.game.session.NetplayRole.NONE
                isGuest -> com.retroplay.feature.game.session.NetplayRole.GUEST
                else -> com.retroplay.feature.game.session.NetplayRole.HOST
            },
        )
        UiFeel.play(com.retroplay.ui.feel.Sfx.TOGGLE_ON)
        refreshMenu()
        view.requestRender()
    }

    private fun refreshMenu(page: MenuPage? = null) {
        val current = menu ?: return
        menu = current.copy(
            page = page ?: current.page,
            slots = saves.list(system.id, fileName),
            speed = speed,
            rewindEnabled = rewindEnabled,
            rewindAvailable = rewind.size > 0,
            shader = shader,
            aspect = aspect,
            showFps = showFps,
            slotCount = slotCount,
            discs = discs,
            currentDisc = currentDisc,
            highlightSeconds = highlights?.availableSeconds ?: 0,
            highlightsOn = highlights != null,
            controls = controlsState(),
            choice = if ((page ?: current.page) == MenuPage.CHOICE) current.choice?.let { buildChoice(it.id) } else current.choice,
            coreOptions = if ((page ?: current.page) == MenuPage.CORE_OPTIONS) {
                runCatching { currentCoreOptions() }.getOrDefault(emptyList())
            } else current.coreOptions,
        )
    }

    override fun resume() {
        UiFeel.back()
        menu = null
        setPaused(false)
    }

    override fun openPage(page: MenuPage) = refreshMenu(page)

    override fun save(slot: Int) {
        val thumb = lastThumbnail
        ioScope.launch {
            val ok = writeState(slot, thumb, onEmulationThread = true)
            withContext(Dispatchers.Main) {
                feedback(ok); flash(getString(if (ok) R.string.saved_slot else R.string.save_failed, slot))
                refreshMenu(MenuPage.MAIN)
            }
        }
    }

    override fun load(slot: Int) {
        lifecycleScope.launch {
            loadState(slot, showMessage = true)
            resume()
        }
    }

    private suspend fun loadState(slot: Int, showMessage: Boolean) {
        val view = retroView ?: return
        val ok = withContext(Dispatchers.IO) {
            val bytes = saves.read(system.id, fileName, slot) ?: return@withContext false
            runCatching { view.unserializeState(bytes) }.getOrDefault(false)
        }
        if (showMessage || !ok) feedback(ok); flash(getString(if (ok) R.string.loaded_slot else R.string.load_failed, slot))
        if (ok) rewind.clear()
        if (ok) netplay?.forceResync()
    }

    /** Serializa o estado e grava; [onEmulationThread]=false só com a emulação parada. */
    private fun writeState(slot: Int, thumbnail: ByteArray?, onEmulationThread: Boolean): Boolean {
        val view = retroView ?: return false
        return runCatching {
            val state = view.serializeState(useEmulationThread = onEmulationThread)
            if (state.isEmpty()) return false
            saves.write(system.id, fileName, slot, state, thumbnail)
            true
        }.onFailure { Log.e(TAG, "Falha ao salvar estado", it) }.getOrDefault(false)
    }

    override fun reset() {
        if (isGuest) return
        retroView?.reset()
        rewind.clear()
        netplay?.forceResync()
        resume()
    }

    override fun nextDisc() {
        val view = retroView ?: return
        if (discs < 2) return
        val next = (currentDisc + 1) % discs
        ioScope.launch {
            val ok = runCatching { view.changeDisk(next) }.isSuccess
            withContext(Dispatchers.Main) {
                if (ok) currentDisc = next
                flash(if (ok) getString(R.string.disc_changed, next + 1, discs) else getString(R.string.disc_change_failed))
                refreshMenu()
            }
        }
    }

    override fun insertCoin() {
        resume()
        val view = retroView ?: return
        lifecycleScope.launch {
            delay(150)
            view.sendKeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_SELECT, 0)
            delay(120)
            view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_SELECT, 0)
        }
    }

    override fun cycleSpeed() {
        if (netplayLaunch != null) return
        speed = when (speed) { 1 -> 2; 2 -> 4; 4 -> 8; else -> 1 }
        if (speed > 1) lastFastSpeed = speed
        retroView?.frameSpeed = speed
        refreshMenu()
    }

    override fun toggleRewind() {
        rewindEnabled = !rewindEnabled
        if (!rewindEnabled) rewind.clear()
        refreshMenu()
    }

    override fun rewindSeconds() {
        val state = rewind.rewind(REWIND_CAPTURES_PER_SECOND * 5) ?: return
        val view = retroView ?: return
        ioScope.launch {
            runCatching { view.unserializeState(state) }
            withContext(Dispatchers.Main) { resume() }
        }
    }

    // ------------------------------------------------------------------ escolhas e controles

    /** PS2 com ARMSX2: dá para ligar a tela larga do próprio jogo. */
    private fun wideAvailable() = system.id == SystemRegistry.Ids.PLAYSTATION_2 && coreId == "armsx2"

    private val scopeLabels: List<Pair<ScopeRef, String>>
        get() = listOf(
            ScopeRef.game(gameKey) to getString(R.string.ctl_scope_game),
            ScopeRef.system(system.id) to getString(R.string.ctl_scope_system, system.displayName),
            ScopeRef.Global to getString(R.string.ctl_scope_global),
        )

    private fun choiceOf(def: com.retroplay.domain.settings.SettingDef.Choice): Pair<String, List<Pair<String, String>>> {
        val labels = labelsFor(def)
        return controlsSnap.value(def, system.id, gameKey) to def.options.map { it to (labels[it] ?: it) }
    }

    /** Rótulos das escolhas de controle (os mesmos das Configurações). */
    private fun labelsFor(def: com.retroplay.domain.settings.SettingDef.Choice): Map<String, String> = when (def) {
        AppSettings.TOUCH_PAD -> mapOf("auto" to R.string.touch_auto, "always" to R.string.touch_always, "never" to R.string.touch_never).mapValues { getString(it.value) }
        AppSettings.TOUCH_STYLE -> mapOf("classic" to getString(R.string.touch_style_classic), "minimal" to getString(R.string.touch_style_minimal))
        AppSettings.TOUCH_DPAD -> mapOf(
            "auto" to R.string.dpad_auto, "cross" to R.string.dpad_cross, "cross4" to R.string.dpad_cross4,
            "arcade" to R.string.dpad_arcade, "analog" to R.string.dpad_analog, "floating" to R.string.dpad_floating,
            "arrows" to R.string.dpad_arrows, "numpad" to R.string.dpad_numpad, "disc" to R.string.dpad_disc,
            "swipe" to R.string.dpad_swipe, "tilt" to R.string.dpad_tilt,
        ).mapValues { getString(it.value) }
        AppSettings.TOUCH_PAD_OPACITY, AppSettings.TOUCH_SIZE -> def.options.associateWith { "$it%" }
        else -> emptyMap()
    }

    private fun touchDef(id: String) = when (id) {
        "pad_mode" -> AppSettings.TOUCH_PAD
        "opacity" -> AppSettings.TOUCH_PAD_OPACITY
        "size" -> AppSettings.TOUCH_SIZE
        "style" -> AppSettings.TOUCH_STYLE
        "dpad" -> AppSettings.TOUCH_DPAD
        else -> null
    }

    private fun buildChoice(id: String): com.retroplay.feature.game.session.MenuChoice? {
        val menuPage = MenuPage.MAIN
        return when (id) {
            "aspect" -> {
                val list = AspectChoice.entries.filter { it != AspectChoice.WIDE || wideAvailable() }
                com.retroplay.feature.game.session.MenuChoice(
                    id, getString(R.string.menu_aspect), list.map { it.key to getString(it.label) }, aspect.key, menuPage,
                    details = mapOf(
                        AspectChoice.ORIGINAL.key to getString(R.string.aspect_original_desc),
                        AspectChoice.PIXEL_PERFECT.key to getString(R.string.aspect_pixel_desc),
                        AspectChoice.FILL.key to getString(R.string.aspect_fill_desc),
                        AspectChoice.WIDE.key to getString(R.string.aspect_wide_desc),
                    ),
                )
            }
            "shader" -> com.retroplay.feature.game.session.MenuChoice(
                id, getString(R.string.menu_shader), ShaderChoice.entries.map { it.key to getString(it.label) }, shader.key, menuPage,
            )
            "scope" -> com.retroplay.feature.game.session.MenuChoice(
                id, getString(R.string.ctl_scope), scopeLabels.map { it.first.prefix to it.second }, controlsScope.prefix, MenuPage.CONTROLS,
            )
            else -> {
                val def = touchDef(id) ?: return null
                val (selected, options) = choiceOf(def)
                val title = getString(
                    when (id) {
                        "pad_mode" -> R.string.set_touch_pad
                        "opacity" -> R.string.set_touch_opacity
                        "size" -> R.string.set_touch_size
                        "style" -> R.string.set_touch_style
                        else -> R.string.set_touch_dpad
                    },
                )
                val details = if (def == AppSettings.TOUCH_DPAD) mapOf(
                    "auto" to R.string.dpad_auto_desc, "cross" to R.string.dpad_cross_desc, "cross4" to R.string.dpad_cross4_desc,
                    "arcade" to R.string.dpad_arcade_desc, "analog" to R.string.dpad_analog_desc, "floating" to R.string.dpad_floating_desc,
                    "arrows" to R.string.dpad_arrows_desc, "numpad" to R.string.dpad_numpad_desc, "disc" to R.string.dpad_disc_desc,
                    "swipe" to R.string.dpad_swipe_desc, "tilt" to R.string.dpad_tilt_desc,
                ).mapValues { getString(it.value) } else emptyMap()
                com.retroplay.feature.game.session.MenuChoice(id, title, options, selected, MenuPage.CONTROLS, details)
            }
        }
    }

    private fun controlsState(): com.retroplay.feature.game.session.ControlsState {
        val snap = controlsSnap
        val sys = system.id
        fun label(def: com.retroplay.domain.settings.SettingDef.Choice) = choiceOf(def).let { (v, opts) -> opts.firstOrNull { it.first == v }?.second ?: v }
        val pads = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { d ->
            !d.isVirtual && (d.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD || d.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)
        }.map { it.name }.distinct()
        return com.retroplay.feature.game.session.ControlsState(
            touch = !DeviceKind.isTv(this) && DeviceKind.hasTouchscreen(this),
            scope = scopeLabels.firstOrNull { it.first == controlsScope }?.second.orEmpty(),
            padMode = label(AppSettings.TOUCH_PAD),
            opacity = label(AppSettings.TOUCH_PAD_OPACITY),
            size = label(AppSettings.TOUCH_SIZE),
            style = label(AppSettings.TOUCH_STYLE),
            dpad = label(AppSettings.TOUCH_DPAD),
            haptics = snap.value(AppSettings.TOUCH_HAPTICS, sys, gameKey),
            aimAvailable = padSpec?.dualAnalog == true,
            analogToDpad = analogToDpad,
            aim = snap.value(AppSettings.TOUCH_AIM, sys, gameKey),
            gamepads = pads,
            remapped = MappingCodec.decode(snap.value(AppSettings.MAPPING, sys, gameKey)).size,
        )
    }

    override fun openChoice(id: String) {
        val current = menu ?: return
        val choice = buildChoice(id) ?: return
        menu = current.copy(page = MenuPage.CHOICE, choice = choice)
    }

    override fun choose(id: String, value: String) {
        when (id) {
            "aspect" -> setAspect(AspectChoice.of(value))
            "shader" -> {
                shader = ShaderChoice.of(value)
                retroView?.shader = shaderConfig(shader)
                retroView?.requestRender()
                ioScope.launch { settings.set(AppSettings.SHADER, ScopeRef.system(system.id), value) }
            }
            "scope" -> {
                controlsScope = scopeLabels.firstOrNull { it.first.prefix == value }?.first ?: controlsScope
                refreshMenu(MenuPage.CONTROLS)
                return
            }
            else -> {
                val def = touchDef(id) ?: return
                saveControl(def, value)
                refreshMenu(MenuPage.CONTROLS)
                return
            }
        }
        refreshMenu(MenuPage.MAIN)
    }

    /** Proporção: o app ajusta a imagem na hora; "pixels quadrados" também avisa o núcleo. */
    private fun setAspect(choice: AspectChoice) {
        val before = aspect
        aspect = choice
        val view = retroView
        CoreAspect.override(choice).let { (mode, value) -> view?.setAspectOverride(mode, value) }
        CoreAspect.forCore(coreId)?.let { opt ->
            val v = if (choice == AspectChoice.PIXEL_PERFECT) opt.pixelPerfect else opt.original
            runCatching { view?.updateVariables(Variable(opt.key, v)) }
        }
        if (wideAvailable() && (choice == AspectChoice.WIDE) != (before == AspectChoice.WIDE)) {
            // Os patches de tela larga do ARMSX2 só valem quando o jogo é aberto de novo.
            runCatching { view?.updateVariables(*CoreAspect.ps2Variables(choice).map { Variable(it.key, it.value) }.toTypedArray()) }
            flash(getString(R.string.aspect_wide_restart))
        }
        view?.requestRender()
        ioScope.launch { settings.set(AppSettings.ASPECT, ScopeRef.system(system.id), choice.key) }
    }

    override fun toggle(id: String) {
        if (id == "analogToDpad") {
            analogToDpad = !analogToDpad
            val enabled = analogToDpad
            lifecycleScope.launch { settings.set(AppSettings.ANALOG_TO_DPAD, ScopeRef.Global, enabled) }
            refreshMenu()
            return
        }
        val def = when (id) {
            "haptics" -> AppSettings.TOUCH_HAPTICS
            "aim" -> AppSettings.TOUCH_AIM
            else -> return
        }
        saveControl(def, !controlsSnap.value(def, system.id, gameKey))
    }

    /**
     * Grava uma configuração de controle no nível escolhido em "Vale para" e limpa os níveis
     * mais específicos (para a escolha valer de verdade), depois aplica no jogo.
     */
    private fun <T : Any> saveControl(def: com.retroplay.domain.settings.SettingDef<T>, value: T?) {
        val scope = controlsScope
        val narrower = when (scope) {
            ScopeRef.Global -> listOf(ScopeRef.system(system.id), ScopeRef.game(gameKey))
            ScopeRef.system(system.id) -> listOf(ScopeRef.game(gameKey))
            else -> emptyList()
        }
        ioScope.launch {
            settings.set(def, scope, value)
            narrower.forEach { settings.set(def, it, null) }
            val snap = settings.current()
            withContext(Dispatchers.Main) {
                applyTouch(snap)
                if (def == AppSettings.MAPPING) applyMapping(snap)
                refreshMenu()
            }
        }
    }

    private fun applyMapping(snap: SettingsSnapshot) {
        val custom = MappingCodec.decode(snap.value(AppSettings.MAPPING, system.id, gameKey))
        router = InputRouter(
            gamepadMap = MappingCodec.gamepadMap(custom, snap.value(AppSettings.NINTENDO_LAYOUT)),
            remoteMap = if (snap.value(AppSettings.REMOTE_AS_GAMEPAD)) InputRouter.DEFAULT_REMOTE else emptyMap(),
        )
    }

    override fun editPad() {
        editOffsets = padOffsets
        editingPad = true
    }

    override fun remap() {
        remapping = true
    }

    override fun resetRemap() = saveControl(AppSettings.MAPPING, null)

    /** Editor do controle na tela sobre o jogo pausado: arrastar, Salvar, Restaurar, Cancelar. */
    @androidx.compose.runtime.Composable
    private fun PadEditorOverlay() {
        val spec = padSpec ?: run { editingPad = false; return }
        androidx.activity.compose.BackHandler { editingPad = false }
        val look = com.retroplay.feature.game.touch.PadLook(padSkin, padOpacity, androidx.tv.material3.MaterialTheme.colorScheme.primary)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).testTag("pad_editor")) {
            com.retroplay.feature.game.touch.VirtualPadEditor(spec, look, padScale, editOffsets, onChange = { editOffsets = it }, style = padDirection)
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                Text(androidx.compose.ui.res.stringResource(R.string.touch_editor_hint), color = Color.White)
                Text(controlsState().scope, color = Color.White.copy(alpha = 0.7f))
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    com.retroplay.ui.tv.Button(onClick = {
                        saveControl(AppSettings.TOUCH_LAYOUT, com.retroplay.feature.game.touch.PadLayoutCodec.encode(editOffsets).ifEmpty { null })
                        padOffsets = editOffsets
                        editingPad = false
                        flash(getString(R.string.ctl_saved))
                    }, modifier = Modifier.testTag("touch_save")) { Text(androidx.compose.ui.res.stringResource(R.string.save)) }
                    com.retroplay.ui.tv.OutlinedButton(onClick = { editOffsets = emptyMap() }, modifier = Modifier.testTag("touch_reset")) {
                        Text(androidx.compose.ui.res.stringResource(R.string.touch_reset))
                    }
                    com.retroplay.ui.tv.OutlinedButton(onClick = { editingPad = false }, modifier = Modifier.testTag("touch_cancel")) {
                        Text(androidx.compose.ui.res.stringResource(R.string.cancel))
                    }
                }
            }
        }
    }

    override fun toggleFps() {
        showFps = !showFps
        refreshMenu()
    }

    override fun screenshot() {
        val view = retroView ?: return
        capture(view.width, view.height) { bitmap ->
            if (bitmap == null) {
                flash(getString(R.string.screenshot_failed))
                return@capture
            }
            ioScope.launch {
                val ok = runCatching { media.saveImage(mediaBaseName(), bitmap) }.getOrDefault(false)
                withContext(Dispatchers.Main) { feedback(ok); flash(getString(if (ok) R.string.screenshot_saved else R.string.screenshot_failed)) }
            }
        }
    }

    /** Highlight: salva os últimos [seconds] segundos de jogo em Mídia (MP4, sem som). */
    override fun saveHighlight(seconds: Int) {
        val rec = highlights
        if (rec == null) {
            flash(getString(R.string.highlight_off))
            return
        }
        if (rec.availableSeconds < 1) {
            flash(getString(R.string.highlight_unavailable))
            return
        }
        refreshMenu(MenuPage.MAIN)
        ioScope.launch {
            val ok = runCatching { media.saveVideo(mediaBaseName()) { fd -> rec.save(seconds, fd) != null } }.getOrDefault(false)
            withContext(Dispatchers.Main) { feedback(ok); flash(getString(if (ok) R.string.highlight_saved else R.string.highlight_failed)) }
        }
    }

    /** Opção do núcleo (menu do jogo): vale na hora e fica gravada para este jogo. */
    override fun setCoreOption(key: String, value: String) {
        runCatching { retroView?.updateVariables(Variable(key, value)) }
        ioScope.launch { settings.setRaw(AppSettings.coreOptionKey(coreId, key), ScopeRef.game(gameKey), value) }
        val current = menu ?: return
        menu = current.copy(coreOptions = current.coreOptions.map { if (it.key == key) it.copy(current = value) else it })
    }

    override fun exit() {
        exiting = true
        val thumb = lastThumbnail
        ioScope.launch {
            if (autoSave) writeState(SaveSlot.AUTO, thumb, onEmulationThread = true)
            withContext(Dispatchers.Main) {
                // "Sair" leva direto à tela Início (não à página de onde o jogo foi aberto).
                startActivity(
                    android.content.Intent(this@GameActivity, com.retroplay.MainActivity::class.java)
                        .putExtra(com.retroplay.MainActivity.EXTRA_GO_HOME, true)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
                finish()
            }
        }
    }

    private fun setPaused(paused: Boolean) {
        val view = retroView ?: return
        // Congela a emulação (o GL para de chamar step) e silencia o áudio.
        view.renderMode = if (paused) GLSurfaceView.RENDERMODE_WHEN_DIRTY else GLSurfaceView.RENDERMODE_CONTINUOUSLY
        netplay?.setPaused(paused)
        if (paused) highlights?.pause() else highlights?.start()
        view.audioEnabled = audioOn && !(paused && muteInMenu)
    }

    // ================================================================== rewind / acelerar

    private fun startRewindCapture() {
        if (rewindJob != null) return
        rewindJob = ioScope.launch {
            while (isActive) {
                delay(1000L / REWIND_CAPTURES_PER_SECOND)
                val view = retroView ?: continue
                if (!rewindEnabled || menu != null || !gameRunning) continue
                if (rewinding) {
                    rewind.pop()?.let { runCatching { view.unserializeState(it) } } ?: run { rewinding = false }
                } else {
                    runCatching { view.serializeState() }.getOrNull()?.let(rewind::push)
                }
            }
        }
    }

    private fun stopRewind() {
        rewinding = false
    }

    private fun onHotkey(h: Hotkey) {
        when (h) {
            Hotkey.MENU -> openMenu()
            Hotkey.FAST_FORWARD -> {
                speed = if (ffHoldMode || speed == 1) lastFastSpeed else 1
                retroView?.frameSpeed = speed
                flash(if (speed == 1) getString(R.string.speed_normal) else "${speed}x")
            }
            Hotkey.FAST_FORWARD_RELEASE -> if (ffHoldMode) {
                speed = 1
                retroView?.frameSpeed = 1
            }
            Hotkey.REWIND_START -> if (rewindEnabled) rewinding = true else flash(getString(R.string.rewind_disabled_hint))
            Hotkey.REWIND_STOP -> rewinding = false
            Hotkey.QUICK_SAVE -> {
                captureThumbnail { thumb ->
                    val ok = writeState(QUICK_SLOT, thumb, onEmulationThread = true)
                    lifecycleScope.launch { feedback(ok); flash(getString(if (ok) R.string.saved_slot else R.string.save_failed, QUICK_SLOT)) }
                }
            }
            Hotkey.QUICK_LOAD -> lifecycleScope.launch { loadState(QUICK_SLOT, showMessage = true) }
        }
    }

    // ================================================================== entrada

    // dispatchKeyEvent é API pública de Activity; o androidx marca o override como @RestrictTo
    // (falso positivo conhecido). Usamos dispatchKeyEvent para receber as teclas antes de qualquer View.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val view = retroView ?: return super.dispatchKeyEvent(event)
        // Botões de gamepad contam mesmo se o controle (alguns USB/Bluetooth) não se anuncia como gamepad.
        // Alguns controles mandam o Select como "Voltar" sem marcar o evento como gamepad: vale o aparelho.
        val fromGamepad = event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK) ||
            KeyEvent.isGamepadButton(event.keyCode) || isGamepadDevice(event.deviceId)
        // Atalhos usam o botão já remapeado (ex.: controle genérico com Start em BUTTON_10).
        val logical = logicalKey(event.keyCode)
        if (fromGamepad) onPhysicalInput()
        if (menu != null) {
            // Menu aberto: o direcional dá o "tic" de navegação (UiFeel) e o tremor sai neste controle.
            if (event.action == KeyEvent.ACTION_DOWN) {
                UiFeel.lastDeviceId = event.deviceId
                if (event.keyCode in DPAD_KEYS) UiFeel.lastDpadAt = SystemClock.uptimeMillis()
            }
            return super.dispatchKeyEvent(translateForMenu(event))
        }
        // Atalho do menu (padrão Start + Select, em qualquer ordem): vem antes dos outros atalhos.
        if (fromGamepad && event.repeatCount == 0) {
            when (menuCombo.onKey(logical, event.action == KeyEvent.ACTION_DOWN)) {
                MenuCombo.Result.OPEN_MENU -> {
                    // Solta no núcleo os botões que já tinham chegado ao jogo (ex.: Start apertado primeiro).
                    val port = portFor(event.deviceId, true)
                    listOf(KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
                        KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR).forEach { k ->
                        (router.route(k, true) as? InputAction.Forward)?.let { view.sendKeyEvent(KeyEvent.ACTION_UP, it.retroKeyCode, port) }
                    }
                    hotkeys.reset()
                    openMenu()
                    return true
                }
                MenuCombo.Result.CONSUME -> return true
                MenuCombo.Result.NONE -> Unit
            }
        }
        if (fromGamepad && hotkeysEnabled && event.repeatCount == 0) {
            val hotkey = hotkeys.onKey(logical, event.action == KeyEvent.ACTION_DOWN)
            if (hotkey != null) {
                // Solta Select e o botão do atalho no núcleo, para não ficarem "presos".
                val port = ports.portFor(event.deviceId, true)
                view.sendKeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_SELECT, port)
                (router.route(event.keyCode, true) as? InputAction.Forward)?.let { view.sendKeyEvent(KeyEvent.ACTION_UP, it.retroKeyCode, port) }
                onHotkey(hotkey)
                return true
            }
        }
        return when (val action = router.route(event.keyCode, fromGamepad)) {
            is InputAction.Forward -> {
                if (event.repeatCount == 0) {
                    val port = portFor(event.deviceId, fromGamepad)
                    if (action.retroKeyCode in turboButtons) turbo(view, action.retroKeyCode, port, event.action == KeyEvent.ACTION_DOWN)
                    else view.sendKeyEvent(event.action, action.retroKeyCode, port)
                }
                true
            }
            InputAction.Menu -> {
                // Age no "soltar" para o evento não vazar para o menu recém-aberto.
                if (event.action == KeyEvent.ACTION_UP) openMenu()
                true
            }
            InputAction.Ignore -> super.dispatchKeyEvent(event)
        }
    }

    private val gamepadDevices = HashMap<Int, Boolean>()

    /** O aparelho que mandou a tecla é um gamepad/joystick físico? (guardado por id) */
    private fun isGamepadDevice(deviceId: Int): Boolean = gamepadDevices.getOrPut(deviceId) {
        InputDevice.getDevice(deviceId)?.let { d ->
            !d.isVirtual && (d.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                d.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)
        } == true
    }

    /** Tecla "lógica" para os atalhos: o botão do RetroPad depois do remapeamento (Start, Select, L1...). */
    private fun logicalKey(keyCode: Int): Int = MenuCombo.logicalKey(router, keyCode)

    /** Porta do jogador: a escolhida nas Configurações para este controle, ou a ordem de uso. */
    private fun portFor(deviceId: Int, isGamepad: Boolean): Int {
        // Em grupo cada celular é um jogador: tudo vai para a porta local (a rede põe na porta certa).
        if (netplayLaunch != null) return 0
        if (isGamepad && !ports.has(deviceId)) {
            InputDevice.getDevice(deviceId)?.descriptor?.let { portsByDescriptor[it] }?.let { ports.assign(deviceId, it) }
        }
        return ports.portFor(deviceId, isGamepad)
    }

    /** Turbo: enquanto o botão está pressionado, aperta e solta ~10 vezes por segundo. */
    private fun turbo(view: GLRetroView, key: Int, port: Int, down: Boolean) {
        val id = key to port
        turboJobs.remove(id)?.cancel()
        if (!down) {
            view.sendKeyEvent(KeyEvent.ACTION_UP, key, port)
            return
        }
        turboJobs[id] = lifecycleScope.launch {
            var pressed = false
            while (isActive) {
                pressed = !pressed
                view.sendKeyEvent(if (pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, key, port)
                delay(TURBO_HALF_PERIOD_MS)
            }
        }
    }

    /** No menu, o gamepad navega: A = OK, B = Voltar. */
    private fun translateForMenu(e: KeyEvent): KeyEvent {
        val code = when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_DPAD_CENTER
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_MODE -> KeyEvent.KEYCODE_BACK
            else -> return e
        }
        return KeyEvent(e.downTime, e.eventTime, e.action, code, e.repeatCount, e.metaState, e.deviceId, e.scanCode, e.flags, InputDevice.SOURCE_KEYBOARD)
    }

    private var hatX = 0f
    private var hatY = 0f

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val view = retroView
        if (view != null && event.isFromSource(InputDevice.SOURCE_JOYSTICK) && event.action == MotionEvent.ACTION_MOVE) {
            onPhysicalInput()
            val x = event.getAxisValue(MotionEvent.AXIS_X)
            val y = event.getAxisValue(MotionEvent.AXIS_Y)
            val dx = StickToDpad.combine(event.getAxisValue(MotionEvent.AXIS_HAT_X), x, deadzone, analogToDpad)
            val dy = StickToDpad.combine(event.getAxisValue(MotionEvent.AXIS_HAT_Y), y, deadzone, analogToDpad)
            if (menu != null) {
                // Direcional/analógico do gamepad também navega no menu.
                hatToKey(hatX, dx, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
                hatToKey(hatY, dy, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
                hatX = dx; hatY = dy
                return true
            }
            val port = portFor(event.deviceId, isGamepad = true)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, dx, dy, port)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, x, y, port)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ), port)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    @SuppressLint("RestrictedApi")
    private fun hatToKey(old: Float, new: Float, negative: Int, positive: Int) {
        if (old == new) return
        if (new != 0f) UiFeel.lastDpadAt = SystemClock.uptimeMillis()
        fun send(code: Int, action: Int) = super.dispatchKeyEvent(KeyEvent(action, code))
        if (old < 0) send(negative, KeyEvent.ACTION_UP)
        if (old > 0) send(positive, KeyEvent.ACTION_UP)
        if (new < 0) send(negative, KeyEvent.ACTION_DOWN)
        if (new > 0) send(positive, KeyEvent.ACTION_DOWN)
    }

    // ================================================================== ciclo de vida

    override fun onResume() {
        super.onResume()
        if (gameRunning) sessionStart = SystemClock.elapsedRealtime()
        startRewindCapture()
        // Ao voltar (ex.: depois do Home), abre o menu em vez de retomar de surpresa.
        if (gameRunning && menu == null && wasPausedBySystem) openMenu()
        wasPausedBySystem = false
    }

    private var wasPausedBySystem = false

    override fun onDestroy() {
        if (netplay != null) {
            com.swordfish.libretrodroid.LibretroDroid.setNetplayHook(null)
            netplay?.close()
            netplay = null
        }
        if (isFinishing) com.retroplay.diagnostics.GameCrashLog.finishGame(this)
        highlights?.release()
        highlights = null
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        netplay?.setPaused(true)
        highlights?.pause()
        rewindJob?.cancel()
        rewindJob = null
        saveSram()
        if (!gameRunning) return
        if (!exiting) {
            // Botão Home / perda de foco: save automático (a emulação já está parada aqui).
            wasPausedBySystem = true
            if (autoSave) {
                writeState(SaveSlot.AUTO, lastThumbnail, onEmulationThread = false)
                captureThumbnail { thumb -> thumb?.let { saves.writeThumbnail(system.id, fileName, SaveSlot.AUTO, it) } }
            }
        }
        if (gameId > 0 && sessionStart > 0) {
            val played = SystemClock.elapsedRealtime() - sessionStart
            sessionStart = 0
            ioScope.launch { library.addPlayTime(gameId, played) }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /**
     * A emulação já está pausada aqui (o GLRetroView reage ao ON_PAUSE antes do onPause),
     * então lemos a SRAM direto, sem passar pela thread de emulação (evita travar).
     */
    private fun saveSram() {
        // Convidado: a memória é a do jogo do anfitrião; não apaga o save de bateria deste celular.
        if (isGuest) return
        val view = retroView ?: return
        val target = sramFile ?: return
        if (!gameRunning) return
        runCatching {
            val bytes = view.serializeSRAM(useEmulationThread = false)
            if (bytes.isNotEmpty()) {
                val tmp = File(target.parentFile, target.name + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) { target.delete(); tmp.renameTo(target) }
            }
        }.onFailure { Log.e(TAG, "Falha ao salvar SRAM", it) }
    }

    // ================================================================== captura de tela

    /** Captura a tela do jogo e devolve um PNG 4:3 pequeno; [onDone] roda numa thread de fundo. */
    private fun captureThumbnail(onDone: (ByteArray?) -> Unit) {
        capture(THUMB_W, THUMB_H) { bitmap ->
            ioScope.launch {
                if (bitmap == null) return@launch onDone(null)
                // Recorta o centro 4:3 (o jogo fica no meio da tela 16:9) e comprime fora da thread principal.
                val w = bitmap.height * 4 / 3
                val crop = Bitmap.createBitmap(bitmap, (bitmap.width - w) / 2, 0, w, bitmap.height)
                onDone(ByteArrayOutputStream().also { crop.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray())
            }
        }
    }

    private fun capture(width: Int, height: Int, onDone: (Bitmap?) -> Unit) {
        val view = retroView
        if (view == null || view.width == 0 || width <= 0 || height <= 0) return onDone(null)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(view, bitmap, { result -> onDone(if (result == PixelCopy.SUCCESS) bitmap else null) }, Handler(Looper.getMainLooper()))
        } catch (e: IllegalArgumentException) {
            onDone(null)
        }
    }

    /** Nome dos prints e highlights: o nome do jogo. */
    private fun mediaBaseName() = intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName.substringBeforeLast('.')

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun showErrorAndExit(message: String) {
        if (isFinishing) return
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.game_error_title)
            .setMessage(message)
            .setPositiveButton(R.string.ok) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private companion object {
        val DPAD_KEYS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
        const val TAG = "GameActivity"
        const val THUMB_W = 384
        const val THUMB_H = 216
        const val QUICK_SLOT = 9
        const val TURBO_HALF_PERIOD_MS = 50L
        const val REWIND_CAPTURES_PER_SECOND = 6
        /** Orçamento padrão do rewind (Configurações → Emulação na Fase 7). */
        const val REWIND_BUDGET_BYTES = 32L * 1024 * 1024
    }
}
