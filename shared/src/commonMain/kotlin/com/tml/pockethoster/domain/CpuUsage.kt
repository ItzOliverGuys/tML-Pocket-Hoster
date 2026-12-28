package com.tml.pockethoster.domain

/**
 * Live CPU usage math for the running server, shared by every platform. Pure, so it is unit-tested.
 * Usage is a percent of the whole device: CPU time used / (wall time × cores).
 */
object CpuUsage {
    /**
     * user + system CPU time in clock ticks (fields 14 and 15) from the text of /proc/<pid>/stat
     * ("pid (comm) state ppid ..."), or null when it cannot be read. comm may contain spaces and
     * parentheses, so fields are counted after the last ')'.
     */
    fun parseProcStatCpuTicks(statLine: String): Long? {
        val close = statLine.lastIndexOf(')')
        if (close < 0) return null
        val fields = statLine.substring(close + 1).trim().split(' ').filter { it.isNotEmpty() }
        // After ')': state is field 3, so utime (field 14) is index 11 and stime (field 15) index 12.
        val utime = fields.getOrNull(11)?.toLongOrNull() ?: return null
        val stime = fields.getOrNull(12)?.toLongOrNull() ?: return null
        return utime + stime
    }

    /** CPU use as a percent of the whole device (0-100). */
    fun usagePercent(cpuSeconds: Double, wallSeconds: Double, deviceCores: Int): Float {
        if (wallSeconds <= 0.0 || cpuSeconds < 0.0) return 0f
        val pct = cpuSeconds / (wallSeconds * deviceCores.coerceAtLeast(1)) * 100.0
        return pct.coerceIn(0.0, 100.0).toFloat()
    }
}

/**
 * Turns CPU time readings of a process tree into a percent of the device. Each [sample] passes the
 * CPU time (nanoseconds) of every process in the tree now, by id; a process that ended since the
 * last sample is left out and a new one counts from zero, so the result never goes negative.
 */
class CpuUsageMeter(private val deviceCores: Int) {
    private var lastWallNanos = -1L
    private var last: Map<Long, Long> = emptyMap()

    /** Starts the measurement at [wallNanos] with the tree's times now (e.g. when the server starts). */
    fun reset(wallNanos: Long = -1L, cpuNanosById: Map<Long, Long> = emptyMap()) {
        lastWallNanos = wallNanos
        last = cpuNanosById
    }

    /** The percent of the device used since the last sample, or null for the first sample. */
    fun sample(wallNanos: Long, cpuNanosById: Map<Long, Long>): Float? {
        val prevWall = lastWallNanos
        val prev = last
        lastWallNanos = wallNanos
        last = cpuNanosById
        if (prevWall < 0L || wallNanos <= prevWall) return null
        var delta = 0L
        cpuNanosById.forEach { (id, now) ->
            val before = prev[id] ?: 0L
            if (now > before) delta += now - before
        }
        return CpuUsage.usagePercent(delta / 1e9, (wallNanos - prevWall) / 1e9, deviceCores)
    }
}
