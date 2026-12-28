package com.tml.pockethoster.awg

import android.content.Context
import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R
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

data class AndroidAwgStagedWorld(
    val stageDir: File,
    val worldFile: File,
    val previewPngFile: File?,
    val iniText: String,
    val elapsedMs: Long,
)

sealed class AndroidAwgStageResult {
    data class Ready(val staged: AndroidAwgStagedWorld) : AndroidAwgStageResult()
    data class Failed(val reason: String, val exitCode: Int? = null) : AndroidAwgStageResult()
}

sealed class AndroidAwgResult {
    data class Success(
        val worldFile: File,
        val previewPngFile: File?,
        val elapsedMs: Long,
        val worldSizeBytes: Long,
        val backupCreated: Boolean,
        val injectedModCount: Int = 0,
    ) : AndroidAwgResult()

    data class Failed(val reason: String, val exitCode: Int? = null) : AndroidAwgResult()
}

/**
 * Executes NDK-compiled `libterra_awg_161.so` / `libterra_awg_220.so` natively from
 * `applicationInfo.nativeLibraryDir`, backs up any existing world via [WorldSnapshotStore],
 * and either atomically imports the generated `.wld` + spoiler-guarded PNG map preview or hands
 * the staged `.wld` to [AndroidAwgModInjector] for tModLoader Mod WorldGen injection under PRoot.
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

    fun basePreviewFileFor(serverId: String): File? =
        File(File(context.filesDir, "awg-previews"), "$serverId-base.png")
            .takeIf { it.isFile && it.length() > 0L }

    fun cancelActive() {
        val proc = activeProcess.getAndSet(null)
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroyForcibly() }
        }
    }

    /**
     * Stage 1: generates a Terra AWG `.wld` + optional preview PNG inside a temporary staging
     * directory under `cacheDir`. Caller owns deleting `staged.stageDir` when finished.
     */
    fun generateStagedWorld(
        track: AndroidAwgTrack,
        config: AndroidAwgConfig,
        onStatus: (String) -> Unit = {},
        onLogLine: (String) -> Unit = {},
    ): AndroidAwgStageResult {
        val bin = binaryFile(track)
        if (!bin.isFile) {
            return AndroidAwgStageResult.Failed(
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
                stageDir.deleteRecursively()
                return AndroidAwgStageResult.Failed(AppStrings.get(R.string.aawg_timed_out))
            }
            reader.join(3_000)
            activeProcess.compareAndSet(proc, null)

            val exitCode = proc.exitValue()
            if (exitCode != 0) {
                stageDir.deleteRecursively()
                return AndroidAwgStageResult.Failed(AppStrings.get(R.string.aawg_exited_with_code, exitCode), exitCode)
            }

            val generatedWld = stageDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("wld", ignoreCase = true) }
                .maxByOrNull { it.lastModified() }
                ?: run {
                    stageDir.deleteRecursively()
                    return AndroidAwgStageResult.Failed(AppStrings.get(R.string.aawg_no_wld))
                }

            val generatedPng = stageDir.walkTopDown()
                .filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
                .maxByOrNull { it.lastModified() }

            val elapsed = System.currentTimeMillis() - startMs
            onLogLine(
                "[AWG] " + AppStrings.get(
                    R.string.dawgl_base_world_built,
                    generatedWld.name,
                    formatMb(generatedWld.length()),
                    String.format(Locale.US, "%.1fs", elapsed / 1000.0),
                ),
            )

            AndroidAwgStageResult.Ready(
                AndroidAwgStagedWorld(
                    stageDir = stageDir,
                    worldFile = generatedWld,
                    previewPngFile = generatedPng,
                    iniText = iniText,
                    elapsedMs = elapsed,
                ),
            )
        } catch (t: Throwable) {
            runCatching { stageDir.deleteRecursively() }
            AndroidAwgStageResult.Failed(t.message ?: AppStrings.get(R.string.aawg_failed))
        }
    }

    /**
     * Persists the preview PNG(s) & last INI for [serverId] so the UI can inspect and download
     * them anytime. When [moddedPreviewFile] is provided (rendered by PocketHosterAwgBridge after
     * modded WorldGen), it becomes the primary `$serverId.png` while the Stage 1 Terra AWG base
     * map is preserved at `$serverId-base.png` for before/after comparison.
     */
    fun savePreviewMetadata(
        serverId: String,
        staged: AndroidAwgStagedWorld,
        moddedPreviewFile: File? = null,
    ): File? {
        val previewsDir = File(context.filesDir, "awg-previews").apply { mkdirs() }
        File(previewsDir, "$serverId-terra-awg.ini").writeText(staged.iniText, Charsets.UTF_8)
        val primaryDest = File(previewsDir, "$serverId.png")
        val baseDest = File(previewsDir, "$serverId-base.png")

        if (moddedPreviewFile != null && moddedPreviewFile.isFile && moddedPreviewFile.length() > 0L) {
            moddedPreviewFile.copyTo(primaryDest, overwrite = true)
            val basePng = staged.previewPngFile
            if (basePng != null && basePng.isFile && basePng.length() > 0L) {
                basePng.copyTo(baseDest, overwrite = true)
            } else {
                baseDest.delete()
            }
            return primaryDest
        }

        baseDest.delete()
        val png = staged.previewPngFile
        return if (png != null && png.isFile && png.length() > 0L) {
            png.copyTo(primaryDest, overwrite = true)
            primaryDest
        } else {
            primaryDest.delete()
            null
        }
    }

    /** Creates an automatic backup snapshot ZIP if [server] already has a `.wld` file. */
    fun backupExistingWorldIfPresent(server: ServerConfig, onLogLine: (String) -> Unit = {}): Boolean {
        val worldsDir = ServerRuntimePaths.worldsDir(context.filesDir, server.id)
        val baseName = TerrariaServerConfigGenerator.worldFileName(server)
        val targetWld = File(worldsDir, "$baseName.wld")
        if (!targetWld.isFile || targetWld.length() <= 0L) return false
        val store = WorldSnapshotStore(ServerRuntimePaths.worldSnapshotsDir(context.filesDir, server.id))
        val created = runCatching {
            store.takeSnapshot(worldsDir, baseName, reason = AppStrings.get(R.string.aawg_snapshot_reason)) != null
        }.getOrDefault(false)
        if (created) onLogLine(AppStrings.get(R.string.aawg_log_backed_up))
        return created
    }

    /** Direct pure-AWG path: generates with Terra AWG and imports `.wld` directly into `SaveData/Worlds/`. */
    fun generateAndImport(
        server: ServerConfig,
        track: AndroidAwgTrack,
        config: AndroidAwgConfig,
        autoBackupExisting: Boolean = true,
        onStatus: (String) -> Unit = {},
        onLogLine: (String) -> Unit = {},
    ): AndroidAwgResult {
        val captured = StringBuilder()
        val emitLog: (String) -> Unit = { line ->
            synchronized(captured) { captured.append(line).append('\n') }
            onLogLine(line)
        }
        val stagedRes = generateStagedWorld(
            track = track,
            config = config,
            onStatus = onStatus,
            onLogLine = emitLog,
        )
        val staged = when (stagedRes) {
            is AndroidAwgStageResult.Ready -> stagedRes.staged
            is AndroidAwgStageResult.Failed -> return AndroidAwgResult.Failed(stagedRes.reason, stagedRes.exitCode)
        }

        return try {
            onStatus(AppStrings.get(R.string.awg_importing_world, staged.worldFile.name, server.name))
            val worldsDir = ServerRuntimePaths.worldsDir(context.filesDir, server.id).apply { mkdirs() }
            val baseName = TerrariaServerConfigGenerator.worldFileName(server)
            val targetWld = File(worldsDir, "$baseName.wld")
            val targetTwld = File(worldsDir, "$baseName.twld")
            val targetBak = File(worldsDir, "$baseName.wld.bak")

            val backupCreated = if (autoBackupExisting) backupExistingWorldIfPresent(server, emitLog) else false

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
            // Pure Terra AWG output is vanilla; remember this one so tModLoader servers can say so.
            AndroidAwgWorldMarker.record(context, server.id, targetWld)

            emitLog(
                AppStrings.get(
                    R.string.aawg_log_imported,
                    targetWld.name,
                    formatMb(targetWld.length()),
                    String.format(Locale.US, "%.1f", staged.elapsedMs / 1000.0),
                ),
            )
            AndroidAwgResult.Success(
                worldFile = targetWld,
                previewPngFile = savedPreview,
                elapsedMs = staged.elapsedMs,
                worldSizeBytes = targetWld.length(),
                backupCreated = backupCreated,
                injectedModCount = 0,
            )
        } catch (t: Throwable) {
            emitLog("[AWG] ERROR: ${t.message ?: AppStrings.get(R.string.aawg_failed)}")
            AndroidAwgResult.Failed(t.message ?: AppStrings.get(R.string.aawg_failed))
        } finally {
            runCatching {
                val logsDir = ServerRuntimePaths.logsDir(context.filesDir, server.id).apply { mkdirs() }
                File(logsDir, "awg-latest.log").writeText(captured.toString(), Charsets.UTF_8)
            }
            runCatching { staged.stageDir.deleteRecursively() }
        }
    }

    companion object {
        fun formatMb(bytes: Long): String =
            if (bytes < 1024L * 1024L) "${(bytes / 1024L).coerceAtLeast(1L)} KB"
            else String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
