package com.retroplay.feature.update

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.retroplay.BuildConfig
import com.retroplay.R
import com.retroplay.domain.whatsnew.Release
import com.retroplay.domain.whatsnew.WhatsNew
import com.retroplay.ui.components.CenteredDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.retroplay.core.common.AbiDetector
import com.retroplay.core.common.CpuAbi
import com.retroplay.ui.components.rememberInitialFocus
import com.retroplay.ui.tv.Button
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Guarda a última versão cujo "O que mudou" o jogador já viu. */
class WhatsNewStore(private val prefs: SharedPreferences) {
    var lastSeen: Int?
        get() = prefs.getInt(KEY, -1).takeIf { it >= 0 }
        set(value) { prefs.edit().putInt(KEY, value ?: -1).apply() }

    /**
     * O que mostrar ao abrir nesta versão (vazio: nada). Quando não há nada a mostrar, já registra
     * a versão atual, para a próxima atualização saber de onde o jogador veio.
     */
    fun pending(context: Context, current: Int, tv: Boolean, freshInstall: Boolean): List<Release> {
        val since = WhatsNew.since(lastSeen, freshInstall, current)
        val list = since?.let { s ->
            val text = runCatching { context.assets.open(ASSET).bufferedReader().use { it.readText() } }.getOrNull()
            WhatsNew.pending(text?.let { WhatsNew.parse(it, tv, !tv && AbiDetector.detect() == CpuAbi.ARM64_V8A) }.orEmpty(), s, current)
        }.orEmpty()
        if (list.isEmpty() && (lastSeen ?: -1) < current) lastSeen = current
        return list
    }

    companion object {
        const val PREFS = "whats_new"
        private const val KEY = "last_seen_version"
        const val ASSET = "novidades.txt"

        fun of(context: Context) = WhatsNewStore(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

        /** Instalação nova (nunca foi atualizada): o Android grava as duas datas iguais. */
        fun freshInstall(context: Context): Boolean = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.firstInstallTime == info.lastUpdateTime
        }.getOrDefault(true)
    }
}

@HiltViewModel
class WhatsNewViewModel @Inject constructor(@ApplicationContext private val context: Context) : ViewModel() {
    private val store = WhatsNewStore.of(context)
    private val _releases = MutableStateFlow<List<Release>>(emptyList())

    /** O que mostrar agora (vazio: nada). */
    val releases: StateFlow<List<Release>> = _releases

    init {
        viewModelScope.launch {
            _releases.value = withContext(Dispatchers.IO) {
                store.pending(context, BuildConfig.VERSION_CODE, BuildConfig.TV_APP, WhatsNewStore.freshInstall(context))
            }
        }
    }

    fun dismiss() {
        store.lastSeen = BuildConfig.VERSION_CODE
        _releases.value = emptyList()
    }
}

/** Pop-up "O que mudou" na Início, uma vez depois de cada atualização. */
@Composable
fun WhatsNewEffect(enabled: Boolean, viewModel: WhatsNewViewModel = hiltViewModel()) {
    val releases by viewModel.releases.collectAsStateWithLifecycle()
    if (enabled && releases.isNotEmpty()) WhatsNewDialog(releases, viewModel::dismiss)
}

@Composable
fun WhatsNewDialog(releases: List<Release>, onDismiss: () -> Unit) {
    val accent = Color(0xFFFF831F)
    val ink = Color(0xFFF6F6FA)
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    CenteredDialog(onDismissRequest = onDismiss) {
        val ok = rememberInitialFocus()
        Box(Modifier.safeDrawingPadding().padding(14.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = if (BuildConfig.TV_APP) 610.dp else 500.dp)
                    .fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF15161D)).testTag("whats_new")
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.whats_new_title), Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = ink)
                    if (releases.size == 1) Text(releases.first().name,
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF392719))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium, color = accent)
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    releases.forEach { release ->
                        if (releases.size > 1) Text(release.name, color = accent, style = MaterialTheme.typography.titleSmall)
                        release.items.forEach { item ->
                            val heading = item.substringBefore('|', "")
                            Row(Modifier.fillMaxWidth().testTag("whats_new_item"),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.padding(top = 7.dp).size(7.dp)
                                    .clip(RoundedCornerShape(3.dp)).background(accent))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (heading.isNotEmpty()) Text(heading, style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold, color = ink)
                                    Text(item.substringAfter('|'), style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFFD1D2DD))
                                }
                            }
                        }
                    }
                }
                Button(onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(ok)
                        .testTag("whats_new_ok").onPreviewKeyEvent { event ->
                            val direction = when (event.key) {
                                Key.DirectionUp -> -1
                                Key.DirectionDown -> 1
                                else -> 0
                            }
                            if (direction == 0 || scroll.maxValue == 0) false else {
                                if (event.type == KeyEventType.KeyDown) scope.launch {
                                    scroll.scrollTo((scroll.value + direction * scroll.viewportSize / 2).coerceIn(0, scroll.maxValue))
                                }
                                true
                            }
                        },
                    colors = ButtonDefaults.colors(containerColor = accent, contentColor = Color.Black,
                        focusedContainerColor = accent, focusedContentColor = Color.Black)
                ) {
                    Text(stringResource(R.string.whats_new_ok), Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center, color = Color(0xFF241306), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
