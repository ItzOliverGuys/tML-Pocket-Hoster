package com.tml.pockethoster.desktop.awg

import com.tml.pockethoster.desktop.DesktopLaunchBuilder
import com.tml.pockethoster.desktop.DesktopOs
import com.tml.pockethoster.desktop.DesktopPaths
import com.tml.pockethoster.desktop.mods.DesktopModRepository
import com.tml.pockethoster.desktop.mods.TmodReader
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigText
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ServerSocket
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString

data class AwgModCatalogItem(
    val modName: String,
    val displayName: String,
    val version: String,
    val sourceFile: File,
    val dependencies: List<String>,
    val inServerDir: Boolean,
)

data class AwgModDependencyCheck(
    val missingInstalled: List<String>,
    val missingUnavailable: List<String>,
) {
    val hasIssues: Boolean get() = missingInstalled.isNotEmpty() || missingUnavailable.isNotEmpty()
}

/**
 * Coordinates the two-stage "Customize World First -> Pick Mods to Inject" workflow:
 * 1. Discovers `.tmod` files across the target server + shared `mods-library/`
 * 2. Syncs the user's selected mods into `SaveData/Mods/` and `enabled.json`
 * 3. Extracts the CI-bundled `PocketHosterAwgBridge.tmod`, launches headless `tModLoader.dll -server`
 *    pointing at the staged Terra AWG `.wld` via `POCKET_HOSTER_AWG_WLD`, lets all selected mods run
 *    their `GenPass` hooks + `PostWorldGen()`, sends `exit` to save `.wld` + `.twld`, and removes
 *    the temporary bridge mod in `finally` so joining players never need it.
 */
class DesktopAwgModInjector(
    private val paths: DesktopPaths,
    private val awgService: DesktopAwgService,
) {
    private val activeInjectProcess = AtomicReference<Process?>(null)

    fun isBridgeBundled(): Boolean =
        DesktopAwgModInjector::class.java.getResourceAsStream(BRIDGE_RESOURCE_PATH) != null

    fun isTmlInstalled(): Boolean = paths.tmlDll.isFile && paths.tmlDll.length() > 0L

    fun cancelActiveInjection() {
        awgService.cancelActiveGeneration()
        val proc = activeInjectProcess.getAndSet(null)
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroyForcibly() }
        }
    }

    /** Lists all available `.tmod` files across [server]'s Mods folder and the shared library. */
    fun loadModCatalog(server: ServerConfig): List<AwgModCatalogItem> {
        val srvModsDir = paths.modsDir(server.id)
        val libDir = paths.sharedModsLibraryDir
        val byKey = LinkedHashMap<String, AwgModCatalogItem>()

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
                        byKey[key] = AwgModCatalogItem(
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
        val repo = DesktopModRepository(paths.modsDir(server.id), paths.sharedModsLibraryDir)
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
        catalog: List<AwgModCatalogItem>,
    ) {
        val srvModsDir = paths.modsDir(server.id).apply { mkdirs() }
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
     * Full two-stage hybrid pipeline:
     * Stage 1 -> Terra AWG v1.6.1 generates custom base `.wld` + map preview PNG
     * Stage 2 -> Headless `tModLoader.dll -server` loads `PocketHosterAwgBridge.tmod` + selected mods,
     *            injects all modded `GenPass` steps & `PostWorldGen()`, and writes `.wld` + `.twld`.
     */
    fun generateAndInjectModWorld(
        server: ServerConfig,
        config: AwgGenerationConfig,
        selectedModIds: Set<String>,
        catalog: List<AwgModCatalogItem>,
        skipPassesCsv: String = "",
        autoBackupExisting: Boolean = true,
        onStatus: (String) -> Unit = {},
        onDownloadProgress: (Long, Long) -> Unit = { _, _ -> },
        onLogLine: (String) -> Unit = {},
    ): AwgRunResult {
        if (!isTmlInstalled()) {
            return AwgRunResult.Failed(resString(Res.string.awg_tml_not_installed))
        }
        val dotnetBin = resolveDotnetBinary(paths)
            ?: return AwgRunResult.Failed(resString(Res.string.awg_dotnet_not_found))
        if (!isBridgeBundled()) {
            return AwgRunResult.Failed(resString(Res.string.awg_bridge_not_bundled_build))
        }

        val startMs = System.currentTimeMillis()
        // tModLoader runs on Terraria 1.4.4.9 -> always use Terra AWG v1.6.1 for base .wld compatibility.
        val stagedRes = awgService.generateStagedWorld(
            track = AwgReleaseTrack.V1_6_1,
            config = config,
            onStatus = onStatus,
            onDownloadProgress = onDownloadProgress,
            onLogLine = onLogLine,
        )
        val staged = when (stagedRes) {
            is AwgStageResult.Ready -> stagedRes.staged
            is AwgStageResult.Failed -> return AwgRunResult.Failed(stagedRes.reason, stagedRes.exitCode)
        }

        val srvModsDir = paths.modsDir(server.id).apply { mkdirs() }
        val enabledFile = File(srvModsDir, "enabled.json")
        val bridgeFile = File(srvModsDir, "$BRIDGE_MOD_NAME.tmod")
        val cleanSelected = selectedModIds
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(BRIDGE_MOD_NAME, ignoreCase = true) && !it.equals(HARDMODE_MOD_NAME, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.ROOT) }

        return try {
            val backupCreated = if (autoBackupExisting) awgService.backupExistingWorldIfPresent(server, onLogLine) else false

            // Prepare SaveData/Worlds: remove old world so -autocreate triggers ModifyWorldGenTasks cleanly.
            val worldsDir = paths.worldsDir(server.id).apply { mkdirs() }
            val baseName = TerrariaServerConfigText.worldFileName(server)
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
            onLogLine("[AWG Bridge] ${resString(Res.string.dawgl_bridge_enabled, cleanSelected.size, BRIDGE_MOD_NAME)}")

            // Write an isolated headless injection serverconfig.txt using an ephemeral localhost port.
            val injectPort = pickFreePort()
            val tempConfig = File(staged.stageDir, "awg-inject-serverconfig.txt")
            tempConfig.writeText(
                buildInjectionServerConfig(
                    targetWld = targetWld,
                    worldsDir = worldsDir,
                    modsDir = srvModsDir,
                    config = config,
                    port = injectPort,
                ),
                Charsets.UTF_8,
            )

            val launchSpec = DesktopLaunchBuilder.buildTmlLaunch(
                server = server,
                dotnetBinary = dotnetBin,
                tmlDir = paths.tmlDir,
                configFile = tempConfig,
                os = paths.os,
                totalSystemRamBytes = DesktopLaunchBuilder.detectSystemRamBytes(),
            )
            val command = launchSpec.command.toMutableList()
            if (!command.contains("-tmlsavedirectory")) {
                command.add("-tmlsavedirectory")
                command.add(paths.saveDataDir(server.id).absolutePath)
            }

            onStatus(resString(Res.string.awg_injecting_mods, cleanSelected.size))
            onLogLine("[AWG Bridge] ${resString(Res.string.dawgl_bridge_launching, injectPort)}")

            val pb = ProcessBuilder(command)
                .directory(paths.tmlDir)
                .redirectErrorStream(true)
            pb.environment().putAll(launchSpec.envOverrides)
            extractBundledResource("/PocketHoster.Net10Runtime.dll", File(paths.runtimesDir, "PocketHoster.Net10Runtime.dll"))
            extractBundledResource("/PocketHoster.NetCompat.dll", File(paths.runtimesDir, "PocketHoster.NetCompat.dll"))?.let { hookDll ->
                pb.environment()["DOTNET_STARTUP_HOOKS"] = hookDll.absolutePath
            }
            pb.environment()[ENV_AWG_WLD] = staged.worldFile.absolutePath
            if (config.generateMapPreview) {
                pb.environment()[ENV_MAP_OUT] = File(staged.stageDir, MODDED_PREVIEW_NAME).absolutePath
            } else {
                pb.environment().remove(ENV_MAP_OUT)
            }
            val cleanSkips = skipPassesCsv.trim()
            if (cleanSkips.isNotEmpty()) {
                pb.environment()[ENV_SKIP_PASSES] = cleanSkips
            } else {
                pb.environment().remove(ENV_SKIP_PASSES)
            }
            if (config.hell.isCustom) {
                pb.environment()[ENV_HELL_CONFIG] = config.hell.toBridgeEnv()
            } else {
                pb.environment().remove(ENV_HELL_CONFIG)
            }
            if (config.hardmode && config.hardmodeConfig.isCustom) {
                pb.environment()[ENV_HARDMODE_CONFIG] = config.hardmodeConfig.toBridgeEnv(instant = true)
            } else {
                pb.environment().remove(ENV_HARDMODE_CONFIG)
            }

            val proc = pb.start()
            activeInjectProcess.set(proc)

            val serverReady = AtomicBoolean(false)
            val exitSent = AtomicBoolean(false)
            val bridgeLoadFailure = AtomicReference<String?>(null)
            val fatalModLoopFailure = AtomicReference<String?>(null)
            var unknownModErrors = 0
            var capturingFatalDetail = false
            val stdinCharset = DesktopLaunchBuilder.stdinCharset(paths.os)

            val readerThread = Thread({
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { br ->
                        var line: String?
                        while (br.readLine().also { line = it } != null) {
                            val trimmed = line.orEmpty().trimEnd()
                            if (trimmed.isNotEmpty()) {
                                onLogLine(trimmed)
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
                                        onLogLine("[AWG Bridge] Aborting after unrecoverable mod load error to prevent infinite reload loop.")
                                        runCatching { proc.destroy() }
                                    }
                                }
                                if (!exitSent.get() && isServerReadyLine(trimmed)) {
                                    serverReady.set(true)
                                    exitSent.set(true)
                                    onStatus(resString(Res.string.awg_worldgen_complete_saving))
                                    onLogLine("[AWG Bridge] ${resString(Res.string.dawgl_bridge_saving)}")
                                    runCatching {
                                        proc.outputStream.write("exit\n".toByteArray(stdinCharset))
                                        proc.outputStream.flush()
                                    }
                                }
                            }
                        }
                    }
                }
            }, "awg-inject-stdout").apply {
                isDaemon = true
                start()
            }

            val finished = proc.waitFor(480, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                activeInjectProcess.compareAndSet(proc, null)
                return AwgRunResult.Failed(resString(Res.string.awg_injection_timed_out))
            }
            readerThread.join(4_000)
            activeInjectProcess.compareAndSet(proc, null)

            bridgeLoadFailure.get()?.let { errLine ->
                return AwgRunResult.Failed("PocketHosterAwgBridge failed to load: $errLine")
            }
            fatalModLoopFailure.get()?.let { errLine ->
                return AwgRunResult.Failed("Mod load failed (unrecoverable): $errLine")
            }

            if (!targetWld.isFile || targetWld.length() == 0L) {
                return AwgRunResult.Failed(resString(Res.string.awg_injector_exited_without_world, proc.exitValue(), targetWld.name))
            }

            val moddedPreview = File(staged.stageDir, MODDED_PREVIEW_NAME)
                .takeIf { it.isFile && it.length() > 0L }
            val previewStage = if (moddedPreview != null) staged.copy(previewPngFile = moddedPreview) else staged
            val savedPreview = awgService.savePreviewMetadata(server.id, previewStage)
            // Mod world generation ran on top of the Terra AWG base, so this world is no longer vanilla-only.
            if (cleanSelected.isEmpty()) {
                DesktopAwgWorldMarker.record(paths, server.id, targetWld)
            } else {
                DesktopAwgWorldMarker.clear(paths, server.id)
            }
            val totalElapsed = System.currentTimeMillis() - startMs
            val twldNote = if (targetTwld.isFile) " + ${targetTwld.name} (${DesktopAwgService.formatMb(targetTwld.length())})" else ""
            onLogLine(
                resString(Res.string.dawgl_bridge_done, targetWld.name, DesktopAwgService.formatMb(targetWld.length()), twldNote, String.format(Locale.US, "%.1f", totalElapsed / 1000.0)),
            )

            AwgRunResult.Success(
                worldFile = targetWld,
                previewPngFile = savedPreview,
                iniText = staged.iniText,
                elapsedMs = totalElapsed,
                worldSizeBytes = targetWld.length(),
                backupCreated = backupCreated,
                injectedModCount = cleanSelected.size,
            )
        } catch (t: Throwable) {
            AwgRunResult.Failed(t.message ?: resString(Res.string.awg_injection_failed))
        } finally {
            // CRITICAL: Always strip the temporary bridge mod and sync optional Hardmode companion cleanly.
            runCatching { if (bridgeFile.exists()) bridgeFile.delete() }
            val finalEnabled = runCatching {
                syncHardmodeCompanion(server, cleanSelected, config)
            }.getOrDefault(cleanSelected)
            runCatching { writeEnabledJson(enabledFile, finalEnabled) }
            runCatching { staged.stageDir.deleteRecursively() }
        }
    }

    fun syncHardmodeCompanion(
        server: ServerConfig,
        userModIds: Collection<String>,
        config: AwgGenerationConfig,
    ): List<String> {
        val cleanUser = userModIds
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.equals(BRIDGE_MOD_NAME, ignoreCase = true) &&
                    !it.equals(HARDMODE_MOD_NAME, ignoreCase = true)
            }
            .distinctBy { it.lowercase(Locale.ROOT) }

        val worldsDir = paths.worldsDir(server.id).apply { mkdirs() }
        val baseName = TerrariaServerConfigText.worldFileName(server)
        val sidecarFile = File(worldsDir, "$baseName.hardmode.json")
        val srvModsDir = paths.modsDir(server.id).apply { mkdirs() }
        val companionFile = File(srvModsDir, "$HARDMODE_MOD_NAME.tmod")

        if (config.hardmodeConfig.isCustom) {
            sidecarFile.writeText(config.hardmodeConfig.toSidecarJson(), Charsets.UTF_8)
            val staged = extractBundledResource(HARDMODE_RESOURCE_PATH, companionFile)
            if (staged != null) {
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

    private fun extractBundledResource(resourcePath: String, destFile: File): File? = runCatching {
        val stream = DesktopAwgModInjector::class.java.getResourceAsStream(resourcePath)
            ?: return@runCatching null
        destFile.parentFile?.mkdirs()
        stream.use { input -> destFile.outputStream().use { out -> input.copyTo(out) } }
        destFile.takeIf { it.isFile && it.length() > 0L }
    }.getOrNull()

    private fun extractBundledBridge(destFile: File) {
        val stream = DesktopAwgModInjector::class.java.getResourceAsStream(BRIDGE_RESOURCE_PATH)
            ?: throw IllegalStateException("Missing classpath resource $BRIDGE_RESOURCE_PATH")
        destFile.parentFile?.mkdirs()
        stream.use { input ->
            destFile.outputStream().use { out -> input.copyTo(out) }
        }
    }

    private fun pickFreePort(): Int = runCatching {
        ServerSocket(0).use { it.localPort }
    }.getOrDefault(17779)

    companion object {
        const val BRIDGE_MOD_NAME = "PocketHosterAwgBridge"
        const val BRIDGE_RESOURCE_PATH = "/PocketHosterAwgBridge.tmod"
        const val HARDMODE_MOD_NAME = "PocketHosterHardmode"
        const val HARDMODE_RESOURCE_PATH = "/PocketHosterHardmode.tmod"
        const val MODDED_PREVIEW_NAME = "modded-preview.png"
        const val ENV_AWG_WLD = "POCKET_HOSTER_AWG_WLD"
        const val ENV_SKIP_PASSES = "POCKET_HOSTER_AWG_SKIP_PASSES"
        const val ENV_MAP_OUT = "POCKET_HOSTER_AWG_MAP_OUT"
        const val ENV_HELL_CONFIG = "POCKET_HOSTER_AWG_HELL_CONFIG"
        const val ENV_HARDMODE_CONFIG = "POCKET_HOSTER_AWG_HARDMODE_CONFIG"

        fun isServerReadyLine(line: String): Boolean {
            val lower = line.lowercase(Locale.ROOT)
            return "listening on port" in lower ||
                "server started" in lower ||
                "type 'help' for a list of commands" in lower
        }

        fun buildInjectionServerConfig(
            targetWld: File,
            worldsDir: File,
            modsDir: File,
            config: AwgGenerationConfig,
            port: Int,
        ): String = buildString {
            val safeName = config.worldName.trim().ifBlank { resString(Res.string.aawg_default_world_name) }
                .replace("\r", "")
                .replace("\n", "")
            appendLine("world=${targetWld.absolutePath}")
            appendLine("worldpath=${worldsDir.absolutePath}")
            appendLine("modpath=${modsDir.absolutePath}")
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

        fun resolveDotnetBinary(paths: DesktopPaths): File? {
            if (paths.dotnetBinary.isFile) return paths.dotnetBinary
            val exeName = if (paths.os == DesktopOs.WINDOWS) "dotnet.exe" else "dotnet"
            val pathEnv = System.getenv("PATH").orEmpty()
            for (dir in pathEnv.split(File.pathSeparatorChar)) {
                if (dir.isBlank()) continue
                val candidate = File(dir, exeName)
                if (candidate.isFile && candidate.canExecute()) return candidate
            }
            return null
        }

        /** Computes transitive missing dependencies for [selectedIds] against [catalog]. */
        fun checkModDependencies(
            selectedIds: Set<String>,
            catalog: List<AwgModCatalogItem>,
        ): AwgModDependencyCheck {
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
            return AwgModDependencyCheck(
                missingInstalled = missingInstalled.toList(),
                missingUnavailable = missingUnavailable.toList(),
            )
        }
    }
}
