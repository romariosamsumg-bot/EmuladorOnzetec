package com.retroplay.data.library

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.retroplay.domain.system.SystemCatalog
import java.io.File

/**
 * A pasta "Jogos" na raiz do armazenamento da TV, onde o usuário coloca as ROMs
 * (por pendrive, gerenciador de arquivos, app Downloader ou pela transferência do celular).
 *
 * No Android 11+ só é possível ler arquivos colocados ali por outros apps com a permissão
 * "acesso a todos os arquivos"; sem ela, o usuário escolhe pastas pelo seletor do sistema.
 */
class GamesFolderManager(private val context: Context, private val catalog: SystemCatalog) {

    val gamesDir: File get() = File(Environment.getExternalStorageDirectory(), FOLDER_NAME)

    /** Pasta privada do app (sempre acessível; útil com adb). */
    val appDir: File get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "roms").apply { mkdirs() }

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }

    /** Cria Jogos/ com uma subpasta por console, BIOS/ e um LEIA-ME. Retorna false se não conseguir. */
    fun ensureCreated(): Boolean {
        val root = gamesDir
        if (!root.isDirectory && !root.mkdirs()) return false
        catalog.all.forEach { File(root, it.displayName).mkdirs() }
        File(root, BIOS_FOLDER).mkdirs()
        val readme = File(root, "LEIA-ME.txt")
        if (!readme.exists()) {
            runCatching { readme.writeText(readmeText()) }
        }
        return root.isDirectory
    }

    @Synchronized
    fun installBundledBios(sharedAvailable: Boolean): Boolean {
        val privateFolder = File(appDir, BIOS_FOLDER)
        val primary = if (sharedAvailable) File(gamesDir, BIOS_FOLDER) else privateFolder
        val legacy = File(appDir, "neogeo")
        val folders = linkedSetOf(primary)
        for (folder in listOf(privateFolder, legacy)) {
            if (File(folder, "neogeo.zip").isFile) folders.add(folder)
        }
        val updatedAt = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val checked = context.getSharedPreferences("bundled_bios_updates", Context.MODE_PRIVATE)
        var changed = false
        fun update(folder: File): Boolean {
            val target = File(folder, "neogeo.zip")
            if (target.isFile && checked.getLong(target.path, -1L) == updatedAt) return true
            return try {
                if (!folder.isDirectory && !folder.mkdirs()) return false
                if (!target.isFile || !hasBundledContent(target)) {
                    val temp = File.createTempFile(".neogeo-", ".tmp", folder)
                    try {
                        context.assets.open("BIOS/neogeo.zip").use { input ->
                            temp.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (!temp.renameTo(target)) return false
                        changed = true
                    } finally {
                        temp.delete()
                    }
                }
                checked.edit().putLong(target.path, updatedAt).apply()
                true
            } catch (error: java.io.IOException) {
                android.util.Log.w("GamesFolderManager", "Falha ao atualizar a BIOS do Neo Geo", error)
                false
            }
        }
        for (folder in folders) {
            if (!update(folder) && folder == primary && primary != privateFolder) update(privateFolder)
        }
        return changed
    }

    private fun hasBundledContent(target: File): Boolean {
        fun digest(input: java.io.InputStream): ByteArray = input.use {
            val hash = java.security.MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var count = it.read(buffer)
            while (count != -1) {
                hash.update(buffer, 0, count)
                count = it.read(buffer)
            }
            hash.digest()
        }
        return digest(target.inputStream()).contentEquals(digest(context.assets.open("BIOS/neogeo.zip")))
    }

    private fun readmeText() = buildString {
        appendLine("Onzetec Games — pasta de jogos")
        appendLine()
        appendLine("Coloque os jogos na subpasta do console correspondente:")
        catalog.all.forEach { appendLine("  ${it.displayName}/  (${it.extensions.joinToString(" ") { e -> ".$e" }})") }
        appendLine("  $BIOS_FOLDER/  (neogeo.zip, para os jogos de Neo Geo do Arcade; scph5501.bin, BIOS do PlayStation)")
        appendLine()
        appendLine("Arquivos .zip e .7z funcionam. Romsets de Arcade (MAME 0.37 ou FBNeo) ficam compactados como estão.")
        appendLine("PlayStation: .chd ou .pbp (um arquivo por jogo) ou .cue junto com as trilhas .bin. Jogos de vários")
        appendLine("discos: crie um .m3u com o nome de cada disco, um por linha; só ele aparece na biblioteca.")
        appendLine("Depois de copiar, abra o Onzetec Games: os jogos novos aparecem sozinhos.")
        appendLine()
        appendLine("A BIOS do Neo Geo é instalada automaticamente. Use apenas cópias que você possui legalmente.")
    }

    companion object {
        const val FOLDER_NAME = "Jogos"
        const val BIOS_FOLDER = "BIOS"
    }
}
