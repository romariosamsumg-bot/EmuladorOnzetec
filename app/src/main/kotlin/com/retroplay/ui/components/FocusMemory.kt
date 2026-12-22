package com.retroplay.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/**
 * Lembra qual item estava focado numa tela e devolve o foco a ele quando o usuário volta
 * (ex.: Home → detalhes → Voltar). O estado sobrevive à navegação (rememberSaveable).
 */
@Stable
class FocusMemory(initial: String?) {
    var lastFocused: String? by mutableStateOf(initial)
    private val requesters = HashMap<String, FocusRequester>()

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    /** Tenta focar o último item; false se ele não existe (ainda ou mais, ex.: jogo apagado). */
    fun restore(): Boolean {
        val key = lastFocused ?: return false
        val r = requesters[key] ?: return false
        return runCatching { r.requestFocus(FocusDirection.Enter) }.getOrDefault(false)
    }

    companion object {
        val saver = Saver<FocusMemory, String>(save = { it.lastFocused ?: "" }, restore = { FocusMemory(it.ifEmpty { null }) })
    }
}

@Composable
fun rememberFocusMemory(): FocusMemory = rememberSaveable(saver = FocusMemory.saver) { FocusMemory(null) }

/** Registra o item na memória de foco. */
fun Modifier.rememberFocus(memory: FocusMemory, key: String): Modifier =
    focusRequester(memory.requester(key)).onFocusChanged { if (it.isFocused) memory.lastFocused = key }

/**
 * Foco ao abrir a tela: volta ao último item focado; senão usa [initial].
 * @param ready false enquanto o conteúdo carrega.
 */
/**
 * Para onde o foco volta quando o item focado some da tela (o botão virou outro, a lista mudou,
 * voltou de um jogo...). Cada tela aberta registra o seu; vale o da tela mais recente.
 * Sem isso o foco caía no primeiro item da janela: o menu lateral, que abria sozinho.
 */
class FocusFallbacks {
    private val stack = ArrayList<() -> Boolean>()
    fun push(f: () -> Boolean) { stack.add(f) }
    fun remove(f: () -> Boolean) { stack.remove(f) }
    /** true se alguma tela recebeu o foco. */
    fun restore(): Boolean = stack.lastOrNull()?.let { runCatching { it() }.getOrDefault(false) } ?: false
}

val LocalFocusFallbacks = staticCompositionLocalOf<FocusFallbacks?> { null }

/** Registra, enquanto a tela está aberta, para onde o foco volta se o item focado sumir. */
@Composable
fun FocusFallback(target: () -> Boolean) {
    val fallbacks = LocalFocusFallbacks.current ?: return
    val latest = androidx.compose.runtime.rememberUpdatedState(target)
    DisposableEffect(fallbacks) {
        val f: () -> Boolean = { latest.value() }
        fallbacks.push(f)
        onDispose { fallbacks.remove(f) }
    }
}

@Composable
fun RestoreOrInitialFocus(memory: FocusMemory, initial: FocusRequester, ready: Boolean = true) {
    // Se o item focado sumir, o foco volta ao último lembrado desta tela ou ao inicial.
    FocusFallback { memory.restore() || runCatching { initial.requestFocus(FocusDirection.Enter) }.getOrDefault(false) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        // Itens de listas preguiçosas só existem depois do layout: tenta por alguns quadros.
        repeat(30) { frame ->
            withFrameNanos { }
            if (memory.restore()) return@LaunchedEffect
            // Dá alguns quadros para o item lembrado aparecer antes de cair no foco inicial.
            if (memory.lastFocused == null || frame >= 5) {
                if (runCatching { initial.requestFocus(FocusDirection.Enter) }.getOrDefault(false)) return@LaunchedEffect
            }
        }
    }
}
