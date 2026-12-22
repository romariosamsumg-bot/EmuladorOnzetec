package com.retroplay.feature.remotepad

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.widget.Toast
import com.retroplay.R
import com.retroplay.domain.netplay.BeaconSender
import com.retroplay.domain.remotepad.MenuKey
import com.retroplay.domain.remotepad.RemotePad
import com.retroplay.domain.remotepad.RemotePadServer
import com.retroplay.domain.remotepad.RemotePhone
import com.retroplay.domain.remotepad.TvGame
import kotlin.concurrent.thread

/** Celular como controle, do lado da TV. */
object RemotePadTv {
    /** Nome desta TV como aparece no celular (o nome do aparelho nas configurações do Android). */
    fun tvName(context: Context): String =
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty().ifBlank { "TV" }

    /** Endereço desta TV na rede local (o que o celular digita), ou null sem rede. */
    fun address(): String? = BeaconSender.localNetworks().firstOrNull()?.first?.hostAddress

    /** Link do QR: a câmera do celular abre o Onzetec já conectando nesta TV. */
    fun link(context: Context): String? = address()?.let { RemotePad.link(it, RemotePad.CONTROL_PORT, tvName(context)) }
}

/** Teclas e texto vindos do celular viram teclas do Android (como as do controle remoto da TV). */
object RemoteKeys {
    fun code(key: MenuKey): Int = when (key) {
        MenuKey.UP -> KeyEvent.KEYCODE_DPAD_UP
        MenuKey.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        MenuKey.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        MenuKey.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        MenuKey.OK -> KeyEvent.KEYCODE_DPAD_CENTER
        MenuKey.BACK -> KeyEvent.KEYCODE_BACK
        MenuKey.DELETE -> KeyEvent.KEYCODE_DEL
    }

    /** Apertar e soltar a tecla. */
    fun press(key: MenuKey): List<KeyEvent> {
        val now = SystemClock.uptimeMillis()
        val code = code(key)
        return listOf(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0), KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    /**
     * Texto como teclas de um teclado físico (o campo com foco na TV recebe letra por letra).
     * Letras com acento vão sem o acento (ã → a, ç → c).
     */
    fun text(text: String): List<KeyEvent> {
        val map = runCatching { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }.getOrNull() ?: return emptyList()
        return text.flatMap { c ->
            // Fora do ASCII o teclado virtual do Android não tem tecla certa: vai a letra sem acento.
            val ch = if (c.code < 128) c else plain(c) ?: return@flatMap emptyList()
            map.getEvents(charArrayOf(ch))?.toList().orEmpty()
        }
    }

    private fun plain(c: Char): Char? =
        java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).firstOrNull()?.takeIf { it != c && it.code < 128 }
}

/**
 * Nas telas do app da TV (fora do jogo): a TV aparece para os celulares e eles já ficam
 * conectados, esperando um jogo. Ao abrir o jogo (outro processo), esta presença fecha e o jogo
 * abre a sua; os celulares voltam sozinhos.
 */
class RemotePadPresence(
    private val context: Context,
    /** Entrega a tecla à tela da TV (o celular como controle remoto do Início). */
    private val dispatch: (KeyEvent) -> Unit = {},
) {
    private var server: RemotePadServer? = null

    fun start() {
        if (server != null) return
        val app = context.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        server = runCatching {
            RemotePadServer(RemotePadTv.tvName(app), TvGame(), object : RemotePadServer.Listener {
                override fun onConnected(phone: RemotePhone) {
                    main.post {
                        val name = phone.name.ifEmpty { app.getString(R.string.rp_tv_phone) }
                        Toast.makeText(app, app.getString(R.string.rp_tv_waiting, name), Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onKey(phone: RemotePhone, key: MenuKey) {
                    main.post { RemoteKeys.press(key).forEach(dispatch) }
                }

                override fun onText(phone: RemotePhone, text: String) {
                    main.post { RemoteKeys.text(text).forEach(dispatch) }
                }
            })
        }.getOrNull()
    }

    fun stop() {
        val s = server ?: return
        server = null
        // Fechar avisa os celulares pela rede: fora da thread da tela.
        thread(name = "remotepad-presence-close", isDaemon = true) { s.close() }
    }
}
