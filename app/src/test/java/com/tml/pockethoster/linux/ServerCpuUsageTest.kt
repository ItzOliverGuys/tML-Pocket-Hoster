package com.tml.pockethoster.linux

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ServerCpuUsageTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun coreCountComesFromTheKernelsCpuList() {
        assertEquals(7, ServerCpuUsage.parseCpuListCount("0-3,5,7-8\n"))
        assertEquals(1, ServerCpuUsage.parseCpuListCount("0"))
        assertEquals(0, ServerCpuUsage.parseCpuListCount("junk"))
        val sys = tempFolder.newFolder("sys")
        File(sys, "possible").writeText("0-7\n")
        assertEquals(8, ServerCpuUsage.deviceCoreCount(sys))
        File(sys, "possible").delete()
        File(sys, "present").writeText("0-5\n")
        assertEquals(6, ServerCpuUsage.deviceCoreCount(sys))
    }

    @Test
    fun processTreeCpuTicksAreReadPerProcess() {
        val proc = tempFolder.newFolder("proc")
        fun stat(pid: Int, ppid: Int, utime: Int, stime: Int) {
            File(proc, "$pid").mkdirs()
            File(proc, "$pid/stat").writeText("$pid (proc $pid) S $ppid $pid $pid 0 -1 0 0 0 0 0 $utime $stime 0 0 20 0 1 0 0 0 0\n")
        }
        stat(100, 1, 10, 5)
        stat(101, 100, 200, 20)
        stat(102, 101, 1, 1)
        stat(500, 1, 999, 999)
        assertEquals(mapOf(100L to 15L, 101L to 220L, 102L to 2L), ServerCpuUsage.readProcessTreeCpuTicks(100, proc))
        assertEquals(emptyMap<Long, Long>(), ServerCpuUsage.readProcessTreeCpuTicks(0, proc))
    }
}
