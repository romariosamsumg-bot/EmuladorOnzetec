package com.retroplay.data.saves

import java.io.File

/**
 * Saves à prova de perda (memória do jogo, o `.srm`):
 * - nunca troca um save com conteúdo por um "vazio" (tudo 0x00 ou 0xFF), o que acontece quando
 *   o jogo fecha antes de carregar a memória;
 * - antes de sobrescrever, guarda até [KEEP] cópias anteriores (arquivos ocultos `.<nome>.bak1..3`),
 *   no máximo uma nova a cada [BACKUP_EVERY_MS] (a gravação periódica não apaga o histórico);
 * - grava num arquivo temporário e renomeia (um fechamento no meio não corrompe o save).
 */
object SaveBackups {
    const val KEEP = 3
    const val BACKUP_EVERY_MS = 10 * 60_000L

    enum class Result { WRITTEN, UNCHANGED, KEPT_OLD, EMPTY }

    /** Memória "vazia": só zeros ou só 0xFF (nada foi salvo pelo jogo). */
    fun isBlank(bytes: ByteArray): Boolean =
        bytes.all { it == 0.toByte() } || bytes.all { it == 0xFF.toByte() }

    fun backup(target: File, n: Int): File = File(target.parentFile, ".${target.name}.bak$n")

    /** Cópias anteriores, da mais recente para a mais antiga. */
    fun backups(target: File): List<File> = (1..KEEP).map { backup(target, it) }.filter { it.isFile }

    fun write(target: File, bytes: ByteArray, now: Long = System.currentTimeMillis()): Result {
        if (bytes.isEmpty()) return Result.EMPTY
        val old = target.takeIf { it.isFile }?.readBytes()
        if (old != null) {
            if (old.contentEquals(bytes)) return Result.UNCHANGED
            if (isBlank(bytes) && !isBlank(old)) return Result.KEPT_OLD
            val last = backup(target, 1)
            if (!last.isFile || now - last.lastModified() >= BACKUP_EVERY_MS) rotate(target, old, now)
        }
        atomicWrite(target, bytes)
        return Result.WRITTEN
    }

    private fun rotate(target: File, old: ByteArray, now: Long) {
        backup(target, KEEP).delete()
        for (n in KEEP - 1 downTo 1) backup(target, n).takeIf { it.isFile }?.renameTo(backup(target, n + 1))
        backup(target, 1).apply { writeBytes(old); setLastModified(now) }
    }

    fun atomicWrite(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, ".${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }
}
