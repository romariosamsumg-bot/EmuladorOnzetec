package com.retroplay.data.saves

import com.retroplay.domain.profile.Profile
import com.retroplay.domain.system.SystemId
import java.io.File

/**
 * Copia o progresso de um jogo de um perfil para outro: os save states (states/…/<jogo>/) e os
 * saves de bateria do núcleo (saves/…/<console>/<jogo>.srm e irmãos, como cartões de memória).
 * O destino é substituído: quem chama confirma antes, se ele já tiver save.
 */
class SaveCopier(private val filesDir: File) {

    private fun statesDir(profile: Long, system: SystemId, fileName: String) =
        File(base("states", profile), "${system.value}/${SaveStateStore.key(fileName)}")

    private fun batteryFiles(profile: Long, system: SystemId, fileName: String): List<File> {
        val dir = File(base("saves", profile), system.value)
        val stem = fileName.substringAfterLast('/').substringBeforeLast('.')
        return dir.listFiles { f -> f.isFile && f.name.substringBeforeLast('.') == stem }?.toList().orEmpty()
    }

    private fun base(kind: String, profile: Long) =
        Profile.dirName(profile)?.let { File(filesDir, "$kind/$it") } ?: File(filesDir, kind)

    /** O perfil tem algum save (state ou bateria) deste jogo. */
    fun hasSave(profile: Long, system: SystemId, fileName: String): Boolean =
        statesDir(profile, system, fileName).listFiles { f -> f.isFile && f.name.endsWith(".state") }?.isNotEmpty() == true ||
            batteryFiles(profile, system, fileName).isNotEmpty()

    /** @return quantos arquivos foram copiados (0 = nada para copiar). */
    fun copy(from: Long, to: Long, system: SystemId, fileName: String): Int {
        if (from == to) return 0
        var n = 0
        val srcStates = statesDir(from, system, fileName)
        val states = srcStates.listFiles { f -> f.isFile }?.toList().orEmpty()
        val battery = batteryFiles(from, system, fileName)
        if (states.isEmpty() && battery.isEmpty()) return 0
        if (states.isNotEmpty()) {
            val dest = statesDir(to, system, fileName)
            dest.deleteRecursively()
            dest.mkdirs()
            states.forEach { f -> SaveBackups.atomicWrite(File(dest, f.name), f.readBytes()); File(dest, f.name).setLastModified(f.lastModified()); n++ }
        }
        if (battery.isNotEmpty()) {
            batteryFiles(to, system, fileName).forEach { it.delete() }
            val dest = File(base("saves", to), system.value).apply { mkdirs() }
            battery.forEach { f -> SaveBackups.atomicWrite(File(dest, f.name), f.readBytes()); n++ }
        }
        return n
    }
}
