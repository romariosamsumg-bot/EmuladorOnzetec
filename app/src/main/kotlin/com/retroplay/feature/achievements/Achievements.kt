package com.retroplay.feature.achievements

import android.content.Context
import android.os.Build
import com.retroplay.domain.achievements.RetroAchievements
import com.swordfish.libretrodroid.Cheevos
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.Properties

/**
 * Conta do RetroAchievements neste aparelho. Guarda só o usuário e o token (nunca a senha), num
 * arquivo fora de qualquer backup (noBackupFilesDir; o backup do app não copia esta pasta).
 * Lido de novo a cada jogo: o processo do jogo é outro e pode ter ficado aberto.
 */
object AchievementsAccount {
    data class Account(val user: String, val token: String, val hardcore: Boolean)

    private fun file(context: Context) = File(context.noBackupFilesDir, "retroachievements/conta")

    fun read(context: Context): Account? = runCatching {
        val f = file(context)
        if (!f.isFile) return null
        val p = Properties().apply { f.inputStream().use { load(it) } }
        val user = p.getProperty("user").orEmpty()
        val token = p.getProperty("token").orEmpty()
        if (user.isBlank() || token.isBlank()) null else Account(user, token, p.getProperty("hardcore") == "1")
    }.getOrNull()

    fun save(context: Context, account: Account) {
        val f = file(context)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "conta.tmp")
        val p = Properties().apply {
            setProperty("user", account.user)
            setProperty("token", account.token)
            setProperty("hardcore", if (account.hardcore) "1" else "0")
        }
        tmp.outputStream().use { p.store(it, null) }
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
    }

    fun clear(context: Context) {
        file(context).delete()
    }
}

/** Pedidos do rcheevos pela internet (só para o servidor do RetroAchievements). */
class AchievementsServer(private val client: OkHttpClient) {
    private val userAgent: String by lazy {
        RetroAchievements.userAgent(com.retroplay.BuildConfig.VERSION_NAME, Build.VERSION.RELEASE.orEmpty(), Cheevos.userAgentClause())
    }

    fun call(id: Long, url: String, postData: String, contentType: String) {
        val parsed = url.toHttpUrlOrNull()
        if (parsed == null || parsed.scheme != "https" || !allowed(parsed.host)) {
            Cheevos.serverResponse(id, Cheevos.RESPONSE_CLIENT_ERROR, "")
            return
        }
        val builder = Request.Builder().url(parsed).header("User-Agent", userAgent)
        if (postData.isNotEmpty()) {
            val type = contentType.ifBlank { "application/x-www-form-urlencoded" }.toMediaTypeOrNull()
            builder.post(postData.toRequestBody(type))
        }
        val call = runCatching { client.newCall(builder.build()) }.getOrElse {
            Cheevos.serverResponse(id, Cheevos.RESPONSE_CLIENT_ERROR, "")
            return
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // Sem internet ou tempo esgotado: o rcheevos guarda e tenta de novo sozinho.
                Cheevos.serverResponse(id, Cheevos.RESPONSE_RETRYABLE, "")
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.use { r -> runCatching { r.body.string() }.getOrNull()?.let { r.code to it } }
                if (body == null) Cheevos.serverResponse(id, Cheevos.RESPONSE_RETRYABLE, "")
                else Cheevos.serverResponse(id, body.first, body.second)
            }
        })
    }

    private fun allowed(host: String) = host == "retroachievements.org" || host.endsWith(".retroachievements.org")
}

/** Entrar na conta (tela de Ajustes). A senha só passa por aqui e nunca é guardada. */
object AchievementsLogin {
    sealed interface Result {
        data class Ok(val user: RetroAchievements.User) : Result
        data class Failed(val message: String) : Result
    }

    suspend fun login(context: Context, client: OkHttpClient, user: String, password: String): Result = withContext(Dispatchers.IO) {
        val done = CompletableDeferred<Pair<Int, String>>()
        val server = AchievementsServer(client)
        Cheevos.setListener(object : Cheevos.Listener {
            override fun onServerCall(id: Long, url: String, postData: String, contentType: String) = server.call(id, url, postData, contentType)
            override fun onEvent(type: Int, id: Int, title: String, description: String, points: Int, imageUrl: String, extra: String) = Unit
            override fun onLogin(result: Int, error: String) { done.complete(result to error) }
            override fun onGameLoaded(result: Int, error: String) = Unit
        })
        try {
            Cheevos.loginWithPassword(user.trim(), password)
            val (result, error) = withTimeoutOrNull(30_000) { done.await() } ?: (-1 to "")
            val info = if (result == 0) RetroAchievements.parseUser(Cheevos.userInfo()) else null
            if (info == null) return@withContext Result.Failed(error)
            val hardcore = AchievementsAccount.read(context)?.hardcore ?: false
            AchievementsAccount.save(context, AchievementsAccount.Account(info.username, info.token, hardcore))
            Result.Ok(info)
        } finally {
            // Este processo só precisava do token: a sessão do jogo abre a dela.
            Cheevos.logout()
            Cheevos.setListener(null)
        }
    }
}
