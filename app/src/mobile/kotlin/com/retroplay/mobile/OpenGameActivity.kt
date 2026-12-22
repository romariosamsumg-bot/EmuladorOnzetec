package com.retroplay.mobile

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.retroplay.domain.settings.SettingsRepository
import com.retroplay.domain.settings.SettingsSnapshot
import com.retroplay.domain.profile.ProfileRepository
import com.retroplay.feature.console.OpeningProgress
import com.retroplay.feature.console.OpeningStep
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.retroplay.MainActivity
import com.retroplay.core.ui.theme.RetroPlayTheme
import com.retroplay.domain.core.CoreInstallState
import com.retroplay.domain.library.LibraryRepository
import com.retroplay.feature.console.LocalRomSource
import com.retroplay.feature.play.PlayLauncher
import com.retroplay.feature.play.startGame
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull

@AndroidEntryPoint
class OpenGameActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var profiles: ProfileRepository
    private val model: OpenGameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val source = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && readableSource(it) }
        model.open(source)
        setContent {
            val core by model.launcher.coreDownload.collectAsStateWithLifecycle()
            val progress by model.progress.collectAsStateWithLifecycle()
            val prefs by settings.snapshots.collectAsStateWithLifecycle(SettingsSnapshot())
            val active by profiles.active.collectAsStateWithLifecycle(null)
            LaunchedEffect(model) {
                model.launcher.launches.collect {
                    startGame(it)
                    finish()
                }
            }
            RetroPlayTheme(prefs = MainActivity.uiPrefs(prefs,active?.accent)) {
                MobileTheme {
                    val state = core
                    val reading = when (state) {
                        is CoreInstallState.Downloading -> OpeningProgress(OpeningStep.CORE,progress.name,state.downloadedBytes,state.totalBytes)
                        CoreInstallState.Queued -> OpeningProgress(OpeningStep.CORE,progress.name)
                        else -> progress
                    }
                    val note = if (state is CoreInstallState.Failed)
                        "O jogo está na Biblioteca. Confira a internet e tente abri-lo de novo."
                    else model.notice
                    OpenGameScreen(reading, note, model.saved, onClose = { finish() }, onHome = {
                        startActivity(Intent(this@OpenGameActivity, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                        finish()
                    })
                }
            }
        }
    }

    private fun readableSource(uri: Uri): Boolean = when (uri.scheme) {
        "content" -> {
            val authority = uri.authority.orEmpty()
            val provider = packageManager.resolveContentProvider(authority, 0)
            val granted = checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED
            authority.isNotBlank() && !authority.contains('@') && !authority.startsWith(packageName) && provider?.packageName != packageName &&
                (granted || (provider != null && provider.exported && provider.readPermission == null && provider.pathPermissions.isNullOrEmpty()))
        }
        "file" -> runCatching {
            val file = File(requireNotNull(uri.path)).canonicalFile
            val root = Environment.getExternalStorageDirectory().canonicalFile
            uri.authority.isNullOrEmpty() && file.toPath().startsWith(root.toPath()) &&
                !file.toPath().startsWith(File(root, "Android").toPath()) && file.isFile && file.canRead()
        }.getOrDefault(false)
        else -> false
    }
}

@HiltViewModel
class OpenGameViewModel @Inject constructor(
    private val roms: LocalRomSource,
    private val library: LibraryRepository,
    factory: PlayLauncher.Factory,
) : ViewModel() {
    val launcher = factory.create(viewModelScope)
    val progress = MutableStateFlow(OpeningProgress())
    var notice by mutableStateOf<String?>(null)
        private set
    var saved by mutableStateOf(false)
        private set
    private var started = false

    fun open(uri: Uri?) {
        if (started) return
        started = true
        viewModelScope.launch {
            try {
                if (uri == null) { end("Não foi possível acessar o arquivo. Escolha-o em Adicionar jogos."); return@launch }
                val original = if (uri.scheme == "file") uri.path else uri.toString()
                val existing = library.observeAll().first().find { it.uri == original && it.systemId != null }
                if (existing != null) {
                    progress.value = OpeningProgress(OpeningStep.PLAY,existing.title)
                    launcher.play(existing)
                    return@launch
                }
                val file = withContext(Dispatchers.IO) { roms.importOpened(uri) { progress.value = it } }
                if (file == null) { end("Este arquivo não é um formato de jogo compatível."); return@launch }
                if (!withContext(Dispatchers.IO) { companionsAvailable(file) }) {
                    end("Este arquivo faz parte de um disco. Abra o ZIP com o disco completo ou escolha a pasta que contém todas as faixas na Biblioteca.")
                    return@launch
                }
                progress.value = OpeningProgress(OpeningStep.IDENTIFY,file.name)
                val game = withTimeoutOrNull(45000) {
                    library.observeAll().mapNotNull { list -> list.find { it.uri == file.absolutePath } }.first()
                }
                if (game?.systemId == null) {
                    end("Confira a Biblioteca. Se o jogo ainda estiver sem console, escolha um em Adicionar jogos.", true)
                } else {
                    progress.value = OpeningProgress(OpeningStep.PLAY,game.title)
                    launcher.play(game)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                end(if (e.message?.contains("ENOSPC") == true) "Faltou espaço no celular para importar o jogo."
                    else "Não foi possível ler o jogo. Tente selecioná-lo em Adicionar jogos.")
            }
        }
    }

    private fun companionsAvailable(file: File): Boolean {
        val ext = file.extension.lowercase()
        if (ext != "cue" && ext != "m3u") return true
        if (file.length() > 512 * 1024) return false
        val text = file.readText()
        val entries = if (ext == "cue") {
            Regex("""(?im)^\s*FILE\s+(?:"([^"]+)"|(\S+))""").findAll(text)
                .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
        } else text.lineSequence().map { it.trim().removePrefix("\uFEFF") }
            .filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
        return entries.isNotEmpty() && entries.all { name ->
            if (File(name).isAbsolute || ':' in name || '\\' in name) return@all false
            val companion = File(file.parentFile, name).canonicalFile
            companion.toPath().startsWith(file.parentFile!!.canonicalFile.toPath()) && companion.isFile
        }
    }

    private fun end(text: String, added: Boolean = false) { saved = added; notice = text }
}
