package com.retroplay.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.retroplay.R
import com.retroplay.feature.console.OpeningProgress
import com.retroplay.feature.console.OpeningStep
import java.util.Locale

private fun volume(bytes: Long): String {
    val pt = Locale.forLanguageTag("pt-BR")
    return when {
        bytes >= 1_073_741_824L -> String.format(pt,"%.2f GB",bytes / 1073741824.0)
        bytes >= 1_048_576L -> String.format(pt,"%.1f MB",bytes / 1048576.0)
        bytes >= 1024L -> String.format(pt,"%.0f KB",bytes / 1024.0)
        else -> "$bytes B"
    }
}

@Composable
internal fun OpenGameScreen(progress: OpeningProgress, notice: String?, saved: Boolean,
                            onClose: () -> Unit, onHome: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val preparing = progress.step == OpeningStep.CORE || progress.step == OpeningStep.PLAY
    val title = when {
        notice != null && saved -> "Arquivo adicionado"
        notice != null -> "Não foi possível abrir o jogo"
        preparing -> "Abrindo jogo"
        else -> "Importando jogo"
    }
    val stage = when (progress.step) {
        OpeningStep.READ -> "Lendo arquivo"
        OpeningStep.COPY -> "Copiando arquivo"
        OpeningStep.EXTRACT -> "Extraindo arquivo"
        OpeningStep.VERIFY -> "Verificando cópia"
        OpeningStep.LIBRARY -> "Atualizando a Biblioteca"
        OpeningStep.IDENTIFY -> "Identificando o console"
        OpeningStep.CORE -> "Preparando o emulador"
        OpeningStep.PLAY -> "Iniciando o jogo"
    }
    val accent = if (notice != null && !saved) colors.error else colors.primary
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)
        .background(Brush.verticalGradient(listOf(colors.primary.copy(alpha=.075f),colors.background,colors.background)))
        .safeDrawingPadding().testTag("open_game_screen")) {
        val compact = maxHeight < 490.dp
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp,vertical = if (compact) 12.dp else 24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(painterResource(R.drawable.logo_onzetec),"Onzetec Games",
                Modifier.height(if (compact) 38.dp else 68.dp))
            Spacer(Modifier.height(if (compact) 12.dp else 32.dp))
            Surface(
                modifier = Modifier.widthIn(max = 464.dp).fillMaxWidth(),
                shape = RoundedCornerShape(24.dp), color = colors.surfaceContainer,
                contentColor = colors.onSurface
            ) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = if (compact) 14.dp else 24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).background(accent.copy(alpha=.14f),RoundedCornerShape(15.dp)),
                            contentAlignment = Alignment.Center) {
                            val icon = when {
                                saved -> R.drawable.ic_gm_check
                                notice != null -> R.drawable.ic_ui_info
                                else -> R.drawable.ic_gm_gamepad
                            }
                            Icon(painterResource(icon),null,Modifier.size(27.dp),tint = accent)
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(title,Modifier.weight(1f),style = fonts.titleLarge,fontWeight = FontWeight.SemiBold)
                    }
                    if (progress.name.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text(progress.name,Modifier.fillMaxWidth().testTag("opening_filename"),
                            color = colors.onSurfaceVariant,style = fonts.bodyMedium,
                            maxLines = 2,overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(if (compact) 14.dp else 22.dp))
                    if (notice == null) {
                        val fraction = progress.fraction
                        val percent = progress.percent
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stage,Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                                style = fonts.titleSmall)
                            if (percent != null) Text("$percent%",Modifier.padding(start = 8.dp),
                                style = fonts.titleMedium,color = colors.primary,fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(10.dp))
                        val bar = Modifier.fillMaxWidth().height(8.dp).testTag("opening_bar")
                        if (fraction != null) LinearProgressIndicator(progress = { fraction },modifier = bar,
                            color = colors.primary,trackColor = colors.surfaceVariant)
                        else LinearProgressIndicator(modifier = bar,color = colors.primary,trackColor = colors.surfaceVariant)
                        val detail = when {
                            fraction != null -> volume(progress.bytes)+" de "+volume(progress.total)
                            progress.bytes > 0 -> volume(progress.bytes)+" processados"
                            progress.step == OpeningStep.VERIFY -> "Conferindo se o arquivo já está na Biblioteca."
                            progress.step == OpeningStep.CORE -> "O jogo abrirá assim que o emulador estiver pronto."
                            preparing -> null
                            else -> "O jogo abrirá automaticamente quando estiver pronto."
                        }
                        if (detail != null) Text(detail,Modifier.padding(top = 10.dp),
                            style = fonts.bodySmall,color = colors.onSurfaceVariant)
                    } else {
                        Text(notice,Modifier.semantics { liveRegion = LiveRegionMode.Polite },style = fonts.bodyMedium)
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = onHome,modifier = Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                            Text("Abrir o aplicativo",textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 6.dp else 16.dp))
            TextButton(onClick = onClose,modifier = Modifier.heightIn(min=48.dp)) {
                Text(if (notice == null && progress.step in listOf(OpeningStep.READ,OpeningStep.COPY,
                    OpeningStep.EXTRACT,OpeningStep.VERIFY)) "Cancelar importação" else "Fechar")
            }
        }
    }
}
