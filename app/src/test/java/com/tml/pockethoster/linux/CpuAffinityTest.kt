package com.tml.pockethoster.linux

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CpuAffinityTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val base = ProotEnvironment(
        prootBinary = File("/data/app/x/lib/arm64/libproot.so"),
        loaderBinary = File("/data/app/x/lib/arm64/libproot-loader.so"),
        rootfs = File("/data/user/0/com.tml.pockethoster/files/linux/distros/debian-13"),
        tmpDir = File("/data/user/0/com.tml.pockethoster/cache/proot/debian-13"),
    )
    private val serverDir = File("/data/user/0/com.tml.pockethoster/files/servers/abc")
    private val gib = 1024L * 1024 * 1024

    @Test
    fun hostWrapSetsTheShellsAffinityThenExecsProotInPlace() {
        val inv = TerrariaLinuxLaunch.build(base, serverDir, 8 * gib)
        val wrapped = CpuAffinity.wrapHost(inv, listOf(6, 7))
        assertEquals(listOf("/system/bin/sh", "-c", "/system/bin/taskset -p c0 \$\$ >/dev/null 2>&1; exec \"\$@\"", "sh"), wrapped.argv.take(4))
        assertEquals(inv.argv, wrapped.argv.drop(4))
        assertEquals(inv.processEnv, wrapped.processEnv)
        assertEquals(inv.guestCommand, wrapped.guestCommand)
    }

    @Test
    fun guestWrapStartsTheServerWithTheDistributionsTaskset() {
        val inv = TerrariaLinuxLaunch.build(base, serverDir, 8 * gib)
        val wrapped = CpuAffinity.wrapGuest(inv, listOf(4, 5, 6, 7))
        val prefix = listOf("/usr/bin/taskset", "-c", "4-7")
        assertEquals(prefix + TerrariaLinuxLaunch.guestCommand(), wrapped.argv.takeLast(3 + TerrariaLinuxLaunch.guestCommand().size))
        assertEquals(inv.argv.dropLast(TerrariaLinuxLaunch.guestCommand().size), wrapped.argv.dropLast(3 + TerrariaLinuxLaunch.guestCommand().size))
        assertEquals(prefix + inv.guestCommand, wrapped.guestCommand)
        // An invocation whose argv does not end with its guest command is left alone.
        val odd = inv.copy(guestCommand = listOf("nope"))
        assertSame(odd, CpuAffinity.wrapGuest(odd, listOf(1)))
    }

    @Test
    fun coresAndAllowedListsAreReadFromSysAndProc() {
        val sys = tempFolder.newFolder("sys")
        File(sys, "possible").writeText("0-7\n")
        File(sys, "online").writeText("0-7\n")
        (0..7).forEach { cpu ->
            File(sys, "cpu$cpu/cpufreq").mkdirs()
            File(sys, "cpu$cpu/cpufreq/cpuinfo_max_freq").writeText(if (cpu < 4) "1800000\n" else if (cpu < 7) "2400000\n" else "3000000\n")
        }
        val proc = tempFolder.newFolder("proc")
        File(proc, "self").mkdirs()
        File(proc, "self/status").writeText("Name:\tserver\nCpus_allowed:\t7f\nCpus_allowed_list:\t0-6\n")
        assertEquals((0..7).toList(), CpuAffinity.deviceCpus(sys))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), CpuAffinity.allowedCpus("self", proc))
        // The fastest cores the app may use now (7 is not allowed).
        assertEquals(listOf(5, 6), CpuAffinity.chooseCores(2, sys, proc))
        assertNull(CpuAffinity.parseAllowedList("Name:\tx\n"))
    }

    @Test
    fun processTreeCpuTicksAreSummedPerProcess() {
        val proc = tempFolder.newFolder("proc2")
        fun stat(pid: Int, ppid: Int, utime: Int, stime: Int) {
            File(proc, "$pid").mkdirs()
            File(proc, "$pid/stat").writeText("$pid (proc $pid) S $ppid $pid $pid 0 -1 0 0 0 0 0 $utime $stime 0 0 20 0 1 0 0 0 0\n")
        }
        stat(100, 1, 10, 5)
        stat(101, 100, 200, 20)
        stat(102, 101, 1, 1)
        stat(500, 1, 999, 999)
        assertEquals(mapOf(100L to 15L, 101L to 220L, 102L to 2L), CpuAffinity.readProcessTreeCpuTicks(100, proc))
        assertEquals(emptyMap<Long, Long>(), CpuAffinity.readProcessTreeCpuTicks(0, proc))
    }
}
