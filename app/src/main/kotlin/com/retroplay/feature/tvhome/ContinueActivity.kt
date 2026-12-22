package com.retroplay.feature.tvhome

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.retroplay.MainActivity
import com.retroplay.domain.profile.ProfileRepository
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Porta de entrada do cartão "Continuar jogando" da tela inicial da TV. Recebe só o identificador
 * do cartão; o jogo vem do que o próprio app guardou. Abre o jogo direto no save automático quando
 * o cartão é do perfil em uso, sem PIN (da família ou do perfil) e não é convidado; senão abre o app normalmente (escolha de
 * perfil, PIN), sem pular nenhuma proteção.
 */
@AndroidEntryPoint
class ContinueActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var profiles: ProfileRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish()
        val id = intent?.getStringExtra(TvContinue.EXTRA_ID)
        lifecycleScope.launch {
            val target = runCatching {
                withContext(Dispatchers.IO) {
                    val entry = TvContinue.read(this@ContinueActivity, id) ?: return@withContext null
                    val snap = settings.current()
                    val active = profiles.active.first()
                    // Perfil com PIN, convidado ou outro perfil: passa pela entrada normal do app.
                    val free = snap.value(AppSettings.PARENTAL_PIN).isEmpty() && snap.activeProfile == entry.profile &&
                        active.id.toString() == entry.profile && !active.hasPin && !active.isGuest
                    if (free) entry.last.intent(this@ContinueActivity) else null
                }
            }.getOrNull() ?: Intent(this@ContinueActivity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            runCatching { startActivity(target) }
            finish()
        }
    }
}
