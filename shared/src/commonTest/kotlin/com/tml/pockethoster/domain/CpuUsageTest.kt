package com.tml.pockethoster.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CpuUsageTest {
    @Test
    fun procStatTicksAreParsed() {
        val line = "1234 (dotnet (srv) x) S 1 1234 1234 0 -1 4194560 100 0 0 0 250 50 0 0 20 0 30 0 12345 1000 200 18446744073709551615"
        assertEquals(300L, CpuUsage.parseProcStatCpuTicks(line))
        assertNull(CpuUsage.parseProcStatCpuTicks("garbage"))
        assertNull(CpuUsage.parseProcStatCpuTicks("1 (a) S 1 2"))
    }

    @Test
    fun percentOfDevice() {
        assertEquals(50f, CpuUsage.usagePercent(4.0, 1.0, 8))
        assertEquals(100f, CpuUsage.usagePercent(99.0, 1.0, 4))
        assertEquals(0f, CpuUsage.usagePercent(1.0, 0.0, 4))
        assertEquals(0f, CpuUsage.usagePercent(-1.0, 1.0, 4))
    }

    @Test
    fun usageMeterTracksTheTree() {
        val meter = CpuUsageMeter(deviceCores = 4)
        assertNull(meter.sample(0L, mapOf(1L to 0L)))
        // 2 s of CPU in 1 s of wall time on 4 cores = 50 %.
        assertEquals(50f, meter.sample(1_000_000_000L, mapOf(1L to 2_000_000_000L)))
        // Process 1 ended, process 2 is new with 1 s: 25 %.
        assertEquals(25f, meter.sample(2_000_000_000L, mapOf(2L to 1_000_000_000L)))
        // Never above 100 %.
        assertEquals(100f, meter.sample(3_000_000_000L, mapOf(2L to 99_000_000_000L)))
        // A clock that did not move gives no reading.
        assertNull(meter.sample(3_000_000_000L, mapOf(2L to 99_000_000_000L)))
    }
}
