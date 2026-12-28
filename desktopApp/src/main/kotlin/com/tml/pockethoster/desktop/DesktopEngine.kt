package com.tml.pockethoster.desktop

import com.tml.pockethoster.desktop.mods.DesktopModMemoryStore
import com.tml.pockethoster.desktop.mods.DesktopModRepository
import com.tml.pockethoster.desktop.sync.DesktopActiveSyncSession
import com.tml.pockethoster.desktop.sync.DesktopSyncCoordinator
import com.tml.pockethoster.domain.CpuLimit
import com.tml.pockethoster.domain.CpuUsageMeter
import com.tml.pockethoster.domain.FreeFrpRelay
import com.tml.pockethoster.domain.FrpcConfigText
import com.tml.pockethoster.domain.PublicIpPorts
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.TerrariaConsoleText
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.engine.ConsoleLog
import com.tml.pockethoster.engine.Engine
import com.tml.pockethoster.engine.EngineAvailability
import com.tml.pockethoster.engine.EngineConsoleLine
import com.tml.pockethoster.engine.EngineKind
import com.tml.pockethoster.engine.EngineResult
import com.tml.pockethoster.engine.EngineRunState
import com.tml.pockethoster.engine.EngineState
import com.tml.pockethoster.engine.InstallProgress
import com.tml.pockethoster.engine.RuntimeComponents
import com.tml.pockethoster.engine.RuntimeInstallRequest
import com.tml.pockethoster.linux.frpRelayDroppedDetail
import com.tml.pockethoster.linux.FrpLogEvent
import com.tml.pockethoster.linux.FrpLogParser
import com.tml.pockethoster.linux.isSessionLost
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString

class DesktopEngine(
    private val paths: DesktopPaths,
    private val installers: DesktopInstallers = DesktopInstallers(paths),
    private val onBeforeStart: () -> Unit = {},
    private val syncCoordinator: DesktopSyncCoordinator? = null,
) : Engine {
    override val kind: EngineKind = EngineKind.DESKTOP
    override val displayName: String = resString(Res.string.deng_display_name, paths.os.displayName)

    private val _state = MutableStateFlow(EngineState())
    override val currentState: EngineState get() = _state.value
    override val state: StateFlow<EngineState> = _state.asStateFlow()

    private val _console = MutableStateFlow<List<EngineConsoleLine>>(emptyList())
    override val console: StateFlow<List<EngineConsoleLine>> = _console.asStateFlow()

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private val running = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private val forceStopped = AtomicBoolean(false)
    private val playerTracker = DesktopTelemetry.PlayerTracker()
    private val lowMemoryGuard = DesktopTelemetry.LowMemoryGuard()

    @Volatile private var gameProcess: Process? = null
    @Volatile private var gameStdin: BufferedWriter? = null
    @Volatile private var frpProcess: Process? = null
    @Volatile private var activeFrpConfigFile: File? = null
    @Volatile private var activeServerId: String? = null
    @Volatile private var latestLogWriter: BufferedWriter? = null
    @Volatile private var monitorStop = AtomicBoolean(false)
    @Volatile private var lowPowerPolling: Boolean = false
    @Volatile private var activeSyncSession: DesktopActiveSyncSession? = null

    fun setLowPowerPolling(enabled: Boolean) {
        lowPowerPolling = enabled
    }

    override fun availability(): EngineAvailability = EngineAvailability.Available

    override fun isRuntimeInstalled(request: RuntimeInstallRequest): Boolean = when (request.componentId) {
        RuntimeComponents.TERRARIA_SERVER -> installers.isTerrariaInstalled(request.version)
        RuntimeComponents.TMODLOADER_SERVER -> installers.isTmlInstalled()
        else -> false
    }

    override fun installRuntime(
        request: RuntimeInstallRequest,
        onProgress: (InstallProgress) -> Unit,
        onResult: (EngineResult) -> Unit,
    ) {
        Thread({
            try {
                val summary = when (request.componentId) {
                    RuntimeComponents.TERRARIA_SERVER -> {
                        appendLine("[Pocket Hoster] ${resString(Res.string.dengl_installing_terraria, request.version)}", scope = EngineConsoleLine.ALL_SERVERS)
                        installers.installTerraria(request.version, onProgress)
                    }
                    RuntimeComponents.TMODLOADER_SERVER -> {
                        appendLine("[Pocket Hoster] ${resString(Res.string.dengl_installing_tml)}", scope = EngineConsoleLine.ALL_SERVERS)
                        installers.installTml(onProgress)
                    }
                    else -> {
                        onResult(EngineResult.NotAvailable(resString(Res.string.deng_unknown_component, request.componentId)))
                        return@Thread
                    }
                }
                appendLine("[Pocket Hoster] $summary", scope = EngineConsoleLine.ALL_SERVERS)
                onResult(EngineResult.Accepted(summary))
            } catch (err: Throwable) {
                val msg = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
                appendLine("[Pocket Hoster] ${resString(Res.string.dengl_install_failed, msg)}", isError = true, scope = EngineConsoleLine.ALL_SERVERS)
                onResult(EngineResult.Failed(msg))
            }
        }, "desktop-install-${request.componentId}").apply {
            isDaemon = true
            start()
        }
    }

    override fun start(server: ServerConfig): EngineResult {
        if (!running.compareAndSet(false, true)) {
            return EngineResult.Failed(resString(Res.string.engine_another_server_running))
        }
        // Reclaim UI image caches and stop the Steam Workshop helper before booting the server.
        runCatching { onBeforeStart() }
        stopRequested.set(false)
        forceStopped.set(false)
        playerTracker.reset()
        lowMemoryGuard.reset()
        activeServerId = server.id
        val startedAt = System.currentTimeMillis()
        _state.value = EngineState(
            runState = EngineRunState.STARTING,
            serverId = server.id,
            serverName = server.name,
            detail = resString(Res.string.deng_starting_native, paths.os.displayName),
            startedAtMillis = startedAt,
            memoryLimitMb = server.memoryLimitMb ?: 0,
            publicAddress = server.publicIp.takeIf { it.enabled }?.publicEndpoint(),
            tunnelState = if (server.publicIp.enabled) "CONNECTING" else "OFF",
        )

        Thread({ runServerLifecycle(server) }, "desktop-server-${server.id.take(8)}").apply {
            isDaemon = true
            start()
        }
        return EngineResult.Accepted(resString(Res.string.engine_starting_server, server.name))
    }

    override fun stop(): EngineResult {
        if (!running.get()) {
            return EngineResult.Failed(resString(Res.string.shared_deng_no_server))
        }
        stopRequested.set(true)
        val cur = _state.value
        _state.value = cur.copy(runState = EngineRunState.STOPPING, detail = resString(Res.string.engine_saving_and_stopping))
        appendLine("[Pocket Hoster] ${resString(Res.string.dengl_sending_exit)}", scope = activeServerId)

        val sent = writeStdin(TerrariaConsoleText.EXIT_COMMAND)
        if (!sent) {
            killProcessTree(gameProcess)
            return EngineResult.Accepted(resString(Res.string.engine_stopping_process))
        }

        val proc = gameProcess
        Thread({
            if (proc != null && !proc.waitFor(30, TimeUnit.SECONDS)) {
                appendLine("[Pocket Hoster] ${resString(Res.string.dengl_stop_timeout)}", isError = true, scope = activeServerId)
                killProcessTree(proc)
            }
        }, "desktop-stop-timeout").apply {
            isDaemon = true
            start()
        }
        return EngineResult.Accepted(resString(Res.string.engine_stopping_server, cur.serverName ?: "server"))
    }

    override fun forceStop(): EngineResult {
        if (!running.get()) {
            return EngineResult.Failed(resString(Res.string.shared_deng_no_server))
        }
        forceStopped.set(true)
        stopRequested.set(true)
        val cur = _state.value
        _state.value = cur.copy(runState = EngineRunState.STOPPING, detail = resString(Res.string.engine_force_stopping))
        appendLine("[Pocket Hoster] ${resString(Res.string.dengl_force_stop)}", isError = true, scope = activeServerId)
        stopFrpTunnel()
        killProcessTree(gameProcess)
        return EngineResult.Accepted(resString(Res.string.engine_force_stopping))
    }

    override fun sendCommand(command: String): EngineResult {
        val clean = command.trim()
        if (clean.isEmpty()) return EngineResult.Failed(resString(Res.string.engine_empty_command))
        if (!running.get() || gameStdin == null) {
            return EngineResult.Failed(resString(Res.string.engine_not_accepting_commands))
        }
        appendLine("> $clean", scope = activeServerId)
        return if (writeStdin(clean)) {
            if (clean.equals("exit", ignoreCase = true) || clean.equals("exit-nosave", ignoreCase = true)) {
                stopRequested.set(true)
                _state.value = _state.value.copy(runState = EngineRunState.STOPPING, detail = resString(Res.string.engine_shutting_down))
            }
            EngineResult.Accepted(resString(Res.string.engine_sent))
        } else {
            EngineResult.Failed(resString(Res.string.engine_could_not_write_command))
        }
    }

    fun shutdown() {
        monitorStop.set(true)
        if (!running.get()) {
            stopFrpTunnel()
            return
        }
        stopRequested.set(true)
        if (writeStdin(TerrariaConsoleText.EXIT_COMMAND)) {
            runCatching { gameProcess?.waitFor(8, TimeUnit.SECONDS) }
        }
        stopFrpTunnel()
        killProcessTree(gameProcess)
    }

    private fun runServerLifecycle(server: ServerConfig) {
        val scope = server.id
        var telemetryThread: Thread? = null
        try {
            paths.ensureBaseDirs()
            val worldsDir = paths.worldsDir(server.id).apply { mkdirs() }
            val modsDir = paths.modsDir(server.id).apply { if (server.software == ServerSoftware.TMODLOADER) mkdirs() }
            val logsDir = paths.logsDir(server.id).apply { mkdirs() }
            openLogFile(File(logsDir, "latest.log"))

            val expectedPublicAddr = server.publicIp.takeIf { it.enabled }?.publicEndpoint(server.world.port)
            if (syncCoordinator != null) {
                try {
                    activeSyncSession = syncCoordinator.prepareForHost(server, expectedPublicAddr) { msg, err ->
                        appendLine(msg, isError = err, scope = scope)
                    }
                } catch (e: Throwable) {
                    failStart(server, e.message ?: resString(Res.string.engine_cloud_sync_blocked))
                    return
                }
            }

            if (server.software == ServerSoftware.TMODLOADER) {
                runCatching {
                    val modRepo = DesktopModRepository(modsDir, paths.sharedModsLibraryDir)
                    modRepo.syncEnabledModsToServerDir()
                    val enabled = modRepo.readEnabledIds()
                    DesktopModMemoryStore(modsDir).recordLastRun(enabled)
                }
            }

            val worldFileName = TerrariaServerConfigText.worldFileName(server)
            val worldFile = File(worldsDir, "$worldFileName.wld")
            val configFile = paths.serverConfigFile(server.id)
            val configText = TerrariaServerConfigText.build(
                server = server,
                worldFilePath = worldFile.absolutePath,
                worldsDirPath = worldsDir.absolutePath,
                modsDirPath = modsDir.absolutePath,
            )
            configFile.writeText(configText, Charsets.UTF_8)

            val launchSpec = when (server.software) {
                ServerSoftware.TMODLOADER -> {
                    if (!installers.isTmlInstalled()) {
                        failStart(server, resString(Res.string.engine_tml_not_installed))
                        return
                    }
                    appendLine("[Pocket Hoster] ${resString(Res.string.dengl_checking_dotnet)}", scope = scope)
                    val dotnetBin = installers.ensureDotnet8 { p ->
                        if (p.bytesTotal > 0L) {
                            val pct = ((p.bytesDone * 100L) / p.bytesTotal).toInt().coerceIn(0, 100)
                            appendLine("[Pocket Hoster] ${resString(Res.string.dengl_downloading_dotnet, pct)}", scope = scope)
                        }
                    }
                    val systemRamBytes = DesktopLaunchBuilder.detectSystemRamBytes()
                    val gcProfile = if (DesktopLaunchBuilder.isLowRamHost(systemRamBytes)) {
                        resString(Res.string.dengl_gc_low_ram)
                    } else {
                        resString(Res.string.dengl_gc_server)
                    }
                    appendLine("[Pocket Hoster] ${resString(Res.string.dengl_launching_tml, gcProfile, dotnetBin.absolutePath)}", scope = scope)
                    DesktopLaunchBuilder.buildTmlLaunch(
                        server = server,
                        dotnetBinary = dotnetBin,
                        tmlDir = paths.tmlDir,
                        configFile = configFile,
                        os = paths.os,
                        totalSystemRamBytes = systemRamBytes,
                    )
                }
                ServerSoftware.TERRARIA -> {
                    val ver = server.version ?: run {
                        failStart(server, resString(Res.string.engine_no_terraria_version))
                        return
                    }
                    val entry = installers.findTerrariaEntry(paths.terrariaVersionDir(ver)) ?: run {
                        failStart(server, resString(Res.string.engine_terraria_not_installed, ver))
                        return
                    }
                    appendLine("[Pocket Hoster] ${resString(Res.string.dengl_launching_terraria, ver, entry.name)}", scope = scope)
                    DesktopLaunchBuilder.buildTerrariaLaunch(entry, configFile, paths.os)
                }
            }

            if (server.publicIp.enabled) {
                startFrpTunnelAsync(server, scope, portOverride = server.world.port, attempt = 0)
            }

            // CPU limit (Server settings → Performance): Linux wraps the command, Windows caps the
            // process right after it starts (see DesktopCpuLimiter).
            val cpuPercent = CpuLimit.normalizePercent(server.cpuLimitPercent)
            val cpuCores = DesktopCpuLimiter.coreCount
            val cpuMethod = if (cpuPercent != null) DesktopCpuLimiter.method(paths.os) else DesktopCpuLimitMethod.UNAVAILABLE
            val tasksetCpus = if (cpuPercent != null && cpuMethod == DesktopCpuLimitMethod.TASKSET) {
                DesktopCpuLimiter.tasksetCpus(cpuPercent, cpuCores)
            } else {
                emptyList()
            }
            if (cpuPercent != null) {
                when (cpuMethod) {
                    DesktopCpuLimitMethod.SYSTEMD_SCOPE -> appendLine(
                        "[Pocket Hoster] ${resString(Res.string.dengl_cpu_limit_systemd, cpuPercent, cpuCores, CpuLimit.systemdQuotaPercent(cpuPercent, cpuCores))}",
                        scope = scope,
                    )
                    DesktopCpuLimitMethod.TASKSET -> appendLine(
                        "[Pocket Hoster] ${resString(Res.string.dengl_cpu_limit_taskset, cpuPercent, cpuCores, tasksetCpus.size, CpuLimit.formatCpuList(tasksetCpus))}",
                        scope = scope,
                    )
                    DesktopCpuLimitMethod.UNAVAILABLE -> appendLine("[Pocket Hoster] ${resString(Res.string.dengl_cpu_limit_unavailable)}", isError = true, scope = scope)
                    DesktopCpuLimitMethod.WINDOWS_JOB -> Unit
                }
            }
            val command = DesktopCpuLimiter.wrapCommand(launchSpec.command, cpuPercent, cpuMethod, cpuCores, tasksetCpus)

            val pb = ProcessBuilder(command)
                .directory(launchSpec.workingDir)
                .redirectErrorStream(true)
            pb.environment().putAll(launchSpec.envOverrides)

            val proc = pb.start()
            gameProcess = proc
            if (cpuPercent != null) applyCpuLimitAfterStart(proc, cpuPercent, cpuCores, cpuMethod, scope)
            gameStdin = BufferedWriter(OutputStreamWriter(proc.outputStream, DesktopLaunchBuilder.stdinCharset(paths.os)))
            telemetryThread = startTelemetryThread(server, scope)

            var prevErr = false
            var markedReady = false
            proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    val cleaned = FrpLogParser.stripAnsi(raw).trimEnd()
                    if (cleaned.isBlank()) return@forEach
                    val err = ConsoleLog.isError(cleaned, prevErr)
                    prevErr = err
                    appendLine(cleaned, isError = err, scope = scope)

                    if (!markedReady && isServerReadyLine(cleaned)) {
                        markedReady = true
                        val cur = _state.value
                        val detail = if (cur.tunnelState == "CONNECTED" && cur.publicAddress != null) {
                            resString(Res.string.engine_running_public_ip, cur.publicAddress)
                        } else {
                            resString(Res.string.engine_running_port, server.world.port)
                        }
                        _state.value = cur.copy(runState = EngineRunState.RUNNING, detail = detail)
                        appendLine("[Pocket Hoster] ${resString(Res.string.dengl_ready_port, server.world.port)}", scope = scope)
                    }

                    if (playerTracker.onLine(cleaned)) {
                        val (count, names) = playerTracker.snapshot()
                        _state.value = _state.value.copy(onlinePlayers = count, onlinePlayerNames = names)
                    }
                }
            }

            val exitCode = proc.waitFor()
            val expectedStop = stopRequested.get() || forceStopped.get() || exitCode == 0
            playerTracker.reset()
            _state.value = EngineState(
                runState = if (expectedStop) EngineRunState.STOPPED else EngineRunState.ERROR,
                serverId = server.id,
                serverName = server.name,
                detail = when {
                    forceStopped.get() -> resString(Res.string.engine_force_stopped)
                    expectedStop -> resString(Res.string.engine_stopped_exit, exitCode)
                    else -> resString(Res.string.engine_exited_with_code, exitCode)
                },
                lastExitCode = exitCode,
            )
            appendLine("[Pocket Hoster] ${resString(Res.string.dengl_process_exited, exitCode)}", isError = !expectedStop, scope = scope)
        } catch (err: Throwable) {
            val msg = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
            failStart(server, msg)
        } finally {
            monitorStop.set(true)
            telemetryThread?.interrupt()
            stopFrpTunnel()
            val finishedSync = activeSyncSession
            activeSyncSession = null
            if (finishedSync != null && syncCoordinator != null) {
                syncCoordinator.uploadWorldAndMods(finishedSync, includeMods = true) { msg, err ->
                    appendLine(msg, isError = err, scope = scope)
                }
                syncCoordinator.releaseSession(finishedSync) { msg, err ->
                    appendLine(msg, isError = err, scope = scope)
                }
            }
            runCatching { gameStdin?.close() }
            gameStdin = null
            gameProcess = null
            closeLogFile()
            running.set(false)
        }
    }

    /** Windows: the Job Object cap. Linux: checks that systemd really set the quota. Never blocks the console. */
    private fun applyCpuLimitAfterStart(proc: Process, percent: Int, cores: Int, method: DesktopCpuLimitMethod, scope: String) {
        when (method) {
            DesktopCpuLimitMethod.WINDOWS_JOB -> Thread({
                val pid = runCatching { proc.pid() }.getOrNull() ?: return@Thread
                val error = DesktopCpuLimiter.applyWindowsJob(pid, percent)
                if (error == null) {
                    appendLine("[Pocket Hoster] ${resString(Res.string.dengl_cpu_limit_windows, percent, cores)}", scope = scope)
                } else {
                    appendLine("[Pocket Hoster] ${resString(Res.string.dengl_cpu_limit_failed, error)}", isError = true, scope = scope)
                }
            }, "desktop-cpu-limit").apply {
                isDaemon = true
                start()
            }
            DesktopCpuLimitMethod.SYSTEMD_SCOPE -> {
                val pid = runCatching { proc.pid() }.getOrNull() ?: return
                if (DesktopCpuLimiter.systemdQuotaApplied(pid) == false) {
                    appendLine("[Pocket Hoster] ${resString(Res.string.dengl_cpu_limit_not_enforced)}", isError = true, scope = scope)
                }
            }
            else -> Unit
        }
    }

    private fun startTelemetryThread(server: ServerConfig, scope: String): Thread {
        monitorStop = AtomicBoolean(false)
        val stopFlag = monitorStop
        val limitMb = server.memoryLimitMb ?: 0
        // Live CPU use of the server's process tree, as a percent of the whole PC.
        val cpuMeter = CpuUsageMeter(DesktopCpuLimiter.coreCount)
        cpuMeter.reset(System.nanoTime(), DesktopCpuLimiter.processTreeCpuNanos(gameProcess))
        return Thread({
            while (!stopFlag.get() && running.get() && !forceStopped.get()) {
                val pollMs = when {
                    lowPowerPolling -> 30_000L
                    paths.os == DesktopOs.WINDOWS -> 15_000L
                    else -> 6_000L
                }
                try {
                    Thread.sleep(pollMs)
                } catch (_: InterruptedException) {
                    break
                }
                if (stopFlag.get() || !running.get()) break
                cpuMeter.sample(System.nanoTime(), DesktopCpuLimiter.processTreeCpuNanos(gameProcess))?.let { pct ->
                    _state.value = _state.value.copy(cpuPercent = pct)
                }
                val rss = DesktopTelemetry.readProcessTreeRssBytes(gameProcess, paths.os) +
                    DesktopTelemetry.readProcessTreeRssBytes(frpProcess, paths.os)
                if (rss > 0L) {
                    _state.value = _state.value.copy(rssBytes = rss, memoryLimitMb = limitMb)
                    if (_state.value.runState == EngineRunState.RUNNING &&
                        lowMemoryGuard.evaluate(rss, limitMb, System.currentTimeMillis())
                    ) {
                        appendLine(
                            "[Pocket Hoster] ${resString(Res.string.dengl_high_ram, rss / (1024L * 1024L), limitMb)}",
                            isError = true,
                            scope = scope,
                        )
                        writeStdin("save")
                    }
                }
                val syncSess = activeSyncSession
                if (syncSess != null && syncCoordinator != null && _state.value.runState == EngineRunState.RUNNING) {
                    val dueUpload = syncCoordinator.heartbeatAndCheckPeriodicUpload(
                        session = syncSess,
                        publicAddress = _state.value.publicAddress,
                    ) { msg, err -> appendLine(msg, isError = err, scope = scope) }
                    if (dueUpload) {
                        writeStdin("save")
                        runCatching { Thread.sleep(3_000L) }
                        syncCoordinator.uploadWorldAndMods(syncSess, includeMods = false) { msg, err ->
                            appendLine(msg, isError = err, scope = scope)
                        }
                    }
                }
            }
        }, "desktop-telemetry-${server.id.take(8)}").apply {
            isDaemon = true
            start()
        }
    }

    private fun isServerReadyLine(line: String): Boolean {
        val trimmed = line.trim().trimStart('\uFEFF', ':', ' ')
        return TerrariaConsoleText.isReadyLine(trimmed) ||
            trimmed.equals("Server started", ignoreCase = true) ||
            trimmed.contains("Server started", ignoreCase = true) ||
            trimmed.contains("Type 'help' for a list of commands", ignoreCase = true)
    }

    private fun startFrpTunnelAsync(server: ServerConfig, scope: String, portOverride: Int, attempt: Int) {
        val endpoint = "${FreeFrpRelay.HOST}:$portOverride"
        Thread({
            try {
                if (!installers.isFrpcInstalled()) {
                    appendLine("[frpc] ${resString(Res.string.dengl_downloading_frpc, paths.os.displayName)}", scope = scope)
                }
                val frpcBin = installers.ensureFrpc { p ->
                    if (p.bytesTotal > 0L) {
                        val pct = ((p.bytesDone * 100L) / p.bytesTotal).toInt().coerceIn(0, 100)
                        appendLine("[frpc] ${resString(Res.string.dengl_downloading_frpc_pct, pct)}", scope = scope)
                    }
                }
                if (!running.get() || stopRequested.get()) return@Thread

                val runDir = paths.frpRunDir(server.id).apply { mkdirs() }
                val cfgFile = File(runDir, "frpc.toml")
                cfgFile.writeText(FrpcConfigText.build(server, port = portOverride), Charsets.UTF_8)
                if (paths.os != DesktopOs.WINDOWS) {
                    cfgFile.setReadable(false, false); cfgFile.setReadable(true, true)
                    cfgFile.setWritable(false, false); cfgFile.setWritable(true, true)
                }
                activeFrpConfigFile = cfgFile

                _state.value = _state.value.copy(
                    publicAddress = endpoint,
                    tunnelState = "CONNECTING",
                    tunnelDetail = resString(Res.string.engine_tunnel_connecting, endpoint),
                )

                val spec = DesktopLaunchBuilder.buildFrpcLaunch(frpcBin, cfgFile)
                appendLine("[Pocket Hoster] ${resString(Res.string.dengl_tunnel_connecting, endpoint)}", scope = scope)
                val proc = ProcessBuilder(spec.command)
                    .directory(spec.workingDir)
                    .redirectErrorStream(true)
                    .start()
                frpProcess = proc

                var loggedIn = false
                proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (raw in lines) {
                        val line = FrpLogParser.stripAnsi(raw).trim()
                        if (line.isEmpty()) continue
                        val event = FrpLogParser.parse(line)
                        appendLine("[frpc] $line", isError = event is FrpLogEvent.Error, scope = scope)
                        when {
                            event == FrpLogEvent.LoggedIn -> loggedIn = true
                            event == FrpLogEvent.ProxyStarted -> {
                                val cur = _state.value
                                _state.value = cur.copy(
                                    publicAddress = endpoint,
                                    tunnelState = "CONNECTED",
                                    tunnelDetail = resString(Res.string.engine_public_ip_active, endpoint),
                                    detail = if (cur.runState == EngineRunState.RUNNING) resString(Res.string.engine_running_public_ip, endpoint) else cur.detail,
                                )
                                appendLine("[Pocket Hoster] ${resString(Res.string.dengl_public_ip_active, endpoint)}", scope = scope)
                            }
                            event.isSessionLost(loggedIn) -> {
                                _state.value = _state.value.copy(tunnelState = "ERROR", tunnelDetail = frpRelayDroppedDetail())
                                appendLine("[Pocket Hoster] ${frpRelayDroppedDetail()}", isError = true, scope = scope)
                                killProcessTree(proc)
                                break
                            }
                            event is FrpLogEvent.Error -> {
                                if (event.portInUse && attempt < MAX_FRP_REROLLS && running.get() && !stopRequested.get()) {
                                    val nextPort = PublicIpPorts.pickNonRoundPort(FreeFrpRelay.PORT_RANGE)
                                    appendLine(
                                        "[Pocket Hoster] ${resString(Res.string.dengl_relay_port_retry, portOverride, FreeFrpRelay.HOST, nextPort)}",
                                        scope = scope,
                                    )
                                    killProcessTree(proc)
                                    startFrpTunnelAsync(server, scope, portOverride = nextPort, attempt = attempt + 1)
                                    break
                                }
                                _state.value = _state.value.copy(tunnelState = "ERROR", tunnelDetail = event.detail)
                                appendLine("[Pocket Hoster] ${resString(Res.string.dengl_tunnel_error, event.detail)}", isError = true, scope = scope)
                            }
                        }
                    }
                }
            } catch (err: Throwable) {
                val msg = err.message ?: err.javaClass.simpleName
                _state.value = _state.value.copy(tunnelState = "ERROR", tunnelDetail = msg)
                appendLine("[Pocket Hoster] ${resString(Res.string.dengl_tunnel_unavailable, msg)}", isError = true, scope = scope)
            }
        }, "desktop-frpc-${server.id.take(8)}").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopFrpTunnel() {
        val proc = frpProcess
        frpProcess = null
        killProcessTree(proc)
        runCatching { activeFrpConfigFile?.delete() }
        activeFrpConfigFile = null
    }

    private fun failStart(server: ServerConfig, reason: String) {
        appendLine("[Pocket Hoster] $reason", isError = true, scope = server.id)
        _state.value = EngineState(
            runState = EngineRunState.ERROR,
            serverId = server.id,
            serverName = server.name,
            detail = reason,
        )
    }

    private fun writeStdin(line: String): Boolean {
        val writer = gameStdin ?: return false
        return runCatching {
            synchronized(writer) {
                writer.write(line)
                writer.write(if (paths.os == DesktopOs.WINDOWS) "\r\n" else "\n")
                writer.flush()
            }
            true
        }.getOrDefault(false)
    }

    private fun killProcessTree(proc: Process?) {
        if (proc == null) return
        runCatching {
            proc.toHandle().descendants().forEach { child ->
                runCatching { child.destroyForcibly() }
            }
        }
        runCatching { proc.destroyForcibly() }
    }

    private fun appendLine(text: String, isError: Boolean = false, scope: String? = null) {
        val stamp = synchronized(timeFormat) { timeFormat.format(Date()) }
        val entry = EngineConsoleLine(timestamp = stamp, text = text, isError = isError, scope = scope)
        synchronized(lock) {
            _console.value = ConsoleLog.append(_console.value, entry, MAX_CONSOLE_LINES)
            runCatching {
                latestLogWriter?.let { w ->
                    w.write("[$stamp] $text")
                    w.newLine()
                    w.flush()
                }
            }
        }
    }

    private fun openLogFile(file: File) {
        synchronized(lock) {
            runCatching { latestLogWriter?.close() }
            latestLogWriter = runCatching {
                file.parentFile?.mkdirs()
                BufferedWriter(OutputStreamWriter(file.outputStream(), Charsets.UTF_8))
            }.getOrNull()
        }
    }

    private fun closeLogFile() {
        synchronized(lock) {
            runCatching { latestLogWriter?.close() }
            latestLogWriter = null
        }
    }

    companion object {
        private const val MAX_CONSOLE_LINES = 1000
        private const val MAX_FRP_REROLLS = 3
    }
}
