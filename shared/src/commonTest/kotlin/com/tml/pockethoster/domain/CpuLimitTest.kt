package com.tml.pockethoster.domain

import com.tml.pockethoster.storage.ServerProfileCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CpuLimitTest {
    @Test
    fun percentIsNormalizedAndSnapped() {
        assertNull(CpuLimit.normalizePercent(null))
        assertNull(CpuLimit.normalizePercent(100))
        assertNull(CpuLimit.normalizePercent(250))
        assertEquals(10, CpuLimit.normalizePercent(3))
        assertEquals(55, CpuLimit.normalizePercent(55))
        assertEquals(50, CpuLimit.snapPercent(51.9f))
        assertEquals(10, CpuLimit.snapPercent(0f))
        assertEquals(100, CpuLimit.snapPercent(140f))
    }

    @Test
    fun coreMath() {
        assertNull(CpuLimit.normalizeCores(null, 8))
        assertNull(CpuLimit.normalizeCores(8, 8))
        assertNull(CpuLimit.normalizeCores(12, 8))
        assertEquals(1, CpuLimit.normalizeCores(0, 8))
        assertEquals(3, CpuLimit.normalizeCores(3, 8))
        assertEquals(25, CpuLimit.percentOfDevice(2, 8))
        assertEquals(33, CpuLimit.percentOfDevice(2, 6))
        assertEquals(100, CpuLimit.percentOfDevice(8, 8))
        assertEquals(400, CpuLimit.systemdQuotaPercent(50, 8))
        assertEquals(40, CpuLimit.systemdQuotaPercent(10, 4))
        assertEquals(5000, CpuLimit.windowsCpuRate(50))
        assertEquals(10_000, CpuLimit.windowsCpuRate(100))
        assertEquals(4, CpuLimit.coresForPercent(50, 8))
        assertEquals(1, CpuLimit.coresForPercent(10, 4))
        assertEquals(3, CpuLimit.coresForPercent(55, 4))
    }

    @Test
    fun cpuListsAndMasks() {
        assertEquals(listOf(0, 1, 2, 3, 5, 7, 8), CpuLimit.parseCpuList("0-3,5,7-8\n"))
        assertEquals(listOf(0), CpuLimit.parseCpuList("0"))
        assertEquals(emptyList(), CpuLimit.parseCpuList("junk"))
        assertEquals("0-2,5", CpuLimit.formatCpuList(listOf(5, 0, 2, 1)))
        assertEquals("4-7", CpuLimit.formatCpuList(listOf(4, 5, 6, 7)))
        assertEquals("3", CpuLimit.affinityMaskHex(listOf(0, 1)))
        assertEquals("f0", CpuLimit.affinityMaskHex(listOf(4, 5, 6, 7)))
        assertEquals("100", CpuLimit.affinityMaskHex(listOf(8)))
        assertEquals("c0", CpuLimit.affinityMaskHex(listOf(6, 7)))
    }

    @Test
    fun pickCoresPrefersAllowedOnlineFastCores() {
        val cpus = (0..7).toList()
        // No extra information: the highest-numbered cores.
        assertEquals(listOf(6, 7), CpuLimit.pickCores(2, cpus))
        // The fastest by max frequency.
        val freq = mapOf(0 to 1_800_000L, 1 to 1_800_000L, 2 to 1_800_000L, 3 to 1_800_000L, 4 to 2_400_000L, 5 to 2_400_000L, 6 to 2_400_000L, 7 to 3_000_000L)
        assertEquals(listOf(6, 7), CpuLimit.pickCores(2, cpus, maxFreqKhz = freq))
        // Core 7 may not be used by this app now: the next fastest allowed ones.
        assertEquals(listOf(5, 6), CpuLimit.pickCores(2, cpus, allowed = (0..6).toSet(), maxFreqKhz = freq))
        // Offline cores go last.
        assertEquals(listOf(1), CpuLimit.pickCores(1, (0..3).toList(), online = setOf(0, 1)))
        assertEquals(cpus, CpuLimit.pickCores(99, cpus))
    }

    @Test
    fun procStatTicksAreParsed() {
        val line = "1234 (dotnet (srv) x) S 1 1234 1234 0 -1 4194560 100 0 0 0 250 50 0 0 20 0 30 0 12345 1000 200 18446744073709551615"
        assertEquals(300L, CpuLimit.parseProcStatCpuTicks(line))
        assertNull(CpuLimit.parseProcStatCpuTicks("garbage"))
        assertNull(CpuLimit.parseProcStatCpuTicks("1 (a) S 1 2"))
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
        assertEquals(0f, CpuLimit.usagePercent(1.0, 0.0, 4))
    }

    @Test
    fun profileKeepsTheCpuLimits() {
        val server = ServerConfig(
            id = "abc",
            name = "Srv",
            software = ServerSoftware.TERRARIA,
            version = "1.4.4.9",
            world = WorldSettings("World", WorldSize.SMALL, WorldDifficulty.NORMAL, "", 8, 7777),
            createdAt = 1L,
            cpuLimitPercent = 40,
            cpuCoreLimit = 2,
        )
        val back = ServerProfileCodec.decode(ServerProfileCodec.encode(server), "abc")
        assertEquals(40, back?.cpuLimitPercent)
        assertEquals(2, back?.cpuCoreLimit)
        val none = ServerProfileCodec.decode(ServerProfileCodec.encode(server.copy(cpuLimitPercent = null, cpuCoreLimit = null)), "abc")
        assertNull(none?.cpuLimitPercent)
        assertNull(none?.cpuCoreLimit)
        assertTrue(ServerProfileCodec.encode(server.copy(cpuLimitPercent = null)).contains("cpuCoreLimit=2"))
    }
}
