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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
import com.retroplay.core.common.readUpTo
import com.retroplay.ui.components.TvCanvas
import com.retroplay.ui.components.applyPhoneWindow
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableFloatStateOf
import com.retroplay.domain.profile.Profile
import com.retroplay.domain.settings.ConsoleCoreOptions
import com.retroplay.domain.settings.Ps2Class
import com.retroplay.domain.settings.Ps2Learning
import com.retroplay.domain.settings.Ps2Adaptation
import com.retroplay.domain.settings.Ps2Tuning
import com.retroplay.domain.settings.Ps2Output
import com.retroplay.domain.settings.QualitySuggestion
import com.retroplay.feature.settings.qualityHints
import com.retroplay.feature.settings.qualityNames
import com.retroplay.domain.settings.ConsoleSettings
import com.swordfish.libretrodroid.LibretroDroid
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
import com.retroplay.feature.game.input.PadCenter
import com.retroplay.feature.game.input.PadDevices
import com.retroplay.feature.game.input.PadPrefs
import com.retroplay.feature.game.input.PadProfiles
import com.retroplay.feature.game.input.PadSession
import android.hardware.input.InputManager
import com.retroplay.ui.feel.FeelPrefs
import com.retroplay.ui.feel.UiFeel
import com.retroplay.feature.game.input.InputAction
import com.retroplay.feature.game.input.InputRouter
import com.retroplay.feature.game.input.PortAssigner
import com.retroplay.feature.game.input.GameRumble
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
    @Inject lateinit var httpClient: okhttp3.OkHttpClient

    /** Escopo que sobrevive ao finish(): grava estatísticas e saves mesmo ao sair do jogo. */
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var container: FrameLayout
    private var retroView: GLRetroView? = null
    private lateinit var system: GameSystem
    /** "Continuar jogando" na tela inicial da TV: ligado e de qual perfil (lidos das configurações). */
    @Volatile private var tvContinueOn = false
    @Volatile private var tvContinueProfile = "1"
    private lateinit var fileName: String
    private var coreId = ""
    /** Caminho do jogo aberto (para o widget "Continuar" do celular). */
    private var romPath = ""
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
    /** PS1 com o controle DualShock (dois analógicos); muda pelas opções do console no meio do jogo. */
    private var dualShock = false
    /** O jogo lê analógico: N64, PSP e o PS1 com DualShock. */
    private val analogPad: Boolean get() = system.id in ANALOG_SYSTEMS || dualShock

    // Entrada (reconfigurada pelas Configurações em start()).
    private var router = InputRouter()
    private val ports = PortAssigner()
    private val padSessions = mutableMapOf<Int,PadSession>()
    private val temporaryProfiles = mutableMapOf<Int,PadPrefs>()
    private val padListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId:Int) = updatePadDevices(deviceId, false)
        override fun onInputDeviceRemoved(deviceId:Int) = updatePadDevices(deviceId, true)
        override fun onInputDeviceChanged(deviceId:Int) = updatePadDevices(deviceId, false)
    }
    private var knownPads = emptyMap<Int,com.retroplay.feature.game.input.PadDevice>()
    private var analogToDpad = true
    private var deadzone = 0.5f
    private var turboButtons: Set<Int> = emptySet()
    private val turboJobs = HashMap<Pair<Int, Int>, Job>()
    private var portsByDescriptor: Map<String, Int> = emptyMap()
    private var gameKey = ""

    // Preferências da sessão
    private var discRecovery = false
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
    private var emulationPercent by mutableIntStateOf(0)
    private var fps by mutableIntStateOf(0)
    private var showFps by mutableStateOf(false)
    private var toast by mutableStateOf<String?>(null)

    // ---- jogar com amigos (netplay)
    private var netplayLaunch: com.retroplay.feature.netplay.NetplayLaunch? = null
    private var netplay: com.retroplay.feature.netplay.NetplayGameSession? = null
    private var netplayStatus by mutableStateOf<com.retroplay.feature.netplay.NetplayStatus?>(null)
    private val isGuest: Boolean get() = netplayLaunch?.isHost == false

    // ---- celular como controle (só no app da TV)
    private var remoteServer: com.retroplay.domain.remotepad.RemotePadServer? = null
    /** Último estado recebido de cada celular (vaga) e o que já está apertado no jogo por ele. */
    private val remoteSeen = HashMap<Int, com.retroplay.domain.remotepad.RemoteInput>()
    private val remoteSent = HashMap<Int, com.retroplay.domain.remotepad.RemoteInput>()
    // HandlerCompat: Handler.createAsync só existe a partir do Android 9 (no 8 fechava o jogo).
    private val remoteHandler by lazy { androidx.core.os.HandlerCompat.createAsync(android.os.Looper.getMainLooper()) }

    private var speed = 1
        set(value) {
            if (field != value && isPs2) ps2Epoch++
            field = value
        }
    private var lastFastSpeed = 2
    private var shader = ShaderChoice.DEFAULT
    /** Gráficos (Original, Nítido, HD, Retrô) e se estão no Automático (pela força do aparelho). */
    private var graphics = com.retroplay.domain.settings.GraphicsMode.SHARP
    private var graphicsAuto = true
    private val deviceTier by lazy { DeviceStrength.tier(this) }

    /** PS2: classe do aparelho pela placa de vídeo (lida ao abrir o jogo). */
    private var ps2Chip: com.retroplay.domain.settings.Ps2Class? = null
    /** PS2: classe em uso neste jogo (a aprendida aqui, senão a do aparelho) e o que já foi aprendido. */
    private var ps2Base: com.retroplay.domain.settings.Ps2Class? = null
    private var ps2Memories: com.retroplay.feature.game.perf.Ps2Memories? = null
    private var ps2Memory = com.retroplay.domain.settings.Ps2Memory()
    private var ps2FirstTime = false
    /** PS2: BIOS da região do disco (null = o núcleo escolhe). */
    private var ps2Bios: String? = null
    /** PS2: ajustes de tela larga no lugar (`pcsx2/resources/patches.zip`, vêm no APK); sem eles o WIDE só esticaria. */
    private var ps2Patches = false
    /** PS2 aberto direto do seletor (SAF), sem cópia. */
    private var ps2Direct: com.retroplay.feature.game.perf.Ps2Launch.Direct? = null

    /** Aparelho esquentando (ou no modo de jogo "economia de bateria" do Android). */
    private var deviceHot = false
    private var heat: com.retroplay.feature.game.perf.DeviceHeat? = null
    private var perfBoost: com.retroplay.feature.game.perf.PerfBoost? = null
    private var displayPace: com.retroplay.feature.game.perf.DisplayPace? = null
    /** Resposta instantânea: quadros adiantados escolhidos para este jogo (0 = desligada). */
    private var runAheadFrames = 0
    /** Conquistas do RetroAchievements nesta partida (null = desligadas). */
    private var achievements: com.retroplay.feature.game.achievements.GameAchievements? = null
    /** Modo desafio valendo: sem carregar estado, voltar no tempo nem trapaças. */
    private val hardcoreOn: Boolean get() = achievements?.hardcore == true
    private val isPs2: Boolean get() = ::system.isInitialized && system.id == SystemRegistry.Ids.PLAYSTATION_2

    /** PS2 (ARMSX2) desenhando em Vulkan, com a proteção que volta para OpenGL se falhar. */
    private var vulkanOn = false
    private var vulkanGate: com.retroplay.feature.game.perf.VulkanGate? = null
    private var vulkanSettled = false
    private var vulkanForced = false
    /** TV de tubo: liga a animação ao abrir ([tubePowerOn]) e se ela está na tela agora. */
    private var tubePowerOn = false
    private var tubeShowing by mutableStateOf(false)
    private var aspect = AspectChoice.ORIGINAL

    // ---- central de controles (menu do jogo)
    /** Onde as mudanças de controle são gravadas: este jogo, este console (padrão) ou todos. */
    private var controlsScope: ScopeRef = ScopeRef.Global
    private var controlsSnap = SettingsSnapshot()
    private var padAim by mutableStateOf(false)
    /** Tela de botões combinados aberta, e os botões marcados nela. */
    private var editingCombos by mutableStateOf(false)
    private var comboPick by mutableStateOf<List<com.retroplay.domain.system.ConsoleButton>>(emptyList())
    /** Modelo Corrida (volante e pedal), ou null no controle clássico. */
    private var padRacing by mutableStateOf<com.retroplay.feature.game.touch.RacingSetup?>(null)
    /** Modelo Tiro (analógico que nasce onde toca e botão de tiro que mira), ou null. */
    private var padShooter by mutableStateOf<com.retroplay.feature.game.touch.ShooterSetup?>(null)
    private var padSoccer by mutableStateOf<com.retroplay.feature.game.touch.SoccerSetup?>(null)
    /** Sensibilidade do giroscópio na mira do modelo Tiro. */
    private var padGyroSens by mutableStateOf(com.retroplay.domain.input.GyroSensitivity.MEDIUM)
    /** O aparelho tem giroscópio (mira girando o aparelho). */
    private var motionZone by mutableStateOf(com.retroplay.domain.input.MotionZone.MEDIUM)
    private val hasWheel by lazy {
        com.retroplay.feature.game.touch.wheelAvailable(getSystemService(android.hardware.SensorManager::class.java))
    }
    private var lastGyroMode = "always"
    private var motionSaving = false
    private var padTilt by mutableStateOf(false)
    private val accelerometer by lazy {
        getSystemService(android.hardware.SensorManager::class.java)?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) != null
    }
    private fun toggleMotion() {
        if (motionSaving) return
        val race = padRacing != null
        val shoot = padShooter != null
        val available = when { race -> hasWheel; shoot -> hasGyro; else -> accelerometer }
        if (!available) {
            android.widget.Toast.makeText(this, if (shoot) R.string.motion_no_gyro else R.string.motion_unavailable, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val def = when {
            race -> AppSettings.TOUCH_STEER_MODE
            shoot -> AppSettings.TOUCH_GYRO_AIM
            else -> AppSettings.TOUCH_TILT
        }
        val before = controlsSnap.value(def, system.id, gameKey)
        val enable = when { race -> before != "tilt"; shoot -> before == "off" || padShooter?.aim == com.retroplay.domain.input.AimTarget.OFF; else -> !padTilt }
        if (shoot && !enable) lastGyroMode = before
        val after = when {
            race -> if (enable) "tilt" else "slide"
            !enable -> "off"
            shoot -> lastGyroMode
            else -> "on"
        }
        motionSaving = true
        lifecycleScope.launch {
            try {
                if (shoot && enable && padShooter?.aim == com.retroplay.domain.input.AimTarget.OFF)
                    settings.set(AppSettings.TOUCH_AIM_TARGET, ScopeRef.game(gameKey), "auto")
                settings.set(def, ScopeRef.game(gameKey), after)
                val visible = padVisible
                applyTouch(settings.current())
                padVisible = visible
                refreshMenu()
                if (menu == null) flash(getString(if (race && enable) R.string.motion_center else if (enable) R.string.motion_on else R.string.motion_off))
            } catch (_: java.io.IOException) {
                flash(getString(R.string.motion_error))
            } finally { motionSaving = false }
        }
    }

    private val hasGyro by lazy {
        getSystemService(android.hardware.SensorManager::class.java)?.getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null
    }
    /** Tiro automático no botão de tiro (usa o turbo). */
    private var padAutofire = false
    /** "Mirar e atirar" automático apertado agora: o tiro dele vai com turbo. */
    private var padAimAuto = false
    /** Botões que ficam presos com um toque; [padHeld] = os presos agora (desenhados apertados). */
    private var padHold = com.retroplay.domain.input.HoldToggles(emptySet())
    private var padHeld by mutableStateOf<Set<com.retroplay.domain.system.RetroPadButton>>(emptySet())
    /** Botões da tela enviados ao jogo agora (com os presos). */
    private var padSent: Set<com.retroplay.domain.system.RetroPadButton> = emptySet()
    /** Tela "Segurar com um toque" aberta. */
    private var editingHold by mutableStateOf(false)
    /** Laboratório do controle (Ajustes avançados). */
    private var padLab by mutableStateOf(false)
    private var labText by mutableStateOf("")
    /** Dicas de 3 segundos do modelo Corrida (volante, pedal), ou null. */
    private var padHints by mutableStateOf<Pair<String, String>?>(null)
    /** Pergunta "Parece um jogo de corrida/tiro..." na tela (o modelo sugerido), ou null. */
    /** Pulso por quadro do volante nos consoles só digitais. */
    private val steerPulse = com.retroplay.domain.input.PulseModulator()
    private var pulseOut = 0
    /** Mira fina nos botões de ação (PSP): △○✕□ pulsando por quadro, e os que estão apertados agora. */
    private val faceAim = com.retroplay.domain.input.FaceAimPulse()
    private var faceOut = emptySet<com.retroplay.domain.system.RetroPadButton>()
    /** Atraso medido (laboratório): hora do último toque e do envio ao núcleo (uptime, ms). */
    private var touchAt = 0L
    private var waitingFrame = false
    private val dispatchMs = ArrayDeque<Long>()
    private val frameMs = ArrayDeque<Long>()
    private var editingPad by mutableStateOf(false)
    private var editOffsets by mutableStateOf<Map<String, Pair<Float, Float>>>(emptyMap())
    /** Ficha de cada botão (tamanho, formato, transparência, nome): a em uso e a do editor aberto. */
    private var padLooks by mutableStateOf<Map<String, com.retroplay.feature.game.touch.ButtonLook>>(emptyMap())
    private var editLooks by mutableStateOf<Map<String, com.retroplay.feature.game.touch.ButtonLook>>(emptyMap())
    /** Botão escolhido no editor (ficha aberta), ou null. */
    private var editSelected by mutableStateOf<String?>(null)
    /** Botões criados no editor: os em uso e os do editor aberto; a ficha "o que ele faz" aberta (botão, se é novo). */
    private var padCustoms by mutableStateOf<List<com.retroplay.domain.input.CustomButton>>(emptyList())
    private var editCustoms by mutableStateOf<List<com.retroplay.domain.input.CustomButton>>(emptyList())
    private var editCustomSheet by mutableStateOf<Pair<com.retroplay.domain.input.CustomButton, Boolean>?>(null)
    /** Faz os botões criados funcionarem (turbo, sequência, prender); [customOut] = o que eles apertam agora. */
    private val customRunner = com.retroplay.domain.input.CustomButtonRunner()
    private var customOut = emptySet<com.retroplay.domain.system.RetroPadButton>()
    private var padCustomHeld by mutableStateOf<Set<String>>(emptySet())
    /** Desfazer do editor: posições, fichas, escondidos e botões criados antes de cada mudança. */
    private data class EditSnap(val offsets: Map<String, Pair<Float, Float>>, val looks: Map<String, com.retroplay.feature.game.touch.ButtonLook>, val hidden: Set<String>, val customs: List<com.retroplay.domain.input.CustomButton>)
    private val editUndo = ArrayDeque<EditSnap>()
    private var editUndoSize by mutableIntStateOf(0)
    /** Botões escondidos da tela (do modelo em uso) e os do editor aberto. */
    private var padHidden by mutableStateOf<Set<String>>(emptySet())
    /** "A pé / no carro": rótulo do botão na tela (null = sem o botão) e se está no carro (null = ainda não trocou). */
    private var padVehicle by mutableStateOf<String?>(null)
    private var padInCar: Boolean? = null
    private var vehicleLatch = false
    private var editHidden by mutableStateOf<Set<String>>(emptySet())
    /** Tela "Botões na tela" aberta. */
    private var editingHidden by mutableStateOf(false)
    private var remapping by mutableStateOf(false)
    private val fpsCounter = FpsCounter()

    // ---- rewind
    private var rewindEnabled = false
    private var rewind = RewindBuffer(REWIND_BUDGET_BYTES)
    private var rewindJob: Job? = null
    private var rewinding = false
        set(value) {
            if (field != value && isPs2) ps2Epoch++
            field = value
        }

    /** Última miniatura capturada (ao abrir o menu), usada nos saves. */
    @Volatile private var lastThumbnail: ByteArray? = null

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.retroplay.diagnostics.AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        knownPads=PadDevices.list().associateBy { it.id }
        getSystemService(InputManager::class.java)?.registerInputDeviceListener(padListener,null)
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
        romPath = romUri
        gameKey = GameKey.of(sys.id, intent.getStringExtra(GameLauncher.EXTRA_FILE_NAME) ?: romUri.substringAfterLast('/'))
        fileName = intent.getStringExtra(GameLauncher.EXTRA_FILE_NAME) ?: romUri.substringAfterLast('/')
        gameId = intent.getLongExtra(GameLauncher.EXTRA_GAME_ID, -1)
        controlsScope = ScopeRef.system(sys.id)
        netplayLaunch = com.retroplay.feature.netplay.NetplayLaunch.decode(intent.getStringExtra(com.retroplay.feature.netplay.NetplayLaunch.EXTRA))
        // Convidado: o jogo vem do anfitrião (estado dele); não carrega save próprio.
        discRecovery = netplayLaunch == null && (isPs2 || system.id == SystemRegistry.Ids.PLAYSTATION) &&
            intent.getBooleanExtra(GameLauncher.EXTRA_DISC_RECOVERY, false)
        val loadSlot = if (isGuest || discRecovery) -1 else intent.getIntExtra(GameLauncher.EXTRA_LOAD_SLOT, -1)
        lifecycleScope.launch { start(romUri, loadSlot) }
    }

    private suspend fun start(romUri: String, loadSlot: Int) {
        val core = system.cores.first { it.id == coreId }
        val installed = coreRepository.installed(core)
        if (installed == null) {
            showErrorAndExit(getString(R.string.game_error_core_missing, core.displayName))
            return
        }
        val systemDir = File(filesDir, "system").apply { mkdirs() }
        if (ConsoleSettings.quality(system.id) != null) deviceHot = batteryGameMode()
        if (system.id == SystemRegistry.Ids.PLAYSTATION_2) {
            // Tela larga real: os ajustes por jogo do PCSX2 vêm no APK e vão para a pasta do núcleo.
            ps2Patches = withContext(Dispatchers.IO) {
                com.retroplay.feature.game.perf.Ps2Launch.installPatches(this@GameActivity, systemDir, com.retroplay.BuildConfig.VERSION_CODE)
            }
            ps2Chip = withContext(Dispatchers.IO) {
                runCatching { com.retroplay.domain.settings.Ps2Tuning.classify(com.retroplay.feature.game.perf.ChipProbe.read(this@GameActivity)) }.getOrNull()
            }
            // O ARMSX2 não roda sem a BIOS do console: avisa (e oferece o Play!, que roda sem ela).
            if (coreId == "armsx2" && withContext(Dispatchers.IO) { library.observeBios().first().none { it.system == system.id } }) {
                showErrorAndExit(getString(R.string.ps2_bios_needed), fixOtherCore(romUri) ?: fixHelp(HELP_FILES))
                return
            }
            ps2ChdTip()
        }
        // PSP: o PPSSPP precisa das fontes e atlas dele (baixados uma vez).
        if (system.id == SystemRegistry.Ids.PSP && !PspSystemFiles.present(systemDir)) {
            flash(getString(R.string.psp_files_downloading))
            if (!PspSystemFiles.ensure(systemDir, httpClient)) {
                showErrorAndExit(getString(R.string.psp_files_failed), fixRetry())
                return
            }
        }
        isArcade = system.identification == IdentificationStrategy.ARCADE_ROMSET
        val warnings = mutableListOf<ArcadeWarning>()
        var patchNote: String? = null
        val prepared = try {
            if (isArcade) {
                // Neo Geo: BIOS e romset "pai" precisam estar onde o FBNeo procura.
                val check = withContext(Dispatchers.IO) {
                    ArcadeLaunch.check(system, fileName, dat, library.observeGames(system.id).first(), library.observeBios().first(), coreId)
                }
                when (check) {
                    ArcadeCheck.BiosMissing -> { showErrorAndExit(getString(R.string.neogeo_bios_missing), fixHelp(HELP_FILES)); return }
                    is ArcadeCheck.BiosWrongVersion -> {
                        val name = system.cores.firstOrNull { it.id == check.core }?.displayName ?: check.core
                        showErrorAndExit(
                            getString(
                                if (check.core == "fbneo") R.string.neogeo_bios_wrong_fbneo else R.string.neogeo_bios_wrong_version,
                                check.biosFile, name,
                            ),
                            fixHelp(HELP_FILES),
                        )
                        return
                    }
                    is ArcadeCheck.ParentMissing -> { showErrorAndExit(getString(R.string.neogeo_parent_missing, check.parent + ".zip"), fixHelp(HELP_FILES)); return }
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
                    val isPs2Disc = system.id == SystemRegistry.Ids.PLAYSTATION_2
                    val disc = if (fileName.substringAfterLast('.').lowercase() in setOf("zip", "7z")) {
                        prepareDiscArchive(romUri)
                    } else if (isPs2Disc && coreId == "armsx2") {
                        // PS2 do seletor (SAF): o núcleo lê direto do arquivo (sem copiar gigabytes).
                        // Pasta comum: disco 1 de um jogo de vários discos abre com a lista (.m3u).
                        com.retroplay.feature.game.perf.Ps2Launch.openDirect(contentResolver, romUri, fileName, cacheDir)
                            ?.also { ps2Direct = it; File(cacheDir, "rom-run").listFiles()?.forEach { f -> f.delete() } }?.path
                            ?: romPreparer.prepareDisc(romUri, fileName).let { f ->
                                if (FileAccess.needsCopy(romUri)) f
                                else com.retroplay.feature.game.perf.Ps2Launch.discSetPlaylist(f, cacheDir) ?: f
                            }
                    } else {
                        romPreparer.prepareDisc(romUri, fileName)
                    }
                    if (isPs2Disc && coreId == "armsx2") ps2Bios = runCatching { choosePs2Bios(disc, biosDir) }.getOrNull()
                    if (isPs2Disc && coreId == "play" && disc.extension.lowercase() in setOf("iso", "cso")) {
                        ps2Serial = runCatching { com.retroplay.feature.game.perf.Ps2Launch.serial(
                            java.io.FileInputStream(disc).channel, disc.name) }.getOrNull()
                    }
                    disc
                }
            } else {
                withContext(Dispatchers.IO) {
                    val rom = romPreparer.prepare(romUri, fileName, system.extensions, extractArchives = true)
                    // Tradução/correção ao lado do jogo ("Jogo.ips"): aplicada numa cópia; o jogo fica intacto.
                    val patch = if (netplayLaunch == null) runCatching { romPreparer.findPatch(romUri, fileName) }.getOrNull() else null
                    if (patch == null) rom else try {
                        romPreparer.applyPatch(rom, patch).also { patchNote = getString(R.string.patch_applied, patch.fileName) }
                    } catch (e: com.retroplay.domain.patch.PatchException) {
                        patchNote = getString(
                            when (e.reason) {
                                com.retroplay.domain.patch.PatchException.Reason.WRONG_GAME -> R.string.patch_wrong_game
                                com.retroplay.domain.patch.PatchException.Reason.UNSUPPORTED -> R.string.patch_unsupported
                                com.retroplay.domain.patch.PatchException.Reason.CORRUPTED -> R.string.patch_corrupted
                            },
                            patch.fileName,
                        )
                        rom
                    } catch (e: OutOfMemoryError) {
                        patchNote = getString(R.string.patch_unsupported, patch.fileName)
                        rom
                    } catch (e: java.io.IOException) {
                        patchNote = getString(R.string.patch_corrupted, patch.fileName)
                        rom
                    }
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
                when (e.reason) {
                    RomPrepareException.Reason.NO_SPACE -> fixStorage()
                    RomPrepareException.Reason.NOT_FOUND -> fixHelp(HELP_ADD_GAMES)
                    else -> fixHelp(HELP_PROBLEMS)
                },
            )
            return
        }
        // Rede de segurança: um .zip/.7z identificado como PlayStation pelo nome, mas com um disco de
        // PSP dentro (o app só vê o disco depois de extrair). Corrige o console na biblioteca e pede
        // para abrir de novo (o jogo então abre no PPSSPP, reaproveitando a extração).
        if (system.id == SystemRegistry.Ids.PLAYSTATION && fileName.substringAfterLast('.').lowercase() in setOf("zip", "7z") &&
            withContext(Dispatchers.IO) { isPspDisc(prepared) }
        ) {
            if (gameId > 0) withContext(Dispatchers.IO) { runCatching { library.assignSystem(gameId, SystemRegistry.Ids.PSP) } }
            showErrorAndExit(getString(R.string.disc_is_psp), fixOpenAsPsp(romUri))
            return
        }
        patchNote?.let { flash(it, millis = 5_000) }
        warnings.forEach { w ->
            flash(getString(if (w == ArcadeWarning.LOW_MEMORY) R.string.neogeo_low_memory else R.string.neogeo_bios_incomplete))
        }
        // Cada perfil tem seus saves (de bateria e save states); o perfil 1 usa as pastas originais.
        val profileId = settings.current().value(AppSettings.ACTIVE_PROFILE).toLongOrNull() ?: Profile.DEFAULT_ID
        saves = allSaves.forProfile(profileId)
        val savesDir = File(filesDir, listOfNotNull("saves", Profile.dirName(profileId), system.id.value).joinToString("/")).apply { mkdirs() }
        val sram = File(savesDir, fileName.substringBeforeLast('.') + ".srm").also { sramFile = it }
        // PS2: cartões de memória dentro dos saves do perfil (entram no backup; cada perfil com os seus).
        if (isPs2 && coreId == "armsx2") withContext(Dispatchers.IO) {
            runCatching { com.retroplay.feature.game.perf.Ps2Launch.linkMemcards(systemDir, savesDir) }
                .onFailure { Log.w(TAG, "Cartões de memória do PS2 na pasta comum", it) }
        }
        // Texturas HD (N64 e PSP): pacote ao lado do jogo vai para onde o núcleo procura.
        val snap = settings.current()
        if (com.retroplay.domain.patch.TexturePacks.supports(system.id) &&
            (system.id != SystemRegistry.Ids.PSP || (!snap.value(AppSettings.LOW_POWER) &&
                snap.value(ConsoleSettings.PSP_QUALITY, system.id, gameKey) != "light"))) {
            val note = runCatching { stageTextures(prepared, systemDir, savesDir, romUri) }.getOrElse { getString(R.string.textures_failed) }
            note?.let { flash(it, millis = 5_000) }
        }
        val sramBytes = withContext(Dispatchers.IO) { sram.takeIf { it.isFile }?.readBytes() }
        if (isPs2 && !discRecovery && netplayLaunch == null) {
            val detected = ps2Chip ?: Ps2Tuning.fromTier(deviceTier)
            if (ps2Learns(snap)) {
                ps2Profile = withContext(Dispatchers.IO) {
                    runCatching { com.retroplay.feature.store.Ps2Profiles.lookup(filesDir, fileName, ps2Serial) }.getOrNull()
                }?.takeIf { it.accepts(detected, true, discRecovery, netplayLaunch != null) }
            }
        }
        if (isPs2 && !discRecovery && coreId == "armsx2") chooseVulkan()
        if (isPs2 && !discRecovery && netplayLaunch == null) {
            val coreKey = installed.sha256.ifBlank { installed.version } +
                (ps2Profile?.let { "|profile1|${it.mode}|${it.serial}|${it.target}" } ?: "")
            ps2LearnKey = Ps2Learning.identity(coreId, coreKey,
                ps2Serial, romUri, ps2Direct?.size ?: prepared.length())
            rememberPs2()
        }
        applySettings(snap)

        // Registro do fechamento: se o núcleo cair, o motivo e as mensagens dele vão para o registro de erros.
        withContext(Dispatchers.IO) {
            com.retroplay.diagnostics.GameCrashLog.collect(this@GameActivity)
            com.retroplay.diagnostics.GameCrashLog.startGame(
                this@GameActivity,
                "${system.displayName} · núcleo ${core.displayName} (${coreId}) · ${fileName} · ${(ps2Direct?.size ?: prepared.length()) / (1024 * 1024)} MB",
                // Se o jogo fechar sozinho, a Início oferece voltar de onde parou (não no Jogar com amigos).
                recovery = if (netplayLaunch != null) null else com.retroplay.diagnostics.GameCrashLog.Recovery(
                    system = system.id.value, core = coreId, rom = romUri, fileName = fileName,
                    title = intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName, gameId = gameId,
                ),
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
        // Conquistas: só no jogo solo, com a conta conectada e um arquivo de verdade no aparelho.
        // (Antes do núcleo abrir: o motor liga a memória do console logo depois de carregar o jogo.)
        if (netplayLaunch == null && !discRecovery && ps2Direct == null) {
            val account = withContext(Dispatchers.IO) { com.retroplay.feature.achievements.AchievementsAccount.read(this@GameActivity) }
            val ra = com.retroplay.feature.game.achievements.GameAchievements(this, httpClient, lifecycleScope) { reset() }
            if (ra.prepare(system.id, prepared, account)) {
                achievements = ra
                if (ra.hardcore) rewindEnabled = false
            }
        }
        val data = GLRetroViewData(this).apply {
            coreFilePath = installed.libraryPath
            val direct = ps2Direct
            if (direct != null) {
                gameVirtualFiles = listOf(com.swordfish.libretrodroid.VirtualFile(direct.path.absolutePath, direct.descriptor))
            } else {
                gameFilePath = prepared.absolutePath
            }
            systemDirectory = systemDir.absolutePath
            savesDirectory = savesDir.absolutePath
            saveRAMState = sramBytes
            shader = shaderConfig(this@GameActivity.shader)
            preferLowLatencyAudio = snap.value(AppSettings.AUDIO_LATENCY) == "low"
            // Vibração do jogo (DualShock, Rumble Pak): vai ao controle, ao celular-controle ou ao próprio celular.
            rumbleEventsEnabled = true
            // "Modo de baixo consumo": não redesenha quadros repetidos.
            skipDuplicateFrames = !discRecovery && ConsoleSettings.quality(system.id) == null &&
                snap.value(AppSettings.LOW_POWER)
            variables = coreVariables(snap)
            vulkan = vulkanOn
            pacePs2 = isPs2 && !discRecovery && netplayLaunch == null
        }
        val view = GLRetroView(this, data).apply { isFocusable = false }
        // Proporção escolhida pelo jogador (vale em qualquer núcleo).
        CoreAspect.override(aspect).let { (mode, value) -> view.setAspectOverride(mode, value) }
        retroView = view
        if (isPs2 && (autoPs2Output(snap) || lightPs2Output(snap))) {
            view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updatePs2Output() }
        }
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        container.addView(overlay().also(::touchReady), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        lifecycle.addObserver(view)

        lifecycleScope.launch {
            view.getGLRetroErrors().collect { code ->
                // Vulkan não abriu: lembra neste aparelho e reabre o jogo em OpenGL.
                if (vulkanOn && code == GLRetroView.ERROR_VULKAN) vulkanFailed(core, romUri)
                else showErrorAndExit(getString(errorMessage(code)), errorFix(code, romUri))
            }
        }
        lifecycleScope.launch {
            view.getRumbleEvents().collect { e -> onRumble(e.port, maxOf(e.strengthWeak, e.strengthStrong)) }
        }
        lifecycleScope.launch {
            view.getGLRetroEvents().filterIsInstance<GLRetroView.GLRetroEvents.FrameRendered>().first()
            gameRunning = true
            // TV de tubo: a tela acende como uma TV antiga por cima do jogo que já começou.
            if (tubePowerOn && !tubeShowing) {
                tubeShowing = true
                if (audioOn) TubeStatic.play()
            }
            ioScope.launch { runCatching {
                com.retroplay.Usage.record(this@GameActivity, settings.current().value(AppSettings.SHARE_COUNTS), "play", system.id.value, fileName)
            } }
            sessionStart = SystemClock.elapsedRealtime()
            startSafetySaves()
            startPerformance(view)
            startRunAhead()
            // Celular de 90/120 Hz: a tela passa a 60 Hz durante o jogo (movimento liso). TV: não mexe.
            if (!DeviceKind.isTv(this@GameActivity)) {
                displayPace = com.retroplay.feature.game.perf.DisplayPace(this@GameActivity) { LibretroDroid.setScreenRefreshRate(it) }
                    .also { it.start(LibretroDroid.contentFps()) }
            }
            suggestGraphics(snap)
            if (vulkanOn) watchVulkan(core, romUri)
            if (isPs2 && !discRecovery && netplayLaunch == null) watchPs2Speed()
            // PS2: gravar highlights (cópia de tela + vídeo) só onde sobra força.
            if (highlightsOn && (!isPs2 || ps2RecordingClass(snap) == Ps2Class.STRONG)) {
                // Jogos de pixel: altura em múltiplo exato das linhas do jogo (pixels quadradinhos).
                val lines = com.retroplay.domain.settings.Graphics.pixelLines(system.id)
                val h = com.retroplay.domain.settings.Graphics.highlightHeight(lines, HighlightRecorder.heightFor(this@GameActivity))
                highlights = HighlightRecorder(view, h, pixel = lines > 0, findBorders = { shader != ShaderChoice.TV }).also {
                    if (menu == null && (!isPs2 || Ps2Learning.captureAllowed(true, deviceHot, ps2Limited))) it.start()
                }
            }
            // Jogos de vários discos (.m3u): o menu ganha "Trocar disco".
            // (Consulta a thread de emulação: fora da thread da tela.)
            if (system.identification == IdentificationStrategy.DISC_SERIAL) ioScope.launch {
                val info = runCatching { view.getAvailableDisks() to view.getCurrentDisk() }.getOrNull()
                withContext(Dispatchers.Main) { info?.let { (n, c) -> discs = n.coerceAtLeast(1); currentDisc = c.coerceAtLeast(0) } }
            }
            padType?.let { applyPadType(view, it) }
            view.audioEnabled = audioOn
            if (!discRecovery) loadCheats(view)
            // Começou de um estado salvo: o modo desafio não aceita, a partida vale no modo normal.
            if (loadSlot >= 0 && hardcoreOn) {
                achievements?.leaveHardcore()
                flash(getString(R.string.ra_left_hardcore), 4_000)
            }
            achievements?.start { menu != null }
            if (snap.value(AppSettings.PHONE_PAD)) startRemotePads()
            // Guarda a lista de opções do núcleo para a tela de Configurações.
            ioScope.launch { runCatching { coreOptionsCache.save(coreId, currentCoreOptions()) } }
            if (gameId > 0) ioScope.launch { library.recordPlayStarted(gameId, System.currentTimeMillis()) }
            // "Continuar do save": carrega o estado pedido; senão, auto-load (se ligado).
            when {
                loadSlot >= 0 -> loadState(loadSlot, showMessage = false)
                !isGuest && !discRecovery && !hardcoreOn && snap.value(AppSettings.AUTO_LOAD, system.id, gameKey) && saves.read(system.id, fileName, SaveSlot.AUTO) != null ->
                    loadState(SaveSlot.AUTO, showMessage = false)
            }
        }
        lifecycleScope.launch {
            var lastUpdate = 0L
            var lastPs2Frames = 0L
            view.getGLRetroEvents().filterIsInstance<GLRetroView.GLRetroEvents.FrameRendered>().collect {
                pulseFrame()
                val now = System.nanoTime()
                if (isPs2 || system.id == SystemRegistry.Ids.PLAYSTATION || system.id == SystemRegistry.Ids.PSP) {
                    if (!showFps) lastUpdate = 0L
                    else if (now - lastUpdate >= 1_000_000_000L) {
                        val count = LibretroDroid.framesRun()
                        if (lastUpdate > 0 && now - lastUpdate < 2_500_000_000L) {
                            fps = (((count - lastPs2Frames) * 1e9 / (now - lastUpdate)) + 0.5).toInt().coerceAtLeast(0)
                        }
                        val hz = LibretroDroid.contentFps()
                        emulationPercent = if (lastUpdate > 0 && now - lastUpdate < 2_500_000_000L && hz in 20.0..120.0)
                            (((count - lastPs2Frames) * 1e11 / (now - lastUpdate) / hz) + 0.5).toInt().coerceIn(0, 999) else 0
                        lastPs2Frames = count
                        lastUpdate = now
                    }
                } else {
                    val value = fpsCounter.onFrame(now)
                    if (showFps && now - lastUpdate > 500_000_000L) {
                        fps = value
                        lastUpdate = now
                    }
                }
            }
        }
    }

    /** Aplica as configurações (global → console → jogo) a esta sessão. */
    private fun applySettings(snap: SettingsSnapshot) {
        FeelPrefs.apply(FeelPrefs.of(snap))
        // Com PIN de família, nada de atalhos na tela inicial (o PIN fica sempre no caminho).
        tvContinueOn = snap.value(AppSettings.TV_CONTINUE) && snap.value(AppSettings.PARENTAL_PIN).isEmpty()
        tvContinueProfile = snap.activeProfile
        val sys = system.id
        graphicsAuto = snap.value(AppSettings.GRAPHICS, sys, gameKey) == "auto"
        graphics = com.retroplay.domain.settings.Graphics.resolve(snap, sys, gameKey, deviceTier)
        shader = when (com.retroplay.domain.settings.Graphics.shader(snap, sys, gameKey, deviceTier)) {
            "crt" -> ShaderChoice.CRT
            "tv" -> ShaderChoice.TV
            "lcd" -> ShaderChoice.LCD
            "sharp" -> ShaderChoice.SHARP
            "smooth" -> ShaderChoice.SMOOTH
            else -> ShaderChoice.DEFAULT
        }
        tubePowerOn = com.retroplay.domain.settings.TubeTv.powerOn(snap.value(AppSettings.TV_POWER_ON), shader.key)
        aspect = AspectChoice.of(snap.value(AppSettings.ASPECT, sys, gameKey))
        showFps = snap.value(AppSettings.SHOW_FPS)
        val light = ConsoleSettings.quality(sys)?.let { snap.value(it, sys, gameKey) == "light" } == true
        highlightsOn = !light && !discRecovery && snap.value(AppSettings.HIGHLIGHTS)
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
        portsByDescriptor = MappingCodec.decodePorts(snap.value(AppSettings.PORTS))
        lastFastSpeed = snap.value(AppSettings.FF_SPEED, sys, gameKey).toInt()
        ffHoldMode = snap.value(AppSettings.FF_MODE) == "hold"
        rewindEnabled = snap.value(AppSettings.REWIND, sys, gameKey)
        runAheadFrames = com.retroplay.domain.settings.RunAhead.frames(sys, snap.value(AppSettings.RUN_AHEAD, sys, gameKey), netplayLaunch != null)
        rewind = RewindBuffer(snap.value(AppSettings.REWIND_MB).toLong() * 1024 * 1024)
        autoSave = !discRecovery && snap.value(AppSettings.AUTO_SAVE, sys, gameKey)
        slotCount = snap.value(AppSettings.SLOTS).toInt()
        // PS2: cada ponto de volta é um estado inteiro do console (dezenas de MB): sem voltar no tempo.
        if (isPs2 || discRecovery || light) rewindEnabled = false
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
        padSkin = com.retroplay.feature.game.touch.PadSkins.of(com.retroplay.feature.game.touch.PadStyle.of(snap.value(AppSettings.TOUCH_STYLE, sys, gameKey)), sys)
        padScale = snap.value(AppSettings.TOUCH_SIZE, sys, gameKey).toInt() / 100f
        padDirection = com.retroplay.feature.game.touch.DirectionStyle.resolve(
            snap.value(AppSettings.TOUCH_DPAD, sys, gameKey),
            stick = com.retroplay.feature.game.touch.PadSkins.forSystem(sys)?.stick == true,
        )
        padOffsets = com.retroplay.feature.game.touch.PadLayoutCodec.decode(snap.value(layoutDef(snap), sys, gameKey))
        padHidden = com.retroplay.feature.game.touch.VirtualPadModel.decodeHidden(snap.value(hiddenDef(snap), sys, gameKey))
        padLooks = com.retroplay.feature.game.touch.ButtonLookCodec.decode(snap.value(looksDef(snap), sys, gameKey))
        padCustoms = com.retroplay.domain.input.CustomButtonCodec.decode(snap.value(customDef(snap), sys, gameKey))
        padHaptics = snap.value(AppSettings.TOUCH_HAPTICS, sys, gameKey)
        padAim = snap.value(AppSettings.TOUCH_AIM, sys, gameKey)
        val sixButtons = snap.value(com.retroplay.domain.settings.ConsoleSettings.MD_PAD, sys, gameKey) == "6"
        val wasDualShock = dualShock
        dualShock = !discRecovery && sys == SystemRegistry.Ids.PLAYSTATION && snap.value(com.retroplay.domain.settings.ConsoleSettings.PS1_PAD, sys, gameKey) == "dualshock"
        if (dualShock != wasDualShock) onDualShockChanged()
        padSpec = com.retroplay.feature.game.touch.VirtualPadSpecs.forSystem(system, sixButtons, arcadeNeoGeo, dualShock).copy(combos = combosOf(snap))
        val preset = effectivePreset(snap)
        val tiltStyle = padDirection == com.retroplay.feature.game.touch.DirectionStyle.TILT
        val tilt = accelerometer && preset != com.retroplay.domain.input.TouchPreset.SHOOTER &&
            preset != com.retroplay.domain.input.TouchPreset.RACING && when (snap.value(AppSettings.TOUCH_TILT, sys, gameKey)) {
                "on" -> true
                "off" -> false
                else -> tiltStyle
            }
        if (tiltStyle) padDirection = com.retroplay.feature.game.touch.DirectionStyle.CROSS
        if (padTilt != tilt) releasePad()
        padTilt = tilt
        padVehicle = if (vehicleSwitch(snap, basePreset(snap))) {
            getString(if (preset == com.retroplay.domain.input.TouchPreset.RACING) R.string.vehicle_to_foot else R.string.vehicle_to_car)
        } else null
        val racing = if (preset == com.retroplay.domain.input.TouchPreset.RACING) {
            com.retroplay.feature.game.touch.RacingSetup(
                gas = com.retroplay.domain.input.RacingControls.gas(sys, snap.value(AppSettings.TOUCH_GAS, sys, gameKey)),
                brake = com.retroplay.domain.input.RacingControls.brake(sys, snap.value(AppSettings.TOUCH_BRAKE, sys, gameKey)),
                autoGas = snap.value(AppSettings.TOUCH_AUTO_GAS, sys, gameKey),
                sensitivity = com.retroplay.domain.input.SteerSensitivity.of(snap.value(AppSettings.TOUCH_STEER, sys, gameKey)),
                tiltSteer = hasWheel && snap.value(AppSettings.TOUCH_STEER_MODE, sys, gameKey) == "tilt",
            )
        } else null
        val shooter = if (preset == com.retroplay.domain.input.TouchPreset.SHOOTER) {
            com.retroplay.feature.game.touch.ShooterSetup(
                fire = com.retroplay.domain.input.ShooterControls.fire(sys, snap.value(AppSettings.TOUCH_FIRE, sys, gameKey)),
                aim = shooterTarget(snap.value(AppSettings.TOUCH_AIM_TARGET, sys, gameKey)),
                sensitivity = com.retroplay.domain.input.AimSensitivity.of(snap.value(AppSettings.TOUCH_AIM_SENS, sys, gameKey)),
                invertY = snap.value(AppSettings.TOUCH_AIM_INVERT, sys, gameKey),
                tuning = com.retroplay.domain.input.AimTuning.of(
                    snap.value(AppSettings.TOUCH_AIM_SENS_X, sys, gameKey), snap.value(AppSettings.TOUCH_AIM_SENS_Y, sys, gameKey),
                    snap.value(AppSettings.TOUCH_AIM_ACCEL, sys, gameKey), snap.value(AppSettings.TOUCH_AIM_INVERT_X, sys, gameKey),
                    snap.value(AppSettings.TOUCH_AIM_ANTI_DZ, sys, gameKey),
                ),
                gyro = if (hasGyro) com.retroplay.domain.input.GyroAimMode.of(snap.value(AppSettings.TOUCH_GYRO_AIM, sys, gameKey)) else com.retroplay.domain.input.GyroAimMode.OFF,
                area = com.retroplay.domain.input.AimArea.of(snap.value(AppSettings.TOUCH_AIM_AREA, sys, gameKey)),
            ).let { base ->
                val hold = com.retroplay.domain.input.AimFireControls.hold(snap.value(AppSettings.TOUCH_AIM_FIRE_HOLD, sys, gameKey))
                base.copy(
                    aimFire = com.retroplay.domain.input.AimFireMode.of(snap.value(AppSettings.TOUCH_AIM_FIRE, sys, gameKey)),
                    aimHold = hold,
                    aimShot = com.retroplay.domain.input.AimFireControls.shot(base.fire, hold),
                    aimFireLabel = getString(R.string.aimfire_label),
                )
            }
        } else null
        val soccer = if (preset == com.retroplay.domain.input.TouchPreset.SOCCER) {
            val b = com.retroplay.domain.input.SoccerControls.defaults(sys)
            com.retroplay.feature.game.touch.SoccerSetup(
                b.pass, b.shoot, b.lob, b.switch,
                passLabel = getString(R.string.soccer_pass), shootLabel = getString(R.string.soccer_shoot),
                lobLabel = getString(R.string.soccer_lob), switchLabel = getString(R.string.soccer_switch),
                sprint = b.sprint?.takeIf { snap.value(AppSettings.TOUCH_SOCCER_SPRINT, sys, gameKey) },
            )
        } else null
        val hold = com.retroplay.domain.input.HoldToggles.decode(snap.value(AppSettings.TOUCH_HOLD, sys, gameKey))
        if (racing != padRacing || shooter != padShooter || soccer != padSoccer || hold != padHold.buttons) releasePad()
        padRacing = racing
        padShooter = shooter
        padSoccer = soccer
        if (hold != padHold.buttons) padHold = com.retroplay.domain.input.HoldToggles(hold)
        padAutofire = shooter != null && snap.value(AppSettings.TOUCH_AUTOFIRE, sys, gameKey)
        motionZone = com.retroplay.domain.input.MotionZone.of(snap.value(AppSettings.MOTION_ZONE, sys, gameKey))
        padGyroSens = com.retroplay.domain.input.GyroSensitivity.of(snap.value(AppSettings.TOUCH_GYRO_SENS, sys, gameKey))
        padLab = snap.value(AppSettings.TOUCH_LAB)
        padVisible = when (padMode) {
            "always" -> true
            "never" -> false
            else -> !DeviceKind.isTv(this) && DeviceKind.hasTouchscreen(this) && !DeviceKind.hasGamepad()
        }
        // Ensinar em 3 segundos: a primeira vez com o modelo Corrida mostra para que serve cada parte.
        if (racing != null && padVisible && !snap.value(AppSettings.TOUCH_HINT_RACING) && padHints == null) {
            padHints = getString(if (racing.tiltSteer) R.string.hint_tilt_steer else R.string.hint_wheel) to
                getString(if (racing.autoGas) R.string.hint_pedal_brake else R.string.hint_pedal)
            lifecycleScope.launch {
                kotlinx.coroutines.delay(HINT_MS)
                padHints = null
                settings.set(AppSettings.TOUCH_HINT_RACING, ScopeRef.Global, true)
            }
        }
        if (shooter != null && padVisible && !snap.value(AppSettings.TOUCH_HINT_SHOOTER) && padHints == null) {
            padHints = getString(R.string.hint_move) to
                getString(if (shooter.aim == com.retroplay.domain.input.AimTarget.OFF) R.string.hint_fire else R.string.hint_fire_aim)
            lifecycleScope.launch {
                kotlinx.coroutines.delay(HINT_MS)
                padHints = null
                settings.set(AppSettings.TOUCH_HINT_SHOOTER, ScopeRef.Global, true)
            }
        }
    }

    /** Botões combinados salvos (só os que este console tem). */
    private fun combosOf(snap: SettingsSnapshot): List<List<com.retroplay.domain.system.ConsoleButton>> =
        com.retroplay.domain.input.ComboCodec.decode(snap.value(AppSettings.TOUCH_COMBOS, system.id, gameKey)).mapNotNull { combo ->
            combo.map { rp -> system.controllerLayout.buttons.firstOrNull { it.retroPad == rp } ?: return@mapNotNull null }
        }

    /** Botões presos com um toque (só os que este console tem). */
    private fun holdOf(snap: SettingsSnapshot): List<com.retroplay.domain.system.ConsoleButton> {
        val saved = com.retroplay.domain.input.HoldToggles.decode(snap.value(AppSettings.TOUCH_HOLD, system.id, gameKey))
        return system.controllerLayout.buttons.filter { it.retroPad in saved }
    }

    override fun editHold() {
        editingHold = true
    }

    /**
     * Segurar com um toque: os botões marcados ficam apertados com um toque e soltam com outro
     * (correr, mirar, agachar). Vale para o escolhido em "Vale para".
     */
    @androidx.compose.runtime.Composable
    private fun HoldEditorOverlay() {
        androidx.activity.compose.BackHandler { editingHold = false }
        val current = holdOf(controlsSnap)
        val available = system.controllerLayout.buttons.filter { it.retroPad !in com.retroplay.feature.game.touch.VirtualPadSpecs.DIRECTIONS }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)).testTag("hold_editor")) {
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                Text(androidx.compose.ui.res.stringResource(R.string.hold_title), color = Color.White, fontSize = 20.sp)
                Text(controlsState().scope, color = Color.White.copy(alpha = 0.7f))
                Text(androidx.compose.ui.res.stringResource(R.string.hold_desc), color = Color.White)
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    available.forEach { b ->
                        val on = b in current
                        com.retroplay.ui.tv.FilterChip(
                            selected = on,
                            onClick = {
                                val next = (if (on) current - b else current + b).map { it.retroPad }.toSet()
                                saveControl(AppSettings.TOUCH_HOLD, com.retroplay.domain.input.HoldToggles.encode(next).ifEmpty { null })
                            },
                            modifier = Modifier.testTag("hold_pick_${b.retroPad.name}"),
                        ) { Text(b.label) }
                    }
                }
                com.retroplay.ui.tv.OutlinedButton(onClick = { editingHold = false }, modifier = Modifier.testTag("hold_close")) {
                    Text(androidx.compose.ui.res.stringResource(R.string.combo_close))
                }
            }
        }
    }

    override fun editCombos() {
        comboPick = emptyList()
        editingCombos = true
    }

    /**
     * Botões combinados: escolhe 2 ou mais botões e cria um botão na tela que aperta todos juntos
     * (o nome junta os nomes: L + R = "LR"). Vale para o escolhido em "Vale para".
     */
    @androidx.compose.runtime.Composable
    private fun ComboEditorOverlay() {
        androidx.activity.compose.BackHandler { editingCombos = false }
        val current = combosOf(controlsSnap)
        val available = system.controllerLayout.buttons.filter { it.retroPad !in com.retroplay.feature.game.touch.VirtualPadSpecs.DIRECTIONS }
        fun save(list: List<List<com.retroplay.domain.system.ConsoleButton>>) {
            saveControl(AppSettings.TOUCH_COMBOS, com.retroplay.domain.input.ComboCodec.encode(list.map { c -> c.map { it.retroPad } }).ifEmpty { null })
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)).testTag("combo_editor")) {
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                Text(androidx.compose.ui.res.stringResource(R.string.combo_title), color = Color.White, fontSize = 20.sp)
                Text(controlsState().scope, color = Color.White.copy(alpha = 0.7f))
                if (current.isNotEmpty()) {
                    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        current.forEach { c ->
                            val name = c.joinToString("") { it.label }
                            com.retroplay.ui.tv.OutlinedButton(onClick = { save(current - listOf(c)) }, modifier = Modifier.testTag("combo_remove_$name")) {
                                Text(androidx.compose.ui.res.stringResource(R.string.combo_remove, name))
                            }
                        }
                    }
                }
                Text(androidx.compose.ui.res.stringResource(R.string.combo_pick), color = Color.White)
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    available.forEach { b ->
                        val on = b in comboPick
                        com.retroplay.ui.tv.FilterChip(selected = on, onClick = { comboPick = if (on) comboPick - b else comboPick + b }, modifier = Modifier.testTag("combo_pick_${b.retroPad.name}")) {
                            Text(b.label)
                        }
                    }
                }
                val full = current.size >= com.retroplay.domain.input.ComboCodec.MAX
                val name = comboPick.joinToString("") { it.label }
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    com.retroplay.ui.tv.Button(
                        onClick = {
                            save(current + listOf(comboPick))
                            comboPick = emptyList()
                            flash(getString(R.string.combo_created, name))
                        },
                        enabled = comboPick.size >= 2 && !full && comboPick !in current,
                        modifier = Modifier.testTag("combo_create"),
                    ) { Text(if (comboPick.size >= 2) androidx.compose.ui.res.stringResource(R.string.combo_create_named, name) else androidx.compose.ui.res.stringResource(R.string.combo_create)) }
                    com.retroplay.ui.tv.OutlinedButton(onClick = { editingCombos = false }, modifier = Modifier.testTag("combo_close")) {
                        Text(androidx.compose.ui.res.stringResource(R.string.combo_close))
                    }
                }
                Text(
                    androidx.compose.ui.res.stringResource(if (full) R.string.combo_full else R.string.combo_hint),
                    color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp,
                )
            }
        }
    }

    /** Posições salvas do modelo em uso (Corrida e Tiro têm as suas, separadas das do clássico). */
    /**
     * Modelo em uso: o escolhido, ou, com "a pé / no carro" ligado num modelo Tiro ou Corrida,
     * o Tiro a pé e o Corrida no carro (começa no modelo escolhido).
     */
    private fun basePreset(snap: SettingsSnapshot) =
        com.retroplay.domain.input.TouchPreset.of(snap.value(AppSettings.TOUCH_PRESET, system.id, gameKey))
    private fun effectivePreset(snap: SettingsSnapshot): com.retroplay.domain.input.TouchPreset {
        val base = basePreset(snap)
        if (!vehicleSwitch(snap, base)) return base
        return if (padInCar ?: (base == com.retroplay.domain.input.TouchPreset.RACING)) com.retroplay.domain.input.TouchPreset.RACING else com.retroplay.domain.input.TouchPreset.SHOOTER
    }

    private fun vehicleSwitch(snap: SettingsSnapshot, base: com.retroplay.domain.input.TouchPreset) =
        snap.value(AppSettings.TOUCH_VEHICLE, system.id, gameKey) &&
            (base == com.retroplay.domain.input.TouchPreset.SHOOTER || base == com.retroplay.domain.input.TouchPreset.RACING)

    /** Botão "a pé / no carro" tocado: troca o controle na hora (soltando o que estava apertado). */
    private fun toggleVehicle() {
        val base = basePreset(controlsSnap)
        if (!vehicleSwitch(controlsSnap, base)) return
        padInCar = effectivePreset(controlsSnap) != com.retroplay.domain.input.TouchPreset.RACING
        releasePad()
        applyTouch(controlsSnap)
        refreshMenu()
    }

    private fun layoutDef(snap: SettingsSnapshot) = when (effectivePreset(snap)) {
        com.retroplay.domain.input.TouchPreset.RACING -> AppSettings.TOUCH_LAYOUT_RACING
        com.retroplay.domain.input.TouchPreset.SHOOTER -> AppSettings.TOUCH_LAYOUT_SHOOTER
        com.retroplay.domain.input.TouchPreset.SOCCER -> AppSettings.TOUCH_LAYOUT_SOCCER
        else -> AppSettings.TOUCH_LAYOUT
    }

    /** Ficha dos botões do modelo em uso (cada modelo guarda a sua). */
    private fun looksDef(snap: SettingsSnapshot) = when (effectivePreset(snap)) {
        com.retroplay.domain.input.TouchPreset.RACING -> AppSettings.TOUCH_LOOKS_RACING
        com.retroplay.domain.input.TouchPreset.SHOOTER -> AppSettings.TOUCH_LOOKS_SHOOTER
        com.retroplay.domain.input.TouchPreset.SOCCER -> AppSettings.TOUCH_LOOKS_SOCCER
        else -> AppSettings.TOUCH_LOOKS
    }

    /** Botões criados no editor do modelo em uso (cada modelo guarda os seus). */
    private fun customDef(snap: SettingsSnapshot) = when (effectivePreset(snap)) {
        com.retroplay.domain.input.TouchPreset.RACING -> AppSettings.TOUCH_CUSTOM_RACING
        com.retroplay.domain.input.TouchPreset.SHOOTER -> AppSettings.TOUCH_CUSTOM_SHOOTER
        com.retroplay.domain.input.TouchPreset.SOCCER -> AppSettings.TOUCH_CUSTOM_SOCCER
        else -> AppSettings.TOUCH_CUSTOM
    }

    /** Botões escondidos do modelo em uso (cada modelo guarda a sua lista). */
    private fun hiddenDef(snap: SettingsSnapshot) = when (effectivePreset(snap)) {
        com.retroplay.domain.input.TouchPreset.RACING -> AppSettings.TOUCH_HIDDEN_RACING
        com.retroplay.domain.input.TouchPreset.SHOOTER -> AppSettings.TOUCH_HIDDEN_SHOOTER
        com.retroplay.domain.input.TouchPreset.SOCCER -> AppSettings.TOUCH_HIDDEN_SOCCER
        else -> AppSettings.TOUCH_HIDDEN
    }

    private fun saveHidden(ids: Set<String>) =
        saveControl(hiddenDef(controlsSnap), com.retroplay.feature.game.touch.VirtualPadModel.encodeHidden(ids).ifEmpty { null })

    /** Botões que podem sumir no modelo em uso, com o nome mostrado (analógicos sem rótulo ganham nome). */
    private fun hideable(): List<Pair<String, String>> {
        val spec = padSpec ?: return emptyList()
        val m = com.retroplay.feature.game.touch.VirtualPadModel(spec, 1000f, 500f, racing = padRacing, shooter = padShooter, soccer = padSoccer)
        return m.all.filter { com.retroplay.feature.game.touch.VirtualPadModel.canHide(it) }.map { e ->
            e.id to when (e.id) {
                "lstick" -> getString(R.string.hidden_lstick)
                "rstick" -> getString(R.string.hidden_rstick)
                else -> e.label.replace("\n", " / ").ifEmpty { e.id }
            }
        }
    }

    override fun editHidden() {
        editingHidden = true
    }

    /** Botões na tela: desmarcar esconde o botão (só da tela; o controle físico continua igual). */
    @androidx.compose.runtime.Composable
    private fun HiddenEditorOverlay() {
        androidx.activity.compose.BackHandler { editingHidden = false }
        val hidden = com.retroplay.feature.game.touch.VirtualPadModel.decodeHidden(controlsSnap.value(hiddenDef(controlsSnap), system.id, gameKey))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)).testTag("hidden_editor")) {
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                Text(androidx.compose.ui.res.stringResource(R.string.hidden_title), color = Color.White, fontSize = 20.sp)
                Text(controlsState().scope, color = Color.White.copy(alpha = 0.7f))
                Text(androidx.compose.ui.res.stringResource(R.string.hidden_desc), color = Color.White)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                ) {
                    hideable().forEach { (id, name) ->
                        val on = id !in hidden
                        com.retroplay.ui.tv.FilterChip(
                            selected = on,
                            onClick = { saveHidden(if (on) hidden + id else hidden - id) },
                            modifier = Modifier.testTag("hidden_pick_$id"),
                        ) { Text(name) }
                    }
                }
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    if (hidden.isNotEmpty()) {
                        com.retroplay.ui.tv.OutlinedButton(onClick = { saveHidden(emptySet()) }, modifier = Modifier.testTag("hidden_show_all")) {
                            Text(androidx.compose.ui.res.stringResource(R.string.hidden_show_all))
                        }
                    }
                    com.retroplay.ui.tv.OutlinedButton(onClick = { editingHidden = false }, modifier = Modifier.testTag("hidden_close")) {
                        Text(androidx.compose.ui.res.stringResource(R.string.combo_close))
                    }
                }
            }
        }
    }

    /**
     * Toque sem atraso e sem gestos do Android: recebe os toques assim que chegam (sem esperar o
     * próximo quadro da tela) e impede que deslizar da borda (volante, direcional) vire "voltar".
     * O Android aceita até 200 dp de altura por borda: a parte de baixo, onde fica o polegar.
     */
    private fun touchReady(view: android.view.View) {
        if (DeviceKind.isTv(this)) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) view.requestUnbufferedDispatch(InputDevice.SOURCE_TOUCHSCREEN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val d = resources.displayMetrics.density
                val h = (200 * d).toInt()
                val w = (240 * d).toInt()
                v.systemGestureExclusionRects = listOf(
                    android.graphics.Rect(0, v.height - h, w, v.height),
                    android.graphics.Rect(v.width - w, v.height - h, v.width, v.height),
                )
            }
        }
    }

    /** Estado novo do controle na tela: aperta/solta só o que mudou e vibra ao apertar. */
    private fun onPadState(next: com.retroplay.feature.game.touch.PadState) {
        val view = retroView ?: return
        val prev = padState
        padState = next
        if (padLab && touchAt > 0) {
            // Atraso do toque até chegar aqui (o envio ao núcleo); o do quadro é medido no próximo quadro.
            record(dispatchMs, SystemClock.uptimeMillis() - touchAt)
            waitingFrame = true
        }
        padAimAuto = next.autoFire
        if (padCustoms.isNotEmpty()) updateCustoms(next.custom)
        var pressedNew = sendButtons(view, next.buttons)
        when {
            padRacing != null -> {
                if (analogPad) {
                    if (next.steer != prev.steer || next.dy != prev.dy) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, next.steer, next.dy.toFloat(), 0)
                    if (next.nav != prev.nav) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, next.dx.toFloat(), next.dy.toFloat(), 0)
                } else if (next.dy != prev.dy || next.nav != prev.nav) {
                    // Cima/baixo do volante (menus): direto; o lado vem do pulso a cada quadro.
                    view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, (next.nav?.first ?: pulseOut).toFloat(), next.dy.toFloat(), 0)
                }
                // Vibra ao começar a frear (não a cada mudança do volante).
                if (next.pedal == 2 && prev.pedal != 2) pressedNew = true
            }
            padShooter != null -> {
                val aim = padShooter?.aim
                if (analogPad) {
                    // Movimento contínuo no analógico esquerdo; o direcional fica para a mira (se escolhida).
                    if (next.lx != prev.lx || next.ly != prev.ly) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, next.lx, next.ly, 0)
                    if (next.nav != prev.nav || next.aimDx != prev.aimDx || next.aimDy != prev.aimDy)
                        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, (next.nav?.first ?: next.aimDx).toFloat(), (next.nav?.second ?: next.aimDy).toFloat(), 0)
                } else {
                    fun dir(st: com.retroplay.feature.game.touch.PadState) =
                        st.nav ?: ((if (st.aimDx != 0) st.aimDx else st.dx) to (if (st.aimDy != 0) st.aimDy else st.dy))
                    val d = dir(next)
                    if (d != dir(prev)) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, d.first.toFloat(), d.second.toFloat(), 0)
                }
                if (aim == com.retroplay.domain.input.AimTarget.RIGHT_STICK && (next.rx != prev.rx || next.ry != prev.ry)) {
                    view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, next.rx, next.ry, 0)
                }
            }
            else -> {
                if (next.dx != prev.dx || next.dy != prev.dy) {
                    view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, next.dx.toFloat(), next.dy.toFloat(), 0)
                    if (next.dx != 0 || next.dy != 0) pressedNew = true
                }
                if (padSpec?.dualAnalog == true || padSpec?.leftAnalog == true) {
                    // Analógicos da tela (N64: o direito faz os botões C; PSP: o esquerdo); o direcional fica separado.
                    if (next.lx != prev.lx || next.ly != prev.ly) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, next.lx, next.ly, 0)
                    if (next.rx != prev.rx || next.ry != prev.ry) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, next.rx, next.ry, 0)
                } else if (analogPad) {
                    // Console com analógico sem analógico na tela: o direcional também move o analógico esquerdo.
                    fun stick(st: com.retroplay.feature.game.touch.PadState): Pair<Float, Float> {
                        if (st.kx != 0f || st.ky != 0f) return st.kx to st.ky
                        val d = if (st.dx != 0 && st.dy != 0) 0.7071f else 1f // diagonal: mesmo alcance que reto
                        return st.dx * d to st.dy * d
                    }
                    val (ax, ay) = stick(next)
                    if ((ax to ay) != stick(prev)) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, ax, ay, 0)
                }
            }
        }
        if (pressedNew && padHaptics) container.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        // Troca uma vez por toque: depois da troca o dedo continua no botão (mesmo lugar nos dois controles).
        if (!next.vehicle) vehicleLatch = false
        else if (!vehicleLatch) {
            vehicleLatch = true
            toggleVehicle()
            return
        }
        if (next.menu && !prev.menu) {
            releasePad()
            openMenu()
        }
    }

    /**
     * Botões da tela → jogo: os presos com um toque continuam apertados; os com turbo (Ajustes →
     * Turbo, ou o tiro automático) apertam e soltam sozinhos enquanto o dedo está em cima.
     * Envia só o que mudou. Retorna true se algum botão foi apertado agora (para vibrar).
     */
    private fun sendButtons(view: GLRetroView, pressed: Set<com.retroplay.domain.system.RetroPadButton>): Boolean {
        // Os botões criados (turbo, sequência, prender) já vêm prontos do [customRunner].
        val wanted = padHold.apply(pressed) + customOut
        if (padHold.current != padHeld) padHeld = padHold.current
        val before = padSent
        padSent = wanted
        val turbo = touchTurbo()
        // Botão que a mira fina já segura: não aperta de novo nem solta por aqui.
        (wanted - before - faceOut).forEach { b ->
            val key = RetroPadKeys.keyCodeFor(b)
            if (key in turbo) turbo(view, key, 0, true) else view.sendKeyEvent(KeyEvent.ACTION_DOWN, key, 0)
        }
        (before - wanted - faceOut).forEach { b ->
            val key = RetroPadKeys.keyCodeFor(b)
            if (key in turbo || turboJobs.containsKey(key to 0)) turbo(view, key, 0, false) else view.sendKeyEvent(KeyEvent.ACTION_UP, key, 0)
        }
        return (pressed - padState.buttons).isNotEmpty() || (wanted - before).isNotEmpty()
    }

    /** Botões com turbo no toque: os do Ajustes → Turbo e, com "Tiro automático", o de tiro. */
    private fun touchTurbo(): Set<Int> {
        val fire = padShooter?.takeIf { padAutofire }?.fire?.let { RetroPadKeys.keyCodeFor(it) }
        val aimShot = padShooter?.takeIf { padAimAuto }?.aimShot?.let { RetroPadKeys.keyCodeFor(it) }
        return turboButtons + listOfNotNull(fire, aimShot)
    }

    /** A cada quadro da emulação: pulso do volante (consoles só digitais) e atraso do laboratório. */
    private fun pulseFrame() {
        if (waitingFrame) {
            waitingFrame = false
            record(frameMs, SystemClock.uptimeMillis() - touchAt)
        }
        if (padLab) updateLabText()
        if (padShooter?.aim == com.retroplay.domain.input.AimTarget.FACE) faceAimFrame()
        // Turbo segurado ou sequência tocando: muda a cada quadro, mesmo sem o dedo mexer.
        if (padCustoms.isNotEmpty() && customRunner.animating(padCustoms, SystemClock.uptimeMillis())) {
            retroView?.let { v -> updateCustoms(padState.custom); sendButtons(v, padState.buttons) }
        }
        if (padRacing == null || analogPad) return
        val view = retroView ?: return
        val out = padState.nav?.first ?: steerPulse.next(padState.steer)
        if (out != pulseOut) {
            pulseOut = out
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, out.toFloat(), padState.dy.toFloat(), 0)
        }
    }

    private fun updateCustoms(down: Set<String>) {
        customOut = customRunner.update(padCustoms, down, SystemClock.uptimeMillis())
        if (customRunner.held != padCustomHeld) padCustomHeld = customRunner.held.toSet()
    }

    /** Mira fina: aperta/solta △○✕□ neste quadro na proporção do arrasto (o que o dedo já aperta fica como está). */
    private fun faceAimFrame() {
        val view = retroView ?: return
        val out = faceAim.next(padState.rx, padState.ry)
        if (out == faceOut) return
        (out - faceOut - padSent).forEach { view.sendKeyEvent(KeyEvent.ACTION_DOWN, RetroPadKeys.keyCodeFor(it), 0) }
        (faceOut - out - padSent).forEach { view.sendKeyEvent(KeyEvent.ACTION_UP, RetroPadKeys.keyCodeFor(it), 0) }
        faceOut = out
    }

    private fun record(list: ArrayDeque<Long>, ms: Long) {
        if (ms < 0 || ms > 2000) return
        list.addLast(ms)
        while (list.size > 30) list.removeFirst()
    }

    /** Laboratório: valores enviados e atraso médio (últimos 30 toques). */
    private fun updateLabText() {
        val s = padState
        val text = buildString {
            if (padRacing != null) append("volante ${(s.steer * 100).toInt()}%  pulso ${pulseOut}  pedal ${s.pedal}\n")
            else if (padShooter != null) append("andar ${(s.lx * 100).toInt()}%,${(s.ly * 100).toInt()}%  mira ${(s.rx * 100).toInt()}%,${(s.ry * 100).toInt()}% ${s.aimDx},${s.aimDy}  pulso ${faceOut.joinToString("") { it.name }.ifEmpty { "-" }}\n")
            else append("direcional ${s.dx},${s.dy}  pino ${(s.kx * 100).toInt()}%,${(s.ky * 100).toInt()}%\n")
            append("botões ${s.buttons.joinToString(" ") { it.name }.ifEmpty { "-" }}\n")
            append("toque→envio ${dispatchMs.averageOrNull()} ms  toque→quadro ${frameMs.averageOrNull()} ms")
        }
        if (text != labText) labText = text
    }

    private fun ArrayDeque<Long>.averageOrNull(): String = if (isEmpty()) "-" else (sum() / size).toString()

    /** Solta tudo (ao abrir o menu, esconder o controle ou sair), inclusive os botões presos. */
    private fun releasePad() {
        val view = retroView
        steerPulse.reset()
        faceAim.reset()
        padHold.clear()
        padHeld = emptySet()
        customRunner.reset()
        customOut = emptySet()
        padCustomHeld = emptySet()
        if (view != null) {
            (faceOut - padSent).forEach { view.sendKeyEvent(KeyEvent.ACTION_UP, RetroPadKeys.keyCodeFor(it), 0) }
            padSent.forEach { b ->
                val key = RetroPadKeys.keyCodeFor(b)
                if (turboJobs.containsKey(key to 0)) turbo(view, key, 0, false) else view.sendKeyEvent(KeyEvent.ACTION_UP, key, 0)
            }
            if (padState.dx != 0 || padState.dy != 0 || padState.aimDx != 0 || padState.aimDy != 0 || pulseOut != 0) view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f, 0)
            if (::system.isInitialized && analogPad) {
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0f, 0f, 0)
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, 0f, 0f, 0)
            }
        }
        padSent = emptySet()
        faceOut = emptySet()
        pulseOut = 0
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
    private fun coreVariables(snap: SettingsSnapshot, hot: Boolean = deviceHot, base: Ps2Class? = ps2Base): Array<Variable> {
        if (discRecovery) {
            val safe = com.retroplay.domain.settings.DiscRecovery.setup(coreId)
            padType = safe.padType
            val options = safe.variables.toMutableMap()
            ps2Bios?.let { options["armsx2_bios"] = it }
            return options.map { (key, value) -> Variable(key, value) }.toTypedArray()
        }
        val prefix = AppSettings.coreOptionPrefix(coreId)
        val setup = ConsoleCoreOptions.setup(
            system.id, coreId, snap, gameKey, if (isArcade) ArcadeLaunch.romsetName(fileName) else null, deviceTier,
            ps2 = base ?: ps2Chip, hot = hot, wide = wideAvailable() && aspect == AspectChoice.WIDE,
            vulkan = vulkanOn, ps2Hardware = ps2Chip,
        )
        padType = setup.padType
        val merged = LinkedHashMap<String, String>(setup.variables)
        // O perfil é congelado no início. As opções locais avançadas têm a última palavra.
        if (isPs2 && snap.value(ConsoleSettings.PS2_QUALITY, system.id, gameKey) == "auto") ps2Profile?.tune(coreId, merged)
        ps2Bios?.let { merged["armsx2_bios"] = it }
        listOf(ScopeRef.Global, ScopeRef.system(system.id), ScopeRef.game(gameKey)).forEach { scope ->
            snap.keysIn(scope, prefix).forEach { (k, v) -> merged[k.removePrefix(prefix)] = v }
        }
        CoreAspect.forCore(coreId)?.let { opt ->
            if (aspect == AspectChoice.PIXEL_PERFECT) merged[opt.key] = opt.pixelPerfect
        }
        // Pacote de texturas HD ao lado do jogo: liga a troca de texturas do núcleo.
        if (texturesOn) when (coreId) {
            "mupen64plus_next_gles3" -> { merged["mupen64plus-txHiresEnable"] = "True"; merged["mupen64plus-txHiresFullAlphaChannel"] = "True" }
            "ppsspp" -> merged["ppsspp_texture_replacement"] = "enabled"
        }
        return merged.map { (k, v) -> Variable(k, v) }.toTypedArray()
    }

    /** Mega Drive no genesis_plus_gx: controle de 3 ou 6 botões nas portas 1 e 2. */
    private fun applyPadType(view: GLRetroView, type: com.retroplay.domain.settings.PadType) {
        val wanted = ConsoleCoreOptions.padDescription(type)
        val controllers = runCatching { view.getControllers() }.getOrNull().orEmpty()
        for (port in 0 until minOf(2, maxOf(controllers.size, 2))) {
            val id = controllers.getOrNull(port)?.firstOrNull { it.description.equals(wanted, ignoreCase = true) }?.id ?: ConsoleCoreOptions.padFallbackId(type)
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
        ShaderChoice.TV -> ShaderConfig.TV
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
                                racing = padRacing, shooter = padShooter, soccer = padSoccer, looks = padLooks, customs = padCustoms, customHeld = padCustomHeld, gyroSens = padGyroSens, hidden = padHidden, vehicle = padVehicle, held = padHeld, lab = padLab, hints = padHints,
                                motionZone = motionZone, onMotion = ::toggleMotion, tiltEnabled = padTilt,
                                onTouchTime = if (padLab) { t -> touchAt = t } else null,
                            )
                        } else if (padMode == "auto" && DeviceKind.hasTouchscreen(this@GameActivity)) {
                            // Tocou na tela com o controle escondido: ele volta.
                            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onPress = { padVisible = true }) })
                        }
                    }
                    if (showFps && menu == null) {
                        Text(if (emulationPercent > 0) "$fps FPS · $emulationPercent%" else "$fps FPS", color = Color.Yellow, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp))
                    }
                    if (menu == null && !deviceHot && toast == null) graphicsTip?.let {
                        Text(it, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 24.dp, vertical = 14.dp)
                                .background(Color(0xED15151C), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                                .padding(horizontal = 18.dp, vertical = 10.dp))
                    }
                    toast?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(32.dp)) }
                    achievements?.let { ra ->
                        com.retroplay.feature.game.achievements.AchievementPopupHost(ra.popup, Modifier.align(Alignment.TopCenter))
                    }
                    if (padLab && padVisible && menu == null) {
                        Text(
                            labText, color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 64.dp)
                                .background(Color.Black.copy(alpha = 0.6f)).padding(6.dp),
                        )
                    }
                    if (tubeShowing) TubePowerOn(onDone = { tubeShowing = false })
                    netplayStatus?.let { st ->
                        NetplayOverlay(st, menuOpen = menu != null, onExit = ::exit)
                    }
                    when {
                        editingPad -> PadEditorOverlay()
                        editingCombos -> ComboEditorOverlay()
                        editingHold -> HoldEditorOverlay()
                        editingHidden -> HiddenEditorOverlay()
                        else -> menu?.let { GameMenu(it, this@GameActivity) }
                    }
                    if (remapping) {
                        PadCenter(settings, controlsSnap, controlsScope, system, gameKey, temporaryProfiles,
                            onSaved = { snap ->
                                controlsSnap=snap
                                clearPhysical()
                                val preferred=MappingCodec.decodePorts(snap.value(AppSettings.PORTS))
                                for((id,pad) in knownPads) {
                                    if(preferred[pad.descriptor]!=portsByDescriptor[pad.descriptor]) ports.release(id)
                                }
                                portsByDescriptor=preferred
                                padSessions.clear()
                                refreshMenu()
                                flash(getString(R.string.remap_done))
                            }, close = { remapping=false })
                    }
                }
                }
            }
        }
    }

    /** Som de sucesso/erro (e vibração) no resultado de salvar, carregar, print e highlight. */
    private fun feedback(ok: Boolean) = if (ok) UiFeel.success() else UiFeel.error()

    private fun flash(message: String, millis: Long = 2_000) {
        toast = message
        lifecycleScope.launch {
            delay(millis)
            if (toast == message) toast = null
        }
    }

    private fun errorMessage(code: Int): Int = when (code) {
        GLRetroView.ERROR_LOAD_LIBRARY -> R.string.game_error_load_library
        // Neo Geo: quase sempre romset incompleto ou de outra versão (não é a do FBNeo).
        GLRetroView.ERROR_LOAD_GAME -> if (isArcade) R.string.neogeo_load_failed else R.string.game_error_load_game
        GLRetroView.ERROR_GL_NOT_COMPATIBLE -> R.string.game_error_gl
        GLRetroView.ERROR_VULKAN -> R.string.ps2_vulkan_fallback
        else -> R.string.game_error_generic
    }

    // ================================================================== menu

    /**
     * PlayStation em .zip/.7z: extrai (só na primeira vez) mostrando o progresso na tela.
     * Roda fora da thread da tela.
     */
    /** O disco extraído é de PSP? (.iso/.cso com a pasta PSP_GAME; .pbp que não é de PS1.) */
    private fun isPspDisc(file: File): Boolean = runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val plain = com.retroplay.domain.library.DiscImages.Reader { offset, length ->
                if (offset >= raf.length()) ByteArray(0) else {
                    val buf = ByteArray(minOf(length.toLong(), raf.length() - offset).toInt())
                    raf.seek(offset); raf.readFully(buf); buf
                }
            }
            when (file.extension.lowercase()) {
                "iso" -> com.retroplay.domain.library.DiscImages.isPspIso(plain, raf.length())
                "cso" -> true
                "pbp" -> com.retroplay.domain.library.DiscImages.pbpIsPsp(plain) == true
                else -> false
            }
        }
    }.getOrDefault(false)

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
            romPreparer.prepareDiscArchive(romUri, fileName, size, refresh = discRecovery) { f ->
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

    /** Trapaças do jogo (null = indisponível: fliperama ou jogando com amigos). */
    private var cheats: com.retroplay.feature.game.session.CheatsState? = null
    private val cheatStore by lazy { com.retroplay.feature.game.cheats.CheatStore(httpClient, File(filesDir, "cheats")) }
    private val cheatGame: String get() = fileName.substringBeforeLast('.')

    /** Lê a lista guardada deste jogo e liga o que estava ligado (só no jogo solo). */
    private fun loadCheats(view: GLRetroView) {
        if (netplayLaunch != null || system.identification == IdentificationStrategy.ARCADE_ROMSET || hardcoreOn) return
        ioScope.launch {
            val list = runCatching { cheatStore.local(system.id.value, cheatGame) }.getOrNull()
            withContext(Dispatchers.Main) {
                cheats = com.retroplay.feature.game.session.CheatsState(
                    if (list == null) com.retroplay.feature.game.session.CheatsStatus.NOT_DOWNLOADED else com.retroplay.feature.game.session.CheatsStatus.READY,
                    list.orEmpty(),
                )
                if (list.orEmpty().any { it.enabled }) applyCheats(view, list.orEmpty())
            }
        }
    }

    /** Aplica no núcleo só as ligadas (apaga todas e coloca de novo, com índices seguidos). */
    private fun applyCheats(view: GLRetroView, list: List<com.retroplay.domain.cheats.Cheat>) {
        runCatching {
            view.resetCheats()
            list.filter { it.enabled }.forEachIndexed { i, c -> view.setCheat(i, true, c.code) }
        }
    }

    private fun setCheats(list: List<com.retroplay.domain.cheats.Cheat>) {
        cheats = (cheats ?: com.retroplay.feature.game.session.CheatsState()).copy(status = com.retroplay.feature.game.session.CheatsStatus.READY, list = list)
        retroView?.let { applyCheats(it, list) }
        ioScope.launch { runCatching { cheatStore.save(system.id.value, cheatGame, list) } }
        refreshMenu()
    }

    override fun downloadCheats() {
        val before = cheats ?: return
        cheats = before.copy(status = com.retroplay.feature.game.session.CheatsStatus.LOADING)
        refreshMenu()
        ioScope.launch {
            val game = if (gameId > 0) runCatching { library.game(gameId) }.getOrNull() else null
            val title = intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName
            val result = runCatching {
                cheatStore.download(system.id.value, system.libretroDatabaseName, cheatGame, game?.datName, game?.title ?: title, fileName)
            }
            withContext(Dispatchers.Main) {
                val fresh = result.getOrNull()
                if (fresh == null) {
                    cheats = before.copy(status = if (before.list.isEmpty()) com.retroplay.feature.game.session.CheatsStatus.OFFLINE else com.retroplay.feature.game.session.CheatsStatus.READY)
                    if (before.list.isNotEmpty()) flash(getString(R.string.cheats_offline))
                    refreshMenu()
                } else {
                    // Atualizar a lista mantém ligado o que já estava.
                    val wasOn = before.list.filter { it.enabled }.map { it.code }.toSet()
                    setCheats(fresh.map { if (it.code in wasOn) it.copy(enabled = true) else it })
                }
            }
        }
    }

    override fun toggleCheat(index: Int) {
        val list = cheats?.list ?: return
        if (index !in list.indices) return
        UiFeel.play(if (list[index].enabled) com.retroplay.ui.feel.Sfx.TOGGLE_OFF else com.retroplay.ui.feel.Sfx.TOGGLE_ON)
        setCheats(list.mapIndexed { i, c -> if (i == index) c.copy(enabled = !c.enabled) else c })
    }

    override fun cheatsAllOff() {
        val list = cheats?.list ?: return
        setCheats(list.map { it.copy(enabled = false) })
    }

    /** Pacote de texturas HD em uso (liga a opção de texturas do núcleo). */
    private var texturesOn = false

    /**
     * Procura "Jogo.texturas.zip" (ou .hts/.htc no N64) ao lado do jogo e deixa onde o núcleo
     * procura: N64 em system/Mupen64plus/hires_texture/<nome do cartucho> (ou cache/<nome>_HIRESTEXTURES.hts),
     * PSP em <saves>/PSP/TEXTURES/<código do jogo>. Extrai só na primeira vez. Devolve o aviso a mostrar.
     */
    private suspend fun stageTextures(prepared: File, systemDir: File, savesDir: File, romUri: String): String? {
        val pack = withContext(Dispatchers.IO) { romPreparer.findTexturePack(romUri, fileName, system.id) } ?: return null
        val dest: File = withContext(Dispatchers.IO) {
            if (system.id == SystemRegistry.Ids.NINTENDO_64) {
                val header = runCatching { prepared.inputStream().use { it.readUpTo(0x40) } }.getOrNull()
                val name = header?.let { com.retroplay.domain.patch.TexturePacks.n64RomName(it) } ?: return@withContext null
                if (com.retroplay.domain.patch.TexturePacks.isSingleFile(pack.fileName)) {
                    File(systemDir, "Mupen64plus/cache/${name}_HIRESTEXTURES.${pack.fileName.substringAfterLast('.').lowercase()}")
                } else {
                    File(systemDir, "Mupen64plus/hires_texture/$name")
                }
            } else {
                val id = pspSerial(prepared)?.let { com.retroplay.domain.patch.TexturePacks.pspFolder(it) }
                    ?: romPreparer.texturePackRoot(pack)?.let { com.retroplay.domain.patch.TexturePacks.pspFolderIn(it) }
                    ?: return@withContext null
                File(savesDir, "PSP/TEXTURES/$id")
            }
        } ?: return getString(R.string.textures_no_id, pack.fileName)
        val label = withContext(Dispatchers.Main) {
            android.widget.TextView(this@GameActivity).apply {
                setTextColor(android.graphics.Color.WHITE)
                textSize = 20f
                text = getString(R.string.textures_extracting, 0)
                container.addView(this, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }
        }
        var shown = -1
        try {
            withContext(Dispatchers.IO) {
                val size = if (FileAccess.needsCopy(pack.uri)) 0L else File(pack.uri).length()
                romPreparer.stageTexturePack(pack, size, dest) { f ->
                    val pct = (f * 100).toInt()
                    if (pct != shown) { shown = pct; label.post { label.text = getString(R.string.textures_extracting, pct) } }
                }
            }
        } catch (e: RomPrepareException) {
            return getString(if (e.reason == RomPrepareException.Reason.NO_SPACE) R.string.textures_no_space else R.string.textures_failed)
        } finally {
            withContext(Dispatchers.Main) { container.removeView(label) }
        }
        texturesOn = true
        return getString(R.string.textures_on, pack.fileName)
    }

    /** Código do disco de PSP (.iso, .cso ou .pbp), para a pasta das texturas. */
    private fun pspSerial(file: File): String? = runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val plain = com.retroplay.domain.library.DiscImages.Reader { offset, length ->
                if (offset >= raf.length()) ByteArray(0) else {
                    val buf = ByteArray(minOf(length.toLong(), raf.length() - offset).toInt())
                    raf.seek(offset); raf.readFully(buf); buf
                }
            }
            when (file.extension.lowercase()) {
                "iso" -> com.retroplay.domain.library.DiscImages.pspIsoSerial(plain, raf.length())
                "cso" -> com.retroplay.domain.library.DiscImages.cso(plain)?.let { iso ->
                    com.retroplay.domain.library.DiscImages.pspIsoSerial(iso, com.retroplay.domain.library.DiscImages.csoSize(plain) ?: 0L)
                }
                "pbp" -> com.retroplay.domain.library.DiscImages.pbpSerial(plain)
                else -> null
            }
        }
    }.getOrNull()

    /** Discos do jogo (.m3u) e o disco em uso. */
    private var discs = 1
    private var currentDisc = 0

    private fun openMenu(bySystem: Boolean = false) {
        val view = retroView ?: return
        if (menu != null || !gameRunning) return
        // Modo desafio: o RetroAchievements limita pausas seguidas (o app ainda pausa quando o sistema pede).
        if (!bySystem && achievements?.canPause() == false) {
            flash(getString(R.string.ra_blocked_pause))
            return
        }
        graphicsTip = null
        releasePad()
        remoteSent.keys.toList().forEach(::releaseRemote)
        stopRumble()
        stopRewind()
        // Captura a tela do jogo antes de pausar (vira a miniatura dos saves).
        captureThumbnail { lastThumbnail = it }
        setPaused(true)
        clearPhysical()
        val mobile = !com.retroplay.BuildConfig.TV_APP && !DeviceKind.isTv(this)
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
            rewindEnabled = rewindEnabled && !hardcoreOn,
            rewindAvailable = rewind.size > 0,
            shader = shader,
            graphicsLabel = graphicsLabel(),
            qualityLabel = qualityKey()?.let { getString(qualityNames.getValue(it)) },
            aspect = aspect,
            showFps = showFps,
            slotCount = slotCount,
            discs = discs,
            currentDisc = currentDisc,
            dualShock = if (system.id == SystemRegistry.Ids.PLAYSTATION && coreId == "pcsx_rearmed") dualShock else null,
            highlightSeconds = highlights?.availableSeconds ?: 0,
            highlightsOn = highlights != null,
            cheats = cheats,
            achievements = achievementsMenu(current.achievements, page ?: current.page),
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

    /** Página "Conquistas": o resumo na hora; a lista é lida fora da linha da tela ao abrir a página. */
    private fun achievementsMenu(
        before: com.retroplay.feature.game.session.AchievementsState?,
        page: MenuPage,
    ): com.retroplay.feature.game.session.AchievementsState? {
        val ra = achievements ?: return null
        val opening = page == MenuPage.ACHIEVEMENTS && menu?.page != MenuPage.ACHIEVEMENTS
        val state = com.retroplay.feature.game.session.AchievementsState(
            summary = ra.summary,
            list = before?.list.orEmpty(),
            loading = opening || before?.loading == true,
            hardcore = ra.hardcore,
        )
        if (opening) lifecycleScope.launch {
            val list = ra.list()
            val current = menu ?: return@launch
            menu = current.copy(achievements = state.copy(summary = ra.summary, list = list, loading = false))
        }
        return state
    }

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
        if (hardcoreOn) {
            flash(getString(R.string.ra_blocked_load))
            return
        }
        lifecycleScope.launch {
            loadState(slot, showMessage = true)
            resume()
        }
    }

    private suspend fun loadState(slot: Int, showMessage: Boolean) {
        val view = retroView ?: return
        var usedPrevious = false
        val ok = withContext(Dispatchers.IO) {
            fun tryLoad(bytes: ByteArray?) = bytes != null && runCatching { view.unserializeState(bytes) }.getOrDefault(false)
            // Save corrompido (ex.: o jogo fechou enquanto gravava): abre a versão anterior do mesmo slot.
            tryLoad(saves.read(system.id, fileName, slot)) ||
                tryLoad(saves.readPrevious(system.id, fileName, slot)).also { usedPrevious = it }
        }
        if (showMessage || !ok) feedback(ok)
        flash(getString(if (usedPrevious) R.string.loaded_previous_save else if (ok) R.string.loaded_slot else R.string.load_failed, slot))
        if (ok) rewind.clear()
        if (ok) netplay?.forceResync()
    }

    /**
     * "Continuar jogando" na tela inicial da TV, com o jogo que acabou de ser salvo. Só no app da
     * TV (no celular e no Fire TV não faz nada) e sempre fora da thread principal.
     */
    private fun publishTvContinue() {
        if (!com.retroplay.BuildConfig.TV_APP || isGuest) return
        runCatching {
            val last = LastPlayed.read(this)?.takeIf { it.system == system.id.value && it.fileName == fileName } ?: return
            com.retroplay.feature.tvhome.TvContinue.publish(
                applicationContext, last, tvContinueProfile, tvContinueOn,
                getString(R.string.tv_continue_subtitle, system.displayName),
            )
        }
    }

    /** Serializa o estado e grava; [onEmulationThread]=false só com a emulação parada. */
    private fun writeState(slot: Int, thumbnail: ByteArray?, onEmulationThread: Boolean): Boolean {
        val view = retroView ?: return false
        return runCatching {
            val state = view.serializeState(useEmulationThread = onEmulationThread)
            if (state.isEmpty()) return false
            saves.write(system.id, fileName, slot, state, thumbnail)
            // Widget "Continuar" do celular: lembra deste jogo e da imagem de onde parou.
            if (slot == SaveSlot.AUTO && !isGuest) LastPlayed.remember(
                this, LastPlayed(
                    system.id.value, coreId, romPath, fileName,
                    intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName.substringBeforeLast('.'),
                    gameId, System.currentTimeMillis(),
                    File(saves.dir(system.id, fileName), "slot_${SaveSlot.AUTO}.png").absolutePath,
                ),
            )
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

    /** Botão Analog: grava para este jogo e troca o controle na hora. */
    override fun toggleDualShock() {
        val next = if (dualShock) "standard" else "dualshock"
        ioScope.launch {
            settings.set(com.retroplay.domain.settings.ConsoleSettings.PS1_PAD, ScopeRef.game(gameKey), next)
            val snap = settings.current()
            withContext(Dispatchers.Main) {
                applyTouch(snap)
                flash(getString(if (dualShock) R.string.dualshock_on else R.string.dualshock_off))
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
        if (hardcoreOn) {
            flash(getString(R.string.ra_blocked_rewind))
            return
        }
        if (isPs2) {
            flash(getString(R.string.ps2_no_rewind))
            return
        }
        rewindEnabled = !rewindEnabled
        if (!rewindEnabled) rewind.clear()
        refreshMenu()
    }

    override fun rewindSeconds() {
        if (hardcoreOn) return
        val state = rewind.rewind(REWIND_CAPTURES_PER_SECOND * 5) ?: return
        val view = retroView ?: return
        ioScope.launch {
            runCatching { view.unserializeState(state) }
            withContext(Dispatchers.Main) { resume() }
        }
    }

    // ------------------------------------------------------------------ escolhas e controles

    /** Tela larga real do jogo: só o PS2 no ARMSX2 (patches de tela larga); nos demais o WIDE é 16:9. */
    private fun wideAvailable() = isPs2 && coreId == "armsx2" && ps2Patches

    /** Classe com o aparelho frio. A captura só começa ou retoma quando esfriar. */
    private fun ps2RecordingClass(snap: SettingsSnapshot) =
        ConsoleCoreOptions.ps2Class(snap, gameKey, deviceTier, ps2Base ?: ps2Chip, hot = false)

    /** BIOS da região do jogo: código do disco pelo SYSTEM.CNF (do arquivo ou do .m3u). */
    private fun choosePs2Bios(disc: File, biosDir: File): String? {
        val direct = ps2Direct
        val serial = if (direct != null) {
            contentResolver.openFileDescriptor(android.net.Uri.parse(romPath), "r")?.use { pfd ->
                com.retroplay.feature.game.perf.Ps2Launch.serial(java.io.FileInputStream(pfd.fileDescriptor).channel, fileName)
            }
        } else {
            val first = if (disc.extension.equals("m3u", true)) {
                com.retroplay.domain.library.DiscImages.m3uEntries(disc.readText()).firstOrNull()
                    ?.let { e -> File(e).takeIf { it.isAbsolute } ?: File(disc.parentFile, e) }
            } else disc
            first?.takeIf { it.isFile }?.let { f ->
                com.retroplay.feature.game.perf.Ps2Launch.serial(java.io.FileInputStream(f).channel, f.name)
            }
        }
        ps2Serial = serial
        return com.retroplay.feature.game.perf.Ps2Launch.chooseBios(biosDir, serial)
    }

    private val scopeLabels: List<Pair<ScopeRef, String>>
        get() = listOf(
            ScopeRef.game(gameKey) to getString(R.string.ctl_scope_game),
            ScopeRef.system(system.id) to getString(R.string.ctl_scope_system, system.displayName),
            ScopeRef.Global to getString(R.string.ctl_scope_global),
        )

    private fun choiceOf(def: com.retroplay.domain.settings.SettingDef.Choice): Pair<String, List<Pair<String, String>>> {
        val labels = labelsFor(def)
        // Acelerar/frear: só os botões que este console tem.
        val options = if (def == AppSettings.TOUCH_GAS || def == AppSettings.TOUCH_BRAKE || def == AppSettings.TOUCH_FIRE || def == AppSettings.TOUCH_AIM_TARGET) def.options.filter { it in labels } else def.options
        return controlsSnap.value(def, system.id, gameKey) to options.map { it to (labels[it] ?: it) }
    }

    /** Rótulos das escolhas de controle (os mesmos das Configurações). */
    private fun labelsFor(def: com.retroplay.domain.settings.SettingDef.Choice): Map<String, String> = when (def) {
        AppSettings.TOUCH_PAD -> mapOf("auto" to R.string.touch_auto, "always" to R.string.touch_always, "never" to R.string.touch_never).mapValues { getString(it.value) }
        AppSettings.TOUCH_STYLE -> mapOf("classic" to getString(R.string.touch_style_classic), "onzetec" to getString(R.string.touch_style_onzetec), "minimal" to getString(R.string.touch_style_minimal))
        AppSettings.TOUCH_DPAD -> mapOf(
            "auto" to R.string.dpad_auto, "cross" to R.string.dpad_cross, "cross4" to R.string.dpad_cross4,
            "arcade" to R.string.dpad_arcade, "analog" to R.string.dpad_analog, "floating" to R.string.dpad_floating,
            "arrows" to R.string.dpad_arrows, "numpad" to R.string.dpad_numpad, "disc" to R.string.dpad_disc,
            "swipe" to R.string.dpad_swipe, "tilt" to R.string.dpad_tilt,
        ).mapValues { getString(it.value) }
        AppSettings.TOUCH_PAD_OPACITY, AppSettings.TOUCH_SIZE -> def.options.associateWith { "$it%" }
        AppSettings.TOUCH_PRESET -> mapOf("auto" to R.string.preset_auto, "classic" to R.string.preset_classic, "racing" to R.string.preset_racing, "shooter" to R.string.preset_shooter, "soccer" to R.string.preset_soccer).mapValues { getString(it.value) }
        AppSettings.TOUCH_STEER_MODE -> mapOf("slide" to getString(R.string.steer_slide), "tilt" to getString(R.string.steer_tilt))
        AppSettings.TOUCH_GYRO_AIM -> mapOf("off" to R.string.gyro_off, "fire" to R.string.gyro_fire, "touch" to R.string.gyro_touch, "continuous" to R.string.gyro_continuous, "always" to R.string.gyro_always).mapValues { getString(it.value) }
        AppSettings.TOUCH_AIM_AREA -> mapOf("touchpad" to R.string.aim_area_touchpad, "stick" to R.string.aim_area_stick, "off" to R.string.aim_area_off).mapValues { getString(it.value) }
        AppSettings.TOUCH_AIM_FIRE -> mapOf("off" to R.string.aimfire_off, "auto" to R.string.aimfire_auto, "tap" to R.string.aimfire_tap).mapValues { getString(it.value) }
        AppSettings.TOUCH_AIM_FIRE_HOLD -> racingButtonLabels(def)
        AppSettings.MOTION_ZONE, AppSettings.TOUCH_STEER, AppSettings.TOUCH_AIM_SENS, AppSettings.TOUCH_GYRO_SENS -> mapOf("low" to R.string.sens_low, "medium" to R.string.sens_medium, "high" to R.string.sens_high, "fast" to R.string.sens_fast, "extra" to R.string.sens_extra, "turbo" to R.string.sens_turbo, "max" to R.string.sens_max).mapValues { getString(it.value) }
        AppSettings.TOUCH_FIRE -> racingButtonLabels(def)
        AppSettings.TOUCH_AIM_TARGET -> {
            // Analógico direito só onde existe (N64: botões C).
            val auto = shooterTarget("auto")
            mapOf(
                "auto" to getString(R.string.racing_button_auto, getString(aimLabel(auto))),
                "rstick" to getString(R.string.aim_rstick), "face" to getString(R.string.aim_face),
                "dpad" to getString(R.string.aim_dpad), "off" to getString(R.string.aim_off),
            ).filterKeys { it != "rstick" || padSpec?.dualAnalog == true }
        }
        AppSettings.TOUCH_GAS, AppSettings.TOUCH_BRAKE -> racingButtonLabels(def)
        else -> emptyMap()
    }

    private fun shooterTarget(key: String): com.retroplay.domain.input.AimTarget {
        val target = com.retroplay.domain.input.AimTarget.resolve(key, system.id)
        if (key != "auto" || target != com.retroplay.domain.input.AimTarget.OFF) return target
        return if (dualShock) com.retroplay.domain.input.AimTarget.RIGHT_STICK else com.retroplay.domain.input.AimTarget.DPAD
    }

    private fun aimLabel(t: com.retroplay.domain.input.AimTarget) = when (t) {
        com.retroplay.domain.input.AimTarget.RIGHT_STICK -> R.string.aim_rstick
        com.retroplay.domain.input.AimTarget.FACE -> R.string.aim_face
        com.retroplay.domain.input.AimTarget.DPAD -> R.string.aim_dpad
        else -> R.string.aim_off
    }

    /** Botões do console para acelerar/frear: o nome do botão (✕, B...), "Automático (✕)" e "Sem freio". */
    private fun racingButtonLabels(def: com.retroplay.domain.settings.SettingDef.Choice): Map<String, String> {
        val buttons = system.controllerLayout.buttons
        fun label(key: String) = buttons.firstOrNull { it.retroPad.name.equals(key, ignoreCase = true) }?.label
        val (gas, brake) = com.retroplay.domain.input.RacingControls.defaults(system.id)
        val auto = when (def) {
            AppSettings.TOUCH_GAS -> label(gas.name)
            AppSettings.TOUCH_FIRE -> label(com.retroplay.domain.input.ShooterControls.defaultFire(system.id).name)
            else -> brake?.let { label(it.name) }
        }
        return def.options.mapNotNull { key ->
            when (key) {
                "auto" -> key to (auto?.let { getString(R.string.racing_button_auto, it) } ?: getString(R.string.preset_auto))
                "none" -> key to getString(R.string.racing_no_brake)
                else -> label(key)?.let { key to it }
            }
        }.toMap()
    }

    private fun touchDef(id: String) = when (id) {
        "pad_mode" -> AppSettings.TOUCH_PAD
        "opacity" -> AppSettings.TOUCH_PAD_OPACITY
        "size" -> AppSettings.TOUCH_SIZE
        "style" -> AppSettings.TOUCH_STYLE
        "dpad" -> AppSettings.TOUCH_DPAD
        "preset" -> AppSettings.TOUCH_PRESET
        "steer_mode" -> AppSettings.TOUCH_STEER_MODE
        "steer" -> AppSettings.TOUCH_STEER
        "gas" -> AppSettings.TOUCH_GAS
        "brake" -> AppSettings.TOUCH_BRAKE
        "fire" -> AppSettings.TOUCH_FIRE
        "aim_target" -> AppSettings.TOUCH_AIM_TARGET
        "aim_sens" -> AppSettings.TOUCH_AIM_SENS
        "gyro_aim" -> AppSettings.TOUCH_GYRO_AIM
        "gyro_sens" -> AppSettings.TOUCH_GYRO_SENS
        "motion_zone" -> AppSettings.MOTION_ZONE
        "aim_area" -> AppSettings.TOUCH_AIM_AREA
        "aim_fire" -> AppSettings.TOUCH_AIM_FIRE
        "aim_fire_hold" -> AppSettings.TOUCH_AIM_FIRE_HOLD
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
            "quality" -> {
                val def = ConsoleSettings.quality(system.id) ?: return null
                val modes = def.options.filter { it in Ps2Tuning.modes }
                com.retroplay.feature.game.session.MenuChoice(
                    id, getString(R.string.set_ps2_quality),
                    modes.map { it to getString(qualityNames.getValue(it)) },
                    qualityKey() ?: return null, menuPage,
                    details = qualityHints(def).mapValues { getString(it.value) },
                    note = getString(if (controlsSnap.value(AppSettings.LOW_POWER)) R.string.ps2_low_hint else R.string.set_ps2_quality_desc),
                )
            }
            "graphics" -> com.retroplay.feature.game.session.MenuChoice(
                id, getString(R.string.menu_graphics),
                listOf("auto" to getString(R.string.graphics_auto_is, getString(graphicsRes(com.retroplay.domain.settings.Graphics.auto(deviceTier, controlsSnap.value(AppSettings.LOW_POWER)))))) +
                    com.retroplay.domain.settings.GraphicsMode.entries.map { it.key to getString(graphicsRes(it)) },
                if (graphicsAuto) "auto" else graphics.key, menuPage,
                details = mapOf(
                    "auto" to getString(R.string.graphics_auto_desc),
                    "original" to getString(R.string.graphics_original_desc),
                    "sharp" to getString(if (system.id in com.retroplay.domain.settings.Graphics.THREE_D) R.string.graphics_sharp_desc_3d else R.string.graphics_sharp_desc),
                    "hd" to getString(if (system.id in com.retroplay.domain.settings.Graphics.THREE_D) R.string.graphics_hd_desc_3d else R.string.graphics_hd_desc),
                    "retro" to getString(R.string.graphics_retro_desc),
                ),
            )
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
                        "preset" -> R.string.set_touch_preset
                        "steer_mode" -> R.string.set_steer_mode
                        "steer" -> R.string.set_steer
                        "gas" -> R.string.set_gas
                        "brake" -> R.string.set_brake
                        "fire" -> R.string.set_fire
                        "aim_target" -> R.string.set_aim_target
                        "aim_sens" -> R.string.set_aim_sens
                        "gyro_aim" -> R.string.set_gyro_aim
                        "gyro_sens" -> R.string.set_gyro_sens
                        "motion_zone" -> R.string.motion_zone
                        "aim_area" -> R.string.set_aim_area
                        "aim_fire" -> R.string.set_aimfire
                        "aim_fire_hold" -> R.string.set_aimfire_hold
                        else -> R.string.set_touch_dpad
                    },
                )
                val details = if (def == AppSettings.MOTION_ZONE) mapOf(
                    "low" to R.string.motion_low, "medium" to R.string.motion_medium, "high" to R.string.motion_high,
                ).mapValues { getString(it.value) } else if (def == AppSettings.TOUCH_DPAD) mapOf(
                    "auto" to R.string.dpad_auto_desc, "cross" to R.string.dpad_cross_desc, "cross4" to R.string.dpad_cross4_desc,
                    "arcade" to R.string.dpad_arcade_desc, "analog" to R.string.dpad_analog_desc, "floating" to R.string.dpad_floating_desc,
                    "arrows" to R.string.dpad_arrows_desc, "numpad" to R.string.dpad_numpad_desc, "disc" to R.string.dpad_disc_desc,
                    "swipe" to R.string.dpad_swipe_desc, "tilt" to R.string.dpad_tilt_desc,
                ).mapValues { getString(it.value) } else if (def == AppSettings.TOUCH_PRESET) mapOf(
                    "auto" to R.string.preset_auto_desc, "classic" to R.string.preset_classic_desc, "racing" to R.string.preset_racing_desc,
                    "shooter" to R.string.preset_shooter_desc,
                    "soccer" to R.string.preset_soccer_desc,
                ).mapValues { getString(it.value) } else if (def == AppSettings.TOUCH_GYRO_AIM) mapOf(
                    "off" to R.string.gyro_off_desc, "fire" to R.string.gyro_fire_desc, "touch" to R.string.gyro_touch_desc, "always" to R.string.gyro_always_desc, "continuous" to R.string.gyro_continuous_desc,
                ).mapValues { getString(it.value) } else if (def == AppSettings.TOUCH_AIM_AREA) mapOf(
                    "touchpad" to R.string.aim_area_touchpad_desc, "stick" to R.string.aim_area_stick_desc, "off" to R.string.aim_area_off_desc,
                ).mapValues { getString(it.value) } else if (def == AppSettings.TOUCH_AIM_FIRE) mapOf(
                    "off" to R.string.aimfire_off_desc, "auto" to R.string.aimfire_auto_desc, "tap" to R.string.aimfire_tap_desc,
                ).mapValues { getString(it.value) } else if (def == AppSettings.TOUCH_AIM_TARGET) mapOf(
                    "auto" to R.string.aim_auto_desc, "rstick" to R.string.aim_rstick_desc, "face" to R.string.aim_face_desc,
                    "dpad" to R.string.aim_dpad_desc, "off" to R.string.aim_off_desc,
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
            preset = label(AppSettings.TOUCH_PRESET),
            combos = combosOf(snap).joinToString(", ") { c -> c.joinToString("") { it.label } },
            racing = padRacing != null,
            steerMode = label(AppSettings.TOUCH_STEER_MODE),
            steer = label(AppSettings.TOUCH_STEER),
            autoGas = snap.value(AppSettings.TOUCH_AUTO_GAS, sys, gameKey),
            gas = label(AppSettings.TOUCH_GAS),
            brake = label(AppSettings.TOUCH_BRAKE),
            shooter = padShooter != null,
            fire = label(AppSettings.TOUCH_FIRE),
            aimTarget = label(AppSettings.TOUCH_AIM_TARGET),
            aimSens = label(AppSettings.TOUCH_AIM_SENS),
            aimInvert = snap.value(AppSettings.TOUCH_AIM_INVERT, sys, gameKey),
            autofire = snap.value(AppSettings.TOUCH_AUTOFIRE, sys, gameKey),
            soccerSprint = if (padSoccer != null && com.retroplay.domain.input.SoccerControls.defaults(sys).sprint != null) snap.value(AppSettings.TOUCH_SOCCER_SPRINT, sys, gameKey) else null,
            gyroAvailable = hasGyro && padShooter != null && padShooter?.aim != com.retroplay.domain.input.AimTarget.OFF,
            hasGyroscope = hasGyro,
            wheelAvailable = hasWheel,
            tiltOn = padRacing?.tiltSteer == true || padTilt,
            motionZone = label(AppSettings.MOTION_ZONE),
            gyroAim = label(AppSettings.TOUCH_GYRO_AIM),
            gyroOn = hasGyro && padShooter?.aim != com.retroplay.domain.input.AimTarget.OFF && snap.value(AppSettings.TOUCH_GYRO_AIM, sys, gameKey) != "off",
            gyroSens = label(AppSettings.TOUCH_GYRO_SENS),
            aimArea = label(AppSettings.TOUCH_AIM_AREA),
            aimFire = label(AppSettings.TOUCH_AIM_FIRE),
            aimFireAvailable = racingButtonLabels(AppSettings.TOUCH_AIM_FIRE_HOLD).isNotEmpty(),
            aimFireOn = snap.value(AppSettings.TOUCH_AIM_FIRE, sys, gameKey) != "off",
            aimFireHold = label(AppSettings.TOUCH_AIM_FIRE_HOLD),
            vehicle = snap.value(AppSettings.TOUCH_VEHICLE, sys, gameKey),
            hold = holdOf(snap).joinToString(", ") { it.label },
            hidden = com.retroplay.feature.game.touch.VirtualPadModel.decodeHidden(snap.value(hiddenDef(snap), sys, gameKey)).let { ids ->
                hideable().filter { it.first in ids }.joinToString(", ") { it.second }
            },
            gamepads = pads,
            remapped = MappingCodec.decode(snap.value(AppSettings.MAPPING, sys, gameKey)).size,
        )
    }

    private fun graphicsRes(mode: com.retroplay.domain.settings.GraphicsMode) = when (mode) {
        com.retroplay.domain.settings.GraphicsMode.ORIGINAL -> R.string.graphics_original
        com.retroplay.domain.settings.GraphicsMode.SHARP -> R.string.graphics_sharp
        com.retroplay.domain.settings.GraphicsMode.HD -> R.string.graphics_hd
        com.retroplay.domain.settings.GraphicsMode.RETRO -> R.string.graphics_retro
    }

    private var editingImage = false

    private fun qualityKey(): String? {
        if (discRecovery || netplayLaunch != null) return null
        val def = ConsoleSettings.quality(system.id) ?: return null
        return controlsSnap.value(def, system.id, gameKey)
    }

    private fun graphicsLabel(): String =
        if (graphicsAuto) getString(R.string.graphics_auto_is, getString(graphicsRes(graphics))) else getString(graphicsRes(graphics))

    // Uma edição por vez. Não reinicia a máquina nem toca nos estados salvos.
    private fun changeImage(id: String, value: String) {
        if (editingImage) return
        val mode = ConsoleSettings.quality(system.id)
        val scope = ScopeRef.game(gameKey).prefix
        val changes = mutableMapOf<String,String>()
        when (id) {
            "quality" -> {
                if (mode == null || value !in mode.options || qualityKey() == null) return
                changes[scope + mode.key] = value
                if (value == "original" || value == "light") {
                    changes[scope + AppSettings.GRAPHICS.key] = "original"
                    changes[scope + AppSettings.SHADER.key] = "auto"
                } else if (value == "auto") changes[scope + AppSettings.GRAPHICS.key] = "auto"
            }
            "graphics" -> {
                if (value !in AppSettings.GRAPHICS.options) return
                changes[scope + AppSettings.GRAPHICS.key] = value
                changes[scope + AppSettings.SHADER.key] = "auto"
                if (mode != null && qualityKey() != null) changes[scope + mode.key] = when (value) {
                    "original" -> "original"
                    "hd" -> if ("enhanced" in mode.options) "enhanced" else "maximum"
                    else -> "auto"
                }
            }
            "shader" -> changes[scope + AppSettings.SHADER.key] = value
            else -> return
        }
        editingImage = true
        lifecycleScope.launch {
            try {
                val old = settings.current()
                settings.importRaw(changes, replace = false)
                val next = SettingsSnapshot(old.raw + changes)
                if (exiting || isFinishing) return@launch
                val before = coreVariables(old)
                val after = coreVariables(next)
                controlsSnap = next
                graphicsAuto = next.value(AppSettings.GRAPHICS, system.id, gameKey) == "auto"
                graphics = com.retroplay.domain.settings.Graphics.resolve(next, system.id, gameKey, deviceTier)
                shader = ShaderChoice.of(com.retroplay.domain.settings.Graphics.shader(next, system.id, gameKey, deviceTier))
                ps2ManualOverride()
                if (qualityKey() == "light") {
                    highlights?.suspendCapture()
                    rewindEnabled = false
                } else if (mode != null && old.value(mode, system.id, gameKey) == "light" && !isPs2 &&
                    !discRecovery && netplayLaunch == null) {
                    rewindEnabled = next.value(AppSettings.REWIND, system.id, gameKey)
                }
                retroView?.shader = shaderConfig(shader)
                if (!discRecovery && netplayLaunch == null && after.any { v -> before.none { it.key == v.key && it.value == v.value } }) {
                    sendGraphicsChanges(before, after) { ok ->
                        if (!ok) flash(getString(R.string.quality_next))
                    }
                }
                retroView?.requestRender()
                refreshMenu(MenuPage.MAIN)
            } catch (_: java.io.IOException) {
                flash(getString(R.string.ps2_mode_failed))
            } finally {
                editingImage = false
            }
        }
    }

    override fun openChoice(id: String) {
        val current = menu ?: return
        val choice = buildChoice(id) ?: return
        menu = current.copy(page = MenuPage.CHOICE, choice = choice)
    }

    override fun choose(id: String, value: String) {
        if (id == "quality" || id == "graphics" || id == "shader") imageEdited = true
        when (id) {
            "aspect" -> setAspect(AspectChoice.of(value))
            "quality", "graphics", "shader" -> {
                changeImage(id, value)
                return
            }
            "scope" -> {
                controlsScope = scopeLabels.firstOrNull { it.first.prefix == value }?.first ?: controlsScope
                refreshMenu(MenuPage.CONTROLS)
                return
            }
            else -> {
                val def = touchDef(id) ?: return
                if (def == AppSettings.TOUCH_PRESET) padInCar = null
                saveControl(def, value)
                refreshMenu(MenuPage.CONTROLS)
                return
            }
        }
        refreshMenu(MenuPage.MAIN)
    }

    private var graphicsTip by mutableStateOf<String?>(null)
    private var imageEdited = false

    // Uma única dica por perfil e jogo. Não captura o foco, não pausa nem grava qualidade.
    private fun suggestGraphics(snap: SettingsSnapshot) {
        if (discRecovery || netplayLaunch != null || deviceHot) return
        val target = QualitySuggestion.target(snap, system.id, gameKey, deviceTier, ps2Chip,
            isPs2 && (ps2Memory.slowAt != null || ps2Base == Ps2Class.WEAK)) ?: return
        val prefix = AppSettings.coreOptionPrefix(coreId)
        if (listOf(ScopeRef.Global, ScopeRef.system(system.id), ScopeRef.game(gameKey))
                .any { snap.keysIn(it, prefix).isNotEmpty() }) return
        val key = "graphics_tip_390|${snap.activeProfile}|$gameKey"
        val prefs = getSharedPreferences("game_tips", MODE_PRIVATE)
        if (prefs.getBoolean(key, false)) return
        val power = getSystemService(android.os.PowerManager::class.java)
        fun limited(): Boolean = deviceHot || batteryGameMode() || power?.isPowerSaveMode == true ||
            (android.os.Build.VERSION.SDK_INT >= 29 &&
                (power?.currentThermalStatus ?: 0) >= android.os.PowerManager.THERMAL_STATUS_MODERATE)
        if (limited()) return
        lifecycleScope.launch {
            val meter = QualitySuggestion()
            var last = LibretroDroid.framesRun()
            var at = SystemClock.elapsedRealtime()
            var rate = LibretroDroid.contentFps()
            var previous = false
            // Janela curta. Sem observador permanente ou consultas à rede.
            repeat(90) {
                delay(1_000)
                if (isFinishing || exiting || isDestroyed || imageEdited || deviceHot) return@launch
                val playing = gameRunning && menu == null && !ps2Paused && speed == 1 && !rewinding &&
                    !tubeShowing && toast == null && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                val now = SystemClock.elapsedRealtime()
                val frames = LibretroDroid.framesRun()
                val hz = LibretroDroid.contentFps()
                val ratio = Ps2Output.speed(frames - last, now - at, hz, rate)
                val ready = if (target == "light") meter.struggling(ratio, playing && previous)
                    else meter.ready(ratio, playing && previous)
                previous = playing
                at = now
                rate = hz
                last = frames
                if (ready) {
                    if (limited()) return@launch
                    val mode = target != "sharp"
                    graphicsTip = getString(if (target == "light") R.string.quality_slow else R.string.quality_suggestion,
                        getString(if (mode) R.string.set_ps2_quality else R.string.menu_graphics),
                        getString(if (mode) qualityNames.getValue(target) else R.string.graphics_sharp))
                    prefs.edit().putBoolean(key, true).apply()
                    delay(7_000)
                    graphicsTip = null
                    return@launch
                }
            }
        }
    }

    /**
     * Resposta instantânea (run-ahead): liga no motor depois do primeiro quadro e avisa se ela
     * desligar sozinha (aparelho sem folga ou núcleo que não salva estado).
     */
    private fun startRunAhead() {
        if (runAheadFrames <= 0) return
        LibretroDroid.setRunAhead(runAheadFrames)
        lifecycleScope.launch {
            while (isActive && !isFinishing) {
                delay(2_000)
                when (LibretroDroid.runAheadStatus()) {
                    LibretroDroid.RUN_AHEAD_SLOW -> { flash(getString(R.string.run_ahead_slow), 4_000); return@launch }
                    LibretroDroid.RUN_AHEAD_UNSUPPORTED -> { flash(getString(R.string.run_ahead_unsupported), 4_000); return@launch }
                    0 -> return@launch
                }
            }
        }
    }

    /**
     * Consoles 3D: avisa o Android da carga de cada quadro (ADPF) para ele subir a velocidade do
     * processador antes de o quadro atrasar; depois de alguns segundos junta as linhas mais ocupadas
     * do núcleo. PS2: quando o aparelho esquenta, os gráficos descem um degrau (e voltam ao esfriar).
     */
    private fun startPerformance(view: GLRetroView) {
        if (system.id !in com.retroplay.domain.settings.Graphics.THREE_D) return
        val render = view.renderThreadId
        val boost = if (render != 0) com.retroplay.feature.game.perf.PerfBoost.start(this, intArrayOf(render)) else null
        if (boost != null) {
            perfBoost = boost
            if (isPs2) boost.followContent(LibretroDroid.contentFps())
            view.onFrameWork = boost::report
            ioScope.launch {
                val before = com.retroplay.feature.game.perf.PerfBoost.threadTimes()
                kotlinx.coroutines.delay(5_000)
                val busy = com.retroplay.feature.game.perf.PerfBoost.busiest(before, com.retroplay.feature.game.perf.PerfBoost.threadTimes(), skip = setOf(render))
                if (busy.isNotEmpty()) perfBoost?.addThreads(busy)
            }
        }
        if (ConsoleSettings.quality(system.id) != null && !discRecovery && netplayLaunch == null) {
            heat = com.retroplay.feature.game.perf.DeviceHeat(this) { hot -> onHeat(hot) }.also { it.start() }
        }
    }

    /**
     * Vulkan ou OpenGL no ARMSX2: pela escolha do jogador, pelo aparelho e pelo que já aconteceu
     * aqui (uma tentativa que travou o app conta como falha; o "Automático" então fica no OpenGL).
     */
    private suspend fun chooseVulkan() {
        val gate = com.retroplay.feature.game.perf.VulkanGate.of(this)
        vulkanGate = gate
        val (crashed, supported) = withContext(Dispatchers.IO) { gate.settleUnfinished() to com.retroplay.feature.game.perf.VulkanGate.supported() }
        val local = settings.current().value(ConsoleSettings.PS2_RENDERER, system.id, gameKey)
        val choice = ps2Profile?.renderer(local) ?: local
        vulkanOn = com.retroplay.domain.settings.Ps2Tuning.useVulkan(choice, supported, gate.failedBefore())
        vulkanForced = choice == "vulkan"
        if (crashed && !vulkanOn) flash(getString(R.string.ps2_vulkan_fallback), millis = 5_000)
        if (vulkanOn) withContext(Dispatchers.IO) { gate.begin() }
    }

    /** Chave do jogo para o que o PS2 aprende (cada núcleo tem o seu). */
    private var ps2LearnKey = ""
    private var ps2Serial: String? = null
    private var ps2Profile: com.retroplay.domain.settings.Ps2Profile? = null
    private var ps2Limited = false
    private var ps2Paused = false
    private var ps2Epoch = 0
    private var ps2Request = 0
    private var ps2Sending = false
    private var ps2ManualChange = false
    private var ps2Surface: Pair<Int, Int>? = null

    private fun autoPs2Output(snap: SettingsSnapshot): Boolean {
        val prefix = AppSettings.coreOptionPrefix(coreId)
        val custom = listOf(ScopeRef.Global, ScopeRef.system(system.id), ScopeRef.game(gameKey))
            .any { snap.keysIn(it, prefix).isNotEmpty() }
        return !ps2ManualChange && Ps2Output.automatic(
            snap.value(ConsoleSettings.PS2_QUALITY, system.id, gameKey),
            snap.value(AppSettings.GRAPHICS, system.id, gameKey),
            snap.value(AppSettings.SHADER, system.id, gameKey),
            snap.value(AppSettings.LOW_POWER), discRecovery, netplayLaunch != null, custom)
    }

    // Só a camada GL é redimensionada. A camada Compose e o toque continuam em pixels da tela.
    private fun lightPs2Output(snap: SettingsSnapshot) =
        !discRecovery && netplayLaunch == null &&
            snap.value(ConsoleSettings.PS2_QUALITY, system.id, gameKey) == "light"

    private fun updatePs2Output() {
        val view = retroView ?: return
        if (!isPs2 || isFinishing || exiting || isDestroyed) return
        // O modo Levíssimo mantém o limite da superfície mesmo nos aparelhos fortes.
        val limit = lightPs2Output(controlsSnap) || ((ps2Base == Ps2Class.WEAK || deviceHot) && autoPs2Output(controlsSnap))
        val target = Ps2Output.size(view.width, view.height, limit)
        if (target == ps2Surface) return
        if (target == null) view.holder.setSizeFromLayout()
        else view.holder.setFixedSize(target.first, target.second)
        ps2Surface = target
        ps2Epoch++
    }

    private fun ps2ManualOverride() {
        if (!isPs2) return
        ps2ManualChange = true
        updatePs2Output()
    }

    /**
     * PS2: abre na classe aprendida neste celular (se houver) e avisa, na primeira vez do jogo,
     * que os efeitos visuais vão ser montados (das próximas vezes vêm da memória de efeitos).
     */
    private suspend fun rememberPs2() {
        val memories = com.retroplay.feature.game.perf.Ps2Memories.of(this)
        ps2Memories = memories
        val detected = ps2Chip ?: com.retroplay.domain.settings.Ps2Tuning.fromTier(deviceTier)
        withContext(Dispatchers.IO) {
            com.retroplay.feature.game.perf.Ps2Memories.effectsDir(filesDir).mkdirs()
            ps2Memory = memories.read(ps2LearnKey, vulkanOn)
            ps2FirstTime = memories.firstTime(ps2LearnKey, vulkanOn)
            if (ps2FirstTime) memories.markSeen(ps2LearnKey, vulkanOn)
        }
        ps2Base = Ps2Learning.start(ps2Profile?.limit(detected) ?: detected, ps2Memory)
        if (ps2FirstTime && coreId == "armsx2") flash(getString(R.string.ps2_effects_first), millis = 6_000)
    }

    private fun ps2Learns(snap: SettingsSnapshot) =
        !ps2ManualChange && !discRecovery && netplayLaunch == null &&
        snap.value(ConsoleSettings.PS2_QUALITY, system.id, gameKey) == "auto" &&
        !snap.value(AppSettings.LOW_POWER)

    // Apenas as opções dinâmicas. A fila GL separa as escritas das chamadas a retro_run.
    // A releitura confirma o recebimento pela ponte, não a velocidade real do jogo.
    private fun sendGraphicsChanges(before: Array<Variable>, after: Array<Variable>, done: (Boolean) -> Unit) {
        val view = retroView ?: return done(false)
        val previous = before.associate { it.key to it.value }
        val delta = after.filter { previous[it.key] != it.value }
        if (delta.isEmpty()) return done(false)
        val id = ++ps2Request
        ps2Sending = true
        val queued = runCatching {
            view.queueEvent {
                val sent = runCatching {
                    view.updateVariables(*delta.toTypedArray())
                    val actual = view.getVariables().associate { it.key to it.value }
                    delta.all { actual[it.key] == it.value }
                }.getOrDefault(false)
                view.post {
                    if (id == ps2Request && !isFinishing && !isDestroyed) {
                        ps2Sending = false
                        done(sent)
                    }
                }
            }
        }.isSuccess
        if (!queued) {
            ps2Sending = false
            done(false)
        }
    }

    private fun watchPs2Speed() {
        val memories = ps2Memories ?: return
        lifecycleScope.launch {
            val initial = settings.current()
            if (!ps2Learns(initial) || !autoPs2Output(initial)) return@launch
            val control = Ps2Adaptation(ps2FirstTime)
            var lastFrames = LibretroDroid.framesRun()
            var lastAt = SystemClock.elapsedRealtime()
            var lastRate = LibretroDroid.contentFps()
            var epoch = ps2Epoch
            var wasPlaying = false
            while (isActive && !isFinishing && !exiting && !ps2ManualChange) {
                delay(Ps2Adaptation.SAMPLE_MS)
                val frames = LibretroDroid.framesRun()
                val at = SystemClock.elapsedRealtime()
                val rate = LibretroDroid.contentFps()
                if (rate != lastRate) perfBoost?.followContent(rate)
                val playing = gameRunning && menu == null && !ps2Paused && speed == 1 && !rewinding &&
                    !deviceHot && !ps2Sending && !exiting && !ps2ManualChange &&
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                val valid = playing && wasPlaying && epoch == ps2Epoch
                val ratio = if (valid) Ps2Output.speed(frames - lastFrames, at - lastAt, rate, lastRate) else 0.0
                wasPlaying = playing
                lastFrames = frames
                lastAt = at
                lastRate = rate
                epoch = ps2Epoch
                if (!valid) { control.interrupt(); continue }
                val current = ps2Base ?: continue
                val lower = Ps2Tuning.down(current)
                val view = retroView ?: return@launch
                val canResize = Ps2Output.size(view.width, view.height, current == Ps2Class.OK) != null
                val action = control.sample(ratio, lower != current &&
                    (coreId != "play" || current != Ps2Class.OK || canResize))
                if (action == Ps2Adaptation.Action.WAIT) continue
                val snap = settings.current()
                if (!ps2Learns(snap) || !autoPs2Output(snap)) return@launch
                if (epoch != ps2Epoch || deviceHot || menu != null || exiting || isFinishing) continue
                if (action == Ps2Adaptation.Action.REMEMBER) {
                    withContext(Dispatchers.IO) { memories.write(ps2LearnKey, vulkanOn, ps2Memory) }
                    continue
                }
                val before = coreVariables(snap)
                val after = coreVariables(snap, base = lower)
                // O Play! já está em 1x no intermediário, mas podemos aliviar a saída.
                val resizeOnly = canResize && before.associate { it.key to it.value } == after.associate { it.key to it.value }
                sendGraphicsChanges(before, after) { sent ->
                    if ((sent || resizeOnly) && !ps2ManualChange && !deviceHot && !exiting) {
                        ps2Memory = Ps2Learning.slow(current, ps2Memory)
                        ps2Base = lower
                        ps2Limited = true
                        highlights?.suspendCapture()
                        updatePs2Output()
                        control.reduced()
                        if (menu == null && !deviceHot) flash(getString(R.string.ps2_learn_down), millis = 3_500)
                    }
                }
            }
        }
    }

    /** Acompanha a ponte Vulkan: quadros saindo = funciona; falhou (até no meio do jogo) = reabre em OpenGL. */
    private fun watchVulkan(core: com.retroplay.domain.system.CoreDescriptor, romUri: String) {
        val gate = vulkanGate ?: return
        lifecycleScope.launch {
            while (isActive && !isFinishing) {
                when (com.swordfish.libretrodroid.LibretroDroid.vulkanStatus()) {
                    com.swordfish.libretrodroid.LibretroDroid.VULKAN_RUNNING -> if (!vulkanSettled) {
                        vulkanSettled = true
                        withContext(Dispatchers.IO) { gate.worked() }
                    }
                    com.swordfish.libretrodroid.LibretroDroid.VULKAN_FAILED -> {
                        vulkanFailed(core, romUri)
                        return@launch
                    }
                }
                delay(if (vulkanSettled) 2_000 else 500)
            }
        }
    }

    private fun vulkanFailed(core: com.retroplay.domain.system.CoreDescriptor, romUri: String) {
        if (isFinishing) return
        vulkanSettled = true
        vulkanGate?.failed()
        // "Vulkan" escolhido à mão: reabrir daria Vulkan de novo; explica e sugere o OpenGL.
        if (vulkanForced) {
            showErrorAndExit(getString(R.string.ps2_vulkan_forced_failed))
            return
        }
        android.widget.Toast.makeText(this, R.string.ps2_vulkan_fallback, android.widget.Toast.LENGTH_LONG).show()
        relaunch(system, core, romUri)
    }

    private fun onHeat(hot: Boolean) {
        val next = hot || batteryGameMode()
        if (next == deviceHot || isFinishing || discRecovery || netplayLaunch != null) return
        ps2Epoch++
        deviceHot = next
        if (next) graphicsTip = null
        if (next) highlights?.suspendCapture()
        if (isPs2) updatePs2Output()
        lifecycleScope.launch {
            // Acompanhar o modo em uso durante a partida.
            val current = settings.current()
            val def = ConsoleSettings.quality(system.id) ?: return@launch
            val key = ScopeRef.game(gameKey).prefix + def.key
            val snap = SettingsSnapshot(current.raw + (key to controlsSnap.value(def, system.id, gameKey)))
            if (next != deviceHot || exiting || isFinishing) return@launch
            val before = coreVariables(snap, hot = !next)
            val after = coreVariables(snap)
            sendGraphicsChanges(before, after) { sent ->
                if (sent && menu == null && next == deviceHot) {
                    flash(getString(if (next) R.string.ps2_hot else R.string.ps2_cool), millis = 3_500)
                }
            }
            if (!next && qualityKey() != "light" && (!isPs2 || Ps2Learning.captureAllowed(true, next, ps2Limited)) && !ps2Paused && menu == null &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) highlights?.start()
        }
    }

    /** Modo de jogo do Android em "economia de bateria" (Android 12+): o PS2 fica mais leve. */
    private fun batteryGameMode(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return false
        val gm = getSystemService(android.app.GameManager::class.java) ?: return false
        return runCatching { gm.gameMode == android.app.GameManager.GAME_MODE_BATTERY }.getOrDefault(false)
    }

    /** PS2 em .iso: dica (uma vez) de que o CHD ocupa menos espaço e carrega mais rápido. */
    private fun ps2ChdTip() {
        if (fileName.substringAfterLast('.').lowercase() != "iso") return
        val prefs = getSharedPreferences("game_tips", MODE_PRIVATE)
        if (prefs.getBoolean("ps2_chd", false)) return
        prefs.edit().putBoolean("ps2_chd", true).apply()
        flash(getString(R.string.ps2_chd_tip), millis = 6_000)
    }

    /** Proporção: o app ajusta a imagem na hora; "pixels quadrados" também avisa o núcleo. */
    private fun setAspect(choice: AspectChoice) {
        val before = aspect
        aspect = choice
        if (wideAvailable() && (choice == AspectChoice.WIDE) != (before == AspectChoice.WIDE)) {
            // Os patches de tela larga do ARMSX2 só valem quando o jogo é aberto de novo.
            retroView?.let { gl -> gl.queueEvent {
                gl.updateVariables(Variable("armsx2_widescreen_patches", if (choice == AspectChoice.WIDE) "enabled" else "disabled"))
            } }
            flash(getString(R.string.aspect_wide_restart))
        }
        val view = retroView
        CoreAspect.override(choice).let { (mode, value) -> view?.setAspectOverride(mode, value) }
        CoreAspect.forCore(coreId)?.let { opt ->
            val v = if (choice == AspectChoice.PIXEL_PERFECT) opt.pixelPerfect else opt.original
            runCatching { view?.updateVariables(Variable(opt.key, v)) }
        }
        view?.requestRender()
        ioScope.launch { settings.set(AppSettings.ASPECT, ScopeRef.system(system.id), choice.key) }
    }

    override fun toggle(id: String) {
        if (id == "motion") { toggleMotion(); return }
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
            "auto_gas" -> AppSettings.TOUCH_AUTO_GAS
            "aim_invert" -> AppSettings.TOUCH_AIM_INVERT
            "autofire" -> AppSettings.TOUCH_AUTOFIRE
            "vehicle" -> AppSettings.TOUCH_VEHICLE
            "soccer_sprint" -> AppSettings.TOUCH_SOCCER_SPRINT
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
        editHidden = padHidden
        editLooks = padLooks
        editCustoms = padCustoms
        editCustomSheet = null
        editSelected = null
        editUndo.clear()
        editUndoSize = 0
        editingPad = true
    }

    /** Guarda o estado do editor antes de uma mudança (Desfazer volta até 30 passos). */
    private fun pushUndo() {
        val now = EditSnap(editOffsets, editLooks, editHidden, editCustoms)
        if (editUndo.lastOrNull() == now) return
        editUndo.addLast(now)
        while (editUndo.size > 30) editUndo.removeFirst()
        editUndoSize = editUndo.size
    }

    private fun undoEdit() {
        val (o, l, h, c) = editUndo.removeLastOrNull() ?: return
        editOffsets = o
        editLooks = l
        editHidden = h
        editCustoms = c
        editUndoSize = editUndo.size
    }

    /** Apaga um botão criado (e a posição, a ficha e o "escondido" dele). */
    private fun deleteCustom(id: String) {
        pushUndo()
        editCustoms = editCustoms.filterNot { it.id == id }
        editOffsets = editOffsets - id
        editLooks = editLooks - id
        editHidden = editHidden - id
        editCustomSheet = null
        editSelected = null
    }

    override fun remap() {
        remapping = true
    }

    override fun resetRemap() {
        val scope=controlsScope
        lifecycleScope.launch {
            settings.set(AppSettings.MAPPING, scope, null)
            val snap=settings.current()
            controlsSnap=snap
            applyMapping(snap)
            padSessions.clear()
            refreshMenu()
        }
    }

    /** Editor do controle na tela sobre o jogo pausado: arrastar, tocar para a ficha do botão, Desfazer, Salvar, Restaurar, Cancelar. */
    @androidx.compose.runtime.Composable
    private fun PadEditorOverlay() {
        val spec = padSpec ?: run { editingPad = false; return }
        androidx.activity.compose.BackHandler {
            when {
                editCustomSheet != null -> editCustomSheet = null
                editSelected != null -> editSelected = null
                else -> editingPad = false
            }
        }
        val accent = androidx.tv.material3.MaterialTheme.colorScheme.primary
        val look = com.retroplay.feature.game.touch.PadLook(padSkin, padOpacity, accent)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).testTag("pad_editor")) {
            com.retroplay.feature.game.touch.VirtualPadEditor(spec, look, padScale, editOffsets, onChange = { editOffsets = it }, style = padDirection, racing = padRacing, shooter = padShooter, soccer = padSoccer,
                hidden = editHidden, onHiddenChange = { pushUndo(); editHidden = it },
                looks = editLooks, selected = editSelected, onSelect = { editSelected = it }, onDragStart = { pushUndo() },
                customs = editCustoms,
            )
            val sheet = editCustomSheet
            val selectedElement = editSelected?.let { id ->
                com.retroplay.feature.game.touch.VirtualPadModel(spec, 1000f, 500f, padScale, racing = padRacing, shooter = padShooter, soccer = padSoccer, customs = editCustoms)
                    .all.firstOrNull { it.id == id }
            }
            if (sheet != null) {
                com.retroplay.feature.game.touch.CustomButtonSheet(
                    sheet.first, spec, accent, isNew = sheet.second,
                    onSave = { b ->
                        pushUndo()
                        editCustoms = if (editCustoms.any { it.id == b.id }) editCustoms.map { if (it.id == b.id) b else it } else editCustoms + b
                        editCustomSheet = null
                    },
                    onDelete = { deleteCustom(sheet.first.id) },
                    onCancel = { editCustomSheet = null },
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (selectedElement != null) {
                val custom = selectedElement.custom
                com.retroplay.feature.game.touch.ButtonLookPanel(
                    selectedElement, editLooks[selectedElement.id] ?: com.retroplay.feature.game.touch.ButtonLook(), accent,
                    onChange = { l ->
                        pushUndo()
                        editLooks = if (l.isDefault) editLooks - selectedElement.id else editLooks + (selectedElement.id to l)
                    },
                    onDone = { editSelected = null },
                    modifier = Modifier.align(Alignment.Center),
                    onCommand = custom?.let { c -> { editCustomSheet = c to false } },
                    onDelete = custom?.let { c -> { deleteCustom(c.id) } },
                )
            } else {
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                Text(androidx.compose.ui.res.stringResource(R.string.touch_editor_hint), color = Color.White)
                Text(controlsState().scope, color = Color.White.copy(alpha = 0.7f))
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    com.retroplay.ui.tv.Button(onClick = {
                        saveControl(layoutDef(controlsSnap), com.retroplay.feature.game.touch.PadLayoutCodec.encode(editOffsets).ifEmpty { null })
                        if (editLooks != padLooks) saveControl(looksDef(controlsSnap), com.retroplay.feature.game.touch.ButtonLookCodec.encode(editLooks).ifEmpty { null })
                        if (editCustoms != padCustoms) {
                            saveControl(customDef(controlsSnap), com.retroplay.domain.input.CustomButtonCodec.encode(editCustoms).ifEmpty { null })
                            releasePad()
                        }
                        padCustoms = editCustoms
                        if (editHidden != padHidden) saveHidden(editHidden)
                        padOffsets = editOffsets
                        padLooks = editLooks
                        padHidden = editHidden
                        editingPad = false
                        flash(getString(R.string.ctl_saved))
                    }, modifier = Modifier.testTag("touch_save")) { Text(androidx.compose.ui.res.stringResource(R.string.save)) }
                    if (editCustoms.size < com.retroplay.domain.input.CustomButton.MAX) {
                        com.retroplay.ui.tv.OutlinedButton(onClick = {
                            editCustomSheet = com.retroplay.domain.input.CustomButton(com.retroplay.domain.input.CustomButton.nextId(editCustoms), com.retroplay.domain.input.CustomKind.NORMAL, 0.5f, 0.42f) to true
                        }, modifier = Modifier.testTag("touch_add")) {
                            Text(androidx.compose.ui.res.stringResource(R.string.custom_add))
                        }
                    }
                    if (editUndoSize > 0) {
                        com.retroplay.ui.tv.OutlinedButton(onClick = { undoEdit() }, modifier = Modifier.testTag("touch_undo")) {
                            Text(androidx.compose.ui.res.stringResource(R.string.touch_undo))
                        }
                    }
                    com.retroplay.ui.tv.OutlinedButton(onClick = { pushUndo(); editOffsets = emptyMap(); editLooks = emptyMap() }, modifier = Modifier.testTag("touch_reset")) {
                        Text(androidx.compose.ui.res.stringResource(R.string.touch_reset))
                    }
                    if (editHidden.isNotEmpty()) {
                        com.retroplay.ui.tv.OutlinedButton(onClick = { pushUndo(); editHidden = emptySet() }, modifier = Modifier.testTag("touch_show_all")) {
                            Text(androidx.compose.ui.res.stringResource(R.string.hidden_show_all))
                        }
                    }
                    com.retroplay.ui.tv.OutlinedButton(onClick = { editingPad = false }, modifier = Modifier.testTag("touch_cancel")) {
                        Text(androidx.compose.ui.res.stringResource(R.string.cancel))
                    }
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
        if (isPs2) {
            ps2ManualOverride()
            val view = retroView
            view?.queueEvent { view.updateVariables(Variable(key, value)) }
        } else runCatching { retroView?.updateVariables(Variable(key, value)) }
        ioScope.launch { settings.setRaw(AppSettings.coreOptionKey(coreId, key), ScopeRef.game(gameKey), value) }
        val current = menu ?: return
        menu = current.copy(coreOptions = current.coreOptions.map { if (it.key == key) it.copy(current = value) else it })
    }

    override fun exit() {
        exiting = true
        val thumb = lastThumbnail
        ioScope.launch {
            val saved = autoSave && writeState(SaveSlot.AUTO, thumb, onEmulationThread = true)
            withContext(Dispatchers.Main) {
                // "Sair" leva direto à tela Início (não à página de onde o jogo foi aberto).
                startActivity(
                    android.content.Intent(this@GameActivity, com.retroplay.MainActivity::class.java)
                        .putExtra(com.retroplay.MainActivity.EXTRA_GO_HOME, true)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
                finish()
            }
            // Depois de sair (não atrasa a volta ao Início): o cartão na tela inicial da TV.
            if (saved) publishTvContinue()
        }
    }

    private fun setPaused(paused: Boolean) {
        val view = retroView ?: return
        // Congela a emulação (o GL para de chamar step) e silencia o áudio.
        view.renderMode = if (paused) GLSurfaceView.RENDERMODE_WHEN_DIRTY else GLSurfaceView.RENDERMODE_CONTINUOUSLY
        netplay?.setPaused(paused)
        if (isPs2) {
            ps2Paused = paused
            ps2Epoch++
        }
        if (paused) highlights?.pause() else if (!deviceHot && qualityKey() != "light" && (!isPs2 || Ps2Learning.captureAllowed(true, deviceHot, ps2Limited))) highlights?.start()
        view.audioEnabled = audioOn && !(paused && muteInMenu)
    }

    // ================================================================== rewind / acelerar

    private fun startRewindCapture() {
        if (rewindJob != null) return
        rewindJob = ioScope.launch {
            while (isActive) {
                delay(1000L / REWIND_CAPTURES_PER_SECOND)
                val view = retroView ?: continue
                if (!rewindEnabled || hardcoreOn || menu != null || !gameRunning) continue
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
            Hotkey.REWIND_START -> if (hardcoreOn) flash(getString(R.string.ra_blocked_rewind))
                else if (rewindEnabled) rewinding = true else flash(getString(R.string.rewind_disabled_hint))
            Hotkey.REWIND_STOP -> rewinding = false
            Hotkey.QUICK_SAVE -> {
                captureThumbnail { thumb ->
                    val ok = writeState(QUICK_SLOT, thumb, onEmulationThread = true)
                    lifecycleScope.launch { feedback(ok); flash(getString(if (ok) R.string.saved_slot else R.string.save_failed, QUICK_SLOT)) }
                }
            }
            Hotkey.QUICK_LOAD -> if (hardcoreOn) flash(getString(R.string.ra_blocked_load)) else lifecycleScope.launch { loadState(QUICK_SLOT, showMessage = true) }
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
        if (fromGamepad) onPhysicalInput()
        if (menu != null) {
            // Menu aberto: o direcional dá o "tic" de navegação (UiFeel) e o tremor sai neste controle.
            if (event.action == KeyEvent.ACTION_DOWN) {
                UiFeel.lastDeviceId = event.deviceId
                if (event.keyCode in DPAD_KEYS) UiFeel.lastDpadAt = SystemClock.uptimeMillis()
            }
            return super.dispatchKeyEvent(translateForMenu(event))
        }
        val session = if(fromGamepad) physical(event.deviceId) else null
        if(session!=null && event.action==KeyEvent.ACTION_DOWN && event.keyCode !in InputRouter.MENU_KEYS &&
            PadPrefs.allowed(event.keyCode) && portFor(event.deviceId,true)<0) return true
        val padRouter = session?.router ?: router
        val down = event.action == KeyEvent.ACTION_DOWN
        if (session!=null && event.repeatCount==0) {
            if (event.scanCode!=TRIGGER_SCANCODE &&
                (event.keyCode==KeyEvent.KEYCODE_BUTTON_L2 || event.keyCode==KeyEvent.KEYCODE_BUTTON_R2) &&
                !session.buttonTrigger(event.keyCode,down)) return true
            val logical=MenuCombo.logicalKey(padRouter,event.keyCode)
            when(session.combo.onKey(logical,down)){
                MenuCombo.Result.OPEN_MENU -> { openMenu(); return true }
                MenuCombo.Result.CONSUME -> return true
                MenuCombo.Result.NONE -> Unit
            }
            val hotkey=if(session.enabled)session.shortcuts.onKey(logical,down) else null
            if(hotkey!=null){
                val port=portFor(event.deviceId,true)
                if(port<0)return true
                for(k in listOf(session.modifier,logical)) {
                    turboJobs.remove(k to port)?.cancel()
                    if(session.down.remove(k))view.sendKeyEvent(KeyEvent.ACTION_UP,k,port)
                }
                onHotkey(hotkey)
                return true
            }
        }
        return when(val action=padRouter.route(event.keyCode,fromGamepad)) {
            is InputAction.Forward -> {
                if(event.repeatCount==0) {
                    if(!down && session!=null && !session.down.contains(action.retroKeyCode))return true
                    val port=portFor(event.deviceId,fromGamepad)
                    if(port<0)return true
                    if(down)session?.down?.add(action.retroKeyCode) else session?.down?.remove(action.retroKeyCode)
                    if(action.retroKeyCode in turboButtons)turbo(view,action.retroKeyCode,port,down)
                    else view.sendKeyEvent(event.action,action.retroKeyCode,port)
                }
                true
            }
            InputAction.Menu -> { if(event.action==KeyEvent.ACTION_UP)openMenu(); true }
            InputAction.Ignore -> super.dispatchKeyEvent(event)
        }
    }

    private fun physical(id:Int):PadSession=padSessions.getOrPut(id) {
        val token=knownPads[id]?.token
        val profile=if(token==null) temporaryProfiles[id] ?: PadProfiles.legacy(controlsSnap,system.id,gameKey)
            else PadProfiles.resolve(controlsSnap,token,system.id,gameKey)
        PadSession(profile,controlsSnap)
    }

    private fun neutralize(id:Int) {
        val pad=padSessions[id] ?: return
        val port=if(netplayLaunch!=null)0 else ports.existing(id)
        if(port!=null) {
            for(k in pad.down) {
                turboJobs.remove(k to port)?.cancel()
                retroView?.sendKeyEvent(KeyEvent.ACTION_UP,k,port)
            }
            retroView?.let { view ->
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT,0f,0f,port)
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,0f,0f,port)
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD,0f,0f,port)
            }
        }
        pad.reset()
        GameRumble.stopDevice(id)
    }
    private fun clearPhysical() {
        padSessions.keys.forEach(::neutralize)
        if(ffHoldMode && speed!=1) { speed=1; retroView?.frameSpeed=1 }
    }
    private fun updatePadDevices(id:Int,removed:Boolean) {
        val now=PadDevices.list().associateBy { it.id }
        val changed=knownPads.keys.filter { knownPads[it]!=now[it] }.toMutableSet()
        changed.add(id)
        for(k in changed) {
            neutralize(k)
            padSessions.remove(k)
            gamepadDevices.remove(k)
            if((removed && id==k) || now[k]==null) {
                ports.release(k)
                temporaryProfiles.remove(k)
                if(ffHoldMode && speed!=1){ speed=1; retroView?.frameSpeed=1 }
                stopRewind()
            }
        }
        knownPads=now
        if(menu!=null) refreshMenu()
        if(removed && now.isEmpty() && padMode=="auto" && padSpec!=null)padVisible=true
    }

    private val gamepadDevices = HashMap<Int, Boolean>()

    /** O aparelho que mandou a tecla é um gamepad/joystick físico? (guardado por id) */
    private fun isGamepadDevice(deviceId: Int): Boolean = gamepadDevices.getOrPut(deviceId) {
        InputDevice.getDevice(deviceId)?.let { d ->
            !d.isVirtual && (d.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                d.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)
        } == true
    }

    private fun portFor(deviceId:Int,isGamepad:Boolean):Int {
        if(netplayLaunch!=null || !isGamepad)return 0
        ports.existing(deviceId)?.let { return it }
        val info=knownPads[deviceId]
        val preferred=if(info?.token!=null) portsByDescriptor[info.descriptor] else null
        return ports.claim(deviceId,preferred) ?: -1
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

    // ================================================================== celular como controle

    /**
     * TV: aceita celulares (app Onzetec no mesmo Wi-Fi) como controles deste jogo. Cada celular
     * vira um jogador, na ordem em que chega (como um controle físico novo). Fora do jogo em grupo.
     */
    private fun startRemotePads() {
        if (!com.retroplay.BuildConfig.TV_APP || netplayLaunch != null || remoteServer != null) return
        val title = intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName.substringBeforeLast('.')
        val listener = object : com.retroplay.domain.remotepad.RemotePadServer.Listener {
            override fun onConnected(phone: com.retroplay.domain.remotepad.RemotePhone) { remoteHandler.post { onRemoteConnected(phone) } }
            override fun onDisconnected(phone: com.retroplay.domain.remotepad.RemotePhone) { remoteHandler.post { onRemoteDisconnected(phone) } }
            override fun onInput(phone: com.retroplay.domain.remotepad.RemotePhone, input: com.retroplay.domain.remotepad.RemoteInput) {
                remoteHandler.post { onRemoteInput(phone.slot, input) }
            }
        }
        remoteServer = runCatching {
            com.retroplay.domain.remotepad.RemotePadServer(
                com.retroplay.feature.remotepad.RemotePadTv.tvName(this),
                com.retroplay.domain.remotepad.TvGame(system.id.value, title, dualShock),
                listener,
            )
        }.getOrNull()
    }

    /**
     * O jogador ligou ou desligou o DualShock no meio do jogo: troca o controle no núcleo e avisa
     * os celulares-controle (eles mostram ou escondem os analógicos).
     */
    private fun onDualShockChanged() {
        val view = retroView ?: return
        val type = if (dualShock) com.retroplay.domain.settings.PadType.PS1_DUALSHOCK else com.retroplay.domain.settings.PadType.PS1_STANDARD
        padType = type
        applyPadType(view, type)
        if (!dualShock) {
            // Sem analógicos: solta os que estavam inclinados.
            for (port in 0 until 4) {
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0f, 0f, port)
                view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, 0f, 0f, port)
            }
        }
        remoteServer?.let { server ->
            val title = intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName.substringBeforeLast('.')
            ioScope.launch { server.setGame(com.retroplay.domain.remotepad.TvGame(system.id.value, title, dualShock)) }
        }
    }

    /**
     * Vibração pedida pelo jogo na porta [port] (0 = parar): vai ao celular-controle desse
     * jogador, ao controle físico com motor e, jogando no próprio celular, ao celular.
     */
    private fun onRumble(port: Int, strength: Float) {
        if (isFinishing) return
        remoteServer?.let { server ->
            remoteSlots().filter { portFor(remoteDevice(it), isGamepad = true) == port }.forEach { slot ->
                ioScope.launch { server.rumble(slot, strength) }
            }
        }
        val devices = ports.devicesAt(port).filter { it >= 0 }
        devices.forEach { id -> if(padSessions[id]?.profile?.vibration!=false)GameRumble.device(id, strength) }
        if (port == 0 && padVisible && padHaptics && devices.isEmpty()) GameRumble.phone(this, strength)
    }

    /** Menu aberto ou jogo fechando: nada vibrando. */
    private fun stopRumble() {
        GameRumble.stopAll()
        remoteServer?.let { server -> remoteSlots().forEach { slot -> ioScope.launch { server.rumble(slot, 0f) } } }
    }

    /** Vagas dos celulares conectados. */
    private fun remoteSlots(): List<Int> = remoteServer?.phones?.map { it.slot }.orEmpty()

    /** "Aparelho" de cada celular para a ordem dos jogadores (não colide com os ids do Android). */
    private fun remoteDevice(slot: Int) = REMOTE_DEVICE_BASE - slot

    private fun onRemoteConnected(phone: com.retroplay.domain.remotepad.RemotePhone) {
        if (isFinishing) return
        val player = portFor(remoteDevice(phone.slot), isGamepad = true) + 1
        if(player<1){ flash("As quatro vagas já estão ocupadas."); return }
        remoteServer?.let { server -> ioScope.launch { server.setPlayer(phone.slot, player) } }
        flash(getString(R.string.rp_tv_connected, phone.name.ifEmpty { getString(R.string.rp_tv_phone) }, player), millis = 3_000)
    }

    private fun onRemoteDisconnected(phone: com.retroplay.domain.remotepad.RemotePhone) {
        releaseRemote(phone.slot)
        ports.release(remoteDevice(phone.slot))
        remoteSeen.remove(phone.slot)
        if (!isFinishing) flash(getString(R.string.rp_tv_disconnected, phone.name.ifEmpty { getString(R.string.rp_tv_phone) }), millis = 3_000)
    }

    private fun onRemoteInput(slot: Int, input: com.retroplay.domain.remotepad.RemoteInput) {
        val view = retroView ?: return
        val diff = com.retroplay.domain.remotepad.RemoteInputDiff
        val prev = remoteSeen[slot] ?: com.retroplay.domain.remotepad.RemoteInput()
        remoteSeen[slot] = input
        if (menu != null) {
            // Menu aberto: o celular navega (direcional, B/Start confirmam, A ou o botão de menu voltam).
            releaseRemote(slot)
            diff.menuKeys(prev, input).forEach { (key, down) -> remoteMenuKey(key, down) }
            return
        }
        if (!gameRunning) return
        if (diff.opensMenu(prev, input)) {
            releaseRemote(slot)
            openMenu()
            return
        }
        val sent = remoteSent[slot] ?: com.retroplay.domain.remotepad.RemoteInput()
        val remotePort=portFor(remoteDevice(slot),true)
        if(remotePort<0)return
        sendRemote(view, remotePort, sent, input)
        remoteSent[slot] = input.copy(menu = false)
    }

    /** Solta no jogo tudo o que o celular da vaga [slot] estava apertando. */
    private fun releaseRemote(slot: Int) {
        val sent = remoteSent.remove(slot) ?: return
        val view = retroView ?: return
        sendRemote(view, portFor(remoteDevice(slot), isGamepad = true), sent, com.retroplay.domain.remotepad.RemoteInput())
    }

    private fun sendRemote(view: GLRetroView, port: Int, from: com.retroplay.domain.remotepad.RemoteInput, to: com.retroplay.domain.remotepad.RemoteInput) {
        if(port<0)return
        com.retroplay.domain.remotepad.RemoteInputDiff.events(from, to).forEach { ev ->
            when (ev) {
                is com.retroplay.domain.remotepad.PadEvent.Key -> {
                    val key = RetroPadKeys.keyCodeFor(ev.button)
                    if (key in turboButtons || (!ev.down && turboJobs.containsKey(key to port))) turbo(view, key, port, ev.down)
                    else view.sendKeyEvent(if (ev.down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, key, port)
                }
                is com.retroplay.domain.remotepad.PadEvent.Axis -> view.sendMotionEvent(
                    when (ev.stick) {
                        com.retroplay.domain.remotepad.Stick.DPAD -> GLRetroView.MOTION_SOURCE_DPAD
                        com.retroplay.domain.remotepad.Stick.LEFT -> GLRetroView.MOTION_SOURCE_ANALOG_LEFT
                        com.retroplay.domain.remotepad.Stick.RIGHT -> GLRetroView.MOTION_SOURCE_ANALOG_RIGHT
                    },
                    ev.x, ev.y, port,
                )
            }
        }
    }

    /** Tecla do menu vinda do celular: entra como a do controle remoto da TV. */
    private fun remoteMenuKey(key: com.retroplay.domain.remotepad.MenuKey, down: Boolean) {
        val code = com.retroplay.feature.remotepad.RemoteKeys.code(key)
        val now = SystemClock.uptimeMillis()
        dispatchKeyEvent(KeyEvent(now, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0))
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val view=retroView
        if(view==null || !event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.action!=MotionEvent.ACTION_MOVE)
            return super.dispatchGenericMotionEvent(event)
        val session=physical(event.deviceId)
        val cfg=session.profile
        val z=PadDevices.rightZ(event)
        fun axis(a:Int)=cfg.axis(event.getAxisValue(a))
        val lx=axis(MotionEvent.AXIS_X)
        val ly=axis(MotionEvent.AXIS_Y)
        val rx=axis(if(z)MotionEvent.AXIS_Z else MotionEvent.AXIS_RX)
        val ry=axis(if(z)MotionEvent.AXIS_RZ else MotionEvent.AXIS_RY)
        val x=if(cfg.swapSticks)rx else lx
        val y=if(cfg.swapSticks)ry else ly
        val rightX=if(cfg.swapSticks)lx else rx
        val rightY=(if(cfg.swapSticks)ly else ry)*(if(cfg.invert)-1f else 1f)
        val asDpad=when(cfg.stickDpad) { "on"->true; "off"->false; else->analogToDpad }
        val dx=StickToDpad.combine(event.getAxisValue(MotionEvent.AXIS_HAT_X),x,deadzone,asDpad)
        val dy=StickToDpad.combine(event.getAxisValue(MotionEvent.AXIS_HAT_Y),y,deadzone,asDpad)
        if(menu!=null){
            hatToKey(session.hatX,dx,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT)
            hatToKey(session.hatY,dy,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)
            session.hatX=dx;session.hatY=dy
            return true
        }
        val l=PadDevices.leftTrigger(event)
        val r=PadDevices.rightTrigger(event)
        if(!ports.has(event.deviceId) && netplayLaunch==null && dx==0f && dy==0f &&
            kotlin.math.abs(x)<0.15f && kotlin.math.abs(y)<0.15f && kotlin.math.abs(rightX)<0.15f &&
            kotlin.math.abs(rightY)<0.15f && l<0.18f && r<0.18f)return true
        val port=portFor(event.deviceId,true)
        if(port<0)return true
        onPhysicalInput()
        if(session.customDpad) {
            fun direction(old:Float,next:Float,neg:Int,pos:Int){
                if(old<0 && next>=0)triggerKey(event,neg,false)
                if(old>0 && next<=0)triggerKey(event,pos,false)
                if(old>=0 && next<0)triggerKey(event,neg,true)
                if(old<=0 && next>0)triggerKey(event,pos,true)
            }
            direction(session.hatX,dx,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT)
            direction(session.hatY,dy,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)
            session.hatX=dx;session.hatY=dy
            if(menu!=null)return true
        } else view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD,dx,dy,port)
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT,x,y,port)
        view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT,rightX,rightY,port)
        session.axisTrigger(KeyEvent.KEYCODE_BUTTON_L2,l)?.let { triggerKey(event,KeyEvent.KEYCODE_BUTTON_L2,it) }
        if(menu==null)session.axisTrigger(KeyEvent.KEYCODE_BUTTON_R2,r)?.let { triggerKey(event,KeyEvent.KEYCODE_BUTTON_R2,it) }
        return true
    }

    /** Aperto/soltura de gatilho como tecla do controle (passa pelo mapeamento e pelos atalhos). */
    private fun triggerKey(from: MotionEvent, code: Int, down: Boolean) {
        val now = SystemClock.uptimeMillis()
        dispatchKeyEvent(
            KeyEvent(now, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0, 0, from.deviceId, TRIGGER_SCANCODE, 0, InputDevice.SOURCE_GAMEPAD),
        )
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
        if (gameRunning && menu == null && wasPausedBySystem) openMenu(bySystem = true)
        wasPausedBySystem = false
    }

    private var wasPausedBySystem = false

    override fun onDestroy() {
        getSystemService(InputManager::class.java)?.unregisterInputDeviceListener(padListener)
        // Saiu antes de saber se o Vulkan funciona: não conta como falha.
        if (vulkanOn && !vulkanSettled) vulkanGate?.abandon()
        GameRumble.stopAll()
        heat?.stop()
        heat = null
        retroView?.onFrameWork = null
        perfBoost?.close()
        perfBoost = null
        achievements?.close()
        achievements = null
        displayPace?.stop()
        displayPace = null
        remoteServer?.let { server -> kotlin.concurrent.thread(name = "remotepad-close", isDaemon = true) { server.close() } }
        remoteServer = null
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
        clearPhysical()
        if (isPs2) ps2Epoch++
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
                val saved = writeState(SaveSlot.AUTO, lastThumbnail, onEmulationThread = false)
                captureThumbnail { thumb ->
                    thumb?.let { saves.writeThumbnail(system.id, fileName, SaveSlot.AUTO, it) }
                    // Já fora da thread principal: o cartão leva a imagem que acabou de ser gravada.
                    if (saved) publishTvContinue()
                }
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
    private fun saveSram(onEmulationThread: Boolean = false) {
        // Convidado: a memória é a do jogo do anfitrião; não apaga o save de bateria deste celular.
        if (isGuest) return
        val view = retroView ?: return
        val target = sramFile ?: return
        if (!gameRunning) return
        runCatching {
            val bytes = view.serializeSRAM(useEmulationThread = onEmulationThread)
            // Guarda cópias anteriores e nunca troca um save com progresso por uma memória vazia.
            synchronized(sramLock) { com.retroplay.data.saves.SaveBackups.write(target, bytes) }
        }.onFailure { Log.e(TAG, "Falha ao salvar SRAM", it) }
    }

    private val sramLock = Any()

    /**
     * Contra travamentos: com o jogo rodando (sem menu), grava a memória do jogo a cada 30 s e,
     * com o save automático ligado, um save automático a cada 3 min (10 min se o save for grande,
     * como no PSP, para não engasgar). Se o jogo fechar sozinho, quase nada se perde.
     */
    private fun startSafetySaves() {
        if (isGuest || netplayLaunch != null) return
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                var lastState = SystemClock.elapsedRealtime()
                while (true) {
                    delay(SRAM_FLUSH_MS)
                    if (!gameRunning || exiting || menu != null) continue
                    withContext(Dispatchers.IO) { saveSram(onEmulationThread = true) }
                    if (!autoSave) continue
                    val now = SystemClock.elapsedRealtime()
                    val big = withContext(Dispatchers.IO) {
                        saves.list(system.id, fileName).firstOrNull { it.isAuto }?.sizeBytes ?: 0L
                    } > BIG_STATE_BYTES
                    if (now - lastState < if (big) SAFETY_STATE_BIG_MS else SAFETY_STATE_MS) continue
                    lastState = now
                    val ok = withContext(Dispatchers.IO) { writeState(SaveSlot.AUTO, null, onEmulationThread = true) }
                    if (ok) captureThumbnail { thumb -> thumb?.let { saves.writeThumbnail(system.id, fileName, SaveSlot.AUTO, it) } }
                }
            }
        }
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

    /** O botão do aviso de erro: o que o jogador pode fazer agora (além de voltar). */
    private class ErrorFix(val label: String, val run: () -> Unit)

    /**
     * Erro ao abrir o jogo: diz o que aconteceu e, quando dá, oferece o que fazer com um botão
     * ("Tentar com outro núcleo", "Ver como", "Liberar espaço"...). Sem botão, só "OK".
     */
    private fun showErrorAndExit(message: String, fix: ErrorFix? = null) {
        if (isFinishing) return
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.game_error_title)
            .setMessage(message)
            .setOnCancelListener { finish() }
        if (fix != null) {
            dialog.setPositiveButton(fix.label) { _, _ -> fix.run() }
            dialog.setNegativeButton(R.string.error_fix_back) { _, _ -> finish() }
        } else {
            dialog.setPositiveButton(R.string.ok) { _, _ -> finish() }
        }
        dialog.show()
    }

    /** Erro do núcleo: outro núcleo do console (se já baixado) ou a ajuda. */
    private suspend fun errorFix(code: Int, romUri: String): ErrorFix? = when (code) {
        GLRetroView.ERROR_GL_NOT_COMPATIBLE -> null
        GLRetroView.ERROR_LOAD_GAME -> if (isArcade) fixHelp(HELP_FILES) else fixOtherCore(romUri) ?: fixHelp(HELP_PROBLEMS)
        else -> fixOtherCore(romUri) ?: fixHelp(HELP_PROBLEMS)
    }

    private fun fixRetry() = ErrorFix(getString(R.string.error_fix_retry)) { recreate() }

    private fun fixStorage() = ErrorFix(getString(R.string.error_fix_storage)) {
        runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }
            .recoverCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
        finish()
    }

    /** Manual: no celular abre no navegador; na TV mostra o QR code para ler no celular. */
    private fun fixHelp(section: String) = ErrorFix(getString(R.string.error_fix_help)) {
        val url = com.retroplay.BuildConfig.MANUAL_URL + "#" + section
        val opened = !com.retroplay.BuildConfig.TV_APP && runCatching {
            startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }.isSuccess
        if (opened) {
            finish()
        } else {
            val qr = android.widget.ImageView(this).apply {
                setImageBitmap(com.retroplay.ui.components.QrCodes.bitmap(url))
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                setBackgroundColor(android.graphics.Color.WHITE)
                val pad = (16 * resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
                minimumHeight = (220 * resources.displayMetrics.density).toInt()
                // QR pequeno é ampliado sem borrar (cada módulo vira um bloco).
                drawable?.isFilterBitmap = false
            }
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.about_help)
                .setMessage(getString(R.string.help_qr_body) + "\n" + url.removePrefix("https://"))
                .setView(qr)
                .setPositiveButton(R.string.ok) { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    /** Abre de novo com outro núcleo do console (já baixado) e guarda a escolha para este jogo. */
    private suspend fun fixOtherCore(romUri: String): ErrorFix? {
        if (netplayLaunch != null || isArcade) return null
        val other = system.cores.firstOrNull { it.id != coreId && coreRepository.installed(it) != null } ?: return null
        return ErrorFix(getString(R.string.error_fix_other_core, other.displayName)) {
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { settings.set(AppSettings.CORE, ScopeRef.game(gameKey), other.id) }
                relaunch(system, other, romUri)
            }
        }
    }

    /** Jogo de PSP aberto como PlayStation: abre direto no PSP (se o núcleo já estiver baixado). */
    private suspend fun fixOpenAsPsp(romUri: String): ErrorFix? {
        if (netplayLaunch != null) return null
        val psp = catalog.byId(SystemRegistry.Ids.PSP) ?: return null
        val core = com.retroplay.feature.play.chooseCore(psp, settings.current(), GameKey.of(psp.id, fileName), null)
        if (coreRepository.installed(core) == null) return null
        return ErrorFix(getString(R.string.error_fix_open_now)) { relaunch(psp, core, romUri) }
    }

    private fun relaunch(sys: GameSystem, core: com.retroplay.domain.system.CoreDescriptor, romUri: String) {
        val title = intent.getStringExtra(GameLauncher.EXTRA_TITLE) ?: fileName
        startActivity(GameLauncher.intent(this, sys, core, romUri, fileName, title, gameId.takeIf { it > 0 }))
        finish()
    }

    private companion object {
        /** Ids de "aparelho" dos celulares-controle (vaga 0 a 3): bem longe dos ids reais. */
        const val REMOTE_DEVICE_BASE = -1000
        /** Consoles com analógico: o direcional da tela também move o analógico esquerdo. */
        val ANALOG_SYSTEMS = setOf(SystemRegistry.Ids.NINTENDO_64, SystemRegistry.Ids.PSP, SystemRegistry.Ids.PLAYSTATION_2)
        /** Dicas do modelo novo ficam na tela este tempo. */
        const val HINT_MS = 5000L
        val DPAD_KEYS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
        const val TAG = "GameActivity"
        /** Marca (código de varredura) das teclas L2/R2 criadas a partir dos gatilhos analógicos. */
        private const val TRIGGER_SCANCODE = 0x7FFF0002
        const val THUMB_W = 384
        const val THUMB_H = 216
        const val QUICK_SLOT = 9
        const val TURBO_HALF_PERIOD_MS = 50L
        const val REWIND_CAPTURES_PER_SECOND = 6
        /** Seções do manual do site para o botão "Ver como". */
        const val HELP_PROBLEMS = "problemas"
        const val HELP_FILES = "consoles"
        const val HELP_ADD_GAMES = "colocar-jogos"
        const val SRAM_FLUSH_MS = 30_000L
        const val SAFETY_STATE_MS = 3 * 60_000L
        const val SAFETY_STATE_BIG_MS = 10 * 60_000L
        const val BIG_STATE_BYTES = 8L * 1024 * 1024
        /** Orçamento padrão do rewind (Configurações → Emulação na Fase 7). */
        const val REWIND_BUDGET_BYTES = 32L * 1024 * 1024
    }
}
