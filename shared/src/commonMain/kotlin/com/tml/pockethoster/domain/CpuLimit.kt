package com.tml.pockethoster.domain

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The per-server CPU limit and CPU usage math, shared by every platform. Pure, so it is unit-tested.
 *
 * How each platform limits a server:
 * - PC: a percent of the whole machine ([ServerConfig.cpuLimitPercent], 10-99; 100 = no limit).
 *   Windows puts the server in a Job Object with a hard CPU rate cap ([windowsCpuRate]); Linux runs
 *   it in a systemd scope with `CPUQuota=` ([systemdQuotaPercent]) or, without one, pins it to
 *   whole cores with taskset ([coresForPercent]).
 * - Android: a number of cores ([ServerConfig.cpuCoreLimit], by CPU affinity on the PRoot process
 *   tree; [pickCores] chooses which).
 * - iOS: a number of worker threads ([ServerConfig.cpuCoreLimit]); approximate, iOS has no hard cap.
 *
 * Usage is shown as a percent of the whole device: CPU time used / (wall time × cores).
 */
object CpuLimit {
    const val MIN_PERCENT = 10
    const val MAX_PERCENT = 100
    const val PERCENT_STEP = 5

    /** A saved percent, or null for no limit (null, 100 or more). Below [MIN_PERCENT] becomes it. */
    fun normalizePercent(percent: Int?): Int? = when {
        percent == null || percent >= MAX_PERCENT -> null
        else -> percent.coerceAtLeast(MIN_PERCENT)
    }

    /** A slider position snapped to [PERCENT_STEP] within [MIN_PERCENT]..[MAX_PERCENT]. */
    fun snapPercent(value: Float): Int =
        ((value / PERCENT_STEP).roundToInt() * PERCENT_STEP).coerceIn(MIN_PERCENT, MAX_PERCENT)

    /** A saved core (or thread) count for a device with [deviceCores], or null for all of them. */
    fun normalizeCores(cores: Int?, deviceCores: Int): Int? {
        val total = deviceCores.coerceAtLeast(1)
        return when {
            cores == null || cores >= total -> null
            else -> cores.coerceAtLeast(1)
        }
    }

    /** [cores] of [deviceCores] as a whole percent of the device (2 of 8 = 25). */
    fun percentOfDevice(cores: Int, deviceCores: Int): Int {
        val total = deviceCores.coerceAtLeast(1)
        return (cores.coerceIn(0, total) * 100.0 / total).roundToInt()
    }

    /**
     * systemd's `CPUQuota=` for [percent] of a machine with [deviceCores]: systemd counts 100% as one
     * whole core, so 50% of 8 cores is `CPUQuota=400%`.
     */
    fun systemdQuotaPercent(percent: Int, deviceCores: Int): Int =
        (percent.coerceIn(1, MAX_PERCENT) * deviceCores.coerceAtLeast(1)).coerceAtLeast(1)

    /**
     * `JOBOBJECT_CPU_RATE_CONTROL_INFORMATION.CpuRate` for [percent]: the share of all processors in
     * hundredths of a percent (1-10000).
     */
    fun windowsCpuRate(percent: Int): Int = (percent.coerceIn(1, MAX_PERCENT) * 100).coerceIn(1, 10_000)

    /** Whole cores that give at least [percent] of [deviceCores] (the taskset fallback rounds up). */
    fun coresForPercent(percent: Int, deviceCores: Int): Int {
        val total = deviceCores.coerceAtLeast(1)
        return ceil(percent.coerceIn(1, MAX_PERCENT) * total / 100.0).toInt().coerceIn(1, total)
    }

    /** Parses a kernel CPU list ("0-3,5,7-8", as in /sys/devices/system/cpu/possible). */
    fun parseCpuList(text: String): List<Int> {
        val out = mutableSetOf<Int>()
        text.trim().split(',').forEach { part ->
            val p = part.trim()
            if (p.isEmpty()) return@forEach
            val dash = p.indexOf('-')
            if (dash < 0) {
                p.toIntOrNull()?.takeIf { it >= 0 }?.let { out += it }
            } else {
                val a = p.substring(0, dash).trim().toIntOrNull() ?: return@forEach
                val b = p.substring(dash + 1).trim().toIntOrNull() ?: return@forEach
                if (a in 0..b && b - a <= 4096) (a..b).forEach { out += it }
            }
        }
        return out.sorted()
    }

    /** The opposite of [parseCpuList]: [0, 1, 2, 5] becomes "0-2,5". */
    fun formatCpuList(cpus: Collection<Int>): String {
        val sorted = cpus.filter { it >= 0 }.distinct().sorted()
        if (sorted.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var start = sorted[0]
        var prev = sorted[0]
        for (i in 1..sorted.size) {
            val cur = sorted.getOrNull(i)
            if (cur != null && cur == prev + 1) {
                prev = cur
                continue
            }
            parts += if (start == prev) "$start" else "$start-$prev"
            if (cur != null) {
                start = cur
                prev = cur
            }
        }
        return parts.joinToString(",")
    }

    /** The CPU affinity mask for [cpus] as hex without a prefix ([0, 1] = "3", [4..7] = "f0"), as taskset takes it. */
    fun affinityMaskHex(cpus: Collection<Int>): String {
        val set = cpus.filter { it >= 0 }.toSet()
        if (set.isEmpty()) return "0"
        val maxCpu = set.max()
        val sb = StringBuilder()
        var nibbleStart = (maxCpu / 4) * 4
        while (nibbleStart >= 0) {
            var nibble = 0
            for (bit in 0 until 4) if ((nibbleStart + bit) in set) nibble = nibble or (1 shl bit)
            sb.append("0123456789abcdef"[nibble])
            nibbleStart -= 4
        }
        return sb.toString().trimStart('0').ifEmpty { "0" }
    }

    /**
     * Which [count] cores of [cpus] a limited server runs on: cores this app may run on now
     * ([allowed], e.g. Cpus_allowed_list) and that are [online] come first, then the fastest by
     * maximum frequency ([maxFreqKhz]), then the highest-numbered (on phones the big cores usually
     * are). Picking from the allowed, online cores keeps the affinity from being refused.
     */
    fun pickCores(
        count: Int,
        cpus: List<Int>,
        allowed: Set<Int>? = null,
        online: Set<Int>? = null,
        maxFreqKhz: Map<Int, Long> = emptyMap(),
    ): List<Int> {
        if (cpus.isEmpty()) return emptyList()
        val n = count.coerceIn(1, cpus.size)
        val ranked = cpus.distinct().sortedWith(
            compareByDescending<Int> { allowed == null || it in allowed }
                .thenByDescending { online == null || it in online }
                .thenByDescending { maxFreqKhz[it] ?: 0L }
                .thenByDescending { it },
        )
        return ranked.take(n).sorted()
    }

    /**
     * user + system CPU time in clock ticks (fields 14 and 15) from the text of /proc/<pid>/stat
     * ("pid (comm) state ppid ..."), or null when it cannot be read. comm may contain spaces and
     * parentheses, so fields are counted after the last ')'.
     */
    fun parseProcStatCpuTicks(statLine: String): Long? {
        val close = statLine.lastIndexOf(')')
        if (close < 0) return null
        val fields = statLine.substring(close + 1).trim().split(' ').filter { it.isNotEmpty() }
        // After ')': state(3) ppid(4) ... utime is field 14 -> index 11, stime field 15 -> index 12.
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
        return CpuLimit.usagePercent(delta / 1e9, (wallNanos - prevWall) / 1e9, deviceCores)
    }
}
