package com.tml.pockethoster.desktop.awg

import com.tml.pockethoster.desktop.DesktopOs
import com.tml.pockethoster.desktop.DesktopPaths
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigText
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString

data class AwgStagedWorld(
    val stageDir: File,
    val worldFile: File,
    val previewPngFile: File?,
    val iniText: String,
    val elapsedMs: Long,
)

sealed class AwgStageResult {
    data class Ready(val staged: AwgStagedWorld) : AwgStageResult()
    data class Failed(val reason: String, val exitCode: Int? = null) : AwgStageResult()
}

sealed class AwgRunResult {
    data class Success(
        val worldFile: File,
        val previewPngFile: File?,
        val iniText: String,
        val elapsedMs: Long,
        val worldSizeBytes: Long,
        val backupCreated: Boolean,
        val injectedModCount: Int = 0,
    ) : AwgRunResult()

    data class Failed(val reason: String, val exitCode: Int? = null) : AwgRunResult()
}

/**
 * Downloads official `terra-awg` native binaries on demand, renders `terra-awg.ini`, runs the
 * generator natively in a clean staging folder, backs up any existing world, and imports the
 * generated `.wld` + optional map preview PNG directly into the target server (or hands the
 * staged `.wld` to [DesktopAwgModInjector] for tModLoader mod WorldGen injection).
 */
class DesktopAwgService(
    private val paths: DesktopPaths,
) {
    private val activeProcess = AtomicReference<Process?>(null)

    fun binaryFile(track: AwgReleaseTrack): File {
        val exeName = if (paths.os == DesktopOs.WINDOWS) "terra-awg.exe" else "terra-awg"
        return File(paths.awgTrackDir(track.version), exeName)
    }

    fun isInstalled(track: AwgReleaseTrack): Boolean {
        val bin = binaryFile(track)
        return bin.isFile && bin.length() > 0L
    }

    fun previewFileFor(serverId: String): File? =
        paths.awgPreviewFile(serverId).takeIf { it.isFile && it.length() > 0L }

    fun cancelActiveGeneration() {
        val proc = activeProcess.getAndSet(null)
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroyForcibly() }
        }
    }

    /** Downloads and extracts the requested `terra-awg` release into `runtimes/terra-awg/<ver>/`. */
    fun installTrack(
        track: AwgReleaseTrack,
        onProgress: (status: String, doneBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> },
    ): String? = runCatching {
        val dir = paths.awgTrackDir(track.version).apply { mkdirs() }
        val zipFile = File(dir, track.assetFilename(paths.os))
        val partFile = File(dir, "${zipFile.name}.part")
        val url = track.downloadUrl(paths.os)

        onProgress(resString(Res.string.awg_downloading_file, track.assetFilename(paths.os)), 0L, -1L)
        try {
            val conn = openGet(url)
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return resString(Res.string.awg_github_http_error, code, track.assetFilename(paths.os))
            }
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastEmit = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        out.write(buf, 0, read)
                        done += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 120L) {
                            onProgress(resString(Res.string.awg_downloading_track, track.tag), done, total)
                            lastEmit = now
                        }
                    }
                    onProgress(resString(Res.string.awg_extracting_track, track.tag), done, total.coerceAtLeast(done))
                }
            }
            conn.disconnect()
            if (zipFile.exists()) zipFile.delete()
            if (!partFile.renameTo(zipFile)) {
                partFile.copyTo(zipFile, overwrite = true)
                partFile.delete()
            }

            extractZipSafely(zipFile, dir)
            zipFile.delete()

            val bin = binaryFile(track)
            if (!bin.isFile) {
                val nested = dir.walkTopDown().firstOrNull {
                    it.isFile && (it.name.equals("terra-awg.exe", true) || it.name.equals("terra-awg", true))
                }
                if (nested != null && nested != bin) {
                    nested.copyTo(bin, overwrite = true)
                }
            }
            if (!bin.isFile) {
                return resString(Res.string.awg_binary_missing_after_extract, bin.name)
            }
            if (paths.os != DesktopOs.WINDOWS) {
                bin.setExecutable(true, false)
            }
            null
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }.getOrElse { err ->
        err.message ?: resString(Res.string.awg_install_failed, track.tag)
    }

    /**
     * Stage 1: generates a Terra AWG `.wld` + optional preview PNG inside a temporary staging directory.
     * Caller owns deleting `staged.stageDir` when finished.
     */
    fun generateStagedWorld(
        track: AwgReleaseTrack,
        config: AwgGenerationConfig,
        onStatus: (String) -> Unit = {},
        onDownloadProgress: (Long, Long) -> Unit = { _, _ -> },
        onLogLine: (String) -> Unit = {},
    ): AwgStageResult {
        if (!isInstalled(track)) {
            onStatus(resString(Res.string.awg_installing_track, track.tag))
            onLogLine("[AWG] ${resString(Res.string.dawgl_downloading_binary, track.assetFilename(paths.os))}")
            val installErr = installTrack(track) { status, done, total ->
                onStatus(status)
                onDownloadProgress(done, total)
            }
            if (installErr != null) {
                return AwgStageResult.Failed(resString(Res.string.awg_install_failed_reason, track.tag, installErr))
            }
            onLogLine("[AWG] ${resString(Res.string.dawgl_installed_binary, binaryFile(track).name, track.tag)}")
        }

        val bin = binaryFile(track)
        val runId = UUID.randomUUID().toString().take(8)
        val stageDir = paths.awgRunDir(runId).apply { mkdirs() }
        val iniText = config.renderIni(track, resString(Res.string.aawg_default_world_name))
        val startMs = System.currentTimeMillis()

        return try {
            File(stageDir, "terra-awg.ini").writeText(iniText, Charsets.UTF_8)
            onStatus(resString(Res.string.awg_generating_base_world, config.dimensionLabel, track.tag))
            onLogLine("[AWG] ${resString(Res.string.dawgl_running, bin.name, config.effectiveWidth, config.effectiveHeight, stageDir.name)}")

            val proc = ProcessBuilder(bin.absolutePath)
                .directory(stageDir)
                .redirectErrorStream(true)
                .start()
            activeProcess.set(proc)

            val readerThread = Thread({
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            val trimmed = line.orEmpty().trimEnd()
                            if (trimmed.isNotEmpty()) onLogLine(trimmed)
                        }
                    }
                }
            }, "awg-stdout-$runId").apply {
                isDaemon = true
                start()
            }

            val finished = proc.waitFor(300, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                activeProcess.compareAndSet(proc, null)
                stageDir.deleteRecursively()
                return AwgStageResult.Failed(resString(Res.string.awg_timed_out))
            }
            readerThread.join(3_000)
            activeProcess.compareAndSet(proc, null)

            val exitCode = proc.exitValue()
            if (exitCode != 0) {
                stageDir.deleteRecursively()
                return AwgStageResult.Failed(resString(Res.string.awg_exited_with_code, exitCode), exitCode)
            }

            val generatedWld = stageDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("wld", ignoreCase = true) }
                .maxByOrNull { it.lastModified() }
                ?: run {
                    stageDir.deleteRecursively()
                    return AwgStageResult.Failed(resString(Res.string.awg_no_wld_produced))
                }

            val generatedPng = stageDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
                .maxByOrNull { it.lastModified() }

            val elapsed = System.currentTimeMillis() - startMs
            onLogLine("[AWG] ${resString(Res.string.dawgl_base_world_built, generatedWld.name, formatMb(generatedWld.length()), String.format(Locale.US, "%.1fs", elapsed / 1000.0))}")

            AwgStageResult.Ready(
                AwgStagedWorld(
                    stageDir = stageDir,
                    worldFile = generatedWld,
                    previewPngFile = generatedPng,
                    iniText = iniText,
                    elapsedMs = elapsed,
                ),
            )
        } catch (t: Throwable) {
            runCatching { stageDir.deleteRecursively() }
            AwgStageResult.Failed(t.message ?: resString(Res.string.awg_execution_failed))
        }
    }

    /** Persists the preview PNG & last INI for [serverId] so the UI can inspect them anytime. */
    fun savePreviewMetadata(serverId: String, staged: AwgStagedWorld): File? {
        paths.awgPreviewsDir.mkdirs()
        paths.awgLastIniFile(serverId).writeText(staged.iniText, Charsets.UTF_8)
        val png = staged.previewPngFile
        return if (png != null && png.isFile) {
            val dest = paths.awgPreviewFile(serverId)
            png.copyTo(dest, overwrite = true)
            dest
        } else {
            paths.awgPreviewFile(serverId).delete()
            null
        }
    }

    /** Creates an automatic backup snapshot ZIP if the target server already has a `.wld` or `.twld`. */
    fun backupExistingWorldIfPresent(server: ServerConfig, onLogLine: (String) -> Unit = {}): Boolean {
        val worldsDir = paths.worldsDir(server.id)
        val baseName = TerrariaServerConfigText.worldFileName(server)
        val existing = listOf("$baseName.wld", "$baseName.twld")
            .map { File(worldsDir, it) }
            .filter { it.isFile }
        if (existing.isEmpty()) return false
        val ok = createBackupSnapshot(server, existing)
        if (ok) onLogLine("[AWG] ${resString(Res.string.dawgl_backed_up, server.id)}")
        return ok
    }

    /** Direct pure-AWG path: generates with Terra AWG and imports `.wld` directly into `SaveData/Worlds/`. */
    fun generateAndImportWorld(
        server: ServerConfig,
        track: AwgReleaseTrack,
        config: AwgGenerationConfig,
        autoBackupExisting: Boolean = true,
        onStatus: (String) -> Unit = {},
        onDownloadProgress: (Long, Long) -> Unit = { _, _ -> },
        onLogLine: (String) -> Unit = {},
    ): AwgRunResult {
        val stagedRes = generateStagedWorld(
            track = track,
            config = config,
            onStatus = onStatus,
            onDownloadProgress = onDownloadProgress,
            onLogLine = onLogLine,
        )
        val staged = when (stagedRes) {
            is AwgStageResult.Ready -> stagedRes.staged
            is AwgStageResult.Failed -> return AwgRunResult.Failed(stagedRes.reason, stagedRes.exitCode)
        }

        return try {
            onStatus(resString(Res.string.awg_importing_world, staged.worldFile.name, server.name))
            val worldsDir = paths.worldsDir(server.id).apply { mkdirs() }
            val baseName = TerrariaServerConfigText.worldFileName(server)
            val targetWld = File(worldsDir, "$baseName.wld")
            val targetTwld = File(worldsDir, "$baseName.twld")
            val targetBak = File(worldsDir, "$baseName.wld.bak")

            val backupCreated = if (autoBackupExisting) backupExistingWorldIfPresent(server, onLogLine) else false

            val tmpWld = File(worldsDir, "$baseName.wld.awg.tmp")
            staged.worldFile.copyTo(tmpWld, overwrite = true)
            if (targetWld.exists()) targetWld.delete()
            if (!tmpWld.renameTo(targetWld)) {
                tmpWld.copyTo(targetWld, overwrite = true)
                tmpWld.delete()
            }
            if (targetTwld.exists()) targetTwld.delete()
            if (targetBak.exists()) targetBak.delete()

            val savedPreview = savePreviewMetadata(server.id, staged)
            // Pure Terra AWG output is vanilla; remember it so tModLoader servers can say so.
            DesktopAwgWorldMarker.record(paths, server.id, targetWld)
            onLogLine("[AWG] ${resString(Res.string.dawgl_imported, targetWld.name, formatMb(targetWld.length()), server.name)}")
            AwgRunResult.Success(
                worldFile = targetWld,
                previewPngFile = savedPreview,
                iniText = staged.iniText,
                elapsedMs = staged.elapsedMs,
                worldSizeBytes = targetWld.length(),
                backupCreated = backupCreated,
                injectedModCount = 0,
            )
        } catch (t: Throwable) {
            AwgRunResult.Failed(t.message ?: resString(Res.string.awg_import_failed))
        } finally {
            runCatching { staged.stageDir.deleteRecursively() }
        }
    }

    private fun createBackupSnapshot(server: ServerConfig, worldFiles: List<File>): Boolean = runCatching {
        if (worldFiles.isEmpty()) return false
        val snapDir = paths.snapshotsDir(server.id).apply { mkdirs() }
        val now = System.currentTimeMillis()
        val snapFile = File(snapDir, "snap-$now-auto-${worldFiles.size}.zip")
        ZipOutputStream(FileOutputStream(snapFile)).use { zos ->
            for (wf in worldFiles) {
                zos.putNextEntry(ZipEntry(wf.name))
                FileInputStream(wf).use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        true
    }.getOrDefault(false)

    private fun extractZipSafely(zipFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalPath + File.separator
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                    throw SecurityException(resString(Res.string.awg_unsafe_zip_entry, entry.name))
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { zis.copyTo(it) }
                }
                zis.closeEntry()
            }
        }
    }

    private fun openGet(urlStr: String): HttpURLConnection {
        var current = urlStr
        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "tML-Pocket-Hoster-AWG/0.15.1")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return conn
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException(resString(Res.string.awg_too_many_redirects))
    }

    companion object {
        fun formatMb(bytes: Long): String =
            if (bytes < 1024L * 1024L) resString(Res.string.unit_kb, (bytes / 1024L).coerceAtLeast(1L))
            else resString(Res.string.unit_mb, String.format(Locale.US, "%.2f", bytes / (1024.0 * 1024.0)))
    }
}
