@file:OptIn(ExperimentalForeignApi::class)

package com.tml.pockethoster.engine

import com.tml.pockethoster.mono.native.tph_cpu_count
import com.tml.pockethoster.mono.native.tph_monotonic_ns
import com.tml.pockethoster.mono.native.tph_process_cpu_ns
import kotlinx.cinterop.ExperimentalForeignApi

/**
 * The device's CPU for the live CPU usage readout on iOS (the C shim in mono.def). The server runs
 * inside the app, so its usage is the app process's CPU time.
 */
object DarwinCpu {
    /** Logical CPU cores of the device. */
    val coreCount: Int get() = tph_cpu_count().coerceAtLeast(1)

    /** CPU time (ns) the whole app process has used so far; negative when it cannot be read. */
    fun processCpuNanos(): Long = tph_process_cpu_ns()

    /** A monotonic clock (ns). */
    fun monotonicNanos(): Long = tph_monotonic_ns()
}
