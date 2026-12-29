package com.tml.pockethoster.data

import com.tml.pockethoster.domain.WorldFileChoice
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class WorldImportResult(
    val primaryWorldBaseName: String?,
    val importedFiles: List<String>,
    val includesTwld: Boolean,
    val missingMatchingWld: Boolean = false,
)

/**
 * World-aware import and export helper for `.wld`, `.twld`, and `.zip` world bundles.
 *
 * - Import accepts multi-selected `.wld` + `.twld` files and/or `.zip` archives (even if the
 *   `.wld`/`.twld` files live inside a nested `Worlds/` directory), normalizes uppercase
 *   extensions to `.wld`/`.twld`, writes atomically via `.tmp`, and reports the imported
 *   world's base name so the server can immediately load it without manual renaming.
 * - Export writes a single portable `.zip` containing both `<name>.wld` and `<name>.twld`
 *   when modded world data exists, or the plain `<name>.wld` for vanilla worlds.
 */
object WorldTransfer {
    private const val MAX_ZIP_ENTRIES = 512
    private const val MAX_IMPORT_BYTES = 1024L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 64 * 1024

    fun importWorldSources(
        worldsDir: File,
        sources: List<ImportSource>,
    ): WorldImportResult {
        if (sources.isEmpty()) {
            throw IOException("No world files selected")
        }
        worldsDir.mkdirs()
        val importedFiles = linkedSetOf<String>()
        val importedWldBases = linkedSetOf<String>()
        var includesTwld = false
        var totalBytes = 0L

        for (source in sources) {
            if (source.isDirectory) continue
            val rawName = source.name.substringAfterLast('/').substringAfterLast('\\').trim()
            val lower = rawName.lowercase(Locale.US)
            when {
                lower.endsWith(".zip") -> {
                    val tmpZip = File.createTempFile(".world-import-", ".zip", worldsDir)
                    try {
                        source.openInputStream().use { input ->
                            FileOutputStream(tmpZip).use { out ->
                                totalBytes = copyBounded(input, out, totalBytes)
                            }
                        }
                        val zipOutcome = extractWorldZip(tmpZip, worldsDir, totalBytes)
                        totalBytes = zipOutcome.totalBytes
                        importedFiles.addAll(zipOutcome.importedFiles)
                        importedWldBases.addAll(zipOutcome.importedWldBases)
                        if (zipOutcome.includesTwld) includesTwld = true
                    } finally {
                        tmpZip.delete()
                    }
                }
                lower.endsWith(".wld") || lower.endsWith(".twld") -> {
                    val normalizedName = normalizeWorldFileName(rawName)
                        ?: throw IOException("Invalid world file name: $rawName")
                    totalBytes = writeWorldEntryAtomically(worldsDir, normalizedName, source.openInputStream(), totalBytes)
                    importedFiles.add(normalizedName)
                    if (normalizedName.endsWith(".wld")) {
                        importedWldBases.add(normalizedName.removeSuffix(".wld"))
                    } else if (normalizedName.endsWith(".twld")) {
                        includesTwld = true
                    }
                }
            }
        }

        if (importedFiles.isEmpty()) {
            throw IOException("No .wld, .twld, or world .zip files found in the selection")
        }

        val primaryBase = importedWldBases.firstOrNull()
        val hasCompanionTwld = includesTwld || (primaryBase != null && File(worldsDir, "$primaryBase.twld").let { it.isFile && it.length() > 0L })
        val importedTwldBases = importedFiles
            .filter { it.endsWith(".twld") }
            .map { it.removeSuffix(".twld") }
        val missingMatchingWld = primaryBase == null &&
            importedTwldBases.isNotEmpty() &&
            importedTwldBases.none { base -> File(worldsDir, "$base.wld").let { it.isFile && it.length() > 0L } }
        return WorldImportResult(
            primaryWorldBaseName = primaryBase,
            importedFiles = importedFiles.toList(),
            includesTwld = hasCompanionTwld,
            missingMatchingWld = missingMatchingWld,
        )
    }

    fun hasCompanionTwld(worldsDir: File, baseName: String): Boolean =
        File(worldsDir, "$baseName.twld").let { it.isFile && it.length() > 0L }

    fun suggestedExportFileName(worldsDir: File, baseName: String): String =
        if (hasCompanionTwld(worldsDir, baseName)) "$baseName-world.zip" else "$baseName.wld"

    fun exportWorldToStream(
        worldsDir: File,
        baseName: String,
        output: OutputStream,
        asZip: Boolean = hasCompanionTwld(worldsDir, baseName),
    ): List<String> {
        if (!WorldFileChoice.isValidBaseName(baseName)) {
            throw IOException("Invalid world file name: $baseName")
        }
        val wld = File(worldsDir, "$baseName.wld")
        if (!wld.isFile || wld.length() == 0L) {
            throw IOException("World file not found: ${wld.name}")
        }
        val twld = File(worldsDir, "$baseName.twld").takeIf { it.isFile && it.length() > 0L }
        if (!asZip) {
            wld.inputStream().buffered().use { input ->
                input.copyTo(output, bufferSize = COPY_BUFFER_BYTES)
            }
            return listOf(wld.name)
        }

        val written = mutableListOf<String>()
        ZipOutputStream(output.buffered()).use { zos ->
            addZipEntry(zos, wld, wld.name)
            written.add(wld.name)
            if (twld != null) {
                addZipEntry(zos, twld, twld.name)
                written.add(twld.name)
            }
        }
        return written
    }

    /**
     * Normalizes a `.wld` or `.twld` filename (including uppercase `.WLD`/`.TWLD` from some
     * mobile file managers) and validates its base name against [WorldFileChoice.isValidBaseName].
     */
    fun normalizeWorldFileName(rawName: String): String? {
        val leaf = rawName.substringAfterLast('/').substringAfterLast('\\').trim()
        val lower = leaf.lowercase(Locale.US)
        val ext = when {
            lower.endsWith(".wld") -> ".wld"
            lower.endsWith(".twld") -> ".twld"
            else -> return null
        }
        val base = leaf.substring(0, leaf.length - ext.length).trim()
        if (!WorldFileChoice.isValidBaseName(base)) return null
        return "$base$ext"
    }

    private data class ZipExtractOutcome(
        val importedFiles: List<String>,
        val importedWldBases: List<String>,
        val includesTwld: Boolean,
        val totalBytes: Long,
    )

    private fun extractWorldZip(zipFile: File, worldsDir: File, bytesSoFar: Long): ZipExtractOutcome {
        val importedFiles = linkedSetOf<String>()
        val importedWldBases = linkedSetOf<String>()
        var includesTwld = false
        var totalBytes = bytesSoFar
        var entriesSeen = 0

        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                entriesSeen++
                if (entriesSeen > MAX_ZIP_ENTRIES) {
                    throw IOException("World archive contains too many entries")
                }
                if (entry.isDirectory) continue
                val rawPath = entry.name.replace('\\', '/')
                if (rawPath.contains('\u0000') || rawPath.split('/').any { it == ".." }) {
                    throw IOException("Blocked unsafe path in world archive: ${entry.name}")
                }
                // Skip macOS resource fork files
                if (rawPath.startsWith("__MACOSX/") || rawPath.substringAfterLast('/').startsWith("._")) {
                    continue
                }
                val normalized = normalizeWorldFileName(rawPath) ?: continue
                totalBytes = writeWorldEntryAtomically(worldsDir, normalized, zip.getInputStream(entry), totalBytes)
                importedFiles.add(normalized)
                if (normalized.endsWith(".wld")) {
                    importedWldBases.add(normalized.removeSuffix(".wld"))
                } else if (normalized.endsWith(".twld")) {
                    includesTwld = true
                }
            }
        }

        return ZipExtractOutcome(
            importedFiles = importedFiles.toList(),
            importedWldBases = importedWldBases.toList(),
            includesTwld = includesTwld,
            totalBytes = totalBytes,
        )
    }

    private fun writeWorldEntryAtomically(
        worldsDir: File,
        normalizedName: String,
        input: InputStream,
        bytesSoFar: Long,
    ): Long {
        val canonicalWorlds = worldsDir.canonicalFile
        val target = File(canonicalWorlds, normalizedName).canonicalFile
        if (target.parentFile != canonicalWorlds) {
            throw IOException("Blocked unsafe world destination: $normalizedName")
        }
        val tmp = File(canonicalWorlds, ".$normalizedName.import.tmp")
        var total = bytesSoFar
        try {
            input.use { src ->
                FileOutputStream(tmp).use { out ->
                    total = copyBounded(src, out, total)
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return total
        } catch (err: Exception) {
            tmp.delete()
            throw err
        }
    }

    private fun copyBounded(input: InputStream, output: OutputStream, bytesSoFar: Long): Long {
        val buf = ByteArray(COPY_BUFFER_BYTES)
        var total = bytesSoFar
        val buffered = BufferedInputStream(input, COPY_BUFFER_BYTES)
        while (true) {
            val r = buffered.read(buf)
            if (r < 0) break
            total += r.toLong()
            if (total > MAX_IMPORT_BYTES) {
                throw IOException("World import exceeds 1 GB size limit")
            }
            output.write(buf, 0, r)
        }
        return total
    }

    private fun addZipEntry(zos: ZipOutputStream, file: File, entryName: String) {
        zos.putNextEntry(ZipEntry(entryName))
        file.inputStream().buffered().use { input ->
            input.copyTo(zos, bufferSize = COPY_BUFFER_BYTES)
        }
        zos.closeEntry()
    }
}
