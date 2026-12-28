@file:OptIn(ExperimentalForeignApi::class)

package com.tml.pockethoster.engine

import com.tml.pockethoster.mono.native.tph_cpu_count
import com.tml.pockethoster.mono.native.tph_monotonic_ns
import com.tml.pockethoster.mono.native.tph_process_cpu_ns
import com.tml.pockethoster.mono.native.tph_set_thread_qos_utility
import kotlinx.cinterop.ExperimentalForeignApi

/**
 * The device's CPU as the per-server CPU limit sees it on iOS (the C shim in mono.def). The limit
 * itself is approximate: iOS has no hard cap for one part of an app, so the server gets fewer
 * worker threads (the runtime's processor count and thread pool) and a lower thread priority.
 */
object DarwinCpu {
    /** Logical CPU cores of the device. */
    val coreCount: Int get() = tph_cpu_count().coerceAtLeast(1)

    /** CPU time (ns) the whole app process has used so far; negative when it cannot be read. */
    fun processCpuNanos(): Long = tph_process_cpu_ns()

    /** A monotonic clock (ns). */
    fun monotonicNanos(): Long = tph_monotonic_ns()

    /** Lowers the calling thread to utility QoS; true on success. */
    fun lowerCurrentThreadToUtility(): Boolean = tph_set_thread_qos_utility() == 0
}
