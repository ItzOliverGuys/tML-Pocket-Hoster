package com.tml.pockethoster.awg

import android.content.Context
import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R
import com.tml.pockethoster.data.ModRepository
import com.tml.pockethoster.data.NotEnoughSpaceException
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.data.TmlServerCopier
import com.tml.pockethoster.domain.LinuxEnvironment
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigGenerator
import com.tml.pockethoster.domain.TmodReader
import com.tml.pockethoster.install.InstallLayout
import com.tml.pockethoster.install.ManifestStore
import com.tml.pockethoster.install.component
import com.tml.pockethoster.linux.Bind
import com.tml.pockethoster.linux.GuestArch
import com.tml.pockethoster.linux.HideAndroidShim
import com.tml.pockethoster.linux.MemoryAllocation
import com.tml.pockethoster.linux.ProotAvailability
import com.tml.pockethoster.linux.ProotRunner
import com.tml.pockethoster.linux.TmlLinuxLaunch
import com.tml.pockethoster.runtime.TmlPackageManager
import com.tml.pockethoster.service.LinuxTools
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray

data class AndroidAwgModCatalogItem(
    val modName: String,
    val displayName: String,
    val version: String,
    val sourceFile: File,
    val dependencies: List<String>,
    val inServerDir: Boolean,
)

data class AndroidAwgModDependencyCheck(
    val missingInstalled: List<String>,
    val missingUnavailable: List<String>,
) {
    val hasIssues: Boolean get() = missingInstalled.isNotEmpty() || missingUnavailable.isNotEmpty()
}

/**
 * Coordinates the Android two-stage "Customize World First -> Pick Mods to Inject" workflow,
 * matching PC's `DesktopAwgModInjector` via Android PRoot + `.NET 8` + `hide_android.so`:
 *
 * 1. Discovers `.tmod` files across the target server + shared `mods-library/`
 * 2. Syncs selected mods into `SaveData/Mods/` and `enabled.json`
 * 3. Extracts the CI-bundled `assets/awg/PocketHosterAwgBridge.tmod`, binds the Terra AWG stage
 *    folder at [AWG_STAGE_GUEST_DIR] (outside `/data` so `hide_android.so` never hides it),
 *    launches headless `tModLoader.dll -server` inside PRoot with `POCKET_HOSTER_AWG_WLD`, lets
 *    selected mods run their `GenPass` hooks + `PostWorldGen()`, sends `exit` to save `.wld` +
 *    `.twld`, and strips the temporary bridge mod in `finally`.
 */
class AndroidAwgModInjector(
    private val context: Context,
    private val awgRunner: AndroidAwgRunner,
) {
    private val appContext = context.applicationContext
    private val activeInjectProcess = AtomicReference<Process?>(null)
    private val cancelledFlag = AtomicBoolean(false)

    fun isBridgeBundled(): Boolean = runCatching {
        appContext.assets.open(BRIDGE_ASSET_PATH).use { true }
    }.getOrDefault(false)

    fun isTmlReady(server: ServerConfig): Boolean {
        val tml = TmlPackageManager(appContext).resolveTmlVersion(server.version) ?: return false
        if (!tml.entryDll.isFile) return false
        val distro = (server.linuxEnvironment ?: LinuxEnvironment.DEFAULT).component
        val env = LinuxTools.environment(appContext, distro)
        if (ProotRunner.availability(env, LinuxTools.abis(), appAbi = LinuxTools.appAbi(appContext)) !is ProotAvailability.Available) {
            return false
        }
        val targetArch = LinuxTools.targetArch(appContext) ?: GuestArch.ARM64
        val layout = InstallLayout(appContext.filesDir)
        val installed = ManifestStore(layout).loadAll().filter { File(appContext.filesDir, it.relativePath).isDirectory }
        return LinuxTools.dotnet8(installed, targetArch) != null
    }

    fun cancelActiveInjection() {
        cancelledFlag.set(true)
        awgRunner.cancelActive()
        val proc = activeInjectProcess.getAndSet(null)
        if (proc != null && proc.isAlive) {
            runCatching {
                proc.destroy()
                if (!proc.waitFor(2, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                }
            }
        }
    }

    /** Lists all available `.tmod` files across [server]'s Mods folder and the shared library. */
    fun loadModCatalog(server: ServerConfig): List<AndroidAwgModCatalogItem> {
        ServerRuntimePaths.migrateExistingServerModsToLibraryOnce(appContext.filesDir)
        val srvModsDir = ServerRuntimePaths.modsDir(appContext.filesDir, server.id)
        val libDir = ServerRuntimePaths.sharedModsLibraryDir(appContext.filesDir)
        val byKey = LinkedHashMap<String, AndroidAwgModCatalogItem>()

        fun scan(dir: File, inServer: Boolean) {
            if (!dir.isDirectory) return
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".tmod", ignoreCase = true) }
                ?.sortedBy { it.name.lowercase(Locale.ROOT) }
                ?.forEach { file ->
                    val meta = runCatching { TmodReader.readCached(file) }.getOrNull()
                    val name = meta?.name?.ifBlank { file.nameWithoutExtension } ?: file.nameWithoutExtension
                    if (name.equals(BRIDGE_MOD_NAME, ignoreCase = true) || name.equals(HARDMODE_MOD_NAME, ignoreCase = true)) return@forEach
                    val key = name.lowercase(Locale.ROOT)
                    if (key !in byKey) {
                        byKey[key] = AndroidAwgModCatalogItem(
                            modName = name,
                            displayName = meta?.cleanTitle?.ifBlank { name } ?: name,
                            version = meta?.version.orEmpty(),
                            sourceFile = file,
                            dependencies = meta?.dependencies.orEmpty(),
                            inServerDir = inServer,
                        )
                    }
                }
        }

        scan(srvModsDir, inServer = true)
        scan(libDir, inServer = false)
        return byKey.values.sortedBy { it.displayName.lowercase(Locale.ROOT) }
    }

    /** Reads the currently enabled mod internal names for [server] (excluding the temporary bridge). */
    fun loadEnabledModIds(server: ServerConfig): Set<String> = runCatching {
        val repo = ModRepository(
            modsDir = ServerRuntimePaths.modsDir(appContext.filesDir, server.id),
            libraryDir = ServerRuntimePaths.sharedModsLibraryDir(appContext.filesDir),
        )
        repo.readEnabledIds()
            .filterNot { it.equals(BRIDGE_MOD_NAME, ignoreCase = true) || it.equals(HARDMODE_MOD_NAME, ignoreCase = true) }
            .toSet()
    }.getOrDefault(emptySet())

    /**
     * Copies any selected `.tmod` files from `mods-library/` into `SaveData/Mods/` and writes
     * `enabled.json` containing strictly [selectedModIds] (never including the bridge mod).
     */
    fun applySelectedModsToServer(
        server: ServerConfig,
        selectedModIds: Collection<String>,
        catalog: List<AndroidAwgModCatalogItem>,
    ) {
        val srvModsDir = ServerRuntimePaths.modsDir(appContext.filesDir, server.id).apply { mkdirs() }
        val byKey = catalog.associateBy { it.modName.lowercase(Locale.ROOT) }
        val cleanIds = selectedModIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(BRIDGE_MOD_NAME, ignoreCase = true) && !it.equals(HARDMODE_MOD_NAME, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }

        for (id in cleanIds) {
            val item = byKey[id.lowercase(Locale.ROOT)] ?: continue
            val dest = File(srvModsDir, item.sourceFile.name)
            if (!dest.isFile || dest.length() != item.sourceFile.length()) {
                item.sourceFile.copyTo(dest, overwrite = true)
            }
        }
        writeEnabledJson(File(srvModsDir, "enabled.json"), cleanIds)
    }

    /**
     * Full two-stage Android hybrid pipeline:
     * Stage 1 -> Native NDK Terra AWG v1.6.1 generates custom base `.wld` + map preview PNG
     * Stage 2 -> Headless `tModLoader.dll -server` under PRoot loads `PocketHosterAwgBridge.tmod`
     *            + selected mods, injects all modded `GenPass` steps & `PostWorldGen()`, and writes
     *            `.wld` + `.twld`.
     */
    fun generateAndInjectModWorld(
        server: ServerConfig,
        config: AndroidAwgConfig,
        selectedModIds: Set<String>,
        catalog: List<AndroidAwgModCatalogItem>,
        skipPassesCsv: String = "",
        autoBackupExisting: Boolean = true,
        onStatus: (String) -> Unit = {},
        onProgress: (Float?, String?) -> Unit = { _, _ -> },
        onLogLine: (String) -> Unit = {},
    ): AndroidAwgResult {
        cancelledFlag.set(false)
        val captured = StringBuilder()
        val emitLog: (String) -> Unit = { line ->
            synchronized(captured) { captured.append(line).append('\n') }
            onLogLine(line)
        }
        fun persistAwgLog() {
            runCatching {
                val logsDir = ServerRuntimePaths.logsDir(appContext.filesDir, server.id).apply { mkdirs() }
                File(logsDir, "awg-latest.log").writeText(captured.toString(), Charsets.UTF_8)
            }
        }

        if (!isBridgeBundled()) {
            return AndroidAwgResult.Failed(AppStrings.get(R.string.awg_bridge_not_bundled_build))
        }

        val distro = (server.linuxEnvironment ?: LinuxEnvironment.DEFAULT).component
        val baseEnv = LinuxTools.environment(appContext, distro)
        (ProotRunner.availability(baseEnv, LinuxTools.abis(), appAbi = LinuxTools.appAbi(appContext)) as? ProotAvailability.Unavailable)?.let {
            return AndroidAwgResult.Failed(AppStrings.get(R.string.host_proot_unavailable, distro.displayName, it.reason))
        }

        val targetArch = LinuxTools.targetArch(appContext) ?: GuestArch.ARM64
        val is32Bit = !targetArch.is64Bit
        val layout = InstallLayout(appContext.filesDir)
        val installed = ManifestStore(layout).loadAll().filter { File(appContext.filesDir, it.relativePath).isDirectory }
        val dotnet = LinuxTools.dotnet8(installed, targetArch)
            ?: return AndroidAwgResult.Failed(AppStrings.get(R.string.host_dotnet_not_installed, targetArch.dotnetRid))
        val dotnetDir = File(appContext.filesDir, dotnet.relativePath)

        val tml = TmlPackageManager(appContext).resolveTmlVersion(server.version)
            ?: return AndroidAwgResult.Failed(AppStrings.get(R.string.host_no_tml_package))

        val startMs = System.currentTimeMillis()

        // Ensure this server has its own copy of tModLoader.dll before running Stage 2.
        val copier = TmlServerCopier(appContext.filesDir)
        if (!copier.isCopyPresent(server.id)) {
            emitLog("[AWG Bridge] " + AppStrings.get(R.string.hostlog_copying_tml_start, tml.versionTag))
            onStatus(AppStrings.get(R.string.host_copying_tml))
            var lastTenth = -1
            try {
                val marker = copier.copy(server.id, tml.versionTag, tml.installDir, isCancelled = { cancelledFlag.get() }) { p ->
                    val tenth = p.percent / 10
                    if (tenth != lastTenth) {
                        lastTenth = tenth
                        onStatus(AppStrings.get(R.string.host_copying_tml_percent, p.percent))
                    }
                }
                emitLog("[AWG Bridge] " + AppStrings.get(R.string.hostlog_copied_files, marker.files, marker.bytes / MIB))
            } catch (e: NotEnoughSpaceException) {
                return AndroidAwgResult.Failed(e.message ?: AppStrings.get(R.string.host_not_enough_space))
            } catch (t: Throwable) {
                return AndroidAwgResult.Failed(t.message ?: AppStrings.get(R.string.awg_injection_failed))
            }
            if (cancelledFlag.get()) {
                return AndroidAwgResult.Failed(AppStrings.get(R.string.awg_injection_failed))
            }
        }

        // Stage 1: tModLoader runs on Terraria 1.4.4.9 -> always use Terra AWG v1.6.1.
        val stagedRes = awgRunner.generateStagedWorld(
            track = AndroidAwgTrack.V1_6_1,
            config = config,
            onStatus = onStatus,
            onLogLine = emitLog,
        )
        val staged = when (stagedRes) {
            is AndroidAwgStageResult.Ready -> stagedRes.staged
            is AndroidAwgStageResult.Failed -> {
                emitLog("[AWG] " + AppStrings.get(R.string.aawg_log_stage1_failed, stagedRes.reason))
                persistAwgLog()
                return AndroidAwgResult.Failed(stagedRes.reason, stagedRes.exitCode)
            }
        }

        ServerRuntimePaths.ensureSubdirectories(appContext.filesDir, server.id)
        val serverDir = ServerRuntimePaths.serverDir(appContext.filesDir, server.id)
        val srvModsDir = ServerRuntimePaths.modsDir(appContext.filesDir, server.id).apply { mkdirs() }
        val enabledFile = File(srvModsDir, "enabled.json")
        val bridgeFile = File(srvModsDir, "$BRIDGE_MOD_NAME.tmod")
        val cleanSelected = selectedModIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(BRIDGE_MOD_NAME, ignoreCase = true) && !it.equals(HARDMODE_MOD_NAME, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }

        return try {
            val backupCreated = if (autoBackupExisting) awgRunner.backupExistingWorldIfPresent(server, emitLog) else false

            // Remove old world so -autocreate triggers ModifyWorldGenTasks cleanly.
            val worldsDir = ServerRuntimePaths.worldsDir(appContext.filesDir, server.id).apply { mkdirs() }
            val baseName = TerrariaServerConfigGenerator.worldFileName(server)
            val targetWld = File(worldsDir, "$baseName.wld")
            val targetTwld = File(worldsDir, "$baseName.twld")
            val targetBak = File(worldsDir, "$baseName.wld.bak")
            if (targetWld.exists()) targetWld.delete()
            if (targetTwld.exists()) targetTwld.delete()
            if (targetBak.exists()) targetBak.delete()

            // Stage selected mods + temporary bridge mod
            applySelectedModsToServer(server, cleanSelected, catalog)
            extractBundledBridge(bridgeFile)
            writeEnabledJson(enabledFile, cleanSelected + BRIDGE_MOD_NAME)
            emitLog("[AWG Bridge] " + AppStrings.get(R.string.dawgl_bridge_enabled, cleanSelected.size, BRIDGE_MOD_NAME))

            // Write isolated headless injection serverconfig.txt using guest paths.
            val injectPort = pickFreePort()
            val tempConfig = File(staged.stageDir, INJECT_CONFIG_NAME)
            tempConfig.writeText(
                buildInjectionServerConfig(
                    baseName = baseName,
                    config = config,
                    port = injectPort,
                ),
                Charsets.UTF_8,
            )

            val shim = HideAndroidShim.ensure(File(appContext.filesDir, SHIM_DIR), targetArch) {
                runCatching { appContext.assets.open(HideAndroidShim.assetPath(targetArch)) }.getOrNull()
            }
            val netCompat = runCatching {
                HideAndroidShim.ensureNetCompat(shim.parentFile!!) {
                    runCatching { appContext.assets.open(HideAndroidShim.NET_COMPAT_ASSET_PATH) }.getOrNull()
                }
            }.getOrNull()
            runCatching {
                HideAndroidShim.ensureNet10Runtime(shim.parentFile!!) {
                    runCatching { appContext.assets.open(HideAndroidShim.NET10_RUNTIME_ASSET_PATH) }.getOrNull()
                }
            }

            val totalRam = LinuxTools.totalRam(appContext)
            val freeRam = LinuxTools.freeRam(appContext)
            val memoryMb = MemoryAllocation.effectiveMb(server.memoryLimitMb, freeRam, is32Bit = is32Bit)

            // Bind staged.stageDir to /srv/awg-stage (outside /data so hide_android.so never hides the .wld or config).
            val guestWldPath = "$AWG_STAGE_GUEST_DIR/${staged.worldFile.name}"
            val guestConfigPath = "$AWG_STAGE_GUEST_DIR/$INJECT_CONFIG_NAME"
            val extraGuestEnv = linkedMapOf(ENV_AWG_WLD to guestWldPath)
            if (config.generateMapPreview) {
                extraGuestEnv[ENV_MAP_OUT] = "$AWG_STAGE_GUEST_DIR/$MODDED_PREVIEW_NAME"
            }
            val cleanSkips = skipPassesCsv.trim()
            if (cleanSkips.isNotEmpty()) {
                extraGuestEnv[ENV_SKIP_PASSES] = cleanSkips
            }
            if (config.hell.isCustom) {
                extraGuestEnv[ENV_HELL_CONFIG] = config.hell.toBridgeEnv()
            }
            if (config.hardmode && config.hardmodeConfig.isCustom) {
                extraGuestEnv[ENV_HARDMODE_CONFIG] = config.hardmodeConfig.toBridgeEnv(instant = true)
            }

            val invocation = TmlLinuxLaunch.build(
                base = baseEnv,
                serverDir = serverDir,
                dotnetDir = dotnetDir,
                shimDir = shim.parentFile!!,
                totalRamBytes = totalRam,
                memoryLimitMb = memoryMb,
                is32Bit = is32Bit,
                configGuestPath = guestConfigPath,
                extraBinds = listOf(Bind(staged.stageDir.absolutePath, AWG_STAGE_GUEST_DIR)),
                extraGuestEnv = extraGuestEnv,
                netCompatGuestPath = netCompat?.let { TmlLinuxLaunch.NET_COMPAT_GUEST_PATH },
            )

            onStatus(AppStrings.get(R.string.awg_injecting_mods, cleanSelected.size))
            emitLog("[AWG Bridge] " + AppStrings.get(R.string.dawgl_bridge_launching, injectPort))

            baseEnv.tmpDir.mkdirs()
            val pb = ProcessBuilder(invocation.argv)
                .directory(baseEnv.tmpDir)
                .redirectErrorStream(true)
            pb.environment().clear()
            pb.environment().putAll(invocation.processEnv)

            val proc = pb.start()
            activeInjectProcess.set(proc)

            val exitSent = AtomicBoolean(false)
            val listeningFallbackScheduled = AtomicBoolean(false)
            fun sendCleanExit() {
                if (!exitSent.compareAndSet(false, true)) return
                onStatus(AppStrings.get(R.string.awg_worldgen_complete_saving))
                emitLog("[AWG Bridge] " + AppStrings.get(R.string.dawgl_bridge_saving))
                runCatching {
                    proc.outputStream.write("exit\n".toByteArray(Charsets.UTF_8))
                    proc.outputStream.flush()
                }
                // Safety watchdog: if tModLoader ignores stdin (e.g. Console input not connected),
                // shut the temporary server down cleanly once the world file is written and settled.
                Thread({
                    runCatching {
                        val deadline = System.currentTimeMillis() + 25_000L
                        while (proc.isAlive && System.currentTimeMillis() < deadline) {
                            Thread.sleep(500L)
                        }
                        if (proc.isAlive) {
                            val savingTmp = worldsDir.listFiles()?.any { it.name.endsWith(".tmp", ignoreCase = true) } == true
                            if (!savingTmp) {
                                emitLog("[AWG Bridge] " + AppStrings.get(R.string.aawg_log_injector_terminating))
                                proc.destroy()
                                if (!proc.waitFor(4, TimeUnit.SECONDS)) proc.destroyForcibly()
                            }
                        }
                    }
                }, "android-awg-exit-watchdog").apply {
                    isDaemon = true
                    start()
                }
            }

            val bridgeLoadFailure = AtomicReference<String?>(null)
            val fatalModLoopFailure = AtomicReference<String?>(null)
            var unknownModErrors = 0
            var capturingFatalDetail = false
            var lastProgressStage: String? = null
            var lastProgressBucket = -1
            val readerThread = Thread({
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            val trimmed = line.orEmpty().trimEnd()
                            if (trimmed.isNotEmpty()) {
                                val parsed = parseWorldGenProgress(trimmed)
                                if (parsed != null) {
                                    val (overallFrac, stageName, passPct) = parsed
                                    onProgress(overallFrac, "$stageName (${passPct.toInt()}%)")
                                    val bucket = when {
                                        passPct <= 0.05f -> 0
                                        passPct >= 99.9f -> 4
                                        else -> (passPct / 25f).toInt().coerceIn(0, 3)
                                    }
                                    if (stageName != lastProgressStage || bucket != lastProgressBucket) {
                                        lastProgressStage = stageName
                                        lastProgressBucket = bucket
                                        emitLog(trimmed)
                                    }
                                } else {
                                    emitLog(trimmed)
                                    if (bridgeLoadFailure.get() == null && (
                                            trimmed.contains("An error occurred while loading $BRIDGE_MOD_NAME", ignoreCase = true) ||
                                                trimmed.contains("Disabling Mod: $BRIDGE_MOD_NAME", ignoreCase = true)
                                            )
                                    ) {
                                        bridgeLoadFailure.set(trimmed)
                                        runCatching { proc.destroy() }
                                    } else if (trimmed.contains("The mod responsible is unknown and tModLoader must be restarted", ignoreCase = true)) {
                                        unknownModErrors++
                                        capturingFatalDetail = true
                                        if (unknownModErrors >= 2 && fatalModLoopFailure.get() == null) {
                                            fatalModLoopFailure.set(trimmed)
                                            runCatching { proc.destroy() }
                                        }
                                    } else if (capturingFatalDetail && (
                                            trimmed.contains("Exception:", ignoreCase = false) ||
                                                trimmed.contains("Error:", ignoreCase = false)
                                            )
                                    ) {
                                        capturingFatalDetail = false
                                        if (fatalModLoopFailure.get() == null) {
                                            fatalModLoopFailure.set(trimmed)
                                            emitLog("[AWG Bridge] Aborting after unrecoverable mod load error to prevent infinite reload loop.")
                                            runCatching { proc.destroy() }
                                        }
                                    }
                                }
                                if (!exitSent.get() && isServerReadyLine(trimmed)) {
                                    val lower = trimmed.lowercase(Locale.ROOT)
                                    if ("server started" in lower || "type 'help' for a list of commands" in lower) {
                                        sendCleanExit()
                                    } else if (listeningFallbackScheduled.compareAndSet(false, true)) {
                                        // Give tModLoader a brief moment to enter its command loop, then immediately send exit.
                                        Thread({
                                            runCatching { Thread.sleep(800L) }
                                            if (proc.isAlive) sendCleanExit()
                                        }, "android-awg-exit-fallback").apply {
                                            isDaemon = true
                                            start()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }, "android-awg-inject-stdout").apply {
                isDaemon = true
                start()
            }

            // Allow up to 12 minutes on mobile ARM64 under PRoot for heavy modpacks (e.g. Calamity).
            val finished = proc.waitFor(720, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroy()
                if (!proc.waitFor(3, TimeUnit.SECONDS)) proc.destroyForcibly()
                activeInjectProcess.compareAndSet(proc, null)
                return AndroidAwgResult.Failed(AppStrings.get(R.string.awg_injection_timed_out))
            }
            readerThread.join(4_000)
            activeInjectProcess.compareAndSet(proc, null)

            bridgeLoadFailure.get()?.let { errLine ->
                return AndroidAwgResult.Failed("PocketHosterAwgBridge failed to load: $errLine")
            }
            fatalModLoopFailure.get()?.let { errLine ->
                return AndroidAwgResult.Failed("Mod load failed (unrecoverable): $errLine")
            }

            if (!targetWld.isFile || targetWld.length() == 0L) {
                val tmlLogsDir = File(serverDir, "tModLoader-Logs")
                val latestServerLog = tmlLogsDir.listFiles()
                    ?.filter { it.isFile && it.name.startsWith("server", ignoreCase = true) && it.name.endsWith(".log", ignoreCase = true) }
                    ?.maxByOrNull { it.lastModified() }
                val excerpt = if (latestServerLog != null) {
                    runCatching { TmlLinuxLaunch.exceptionExcerpt(latestServerLog.readLines().takeLast(200), maxLines = 12) }
                        .getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                if (excerpt.isNotEmpty()) {
                    emitLog("--- ${latestServerLog?.name ?: "server.log"} exception ---")
                    excerpt.forEach(emitLog)
                }
                val baseReason = AppStrings.get(R.string.awg_injector_exited_without_world, proc.exitValue(), targetWld.name)
                val fullReason = if (excerpt.isNotEmpty()) "$baseReason\n${excerpt.first()}" else baseReason
                return AndroidAwgResult.Failed(fullReason, proc.exitValue())
            }

            val moddedPreview = File(staged.stageDir, MODDED_PREVIEW_NAME)
                .takeIf { it.isFile && it.length() > 0L }
            if (moddedPreview != null) {
                emitLog("[AWG Bridge] " + AppStrings.get(R.string.aawg_log_modded_preview_rendered, AndroidAwgRunner.formatMb(moddedPreview.length())))
            }
            val savedPreview = awgRunner.savePreviewMetadata(server.id, staged, moddedPreviewFile = moddedPreview)
            // Mod world generation ran on top of the Terra AWG base, so this world is no longer vanilla-only.
            if (cleanSelected.isEmpty()) {
                AndroidAwgWorldMarker.record(appContext, server.id, targetWld)
            } else {
                AndroidAwgWorldMarker.clear(appContext, server.id)
            }

            val totalElapsed = System.currentTimeMillis() - startMs
            val twldNote = if (targetTwld.isFile) " + ${targetTwld.name} (${AndroidAwgRunner.formatMb(targetTwld.length())})" else ""
            emitLog(
                AppStrings.get(
                    R.string.dawgl_bridge_done,
                    targetWld.name,
                    AndroidAwgRunner.formatMb(targetWld.length()),
                    twldNote,
                    String.format(Locale.US, "%.1f", totalElapsed / 1000.0),
                ),
            )

            AndroidAwgResult.Success(
                worldFile = targetWld,
                previewPngFile = savedPreview,
                elapsedMs = totalElapsed,
                worldSizeBytes = targetWld.length(),
                backupCreated = backupCreated,
                injectedModCount = cleanSelected.size,
            )
        } catch (t: Throwable) {
            emitLog("[AWG Bridge] ERROR: ${t.message ?: AppStrings.get(R.string.awg_injection_failed)}")
            AndroidAwgResult.Failed(t.message ?: AppStrings.get(R.string.awg_injection_failed))
        } finally {
            persistAwgLog()
            // CRITICAL: Always strip the temporary bridge mod, sync the optional server-only Hardmode companion
            // when custom Hardmode rules are enabled, and restore enabled.json cleanly.
            runCatching { if (bridgeFile.exists()) bridgeFile.delete() }
            val finalEnabled = runCatching {
                syncHardmodeCompanion(server, cleanSelected, config)
            }.getOrDefault(cleanSelected)
            runCatching { writeEnabledJson(enabledFile, finalEnabled) }
            runCatching { staged.stageDir.deleteRecursively() }
        }
    }

    fun isHardmodeCompanionBundled(): Boolean = runCatching {
        appContext.assets.open(HARDMODE_ASSET_PATH).use { true }
    }.getOrDefault(false)

    /**
     * Writes or removes `<WorldName>.hardmode.json` and stages/removes the server-only
     * `PocketHosterHardmode.tmod` companion (`side = Server`, zero client download required).
     * Returns the final list of mod IDs to persist in `enabled.json`.
     */
    fun syncHardmodeCompanion(
        server: ServerConfig,
        userModIds: Collection<String>,
        config: AndroidAwgConfig,
    ): List<String> {
        val cleanUser = userModIds
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.equals(BRIDGE_MOD_NAME, ignoreCase = true) &&
                    !it.equals(HARDMODE_MOD_NAME, ignoreCase = true)
            }
            .distinctBy { it.lowercase(Locale.ROOT) }

        val worldsDir = ServerRuntimePaths.worldsDir(appContext.filesDir, server.id).apply { mkdirs() }
        val baseName = TerrariaServerConfigGenerator.worldFileName(server)
        val sidecarFile = File(worldsDir, "$baseName.hardmode.json")
        val srvModsDir = ServerRuntimePaths.modsDir(appContext.filesDir, server.id).apply { mkdirs() }
        val companionFile = File(srvModsDir, "$HARDMODE_MOD_NAME.tmod")

        if (config.hardmodeConfig.isCustom) {
            sidecarFile.writeText(config.hardmodeConfig.toSidecarJson(), Charsets.UTF_8)
            if (isHardmodeCompanionBundled()) {
                extractBundledAsset(HARDMODE_ASSET_PATH, companionFile)
                val finalIds = cleanUser + HARDMODE_MOD_NAME
                writeEnabledJson(File(srvModsDir, "enabled.json"), finalIds)
                return finalIds
            }
        } else {
            if (sidecarFile.exists()) sidecarFile.delete()
            if (companionFile.exists()) companionFile.delete()
        }
        writeEnabledJson(File(srvModsDir, "enabled.json"), cleanUser)
        return cleanUser
    }

    private fun extractBundledAsset(assetPath: String, destFile: File) {
        destFile.parentFile?.mkdirs()
        appContext.assets.open(assetPath).use { input ->
            destFile.outputStream().use { out -> input.copyTo(out) }
        }
    }

    private fun extractBundledBridge(destFile: File) {
        destFile.parentFile?.mkdirs()
        appContext.assets.open(BRIDGE_ASSET_PATH).use { input ->
            destFile.outputStream().use { out -> input.copyTo(out) }
        }
    }

    private fun pickFreePort(): Int = runCatching {
        ServerSocket(0).use { it.localPort }
    }.getOrDefault(17779)

    companion object {
        const val BRIDGE_MOD_NAME = "PocketHosterAwgBridge"
        const val BRIDGE_ASSET_PATH = "awg/PocketHosterAwgBridge.tmod"
        const val HARDMODE_MOD_NAME = "PocketHosterHardmode"
        const val HARDMODE_ASSET_PATH = "awg/PocketHosterHardmode.tmod"
        const val AWG_STAGE_GUEST_DIR = "/srv/awg-stage"
        const val INJECT_CONFIG_NAME = "awg-inject-serverconfig.txt"
        const val MODDED_PREVIEW_NAME = "modded-preview.png"
        const val ENV_AWG_WLD = "POCKET_HOSTER_AWG_WLD"
        const val ENV_SKIP_PASSES = "POCKET_HOSTER_AWG_SKIP_PASSES"
        const val ENV_MAP_OUT = "POCKET_HOSTER_AWG_MAP_OUT"
        const val ENV_HELL_CONFIG = "POCKET_HOSTER_AWG_HELL_CONFIG"
        const val ENV_HARDMODE_CONFIG = "POCKET_HOSTER_AWG_HARDMODE_CONFIG"
        private const val SHIM_DIR = "linux/tools/hide_android"
        private const val MIB = 1024L * 1024L

        private val WORLDGEN_PROGRESS_REGEX = Regex(
            "^(\\d+(?:\\.\\d+)?)%\\s+-\\s+(.+?)\\s+-\\s+(\\d+(?:\\.\\d+)?)%$",
        )

        /**
         * Parses tModLoader stdout lines like `8.8% - Forming mineral deposits - 42.3%` into
         * `(overallFraction 0..1, stageName, passPercent 0..100)` so the UI can drive a clean
         * progress bar without flooding the log with thousands of 0.1% ticks.
         */
        fun parseWorldGenProgress(line: String): Triple<Float, String, Float>? {
            val m = WORLDGEN_PROGRESS_REGEX.matchEntire(line.trim()) ?: return null
            val overall = m.groupValues[1].toFloatOrNull() ?: return null
            val stage = m.groupValues[2].trim()
            val passPct = m.groupValues[3].toFloatOrNull() ?: return null
            return Triple((overall / 100f).coerceIn(0f, 1f), stage, passPct.coerceIn(0f, 100f))
        }

        fun isServerReadyLine(line: String): Boolean {
            val lower = line.lowercase(Locale.ROOT)
            return "listening on port" in lower ||
                "server started" in lower ||
                "type 'help' for a list of commands" in lower
        }

        fun buildInjectionServerConfig(
            baseName: String,
            config: AndroidAwgConfig,
            port: Int,
        ): String = buildString {
            val safeName = config.worldName.trim().ifBlank { AppStrings.get(R.string.aawg_default_world_name) }
                .replace("\r", "")
                .replace("\n", "")
            val guestWorlds = TmlLinuxLaunch.guestPath("${TmlLinuxLaunch.SAVE_DIR}/Worlds")
            val guestMods = TmlLinuxLaunch.guestPath("${TmlLinuxLaunch.SAVE_DIR}/Mods")
            appendLine("world=$guestWorlds/$baseName.wld")
            appendLine("worldpath=$guestWorlds")
            appendLine("modpath=$guestMods")
            appendLine("autocreate=${config.closestAutocreateSizeCode}")
            appendLine("worldname=$safeName")
            appendLine("difficulty=${config.difficulty.serverCode}")
            if (config.seed.isNotBlank()) {
                appendLine("seed=${config.seed.trim()}")
            }
            appendLine("maxplayers=1")
            appendLine("port=$port")
            appendLine("ip=127.0.0.1")
            appendLine("upnp=0")
            appendLine("noupnp=1")
            appendLine("secure=0")
        }

        fun writeEnabledJson(file: File, modIds: List<String>) {
            file.parentFile?.mkdirs()
            val arr = JSONArray()
            modIds.forEach { arr.put(it) }
            file.writeText(arr.toString(2) + "\n", Charsets.UTF_8)
        }

        /** Computes transitive missing dependencies for [selectedIds] against [catalog]. */
        fun checkModDependencies(
            selectedIds: Set<String>,
            catalog: List<AndroidAwgModCatalogItem>,
        ): AndroidAwgModDependencyCheck {
            val byKey = catalog.associateBy { it.modName.lowercase(Locale.ROOT) }
            val selectedLower = selectedIds.map { it.lowercase(Locale.ROOT) }.toMutableSet()
            val missingInstalled = LinkedHashSet<String>()
            val missingUnavailable = LinkedHashSet<String>()
            val queue = ArrayDeque<String>()
            selectedLower.forEach { queue.add(it) }
            val visited = HashSet<String>()

            while (queue.isNotEmpty()) {
                val key = queue.removeFirst()
                if (!visited.add(key)) continue
                val item = byKey[key] ?: continue
                for (rawDep in item.dependencies) {
                    val depName = rawDep.substringBefore('@').trim()
                    if (depName.isEmpty()) continue
                    val depKey = depName.lowercase(Locale.ROOT)
                    if (depKey !in selectedLower) {
                        val available = byKey[depKey]
                        if (available != null) {
                            missingInstalled.add(available.modName)
                            queue.add(depKey)
                        } else {
                            missingUnavailable.add(depName)
                        }
                    }
                }
            }
            return AndroidAwgModDependencyCheck(
                missingInstalled = missingInstalled.toList(),
                missingUnavailable = missingUnavailable.toList(),
            )
        }
    }
}
