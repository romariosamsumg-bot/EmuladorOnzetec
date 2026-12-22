package com.retroplay.mobile

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import android.content.Intent
import com.retroplay.domain.remotepad.MenuKey
import com.retroplay.domain.remotepad.RemoteClientState
import com.retroplay.domain.remotepad.RemoteInput
import com.retroplay.domain.remotepad.RemotePad
import com.retroplay.domain.remotepad.RemotePadClient
import com.retroplay.domain.remotepad.TvFinder
import com.retroplay.domain.remotepad.TvInfo
import com.retroplay.domain.settings.SettingsRepository
import com.retroplay.feature.netplay.LocalNetwork
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Celular como controle da TV: acha a TV no Wi-Fi, conecta e vira o controle do jogo que está
 * aberto nela (o controle muda sozinho conforme o console). Deitado enquanto conectado.
 */
@AndroidEntryPoint
class RemotePadActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsRepository

    private lateinit var session: RemotePadSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        session = RemotePadSession(applicationContext)
        setContent {
            val connected = session.client != null
            LaunchedEffect(connected) {
                requestedOrientation = if (connected) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                // Tela acesa e sem as barras do sistema enquanto é controle.
                if (connected) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (connected) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
                }
            }
            RemotePadApp(session, settings.snapshots, onClose = ::finish)
        }
        lifecycleScope.launch { session.searchLoop() }
        openLink(intent)
    }

    /** QR da TV lido pela câmera (onzetec://tv?a=...): conecta direto nela. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLink(intent)
    }

    private fun openLink(intent: Intent?) {
        val tv = intent?.dataString?.let(RemotePad::parseLink) ?: return
        session.connectLink(tv)
    }

    override fun onDestroy() {
        session.close()
        super.onDestroy()
    }
}

/**
 * Estado da tela: TVs achadas, a conexão e a última TV (para conectar sozinho da próxima vez).
 * Rede só fora da thread da tela.
 */
class RemotePadSession(private val context: Context) {
    private val prefs = context.getSharedPreferences("remotepad", Context.MODE_PRIVATE)

    /** Identificação fixa deste celular: a TV devolve a mesma vaga (jogador) quando ele volta. */
    private val phoneId: String = prefs.getString("id", null) ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("id", it).apply() }

    val finder = TvFinder()
    var client by mutableStateOf<RemotePadClient?>(null)
        private set
    var connectedTv by mutableStateOf<TvInfo?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    /** Já procurou uma vez inteira sem achar nada (mostra a ajuda). */
    var searchedOnce by mutableStateOf(false)
        private set
    var localNetwork by mutableStateOf(LocalNetwork.granted(context))
    /** Saiu de propósito: não reconecta sozinho na última TV nesta abertura da tela. */
    private var manual = false
    private var closed = false

    private val lastAddress: String? get() = prefs.getString("last", null)

    fun connect(tv: TvInfo) {
        if (client != null) return
        prefs.edit().putString("last", tv.address).apply()
        connectedTv = tv
        client = RemotePadClient(tv.address, tv.port, phoneId, deviceName())
    }

    /** TV do QR esperando a permissão de rede local. */
    private var pending: TvInfo? = null

    /** Permissão de rede local dada agora: conecta na TV do QR que estava esperando. */
    fun resumePending() {
        pending?.let { connectLink(it) }
    }

    /** TV do QR: troca para ela mesmo se já estiver conectado em outra. */
    fun connectLink(tv: TvInfo) {
        manual = false
        if (!localNetwork) { pending = tv; return }
        pending = null
        if (client != null && connectedTv?.address == tv.address) return
        client?.let { old -> Thread({ old.close() }, "remotepad-switch").apply { isDaemon = true }.start() }
        client = null
        finder.found(tv)
        connect(tv)
    }

    /**
     * Endereço digitado (quando a TV não aparece sozinha: roteador que bloqueia a busca).
     * Pergunta à TV antes; null = não tem Onzetec nesse endereço.
     */
    suspend fun connectAddress(address: String): TvInfo? {
        val tv = withContext(Dispatchers.IO) { TvFinder.probe(address.trim(), connectTimeoutMs = 1_500, readTimeoutMs = 2_000) } ?: return null
        manual = false
        finder.found(tv)
        connect(tv)
        return tv
    }

    fun sendKey(key: MenuKey) {
        client?.sendKey(key)
    }

    fun sendText(text: String) {
        client?.sendText(text)
    }

    fun disconnect() {
        manual = true
        val c = client ?: return
        client = null
        connectedTv = null
        Thread({ c.close() }, "remotepad-disconnect").apply { isDaemon = true }.start()
    }

    fun send(input: RemoteInput) {
        client?.send(input)
    }

    /** Busca as TVs enquanto não está conectado; acha a última TV usada e conecta sozinho. */
    suspend fun searchLoop() {
        var lostSince = 0L
        while (!closed) {
            // Conexão caída há um tempo: a TV pode ter ganhado outro endereço do roteador. Procura
            // a TV com o mesmo nome e vai para o endereço novo.
            val c = client
            if (c != null && c.state.value == RemoteClientState.Reconnecting) {
                val now = System.currentTimeMillis()
                if (lostSince == 0L) lostSince = now
                if (now - lostSince > 6_000 && localNetwork) {
                    lostSince = now
                    withContext(Dispatchers.IO) { runCatching { finder.scan() } }
                    val name = connectedTv?.name
                    finder.tvs.value.firstOrNull { it.name == name && it.address != c.address }?.let { moved ->
                        prefs.edit().putString("last", moved.address).apply()
                        connectedTv = moved
                        c.retarget(moved.address, moved.port)
                    }
                }
            } else {
                lostSince = 0L
            }
            if (localNetwork) pending?.let { connectLink(it) }
            if (client == null && localNetwork) {
                val auto = !manual
                finder.tvs.value.firstOrNull { auto && it.address == lastAddress }?.let { connect(it) }
                if (client == null) {
                    searching = true
                    withContext(Dispatchers.IO) { runCatching { finder.scan() } }
                    searching = false
                    searchedOnce = true
                    finder.tvs.value.firstOrNull { !manual && it.address == lastAddress }?.let { connect(it) }
                }
            }
            delay(if (client == null) 4_000 else 1_000)
        }
    }

    /** Procurar de novo agora (botão). */
    suspend fun searchNow() {
        if (searching) return
        searching = true
        withContext(Dispatchers.IO) { runCatching { finder.scan() } }
        searching = false
        searchedOnce = true
    }

    fun close() {
        closed = true
        finder.close()
        val c = client ?: return
        client = null
        Thread({ c.close() }, "remotepad-close").apply { isDaemon = true }.start()
    }

    private fun deviceName(): String =
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty()
}
