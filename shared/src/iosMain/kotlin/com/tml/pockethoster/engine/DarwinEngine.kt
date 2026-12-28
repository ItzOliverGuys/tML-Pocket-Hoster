@file:OptIn(ExperimentalForeignApi::class)

package com.tml.pockethoster.engine

import com.tml.pockethoster.text.SharedStrings
import com.tml.pockethoster.text.SharedText

import com.tml.pockethoster.domain.CpuLimit
import com.tml.pockethoster.domain.CpuUsageMeter
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.TerrariaConsoleText
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.install.TerrariaServerPackageSpec
import com.tml.pockethoster.storage.ServerStorageLayout
import com.tml.pockethoster.sync.core.DarwinActiveSyncSession
import com.tml.pockethoster.sync.core.DarwinSyncCoordinator
import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicLong
import kotlin.concurrent.AtomicReference
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeIntervalSinceNow
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.posix.FILE
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fputs
import platform.posix.sleep
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

/**
 * The iOS hosting engine. iOS allows an app no second process (no fork/exec) and no JIT on
 * devices, so the server runs inside the app: an embedded Mono runtime in interpreter mode
 * runs PocketHost.Bootstrap.dll, which points the console at pipes the app reads and writes,
 * patches the app's own copy of the vanilla TerrariaServer.exe downloaded from terraria.org for
 * life inside an app (TerrariaPatcher / TerrariaCompat in iosApp/Bootstrap), and runs it
 * (`-nogns -config <serverconfig> -savedirectory <SaveData>`).
 *
 * The console shows, with timestamps: the engine's own steps ("[app] ..."), everything the server
 * prints, the bootstrap's diagnostics ("[bootstrap] ..."), and the native runtime's stderr
 * ("[tph-mono] ...", "[mono ...]", via [NativeStderr]). Every line also goes to the server's
 * logs/latest.log. Console input goes to the server's stdin.
 *
 * Status, honestly:
 * - Built and run in CI on the iOS simulator only. On Apple silicon this Mono build gets no
 *   writable+executable memory, so it runs in MONO_AOT_MODE_INTERP with System.Private.CoreLib
 *   AOT-compiled with --aot=interp at app build time (all managed code is still interpreted).
 *   The simulator allows things a device does not (JIT entitlements, unsigned code), so a run there
 *   does not prove an iPhone; the device path is enabled but has not been run on hardware.
 * - Vanilla Terraria only. tModLoader needs .NET 8 with JIT-generated MonoMod detours, which iOS
 *   forbids, so it is refused.
 * - The Mono runtime starts once per app session and stays up. Each server start loads a fresh copy
 *   of the server into its own AssemblyLoadContext, so stop + start (and restart) work in one
 *   session; a stopped run's code stays loaded (a few MB each), its world and state are released.
 */
class DarwinEngine(
    private val paths: DarwinPaths = DarwinPaths.default(),
    val syncCoordinator: DarwinSyncCoordinator = DarwinSyncCoordinator(paths),
) : Engine {
    override val kind: EngineKind = EngineKind.DARWIN
    override val displayName: String get() = SharedStrings.get(SharedText.DENG_DISPLAY_NAME)

    private val installer = IosTerrariaPackageInstaller(paths)
    private val tmlInstaller = IosTmlInstaller(paths)
    /** frpc inside the app (Public IP via freefrp.com); absent from builds without the library. */
    private val frp = IosFrpTunnel(paths)
    /** 1 once tModLoader was started in this app session (it can run once per process). */
    private val tmlRanThisSession = AtomicInt(0)
    /** 1 while the current run is tModLoader. */
    private val runIsTml = AtomicInt(0)
    /** Wall-clock ms of the last server line, and whether the stopping server printed a world save. */
    private val lastServerLineAt = AtomicLong(0L)
    private val sawWorldSave = AtomicInt(0)
    /** The run the app already treated as stopped (tModLoader goes quiet after saving instead of ending). */
    private val quietStoppedRun = AtomicInt(0)
    private val _state = MutableStateFlow(EngineState())
    private val _console = MutableStateFlow<List<EngineConsoleLine>>(emptyList())
    private val stdin = AtomicReference<Pipe?>(null)
    private val log = AtomicReference<CPointer<FILE>?>(null)
    private val logLock = AtomicInt(0)
    private val lastServerLineWasError = AtomicInt(0)
    private val runNumber = AtomicInt(0)
    private val activeSyncSession = AtomicReference<DarwinActiveSyncSession?>(null)

    /** Every console line as it is added (CI's trial prints them). */
    internal var lineListener: ((EngineConsoleLine) -> Unit)? = null

    override val currentState: EngineState get() = _state.value
    override val state: StateFlow<EngineState> = _state.asStateFlow()
    override val console: StateFlow<List<EngineConsoleLine>> = _console.asStateFlow()

    init {
        // Exceptions the app catches or that nothing caught show in the console as well as crash.log.
        NativeCrashLog.setConsoleSink { text ->
            appendLine(EngineConsoleLine(now(), text, true, _state.value.serverId ?: EngineConsoleLine.ALL_SERVERS))
        }
        // Background hosting (silent audio, notification, background tasks; see IosBackgroundHosting).
        IosBackgroundHosting.setLineSink { text, isError -> appLine(text, isError = isError) }
    }

    override fun availability(): EngineAvailability = when {
        !DarwinFs.exists("${paths.dotnetDir}/System.Private.CoreLib.dll") ->
            EngineAvailability.Unavailable(SharedStrings.get(SharedText.DENG_NO_BCL))
        !DarwinFs.exists(paths.bootstrapAssembly) ->
            EngineAvailability.Unavailable(SharedStrings.get(SharedText.DENG_NO_BOOTSTRAP, "PocketHost.Bootstrap.dll"))
        !MonoHost.isSimulator && paths.coreLibAotImages.none { DarwinFs.exists(it) } ->
            EngineAvailability.Unavailable(NO_AOT_IMAGE)
        else -> EngineAvailability.Available
    }

    override fun isRuntimeInstalled(request: RuntimeInstallRequest): Boolean = when (request.componentId) {
        RuntimeComponents.TERRARIA_SERVER -> installer.isInstalled(request.version)
        RuntimeComponents.TMODLOADER_SERVER -> tmlInstaller.isInstalled()
        else -> false
    }

    /** True once a tModLoader server was started in this app session; another needs an app restart. */
    val tModLoaderRanThisSession: Boolean get() = tmlRanThisSession.value == 1

    /** The official tModLoader release from GitHub, or a tModLoader.zip the user put in the app's folder. */
    private fun installTml(onProgress: (InstallProgress) -> Unit, onResult: (EngineResult) -> Unit) {
        val all = EngineConsoleLine.ALL_SERVERS
        appLine(
            if (tmlInstaller.importedZip() != null) SharedStrings.get(SharedText.IOSL_TML_INSTALL_IMPORTED)
            else SharedStrings.get(SharedText.IOSL_TML_INSTALL_DOWNLOADING),
            scope = all,
        )
        IosBackgroundHosting.setupStarted("tml-install", "tModLoader")
        MonoHost.startThread("tml-install") {
            val started = NSDate()
            val result = try {
                val summary = tmlInstaller.install(onProgress)
                appLine(SharedStrings.get(SharedText.IOSL_TML_INSTALLED, summary, elapsed(started)), scope = all)
                EngineResult.Accepted(summary)
            } catch (e: Exception) {
                val message = e.message ?: SharedStrings.get(SharedText.DENG_TML_INSTALL_FAILED)
                appLine(SharedStrings.get(SharedText.IOSL_TML_INSTALL_FAILED, message), isError = true, scope = all)
                EngineResult.Failed(message)
            }
            IosBackgroundHosting.setupEnded("tml-install")
            onResult(result)
        }
    }

    override fun installRuntime(
        request: RuntimeInstallRequest,
        onProgress: (InstallProgress) -> Unit,
        onResult: (EngineResult) -> Unit,
    ) {
        when (request.componentId) {
            RuntimeComponents.TERRARIA_SERVER -> Unit
            RuntimeComponents.TMODLOADER_SERVER -> return installTml(onProgress, onResult)
            else -> return onResult(EngineResult.NotAvailable(SharedStrings.get(SharedText.DENG_ONLY_VANILLA)))
        }
        if (request.version !in TerrariaServerPackageSpec.KNOWN_VERSIONS) {
            return onResult(EngineResult.Failed(SharedStrings.get(SharedText.DENG_NOT_SERVED, request.version)))
        }
        val version = request.version
        appLine(SharedStrings.get(SharedText.IOSL_TERRARIA_INSTALLING, version), scope = EngineConsoleLine.ALL_SERVERS)
        IosBackgroundHosting.setupStarted("terraria-install", "Terraria $version")
        MonoHost.startThread("terraria-install") {
            val started = NSDate()
            val result = try {
                val files = installer.install(version) { progress ->
                    onProgress(progress)
                    val file = progress.file
                    if (file != null) {
                        appLine(
                            SharedStrings.get(SharedText.IOSL_TERRARIA_FILE_CHECKED, file, megabytes(progress.bytesDone), megabytes(progress.bytesTotal)),
                            scope = EngineConsoleLine.ALL_SERVERS,
                        )
                    }
                }
                appLine(
                    SharedStrings.get(SharedText.IOSL_TERRARIA_INSTALLED, version, paths.terrariaDir(version).substringAfterLast("/Library/"), files.joinToString(", "), elapsed(started)),
                    scope = EngineConsoleLine.ALL_SERVERS,
                )
                EngineResult.Accepted(SharedStrings.get(SharedText.DENG_INSTALLED_TERRARIA, version, files.joinToString(", ")))
            } catch (e: IosTerrariaPackageInstaller.InstallException) {
                appLine(SharedStrings.get(SharedText.IOSL_TERRARIA_INSTALL_FAILED, version, e.message ?: SharedStrings.get(SharedText.IOSL_DOWNLOAD_FAILED)), isError = true, scope = EngineConsoleLine.ALL_SERVERS)
                EngineResult.Failed(e.message ?: SharedStrings.get(SharedText.DENG_DOWNLOAD_FAILED))
            }
            IosBackgroundHosting.setupEnded("terraria-install")
            onResult(result)
        }
    }

    override fun start(server: ServerConfig): EngineResult {
        val unavailable = availability() as? EngineAvailability.Unavailable
        if (unavailable != null) return EngineResult.NotAvailable(unavailable.reason)
        if (_state.value.runState in ACTIVE) return EngineResult.Failed(SharedStrings.get(SharedText.DENG_ALREADY_RUNNING))
        val isTml = server.software == ServerSoftware.TMODLOADER
        val version = if (isTml) "" else server.version ?: return EngineResult.Failed(SharedStrings.get(SharedText.DENG_CHOOSE_VERSION))
        if (isTml) {
            if (!tmlInstaller.isInstalled()) return EngineResult.Failed(SharedStrings.get(SharedText.DENG_INSTALL_TML_FIRST))
            if (tmlRanThisSession.value == 1) return EngineResult.Failed(TML_RESTART_NEEDED)
        } else if (!installer.isInstalled(version)) {
            return EngineResult.Failed(SharedStrings.get(SharedText.DENG_INSTALL_TERRARIA_FIRST, version))
        }

        // The server's own folder in Documents (Android's layout): SaveData/Worlds, serverconfig.txt, logs.
        val worlds = paths.worldsDir(server.id)
        if (!DarwinFs.mkdirs(worlds)) return EngineResult.Failed(SharedStrings.get(SharedText.DENG_NO_WORLDS_FOLDER))
        DarwinFs.mkdirs(paths.logsDir(server.id))
        val configPath = paths.configFile(server.id)
        val worldFile = "$worlds/${TerrariaServerConfigText.worldFileName(server)}.wld"
        val configText = TerrariaServerConfigText.build(
            server = server,
            worldFilePath = worldFile,
            worldsDirPath = worlds,
            modsDirPath = ServerStorageLayout.modsDir(paths.serversRoot, server.id),
        )
        if (!DarwinFs.write(configPath, configText.encodeToByteArray())) return EngineResult.Failed(SharedStrings.get(SharedText.DENG_NO_WRITE_CONFIG, "serverconfig.txt"))
        val logPath = paths.latestLogFile(server.id)
        val rotated = LogRotation.rotate(paths.logsDir(server.id), logPath)
        openLog(logPath)

        val output = Pipe.open() ?: return EngineResult.Failed(SharedStrings.get(SharedText.DENG_NO_PIPE))
        val input = Pipe.open() ?: run {
            output.closeRead(); output.closeWrite()
            return EngineResult.Failed(SharedStrings.get(SharedText.DENG_NO_PIPE))
        }
        val run = runNumber.addAndGet(1)
        val scope = server.id
        stdin.value = input
        lastServerLineWasError.value = 0
        runIsTml.value = if (isTml) 1 else 0
        sawWorldSave.value = 0
        lastServerLineAt.value = nowMs()
        if (isTml) {
            tmlRanThisSession.value = 1
            DarwinFs.mkdirs(ServerStorageLayout.modsDir(paths.serversRoot, server.id))
        }
        val heapMb = (server.memoryLimitMb ?: DEFAULT_HEAP_MB).coerceIn(MIN_HEAP_MB, MAX_HEAP_MB)
        // CPU limit (approximate on iOS): this many worker threads, at utility priority; null = all cores.
        val cpuCores = DarwinCpu.coreCount
        val cpuThreads = CpuLimit.normalizeCores(server.cpuCoreLimit, cpuCores)
        _state.value = EngineState(EngineRunState.STARTING, server.id, server.name, SharedStrings.get(SharedText.DENG_STARTING))
        IosBackgroundHosting.serverStarted(server.id, server.name)

        // Native stderr (Mono's own log, the runtime setup) goes to this server's console from now on.
        val captureError = NativeStderr.install()
        NativeStderr.setSink { line -> nativeLine(line, scope) }

        val exe = if (isTml) paths.tmlDll else "${paths.terrariaDir(version)}/${TerrariaServerPackageSpec.ENTRY_EXE}"
        val serverArgs = (if (isTml) {
            listOf(
                "-server", "-nosteam", "-config", configPath,
                // Saves, mods (SaveData/Mods) and tModLoader's own settings in the server's folder.
                "-tmlsavedirectory", paths.saveDataDir(server.id),
                // The app's own argument (TmlLauncher): tModLoader-Logs in the server's folder, not the read-only app bundle.
                "-tphbasedir", paths.serverDir(server.id),
            )
        } else {
            listOf(
                "-nogns", "-config", configPath,
                // Terraria's own files (favorites.json, config.json) go into the server's SaveData,
                // like tModLoader's -tmlsavedirectory on Android; otherwise $HOME/.local/share/Terraria.
                "-savedirectory", paths.saveDataDir(server.id),
            )
        }) + (if (cpuThreads != null) listOf(CPU_THREADS_ARG, cpuThreads.toString()) else emptyList())
        val launcherArgs = if (isTml) listOf("runtml", exe, "${paths.cacheDir}/tml") else listOf("run", exe)
        val software = if (isTml) "tModLoader" else "Terraria $version"
        appLine("──────── ${server.name} · $software · start ${stamp()} ────────", scope = scope)
        appLine(SharedStrings.get(SharedText.IOSL_SERVER_FOLDER, visiblePath(paths.serverDir(server.id))), scope = scope)
        appLine(
            if (DarwinFs.exists(worldFile)) SharedStrings.get(SharedText.IOSL_WORLD_EXISTS, visiblePath(worldFile))
            else SharedStrings.get(SharedText.IOSL_WORLD_NEW, visiblePath(worldFile)),
            scope = scope,
        )
        appLine(SharedStrings.get(SharedText.IOSL_WROTE_CONFIG, visiblePath(logPath)), scope = scope)
        appLine(
            SharedStrings.get(SharedText.IOSL_BACKGROUND_NOTE),
            scope = scope,
        )
        if (rotated != null) appLine(rotated, scope = scope)
        if (captureError != null) appLine(SharedStrings.get(SharedText.IOSL_OUTPUT_NOT_CAPTURED, captureError), isError = true, scope = scope)
        appLine(
            if (MonoHost.isStarted) SharedStrings.get(SharedText.IOSL_MONO_ALREADY_RUNNING, run)
            else SharedStrings.get(SharedText.IOSL_MONO_STARTING, if (MonoHost.isSimulator) SharedStrings.get(SharedText.IOSL_ON_SIMULATOR) else ""),
            scope = scope,
        )
        if (!MonoHost.isStarted) {
            appLine(SharedStrings.get(SharedText.IOSL_MEMORY_HEAP, heapMb), scope = scope)
        } else if (MonoHost.startedHeapMb > 0 && MonoHost.startedHeapMb != heapMb) {
            appLine(
                SharedStrings.get(SharedText.IOSL_MEMORY_MISMATCH, heapMb, MonoHost.startedHeapMb),
                scope = scope,
            )
        }
        if (cpuThreads != null) appLine(SharedStrings.get(SharedText.IOSL_CPU_THREADS, cpuThreads, cpuCores), scope = scope)
        if (isTml) {
            appLine(
                SharedStrings.get(SharedText.IOSL_TML_PREPARING),
                scope = scope,
            )
            appLine(
                SharedStrings.get(SharedText.IOSL_TML_ONCE_PER_SESSION),
                scope = scope,
            )
        }
        if (server.publicIp.enabled) {
            val frpError = frp.start(server) { text, isError -> appLine(text, isError = isError, scope = scope) }
            if (frpError != null) appLine(SharedStrings.get(SharedText.IOSL_PUBLIC_IP_ERROR, frpError), isError = true, scope = scope)
        }
        appLine(SharedStrings.get(SharedText.IOSL_LAUNCH, exe.substringAfterLast('/'), serverArgs.joinToString(" ") { if (it.contains(' ')) "\"$it\"" else it }), scope = scope)

        val consoleDrained = dispatch_semaphore_create(0)
        MonoHost.startThread("terraria-console") {
            val buffer = ByteArray(16 * 1024)
            val splitter = LineSplitter { line -> onServerLine(line, scope) }
            while (true) {
                val chunk = output.readChunk(buffer) ?: break
                splitter.feed(chunk)
            }
            splitter.finish()
            output.closeRead()
            dispatch_semaphore_signal(consoleDrained)
        }

        // Live CPU use of the app process (the server runs inside it) as a percent of the device.
        MonoHost.startThread("cpu-usage") {
            val meter = CpuUsageMeter(cpuCores)
            meter.reset(DarwinCpu.monotonicNanos(), mapOf(0L to DarwinCpu.processCpuNanos()))
            while (runNumber.value == run) {
                sleep(4u)
                if (runNumber.value != run || _state.value.runState !in ACTIVE) break
                val cpuNanos = DarwinCpu.processCpuNanos()
                if (cpuNanos < 0L) continue
                val pct = meter.sample(DarwinCpu.monotonicNanos(), mapOf(0L to cpuNanos)) ?: continue
                _state.update { if (it.serverId == server.id && it.runState in ACTIVE) it.copy(cpuPercent = pct) else it }
            }
        }

        MonoHost.startThread("terraria-server") {
            val started = NSDate()
            val syncSession = try {
                syncCoordinator.prepareForHost(server, frp.livePublicAddress) { msg, err ->
                    appLine(msg, isError = err, scope = scope)
                }
            } catch (err: Throwable) {
                val reason = err.message ?: SharedStrings.get(SharedText.DENG_SYNC_PREVENTED)
                appLine(reason, isError = true, scope = scope)
                if (isTml) tmlRanThisSession.value = 0
                if (server.publicIp.enabled) frp.stop()
                stdin.value = null
                output.closeWrite()
                input.closeWrite()
                input.closeRead()
                dispatch_semaphore_wait(consoleDrained, dispatch_time(DISPATCH_TIME_NOW, 2_000_000_000L))
                IosBackgroundHosting.serverStopped(server.id)
                _state.update { it.copy(runState = EngineRunState.ERROR, detail = reason, lastExitCode = -1) }
                closeLog()
                return@startThread
            }
            activeSyncSession.value = syncSession
            if (syncSession != null) {
                MonoHost.startThread("sync-heartbeat") {
                    while (runNumber.value == run && activeSyncSession.value === syncSession) {
                        sleep(5u)
                        if (runNumber.value != run || activeSyncSession.value !== syncSession) break
                        val periodicDue = syncCoordinator.heartbeatAndCheckPeriodicUpload(
                            session = syncSession,
                            publicAddress = frp.livePublicAddress,
                            log = { msg, err -> appLine(msg, isError = err, scope = scope) },
                        )
                        if (periodicDue && _state.value.runState == EngineRunState.RUNNING) {
                            appLine(SharedStrings.get(SharedText.IOSL_PERIODIC_BACKUP), scope = scope)
                            stdin.value?.writeText("save\n")
                            sleep(4u)
                            if (runNumber.value == run && activeSyncSession.value === syncSession) {
                                syncCoordinator.uploadWorld(syncSession) { msg, err -> appLine(msg, isError = err, scope = scope) }
                            }
                        }
                    }
                }
            }

            val firstStart = !MonoHost.isStarted
            val startError = MonoHost.ensureStarted(paths, heapMb, cpuThreads)
            // Threads the server starts from here inherit this thread's lower priority.
            if (cpuThreads != null) DarwinCpu.lowerCurrentThreadToUtility()
            val code = if (startError != null) {
                appLine(SharedStrings.get(SharedText.IOSL_MONO_NOT_STARTED, startError), isError = true, scope = scope)
                -1
            } else {
                if (firstStart) {
                    val image = MonoHost.aotImage
                    appLine(SharedStrings.get(SharedText.IOSL_MONO_STARTED, elapsed(started), if (image.isNotEmpty()) SharedStrings.get(SharedText.IOSL_AOT_IMAGE, image.substringAfterLast('/')) else ""), scope = scope)
                }
                MonoHost.setCrashLog(logPath)
                MonoHost.exec(
                    paths.bootstrapAssembly,
                    listOf(output.writeFd.toString(), input.readFd.toString()) + launcherArgs + serverArgs,
                    // The bootstrap loads the server, FNA and the embedded libraries into a load context of
                    // its own per run; the native probe only serves the base class library.
                    probeDir = "",
                )
            }
            MonoHost.setCrashLog("")
            if (server.publicIp.enabled && quietStoppedRun.value != run && runNumber.value == run) {
                frp.stop()
                appLine(SharedStrings.get(SharedText.IOSL_RELAY_STOPPED), scope = scope)
            }
            if (quietStoppedRun.value == run) {
                // The app already treated this tModLoader run as stopped; a later run may own the console now.
                appLine(SharedStrings.get(SharedText.IOSL_TML_THREAD_ENDED, code), scope = scope)
                output.closeWrite()
                input.closeWrite()
                input.closeRead()
                return@startThread
            }
            stdin.value = null
            output.closeWrite()
            input.closeWrite()
            input.closeRead()
            // Let the console thread print the server's last lines before the end-of-run lines.
            dispatch_semaphore_wait(consoleDrained, dispatch_time(DISPATCH_TIME_NOW, 5_000_000_000L))
            val error = if (code != 0) MonoHost.lastError() else ""
            if (code != 0 && error.isNotEmpty()) appLine(error, isError = true, scope = scope)
            appLine(
                SharedStrings.get(SharedText.IOSL_SERVER_ENDED, code, elapsed(started), when {
                    code == 0 && isTml -> SharedStrings.get(SharedText.IOSL_ENDED_TML)
                    code == 0 -> SharedStrings.get(SharedText.IOSL_ENDED_VANILLA)
                    else -> SharedStrings.get(SharedText.IOSL_ENDED_ERROR)
                }),
                isError = code != 0,
                scope = scope,
            )
            if (code == 0 && DarwinFs.exists(worldFile)) {
                appLine(SharedStrings.get(SharedText.IOSL_WORLD_SAVED, visiblePath(worldFile), megabytes(DarwinFs.size(worldFile) ?: 0L)), scope = scope)
            }
            finishSyncSession(scope = scope, uploadWorld = code == 0)
            IosBackgroundHosting.serverStopped(server.id)
            _state.update {
                it.copy(
                    runState = if (code == 0) EngineRunState.STOPPED else EngineRunState.ERROR,
                    detail = if (code == 0) SharedStrings.get(SharedText.DENG_STOPPED) else SharedStrings.get(SharedText.DENG_ENDED_EXIT, code),
                    lastExitCode = code,
                )
            }
            closeLog()
        }
        return EngineResult.Accepted(SharedStrings.get(SharedText.DENG_STARTING_SERVER, server.name))
    }

    override fun stop(): EngineResult {
        val pipe = stdin.value ?: return EngineResult.Failed(SharedStrings.get(SharedText.DENG_NO_SERVER))
        val scope = _state.value.serverId
        if (!pipe.writeText(TerrariaConsoleText.EXIT_COMMAND + "\n")) return EngineResult.Failed(SharedStrings.get(SharedText.DENG_CONSOLE_CLOSED))
        _state.update { it.copy(runState = EngineRunState.STOPPING, detail = SharedStrings.get(SharedText.DENG_SAVING_STOPPING)) }
        // The world save must finish even if iOS takes the background audio away meanwhile.
        IosBackgroundHosting.beginSaveTask()
        appLine(SharedStrings.get(SharedText.IOSL_SENT_EXIT, TerrariaConsoleText.EXIT_COMMAND), scope = scope)
        val run = runNumber.value
        if (runIsTml.value == 1) watchTmlQuietStop(run, scope)
        MonoHost.startThread("terraria-stop-watch") {
            sleep(STOP_WARNING_SECONDS.toUInt())
            if (runNumber.value == run && _state.value.runState == EngineRunState.STOPPING) {
                appLine(
                    SharedStrings.get(SharedText.IOSL_STILL_STOPPING, STOP_WARNING_SECONDS),
                    scope = scope,
                )
            }
        }
        return EngineResult.Accepted(SharedStrings.get(SharedText.DENG_STOPPING))
    }

    /**
     * tModLoader saves the world on `exit`, then can stay quiet without its main thread ending. Once
     * the world was saved and nothing was printed for [QUIET_STOP_SECONDS], the server counts as stopped.
     */
    private fun watchTmlQuietStop(run: Int, scope: String?) {
        MonoHost.startThread("tml-stop-watch") {
            var waited = 0
            while (waited < QUIET_STOP_MAX_SECONDS) {
                sleep(2u)
                waited += 2
                if (runNumber.value != run || _state.value.runState != EngineRunState.STOPPING) return@startThread
                val quietFor = (nowMs() - lastServerLineAt.value) / 1000
                if (sawWorldSave.value == 1 && quietFor >= QUIET_STOP_SECONDS) {
                    quietStoppedRun.value = run
                    if (frp.isRunning) {
                        frp.stop()
                        appLine(SharedStrings.get(SharedText.IOSL_RELAY_STOPPED), scope = scope)
                    }
                    appLine(
                        SharedStrings.get(SharedText.IOSL_TML_QUIET_STOP, quietFor),
                        scope = scope,
                    )
                    finishSyncSession(scope = scope, uploadWorld = true)
                    stdin.value = null
                    scope?.let { IosBackgroundHosting.serverStopped(it) }
                    _state.update { it.copy(runState = EngineRunState.STOPPED, detail = SharedStrings.get(SharedText.DENG_STOPPED_TML), lastExitCode = 0) }
                    closeLog()
                    return@startThread
                }
            }
        }
    }

    override fun sendCommand(command: String): EngineResult {
        val text = command.trim()
        if (text.isEmpty()) return EngineResult.Failed(SharedStrings.get(SharedText.DENG_TYPE_COMMAND))
        val pipe = stdin.value ?: return EngineResult.Failed(SharedStrings.get(SharedText.DENG_NO_SERVER))
        if (!pipe.writeText(text + "\n")) return EngineResult.Failed(SharedStrings.get(SharedText.DENG_CONSOLE_CLOSED))
        appendLine(EngineConsoleLine(now(), "> $text", scope = _state.value.serverId))
        return EngineResult.Accepted(SharedStrings.get(SharedText.DENG_SENT))
    }

    private fun onServerLine(line: String, scope: String) {
        lastServerLineAt.value = nowMs()
        // Vanilla prints "Saving world data: n%", tModLoader ": Saving before exit..." (then often nothing else).
        if (line.contains("Saving", ignoreCase = true) || line.contains("Validating world save", ignoreCase = true)) sawWorldSave.value = 1
        val error = ConsoleLog.isError(line, lastServerLineWasError.value == 1)
        lastServerLineWasError.value = if (error) 1 else 0
        appendLine(EngineConsoleLine(now(), line, error, scope))
        if (TerrariaConsoleText.isReadyLine(line) && _state.value.runState == EngineRunState.STARTING) {
            _state.update { it.copy(runState = EngineRunState.RUNNING, detail = SharedStrings.get(SharedText.DENG_RUNNING)) }
            appLine(SharedStrings.get(SharedText.IOSL_SERVER_READY), scope = scope)
        }
    }

    private fun nativeLine(line: String, scope: String) {
        // iOS's Metal performance HUD logs a frame-time line every second when it is on in Developer
        // settings; it says nothing about the server, so keep it out of the console and log file.
        // The same HUD's own setup also prints "[libMTLHud] Metric ... already exist" lines.
        if (line.contains("metal-HUD:") || line.contains("[libMTLHud]")) return
        appendLine(EngineConsoleLine(now(), line, ConsoleLog.isError(line), scope))
    }

    private fun appLine(text: String, isError: Boolean = false, scope: String? = _state.value.serverId) =
        appendLine(EngineConsoleLine(now(), "$APP_PREFIX $text", isError, scope))

    private fun appendLine(line: EngineConsoleLine) {
        _console.update { ConsoleLog.append(it, line, MAX_LINES) }
        lineListener?.invoke(line)
        withLogLock {
            log.value?.let { file ->
                fputs("${line.timestamp} ${line.text}\n", file)
                fflush(file)
            }
        }
    }

    /** The console and server threads both write lines; closing must not race a write. */
    private inline fun <T> withLogLock(block: () -> T): T {
        while (!logLock.compareAndSet(0, 1)) Unit
        try {
            return block()
        } finally {
            logLock.value = 0
        }
    }

    /** logs/latest.log of the server being run: its console, as on Android. Replaced at each start. */
    private fun openLog(path: String) = withLogLock {
        log.getAndSet(null)?.let { fclose(it) }
        log.value = fopen(path, "w")
    }

    private fun finishSyncSession(scope: String?, uploadWorld: Boolean) {
        val sess = activeSyncSession.getAndSet(null) ?: return
        if (uploadWorld) {
            syncCoordinator.uploadWorld(sess) { msg, err -> appLine(msg, isError = err, scope = scope) }
        }
        syncCoordinator.releaseSession(sess) { msg, err -> appLine(msg, isError = err, scope = scope) }
    }

    private fun closeLog() = withLogLock {
        log.getAndSet(null)?.let { fclose(it) }
    }

    private fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

    private fun now(): String = format("HH:mm:ss")

    private fun stamp(): String = format("yyyy-MM-dd HH:mm:ss")

    private fun format(pattern: String): String {
        val formatter = NSDateFormatter()
        // en_US_POSIX keeps "HH" as 24-hour; without it iOS rewrites the pattern to the
        // device's 12-hour setting (logs showed "9:50:06AM" for 21:50).
        formatter.locale = NSLocale(localeIdentifier = "en_US_POSIX")
        formatter.dateFormat = pattern
        return formatter.stringFromDate(NSDate())
    }

    private fun elapsed(since: NSDate): String {
        val seconds = (-since.timeIntervalSinceNow).toLong()
        return if (seconds < 60) "${seconds}s" else "${seconds / 60}m ${seconds % 60}s"
    }

    private fun megabytes(bytes: Long): String {
        val tenths = (bytes * 10 + 524_288) / 1_048_576
        return "${tenths / 10}.${tenths % 10}"
    }

    /** A path as the Files app shows it (from "tML Pocket Hoster/"), not the app container path. */
    private fun visiblePath(path: String): String {
        val marker = "/${ServerStorageLayout.APP_DIR_NAME}/"
        val i = path.indexOf(marker)
        return if (i >= 0) path.substring(i + 1) else path
    }

    companion object {
        const val APP_PREFIX = "[app]"
        private const val MAX_LINES = 2000
        private const val STOP_WARNING_SECONDS = 90
        private const val QUIET_STOP_SECONDS = 10
        private const val QUIET_STOP_MAX_SECONDS = 1800

        /** The .NET heap limit per server (RAM slider), MB. */
        const val MIN_HEAP_MB = 512
        const val MAX_HEAP_MB = 3072
        const val DEFAULT_HEAP_MB = 1536

        val TML_RESTART_NEEDED: String get() = SharedStrings.get(SharedText.DENG_TML_RESTART_NEEDED)
        /** Bootstrap argument (Program.cs strips it) with the CPU limit's worker thread count. */
        private const val CPU_THREADS_ARG = "-tphcputhreads"
        private val ACTIVE = setOf(EngineRunState.STARTING, EngineRunState.RUNNING, EngineRunState.STOPPING)

        val NO_AOT_IMAGE: String get() = SharedStrings.get(SharedText.DENG_NO_AOT_IMAGE, "System.Private.CoreLib.dll.dylib")
        val TMODLOADER_NOT_SUPPORTED: String get() = SharedStrings.get(SharedText.DENG_TML_NOT_SUPPORTED)
    }
}
