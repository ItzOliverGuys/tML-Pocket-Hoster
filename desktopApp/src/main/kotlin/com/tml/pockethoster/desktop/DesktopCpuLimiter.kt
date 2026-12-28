package com.tml.pockethoster.desktop

import com.tml.pockethoster.domain.CpuLimit
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/** How this PC can hold a server to its CPU limit. */
enum class DesktopCpuLimitMethod {
    /** Windows 8+: a Job Object with a hard CPU rate cap, set up through Windows PowerShell. */
    WINDOWS_JOB,

    /** Linux with a systemd user manager that may use the cpu controller: `systemd-run --scope -p CPUQuota=`. */
    SYSTEMD_SCOPE,

    /** Linux without that: CPU affinity to whole cores with util-linux `taskset` (rounded up). */
    TASKSET,

    /** Nothing usable was found; the limit is shown as unavailable instead of being faked. */
    UNAVAILABLE,
}

/**
 * The PC side of the per-server CPU limit ([com.tml.pockethoster.domain.ServerConfig.cpuLimitPercent])
 * and the live CPU usage readout.
 *
 * - Windows: after the server starts, a short Windows PowerShell script (C# P/Invoke through
 *   Add-Type, no extra dependency in the app) creates a Job Object with
 *   `JOBOBJECT_CPU_RATE_CONTROL_INFORMATION` (ENABLE | HARD_CAP, CpuRate = percent × 100) and puts
 *   the server process in it. The job outlives the script while the server is in it, and child
 *   processes the server starts join it too.
 * - Linux: the server command is prefixed with `systemd-run --user --scope --quiet -p CPUQuota=N%`
 *   (N = percent × cores; systemd execs the server in place, so its pid is unchanged) when the user
 *   manager has the cpu controller; otherwise with `taskset -c <cpus>` for the whole cores that
 *   cover the percent.
 *
 * Pure parts (command building, probing helpers' parsing) are unit-tested.
 */
object DesktopCpuLimiter {
    /** Logical cores the JVM may use (the machine's, unless the app itself was limited). */
    val coreCount: Int by lazy { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }

    @Volatile private var cached: Pair<DesktopOs, DesktopCpuLimitMethod>? = null

    /** The method for [os], probed once per app session (a few short process starts on Linux). */
    @Synchronized
    fun method(os: DesktopOs): DesktopCpuLimitMethod {
        cached?.takeIf { it.first == os }?.let { return it.second }
        val m = runCatching { detect(os) }.getOrDefault(DesktopCpuLimitMethod.UNAVAILABLE)
        cached = os to m
        return m
    }

    private fun detect(os: DesktopOs): DesktopCpuLimitMethod = when (os) {
        DesktopOs.WINDOWS -> if (windowsPowerShell() != null && windowsSupportsCpuRate()) DesktopCpuLimitMethod.WINDOWS_JOB else DesktopCpuLimitMethod.UNAVAILABLE
        DesktopOs.LINUX -> when {
            linuxSystemdQuotaUsable() -> DesktopCpuLimitMethod.SYSTEMD_SCOPE
            commandSucceeds(listOf("taskset", "-c", "0", "true")) -> DesktopCpuLimitMethod.TASKSET
            else -> DesktopCpuLimitMethod.UNAVAILABLE
        }
        DesktopOs.MACOS -> DesktopCpuLimitMethod.UNAVAILABLE
    }

    /** CPU rate control exists from Windows 8 / Server 2012 (NT 6.2). */
    private fun windowsSupportsCpuRate(version: String = System.getProperty("os.version").orEmpty()): Boolean {
        val parts = version.split('.')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return true
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return major > 6 || (major == 6 && minor >= 2)
    }

    fun windowsPowerShell(): File? {
        val root = System.getenv("SystemRoot") ?: System.getenv("windir") ?: "C:\\Windows"
        return File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe").takeIf { it.isFile }
    }

    private fun linuxSystemdQuotaUsable(): Boolean {
        if (!commandSucceeds(listOf("systemd-run", "--version"))) return false
        val uid = runCatching { parseUid(File("/proc/self/status").readText()) }.getOrNull() ?: return false
        val controllers = File("/sys/fs/cgroup/user.slice/user-$uid.slice/user@$uid.service/cgroup.controllers")
        if (!hasCpuController(runCatching { controllers.readText() }.getOrNull())) return false
        return commandSucceeds(listOf("systemd-run", "--user", "--scope", "--quiet", "-p", "CPUQuota=50%", "true"))
    }

    /** The real uid from the text of /proc/self/status ("Uid:\t1000\t1000\t1000\t1000"). */
    fun parseUid(statusText: String): Int? = statusText.lineSequence()
        .firstOrNull { it.startsWith("Uid:") }
        ?.removePrefix("Uid:")?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.toIntOrNull()

    /** True when a cgroup v2 `cgroup.controllers` text lists the cpu controller. */
    fun hasCpuController(controllersText: String?): Boolean =
        controllersText?.trim()?.split(Regex("\\s+"))?.contains("cpu") == true

    private fun commandSucceeds(command: List<String>): Boolean = runCatching {
        val p = ProcessBuilder(command).redirectErrorStream(true).start()
        p.outputStream.close()
        p.inputStream.use { it.readBytes() }
        if (!p.waitFor(5, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            false
        } else {
            p.exitValue() == 0
        }
    }.getOrDefault(false)

    /**
     * The command that starts the server with the limit on Linux: [command] prefixed for
     * [method], or unchanged when there is no limit or nothing to prefix (Windows limits after start).
     */
    fun wrapCommand(
        command: List<String>,
        percent: Int?,
        method: DesktopCpuLimitMethod,
        cores: Int,
        tasksetCpus: List<Int> = emptyList(),
    ): List<String> {
        val pct = CpuLimit.normalizePercent(percent) ?: return command
        return when (method) {
            DesktopCpuLimitMethod.SYSTEMD_SCOPE -> listOf(
                "systemd-run", "--user", "--scope", "--quiet",
                "-p", "CPUQuota=${CpuLimit.systemdQuotaPercent(pct, cores)}%",
                "--",
            ) + command
            DesktopCpuLimitMethod.TASKSET -> {
                if (tasksetCpus.isEmpty()) command else listOf("taskset", "-c", CpuLimit.formatCpuList(tasksetCpus)) + command
            }
            else -> command
        }
    }

    /** The cores the taskset fallback pins [percent] of the CPU to (Linux; see [CpuLimit.pickCores]). */
    fun tasksetCpus(percent: Int, cores: Int): List<Int> {
        val allowed = runCatching {
            File("/proc/self/status").readLines().firstOrNull { it.startsWith("Cpus_allowed_list:") }
                ?.substringAfter(':')?.let(CpuLimit::parseCpuList)
        }.getOrNull().orEmpty()
        val online = runCatching { CpuLimit.parseCpuList(File("/sys/devices/system/cpu/online").readText()) }.getOrNull().orEmpty()
        val candidates = allowed.ifEmpty { online }.ifEmpty { (0 until cores).toList() }
        return CpuLimit.pickCores(CpuLimit.coresForPercent(percent, candidates.size), candidates, online = online.toSet().takeIf { it.isNotEmpty() })
    }

    /**
     * The Windows PowerShell script that puts process [pid] in a new Job Object with a hard CPU cap
     * of [cpuRate] (hundredths of a percent of all processors). It prints `ok`, or `error <step>
     * <Win32 error>`.
     */
    fun windowsJobScript(pid: Long, cpuRate: Int): String = """
        ${'$'}ErrorActionPreference = 'Stop'
        Add-Type -TypeDefinition @'
        using System;
        using System.Runtime.InteropServices;
        public static class PocketHosterCpuJob {
            [StructLayout(LayoutKind.Sequential)]
            public struct CpuRateInfo { public uint ControlFlags; public uint CpuRate; }
            [DllImport("kernel32.dll", SetLastError = true, CharSet = CharSet.Unicode)]
            static extern IntPtr CreateJobObjectW(IntPtr attributes, string name);
            [DllImport("kernel32.dll", SetLastError = true)]
            static extern bool SetInformationJobObject(IntPtr job, int infoClass, ref CpuRateInfo info, uint length);
            [DllImport("kernel32.dll", SetLastError = true)]
            static extern IntPtr OpenProcess(uint access, bool inherit, uint pid);
            [DllImport("kernel32.dll", SetLastError = true)]
            static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
            [DllImport("kernel32.dll", SetLastError = true)]
            static extern bool CloseHandle(IntPtr handle);
            public static string Apply(uint pid, uint rate) {
                IntPtr job = CreateJobObjectW(IntPtr.Zero, null);
                if (job == IntPtr.Zero) return "error create " + Marshal.GetLastWin32Error();
                CpuRateInfo info = new CpuRateInfo();
                info.ControlFlags = 0x1 | 0x4;
                info.CpuRate = rate;
                if (!SetInformationJobObject(job, 15, ref info, (uint)Marshal.SizeOf(typeof(CpuRateInfo)))) return "error limit " + Marshal.GetLastWin32Error();
                IntPtr process = OpenProcess(0x0100 | 0x0001, false, pid);
                if (process == IntPtr.Zero) return "error open " + Marshal.GetLastWin32Error();
                bool ok = AssignProcessToJobObject(job, process);
                int err = Marshal.GetLastWin32Error();
                CloseHandle(process);
                CloseHandle(job);
                return ok ? "ok" : "error assign " + err;
            }
        }
        '@
        [PocketHosterCpuJob]::Apply($pid, $cpuRate)
    """.trimIndent()

    /**
     * Puts [pid] under a hard cap of [percent] of the CPU (Windows). Null on success, else a short
     * reason. Blocks for the PowerShell start (a second or two); call off the UI thread.
     */
    fun applyWindowsJob(pid: Long, percent: Int): String? {
        val ps = windowsPowerShell() ?: return "powershell.exe not found"
        val script = windowsJobScript(pid, CpuLimit.windowsCpuRate(percent))
        val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
        return runCatching {
            val p = ProcessBuilder(ps.absolutePath, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
                .redirectErrorStream(true)
                .start()
            p.outputStream.close()
            val out = p.inputStream.bufferedReader().use { it.readText() }
            if (!p.waitFor(30, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                return "PowerShell timed out"
            }
            val last = out.lineSequence().map { it.trim() }.lastOrNull { it.isNotEmpty() }.orEmpty()
            if (last == "ok") null else last.ifEmpty { "PowerShell exit ${p.exitValue()}" }.take(200)
        }.getOrElse { it.message ?: it.javaClass.simpleName }
    }

    /**
     * Whether systemd applied the quota to the server [pid] (Linux): its cgroup's `cpu.max` holds a
     * number, not `max`. Null when it cannot be read.
     */
    fun systemdQuotaApplied(pid: Long): Boolean? = runCatching {
        val path = parseCgroupV2Path(File("/proc/$pid/cgroup").readText()) ?: return null
        val cpuMax = File("/sys/fs/cgroup$path/cpu.max")
        if (!cpuMax.isFile) return false
        isQuotaSet(cpuMax.readText())
    }.getOrNull()

    /** The cgroup v2 path from the text of /proc/<pid>/cgroup ("0::/user.slice/…/run-x.scope"). */
    fun parseCgroupV2Path(text: String): String? =
        text.lineSequence().firstOrNull { it.startsWith("0::") }?.removePrefix("0::")?.trim()?.takeIf { it.startsWith("/") }

    /** True when a `cpu.max` text ("40000 100000" or "max 100000") sets a quota. */
    fun isQuotaSet(cpuMaxText: String): Boolean =
        cpuMaxText.trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull() != null

    /** CPU time (ns) of [proc] and every process under it, by pid, for [com.tml.pockethoster.domain.CpuUsageMeter]. */
    fun processTreeCpuNanos(proc: Process?): Map<Long, Long> {
        if (proc == null) return emptyMap()
        val out = HashMap<Long, Long>()
        runCatching {
            val root = proc.toHandle()
            (sequenceOf(root) + root.descendants().iterator().asSequence()).forEach { h ->
                h.info().totalCpuDuration().ifPresent { out[h.pid()] = it.toNanos() }
            }
        }
        return out
    }
}
