package com.tml.pockethoster.linux

import com.tml.pockethoster.domain.CpuLimit
import java.io.File

/**
 * The phone side of the per-server CPU limit ([com.tml.pockethoster.domain.ServerConfig.cpuCoreLimit]):
 * the server is held to N cores by CPU affinity on the whole PRoot process tree. No root, no cgroups,
 * no stopping and resuming the process.
 *
 * - Which cores: [CpuLimit.pickCores] — cores this app may run on now and that are online first,
 *   then the fastest by maximum frequency, then the highest-numbered (on phones the big cores).
 * - How: Android's own `taskset` (toybox, /system/bin) sets the affinity of a small shell, which
 *   then execs PRoot in place ([wrapHost]); PRoot and everything it starts inherit it, threads
 *   included, and the pid stays PRoot's. If the phone has no taskset, the distribution's util-linux
 *   `taskset` starts the server inside the guest instead ([wrapGuest]; PRoot itself is then not
 *   limited). If the affinity cannot be set, the server still starts, without a limit.
 *
 * File reading takes the /proc and /sys roots as parameters so it is unit-tested on the JVM.
 */
object CpuAffinity {
    const val HOST_SH = "/system/bin/sh"
    const val HOST_TASKSET = "/system/bin/taskset"
    const val GUEST_TASKSET = "/usr/bin/taskset"

    /** The phone's CPUs (from `possible`, else `present`, else the JVM's count), as CPU numbers. */
    fun deviceCpus(sys: File = File("/sys/devices/system/cpu")): List<Int> {
        val listed = listOf("possible", "present").firstNotNullOfOrNull { name ->
            runCatching { CpuLimit.parseCpuList(File(sys, name).readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }
        }
        // availableProcessors() counts only the cores online right now (phones park cores), so the
        // kernel's list is preferred; the JVM's count is the fallback when /sys cannot be read.
        return listed ?: (0 until Runtime.getRuntime().availableProcessors().coerceAtLeast(1)).toList()
    }

    /** How many cores the phone has. */
    fun deviceCoreCount(sys: File = File("/sys/devices/system/cpu")): Int = deviceCpus(sys).size.coerceAtLeast(1)

    /** CPUs from a `Cpus_allowed_list:` line of /proc/<pid>/status, or null. */
    fun parseAllowedList(statusText: String): List<Int>? =
        statusText.lineSequence().firstOrNull { it.startsWith("Cpus_allowed_list:") }
            ?.substringAfter(':')?.let(CpuLimit::parseCpuList)?.takeIf { it.isNotEmpty() }

    /** The CPUs [pid] may run on now, or null when it cannot be read. */
    fun allowedCpus(pid: String = "self", proc: File = File("/proc")): List<Int>? =
        runCatching { parseAllowedList(File(proc, "$pid/status").readText()) }.getOrNull()

    /** The [count] cores a limited server runs on (see [CpuLimit.pickCores]). */
    fun chooseCores(count: Int, sys: File = File("/sys/devices/system/cpu"), proc: File = File("/proc")): List<Int> {
        val cpus = deviceCpus(sys)
        val online = runCatching { CpuLimit.parseCpuList(File(sys, "online").readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }?.toSet()
        val allowed = allowedCpus("self", proc)?.toSet()
        val freq = cpus.mapNotNull { cpu ->
            runCatching { File(sys, "cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()?.let { cpu to it }
        }.toMap()
        return CpuLimit.pickCores(count, cpus, allowed, online, freq)
    }

    /** True when the phone has its own taskset (toybox). */
    fun hostTasksetAvailable(): Boolean = File(HOST_TASKSET).let { it.isFile && it.canExecute() }

    /** True when the distribution in [rootfs] has util-linux taskset. */
    fun guestTasksetAvailable(rootfs: File): Boolean =
        File(rootfs, GUEST_TASKSET.removePrefix("/")).exists() || File(rootfs, "bin/taskset").exists()

    /**
     * [invocation] started through a shell that first sets its own CPU affinity to [cpus] with the
     * phone's taskset, then execs PRoot (same pid). A failed taskset is ignored, so the server starts
     * either way.
     */
    fun wrapHost(invocation: ProotInvocation, cpus: List<Int>): ProotInvocation {
        val mask = CpuLimit.affinityMaskHex(cpus)
        val script = "$HOST_TASKSET -p $mask \$\$ >/dev/null 2>&1; exec \"\$@\""
        return invocation.copy(argv = listOf(HOST_SH, "-c", script, "sh") + invocation.argv)
    }

    /** [invocation] with the guest command started by the distribution's taskset on [cpus]. */
    fun wrapGuest(invocation: ProotInvocation, cpus: List<Int>): ProotInvocation {
        val n = invocation.guestCommand.size
        if (n == 0 || invocation.argv.size < n || invocation.argv.takeLast(n) != invocation.guestCommand) return invocation
        val prefix = listOf(GUEST_TASKSET, "-c", CpuLimit.formatCpuList(cpus))
        return invocation.copy(
            argv = invocation.argv.dropLast(n) + prefix + invocation.guestCommand,
            guestCommand = prefix + invocation.guestCommand,
        )
    }

    /**
     * CPU time (clock ticks) of [rootPid] and every process under it, by pid, from /proc/<pid>/stat.
     * Empty when the process has ended.
     */
    fun readProcessTreeCpuTicks(rootPid: Int, proc: File = File("/proc")): Map<Long, Long> {
        if (rootPid <= 0) return emptyMap()
        val pids = buildSet {
            add(rootPid)
            addAll(ProcessTree.descendants(rootPid, ProcessTree.snapshot(proc)))
        }
        val out = HashMap<Long, Long>()
        for (pid in pids) {
            val line = runCatching { File(proc, "$pid/stat").readText() }.getOrNull() ?: continue
            CpuLimit.parseProcStatCpuTicks(line)?.let { out[pid.toLong()] = it }
        }
        return out
    }
}
