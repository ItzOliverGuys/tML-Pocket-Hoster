package com.tml.pockethoster.desktop

/**
 * Live CPU usage of the server's process tree on PC (Windows and Linux), read through
 * ProcessHandle (GetProcessTimes on Windows, /proc on Linux), for
 * [com.tml.pockethoster.domain.CpuUsageMeter].
 */
object DesktopCpuUsage {
    /** Logical cores the JVM may use; usage is shown as a percent of all of them. */
    val coreCount: Int by lazy { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }

    /** CPU time (ns) of [proc] and every process under it, by pid; empty when it has ended. */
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
