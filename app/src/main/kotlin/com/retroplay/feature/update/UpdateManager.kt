package com.retroplay.feature.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.retroplay.BuildConfig
import com.retroplay.domain.settings.AppSettings
import com.retroplay.domain.settings.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Endereço do version.json (null = não procura; usado nos testes). */
class UpdateConfig(val url: String?)

/**
 * Atualizações fora da Play Store: lê o version.json do site, baixa o APK novo, confere que é
 * o mesmo app com a mesma assinatura e uma versão maior, e abre a instalação do Android
 * (PackageInstaller). Saves, perfis e jogos continuam.
 */
@Singleton
class UpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    private val settings: SettingsRepository,
    private val config: UpdateConfig,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Download e instalação seguem mesmo se a tela que pediu for fechada. */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** Uma tela do app está visível agora (o Android só deixa abrir a confirmação assim). */
    @Volatile var visible = false

    /** Confirmação "Instalar?" do Android esperando o app voltar à tela. */
    @Volatile private var pendingConfirm: Intent? = null

    private val flavor get() = if (BuildConfig.TV_APP) "tv" else "mobile"

    /**
     * Procura versão nova. Sem [force], respeita "Avisar sobre novas versões".
     * @return a versão nova, ou null.
     */
    suspend fun check(force: Boolean = false): UpdateInfo? = withContext(Dispatchers.IO) {
        val url = config.url ?: return@withContext null
        if (!force && !settings.current().value(AppSettings.UPDATE_NOTIFY)) return@withContext null
        val busy = _state.value
        if (busy is UpdateState.Downloading || busy is UpdateState.Installing) return@withContext null
        if (force) _state.value = UpdateState.Checking
        val share = settings.current().value(AppSettings.SHARE_COUNTS)
        val batch = runCatching { com.retroplay.Usage.batch(context, share, flavor) }.getOrNull()
        val info = runCatching {
            val builder = Request.Builder().url(url + (if ("?" in url) "&" else "?") + "aparelho=" + flavor).header("Cache-Control", "no-cache")
            if (batch != null) builder.header("X-Onzetec-Resumo", batch)
            client.newCall(builder.build()).execute().use { r ->
                r.header("X-Onzetec-Recebido")?.let { com.retroplay.Usage.ack(context, it) }
                if (!r.isSuccessful) null else UpdateInfo.parse(r.body.string(), flavor, url)
            }
        }.getOrNull()
        if (info != null && info.publication > 0 && info.versionCode <= BuildConfig.VERSION_CODE && settings.current().value(AppSettings.UPDATE_NOTIFY)) {
            val prefs = context.getSharedPreferences("catalog_notes", Context.MODE_PRIVATE)
            // Primeira checagem depois de instalar ou atualizar: o que já estava no painel (até o próprio
            // lançamento da versão conta como postagem) não é novidade. Só avisa o que vier depois.
            if (prefs.getInt("version", 0) != BuildConfig.VERSION_CODE)
                prefs.edit().putInt("version", BuildConfig.VERSION_CODE).putInt("last", info.publication).apply()
            else if (info.publication > prefs.getInt("last", 0) && UpdateWorker.notify(context, info, catalog = true))
                prefs.edit().putInt("last", info.publication).apply()
        }
        if (info?.storeNotice != null && info.versionCode == BuildConfig.VERSION_CODE && settings.current().value(AppSettings.UPDATE_NOTIFY)) {
            val prefs = context.getSharedPreferences("catalog_notes", Context.MODE_PRIVATE)
            val key = "release_notice_" + info.versionCode
            if (!prefs.getBoolean(key, false) && UpdateWorker.notify(context, info.copy(notes = listOf(info.storeNotice)), catalog = true))
                prefs.edit().putBoolean(key, true).apply()
        }
        val newer = info?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        _state.value = when {
            newer != null -> UpdateState.Available(newer)
            info != null || !force -> if (force) UpdateState.UpToDate else UpdateState.Idle
            else -> UpdateState.Failed(null)
        }
        newer
    }

    /** Começa a atualizar (botão "Atualizar agora" ou toque na notificação), fora da tela. */
    fun start(info: UpdateInfo) {
        val busy = _state.value
        if (busy is UpdateState.Downloading || busy is UpdateState.Installing) return
        scope.launch { downloadAndInstall(info) }
    }

    /** Toque na notificação: atualiza para a versão mais nova, sem procurar o botão na tela. */
    fun startLatest() {
        scope.launch {
            val info = (_state.value as? UpdateState.Available)?.info ?: (_state.value as? UpdateState.Failed)?.info ?: check(force = true)
            if (info != null) start(info)
        }
    }

    /**
     * O Android pede "Instalar?" (sempre na 1ª atualização pelo app). Com o app na tela, abre na
     * hora; fora dela o Android bloqueia, então guarda e avisa com uma notificação de um toque.
     */
    fun confirmNeeded(confirm: Intent) {
        if (visible && runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        pendingConfirm = confirm
        val info = (_state.value as? UpdateState.Installing)?.info
        UpdateWorker.notifyConfirm(context, info?.versionName.orEmpty())
    }

    /** Uma tela do app voltou: abre a confirmação que estava esperando. */
    fun onAppResumed(activity: android.app.Activity) {
        visible = true
        val confirm = pendingConfirm ?: return
        pendingConfirm = null
        UpdateWorker.cancelConfirm(context)
        runCatching { activity.startActivity(confirm) }.onFailure { installEnded(false) }
    }

    /** Ao abrir: apaga APKs baixados antes (a versão já foi instalada ou ficou velha). */
    fun cleanDownloads() {
        scope.launch { File(context.cacheDir, "updates").listFiles()?.forEach { it.delete() } }
    }

    /** Baixa, confere e abre a instalação. */
    suspend fun downloadAndInstall(info: UpdateInfo) = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !pm.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(info)
            return@withContext
        }
        _state.value = UpdateState.Downloading(info, 0f)
        val file = File(context.cacheDir, "updates/OnzetecGames-${info.versionName}.apk").apply { parentFile?.mkdirs() }
        val ok = runCatching {
            // Endereço do APK é sempre o mesmo: sem cache, para não baixar a versão anterior.
            val url = info.apkUrl + (if ("?" in info.apkUrl) "&" else "?") + "v=" + info.versionCode
            client.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { r ->
                check(r.isSuccessful)
                val total = r.body.contentLength()
                r.body.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var last = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (done - last > 256 * 1024) {
                                last = done
                                _state.value = UpdateState.Downloading(info, if (total > 0) done.toFloat() / total else null)
                            }
                        }
                    }
                }
            }
            verify(file)
        }.getOrElse { false }
        if (!ok) {
            file.delete()
            _state.value = UpdateState.Failed(info)
            return@withContext
        }
        _state.value = UpdateState.Installing(info)
        // Depois de instalar, o Android fecha o app; a próxima abertura já é a versão nova.
        context.getSharedPreferences("app_update", Context.MODE_PRIVATE).edit().putString("installing", info.versionName).apply()
        runCatching { install(file) }.onFailure { _state.value = UpdateState.Failed(info) }
    }

    /** O APK é deste app, de versão maior e com a mesma assinatura? */
    private fun verify(apk: File): Boolean {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return false
        val installed = pm.getPackageInfo(context.packageName, flags)
        if (archive.packageName != context.packageName) return false
        if (versionCode(archive) <= versionCode(installed)) return false
        return signatures(archive) == signatures(installed)
    }

    private fun versionCode(p: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()

    private fun signatures(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") p.signatures
        return sigs.orEmpty().map { it.toCharsString() }.toSet()
    }

    private fun install(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // Android 12+: depois da 1ª atualização feita pelo próprio app, as próximas podem
            // dispensar a pergunta "Instalar?".
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    /** O usuário cancelou a instalação ou ela falhou: volta a mostrar "Atualizar". */
    fun installEnded(success: Boolean) {
        val info = (_state.value as? UpdateState.Installing)?.info ?: return
        _state.value = if (success) UpdateState.Idle else UpdateState.Available(info)
    }

    /** Só para testes de tela: mostra um estado sem ir à internet. */
    @androidx.annotation.VisibleForTesting
    fun setStateForTest(state: UpdateState) {
        _state.value = state
    }

    /** Depois de liberar a permissão nas Configurações do Android. */
    fun retryAfterPermission(): UpdateInfo? = (_state.value as? UpdateState.NeedsPermission)?.info

    companion object {
        const val UNIQUE_WORK = "update-check"
    }
}
