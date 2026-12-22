package com.retroplay.feature.console

/** A porcentagem mede apenas o arquivo da etapa atual, nunca o pacote inteiro. */
enum class OpeningStep { READ, COPY, EXTRACT, VERIFY, LIBRARY, IDENTIFY, CORE, PLAY }

data class OpeningProgress(
    val step: OpeningStep = OpeningStep.READ,
    val name: String = "",
    val bytes: Long = 0L,
    val total: Long = -1L,
) {
    val fraction: Float? get() = if (total > 0L && bytes in 0..total)
        (bytes.toDouble() / total).toFloat() else null
    val percent: Int? get() = fraction?.let { if (bytes == total) 100 else (it*100).toInt().coerceAtMost(99) }
}
