package com.tml.pockethoster.awg

import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R
import android.content.Context
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.data.WorldSnapshotStore
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigGenerator
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

sealed class AndroidAwgResult {
    data class Success(
        val worldFile: File,
        val previewPngFile: File?,
        val elapsedMs: Long,
        val worldSizeBytes: Long,
        val backupCreated: Boolean,
    ) : AndroidAwgResult()

    data class Failed(val reason: String, val exitCode: Int? = null) : AndroidAwgResult()
}

/**
 * Executes NDK-compiled `libterra_awg_161.so` / `libterra_awg_220.so` natively from
 * `applicationInfo.nativeLibraryDir`, backs up any existing world via [WorldSnapshotStore],
 * and atomically imports the generated `.wld` + spoiler-guarded PNG map preview.
 */
class AndroidAwgRunner(private val context: Context) {
    private val activeProcess = AtomicReference<Process?>(null)

    fun binaryFile(track: AndroidAwgTrack): File =
        File(context.applicationInfo.nativeLibraryDir, track.libName)

    fun isBinaryAvailable(track: AndroidAwgTrack): Boolean {
        val f = binaryFile(track)
        return f.isFile && f.canExecute()
    }

    fun previewFileFor(serverId: String): File? =
        File(File(context.filesDir, "awg-previews"), "$serverId.png")
            .takeIf { it.isFile && it.length() > 0L }

    fun cancelActive() {
        val proc = activeProcess.getAndSet(null)
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroyForcibly() }
        }
    }

    fun generateAndImport(
        server: ServerConfig,
        track: AndroidAwgTrack,
        config: AndroidAwgConfig,
        autoBackupExisting: Boolean = true,
        onStatus: (String) -> Unit = {},
        onLogLine: (String) -> Unit = {},
    ): AndroidAwgResult {
        val bin = binaryFile(track)
        if (!bin.isFile) {
            return AndroidAwgResult.Failed(
                AppStrings.get(R.string.aawg_binary_not_packaged, track.libName),
            )
        }

        val runId = UUID.randomUUID().toString().take(8)
        val stageDir = File(context.cacheDir, "awg-$runId").apply { mkdirs() }
        val iniText = config.renderIni(track)
        val startMs = System.currentTimeMillis()

        return try {
            File(stageDir, "terra-awg.ini").writeText(iniText, Charsets.UTF_8)
            onStatus(AppStrings.get(R.string.aawg_generating_world, config.dimensionLabel, track.tag))
            onLogLine(AppStrings.get(R.string.aawg_log_running, bin.name, config.effectiveWidth, config.effectiveHeight))

            val proc = ProcessBuilder(bin.absolutePath)
                .directory(stageDir)
                .redirectErrorStream(true)
                .start()
            activeProcess.set(proc)

            val reader = Thread({
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            val trimmed = line.orEmpty().trimEnd()
                            if (trimmed.isNotEmpty()) onLogLine(trimmed)
                        }
                    }
                }
            }, "android-awg-stdout-$runId").apply {
                isDaemon = true
                start()
            }

            val finished = proc.waitFor(300, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                activeProcess.compareAndSet(proc, null)
                return AndroidAwgResult.Failed(AppStrings.get(R.string.aawg_timed_out))
            }
            reader.join(3_000)
            activeProcess.compareAndSet(proc, null)

            val exitCode = proc.exitValue()
            if (exitCode != 0) {
                return AndroidAwgResult.Failed(AppStrings.get(R.string.aawg_exited_with_code, exitCode), exitCode)
            }

            val generatedWld = stageDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("wld", ignoreCase = true) }
                .maxByOrNull { it.lastModified() }
                ?: return AndroidAwgResult.Failed(AppStrings.get(R.string.aawg_no_wld))

            val generatedPng = stageDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
                .maxByOrNull { it.lastModified() }

            onStatus(AppStrings.get(R.string.awg_importing_world, generatedWld.name, server.name))
            val worldsDir = ServerRuntimePaths.worldsDir(context.filesDir, server.id).apply { mkdirs() }
            val baseName = TerrariaServerConfigGenerator.worldFileName(server)
            val targetWld = File(worldsDir, "$baseName.wld")
            val targetTwld = File(worldsDir, "$baseName.twld")
            val targetBak = File(worldsDir, "$baseName.wld.bak")

            var backupCreated = false
            if (autoBackupExisting && targetWld.isFile && targetWld.length() > 0L) {
                val store = WorldSnapshotStore(ServerRuntimePaths.worldSnapshotsDir(context.filesDir, server.id))
                backupCreated = runCatching {
                    store.takeSnapshot(worldsDir, baseName, reason = AppStrings.get(R.string.aawg_snapshot_reason)) != null
                }.getOrDefault(false)
                if (backupCreated) onLogLine(AppStrings.get(R.string.aawg_log_backed_up))
            }

            val tmpWld = File(worldsDir, "$baseName.wld.awg.tmp")
            generatedWld.copyTo(tmpWld, overwrite = true)
            if (targetWld.exists()) targetWld.delete()
            if (!tmpWld.renameTo(targetWld)) {
                tmpWld.copyTo(targetWld, overwrite = true)
                tmpWld.delete()
            }
            if (targetTwld.exists()) targetTwld.delete()
            if (targetBak.exists()) targetBak.delete()

            val previewsDir = File(context.filesDir, "awg-previews").apply { mkdirs() }
            File(previewsDir, "${server.id}-terra-awg.ini").writeText(iniText, Charsets.UTF_8)
            val savedPreview = if (generatedPng != null && generatedPng.isFile) {
                val dest = File(previewsDir, "${server.id}.png")
                generatedPng.copyTo(dest, overwrite = true)
                dest
            } else {
                File(previewsDir, "${server.id}.png").delete()
                null
            }

            // Terra AWG makes vanilla worlds; remember this one so tModLoader servers can say so.
            AndroidAwgWorldMarker.record(context, server.id, targetWld)

            val elapsed = System.currentTimeMillis() - startMs
            onLogLine(AppStrings.get(R.string.aawg_log_imported, targetWld.name, formatMb(targetWld.length()), String.format(Locale.US, "%.1f", elapsed / 1000.0)))
            AndroidAwgResult.Success(
                worldFile = targetWld,
                previewPngFile = savedPreview,
                elapsedMs = elapsed,
                worldSizeBytes = targetWld.length(),
                backupCreated = backupCreated,
            )
        } catch (t: Throwable) {
            AndroidAwgResult.Failed(t.message ?: AppStrings.get(R.string.aawg_failed))
        } finally {
            runCatching { stageDir.deleteRecursively() }
        }
    }

    companion object {
        fun formatMb(bytes: Long): String =
            if (bytes < 1024L * 1024L) "${(bytes / 1024L).coerceAtLeast(1L)} KB"
            else String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
