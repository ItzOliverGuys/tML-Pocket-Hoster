package com.tml.pockethoster.linux

import com.tml.pockethoster.domain.CpuUsage
import java.io.File

/**
 * Live CPU usage of the PRoot server tree on the phone, from /proc, for
 * [com.tml.pockethoster.domain.CpuUsageMeter]. The /proc and /sys roots are parameters so it is
 * unit-tested on the JVM.
 */
object ServerCpuUsage {
    /**
     * How many cores the phone has: the kernel's `possible` list (else `present`), since
     * availableProcessors() counts only the cores online right now (phones park cores); the JVM's
     * count is the fallback when /sys cannot be read.
     */
    fun deviceCoreCount(sys: File = File("/sys/devices/system/cpu")): Int {
        val listed = listOf("possible", "present").firstNotNullOfOrNull { name ->
            runCatching { parseCpuListCount(File(sys, name).readText()) }.getOrNull()?.takeIf { it > 0 }
        }
        return listed ?: Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    }

    /** How many CPUs a kernel CPU list names ("0-3,5,7-8" = 7); 0 when it names none. */
    fun parseCpuListCount(text: String): Int {
        val cpus = HashSet<Int>()
        text.trim().split(',').forEach { part ->
            val p = part.trim()
            if (p.isEmpty()) return@forEach
            val dash = p.indexOf('-')
            if (dash < 0) {
                p.toIntOrNull()?.takeIf { it >= 0 }?.let { cpus += it }
            } else {
                val a = p.substring(0, dash).trim().toIntOrNull() ?: return@forEach
                val b = p.substring(dash + 1).trim().toIntOrNull() ?: return@forEach
                if (a in 0..b && b - a <= 4096) (a..b).forEach { cpus += it }
            }
        }
        return cpus.size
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
            CpuUsage.parseProcStatCpuTicks(line)?.let { out[pid.toLong()] = it }
        }
        return out
    }
}
