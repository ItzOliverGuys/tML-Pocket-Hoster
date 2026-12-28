package com.tml.pockethoster.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopCpuLimiterTest {
    private val server = listOf("/opt/dotnet/dotnet", "tModLoader.dll", "-server")

    @Test
    fun systemdWrapsTheCommandWithAQuotaForAllCores() {
        val cmd = DesktopCpuLimiter.wrapCommand(server, 50, DesktopCpuLimitMethod.SYSTEMD_SCOPE, cores = 8)
        assertEquals(
            listOf("systemd-run", "--user", "--scope", "--quiet", "-p", "CPUQuota=400%", "--") + server,
            cmd,
        )
    }

    @Test
    fun tasksetPinsToTheChosenCores() {
        val cmd = DesktopCpuLimiter.wrapCommand(server, 30, DesktopCpuLimitMethod.TASKSET, cores = 8, tasksetCpus = listOf(5, 6, 7))
        assertEquals(listOf("taskset", "-c", "5-7") + server, cmd)
    }

    @Test
    fun noLimitOrNoMethodLeavesTheCommandAlone() {
        assertEquals(server, DesktopCpuLimiter.wrapCommand(server, null, DesktopCpuLimitMethod.SYSTEMD_SCOPE, cores = 8))
        assertEquals(server, DesktopCpuLimiter.wrapCommand(server, 100, DesktopCpuLimitMethod.SYSTEMD_SCOPE, cores = 8))
        assertEquals(server, DesktopCpuLimiter.wrapCommand(server, 50, DesktopCpuLimitMethod.WINDOWS_JOB, cores = 8))
        assertEquals(server, DesktopCpuLimiter.wrapCommand(server, 50, DesktopCpuLimitMethod.UNAVAILABLE, cores = 8))
        assertEquals(server, DesktopCpuLimiter.wrapCommand(server, 50, DesktopCpuLimitMethod.TASKSET, cores = 8))
    }

    @Test
    fun linuxProbeParsing() {
        assertEquals(1000, DesktopCpuLimiter.parseUid("Name:\tjava\nUid:\t1000\t1000\t1000\t1000\nGid:\t1000\n"))
        assertNull(DesktopCpuLimiter.parseUid("Name:\tjava\n"))
        assertTrue(DesktopCpuLimiter.hasCpuController("cpuset cpu io memory pids\n"))
        assertFalse(DesktopCpuLimiter.hasCpuController("cpuset io memory pids"))
        assertFalse(DesktopCpuLimiter.hasCpuController(null))
        assertEquals(
            "/user.slice/user-1000.slice/user@1000.service/app.slice/run-r1.scope",
            DesktopCpuLimiter.parseCgroupV2Path("0::/user.slice/user-1000.slice/user@1000.service/app.slice/run-r1.scope\n"),
        )
        assertNull(DesktopCpuLimiter.parseCgroupV2Path("12:cpu,cpuacct:/user.slice\n"))
        assertTrue(DesktopCpuLimiter.isQuotaSet("400000 100000\n"))
        assertFalse(DesktopCpuLimiter.isQuotaSet("max 100000\n"))
    }

    @Test
    fun windowsScriptSetsAHardCapOnThePid() {
        val script = DesktopCpuLimiter.windowsJobScript(4242L, 2500)
        assertTrue(script.contains("[PocketHosterCpuJob]::Apply(4242, 2500)"))
        assertTrue(script.contains("info.ControlFlags = 0x1 | 0x4;"))
        assertTrue(script.contains("SetInformationJobObject(job, 15,"))
        // PowerShell here-strings must close at the start of a line.
        assertTrue(script.lines().any { it == "'@" })
        assertTrue(script.startsWith("\$ErrorActionPreference = 'Stop'"))
    }
}
