package com.retroplay.ui.feel

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import com.retroplay.R

/**
 * Vinheta de abertura ("liga o console", ~2 s; gerada em tools/sound/build_sounds.py). Toca uma
 * vez ao abrir o app, junto com o logo. Enquanto ela toca e o jogador escolhe o perfil, a música
 * do menu espera ([holdingMusic]); depois entra normalmente, com o fade de sempre.
 *
 * As configurações (Room) carregam depois que a abertura começa: as que a vinheta usa ficam
 * espelhadas em SharedPreferences ([mirror]) para serem lidas na hora.
 */
object IntroSound {
    /** Momento do estalo na vinheta: o logo salta aqui. */
    const val HIT_MS = 500

    private const val PREFS = "intro_sound"

    /** A música do menu espera a vinheta e a escolha do perfil. */
    @Volatile var holdingMusic = false
        private set

    private var player: MediaPlayer? = null

    /** Copia as configurações que a vinheta usa (chamado sempre que elas mudam). */
    fun mirror(context: Context, on: Boolean, sounds: Boolean, volume: Float, haptics: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("on", on).putBoolean("sounds", sounds).putFloat("volume", volume).putBoolean("haptics", haptics)
            .apply()
    }

    fun hapticsOn(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("haptics", true)

    /**
     * Toca a vinheta, se ligada. Não toca com os sons da interface desligados ou com outro app
     * tocando música. Segue o volume de mídia, como a música do menu: toca também com o celular no
     * silencioso ou no vibrar. Devolve se tocou.
     */
    fun play(context: Context): Boolean {
        stop()
        holdingMusic = false
        val ctx = context.applicationContext
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val volume = prefs.getFloat("volume", 0.5f)
        if (!prefs.getBoolean("on", true) || !prefs.getBoolean("sounds", true) || volume <= 0f) return false
        val audio = ctx.getSystemService(AudioManager::class.java)
        if (audio?.isMusicActive == true) return false
        val mp = runCatching {
            MediaPlayer.create(
                ctx, R.raw.sfx_intro,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                audio?.generateAudioSessionId() ?: 0,
            )
        }.getOrNull() ?: return false
        // Os sons da interface ficam baixos (navegar não pode cansar); a vinheta é o "impacto":
        // mais alta, mas ainda segue o volume escolhido.
        val gain = gainFor(volume)
        return runCatching {
            mp.setVolume(gain, gain)
            mp.setOnCompletionListener { done -> runCatching { done.release() }; if (player === done) player = null }
            mp.start()
            player = mp
            holdingMusic = true
            true
        }.getOrElse { runCatching { mp.release() }; false }
    }

    /** Posição atual da vinheta (ms), ou null se não está tocando. */
    fun positionMs(): Int? = player?.let { runCatching { it.currentPosition }.getOrNull() }

    /** Perfil escolhido (ou entrou direto): a música do menu pode entrar. */
    fun releaseMusic(context: Context) {
        if (!holdingMusic) return
        holdingMusic = false
        // Sem as configurações ainda aplicadas, quem começa a música é a MainActivity, quando elas chegarem.
        if (MenuMusic.configured) MenuMusic.start(context)
    }

    /** App fechando: solta o tocador e a espera da música. */
    fun reset() {
        stop()
        holdingMusic = false
    }

    private fun stop() {
        player?.let { runCatching { it.release() } }
        player = null
    }

    /** Volume dos sons da interface (0,25–1) → volume da vinheta (0,55–1). */
    internal fun gainFor(uiVolume: Float): Float = (0.4f + 0.6f * uiVolume).coerceIn(0f, 1f)
}
