package com.tml.pockethoster.readiness

import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.readiness.ServerExecutionRecord.RuntimeKind
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerExecutionsTest {
    private val tml = ServerExecutionRecord(ServerSoftware.TMODLOADER, "2026.10.3.1", RuntimeKind.DOTNET, "8.0.22", "debian-13", "arm64", 100)
    private val terraria = ServerExecutionRecord(ServerSoftware.TERRARIA, "1.4.4.9", RuntimeKind.MONO, "6.12.0.199+dfsg-6", "debian-13", "arm64", 200)
    private val records = listOf(tml, terraria)

    @Test
    fun exactMatchNeedsSoftwareVersionRuntimeAndDistro() {
        assertEquals(tml, ServerExecutions.find(records, ServerSoftware.TMODLOADER, "2026.10.3.1", "8.0.22", "debian-13"))
        assertEquals(tml, ServerExecutions.find(records, ServerSoftware.TMODLOADER, "v2026.10.3.1", "8.0.22", "debian-13"))
        assertNull(ServerExecutions.find(records, ServerSoftware.TMODLOADER, "2026.10.3.0", "8.0.22", "debian-13"))
        assertNull(ServerExecutions.find(records, ServerSoftware.TMODLOADER, "2026.10.3.1", "8.0.23", "debian-13"))
        assertNull(ServerExecutions.find(records, ServerSoftware.TMODLOADER, "2026.10.3.1", "8.0.22", "ubuntu-24.04"))
        assertNull(ServerExecutions.find(records, ServerSoftware.TERRARIA, "2026.10.3.1", "8.0.22", "debian-13"))
        assertNull(ServerExecutions.find(records, ServerSoftware.TMODLOADER, null, "8.0.22", "debian-13"))
        assertNull(ServerExecutions.find(records, ServerSoftware.TMODLOADER, "2026.10.3.1", null, "debian-13"))
        assertEquals(terraria, ServerExecutions.find(records, ServerSoftware.TERRARIA, "1.4.4.9", "6.12.0.199+dfsg-6", "debian-13"))
    }

    @Test
    fun newestStartWins() {
        val newer = tml.copy(startedAtMillis = 500)
        assertEquals(newer, ServerExecutions.find(listOf(tml, newer), ServerSoftware.TMODLOADER, "2026.10.3.1", "8.0.22", "debian-13"))
    }

    @Test
    fun channelMatchForRecommendations() {
        assertEquals(tml, ServerExecutions.findForChannel(records, ServerSoftware.TMODLOADER, "2026.10.3.1", "debian-13", "8.0"))
        assertNull(ServerExecutions.findForChannel(records, ServerSoftware.TMODLOADER, "2026.10.3.1", "debian-13", "10.0"))
        // An installed runtime that is not the one the start used no longer counts.
        assertNull(ServerExecutions.findForChannel(records, ServerSoftware.TMODLOADER, "2026.10.3.1", "debian-13", "8.0", listOf("8.0.34")))
        assertEquals(tml, ServerExecutions.findForChannel(records, ServerSoftware.TMODLOADER, "2026.10.3.1", "debian-13", "8.0", listOf("8.0.22", "8.0.34")))
        assertEquals(terraria, ServerExecutions.findForChannel(records, ServerSoftware.TERRARIA, "1.4.4.9", "debian-13"))
        assertNull(ServerExecutions.findForChannel(records, ServerSoftware.TERRARIA, "1.4.6.2", "debian-13"))
    }

    @Test
    fun storeRoundTripsAndReplacesTheSameCombination() {
        val dir = Files.createTempDirectory("exec").toFile()
        try {
            val store = ReadinessStore(dir)
            assertTrue(store.loadServerExecutions().isEmpty())
            store.saveServerExecution(tml)
            store.saveServerExecution(terraria)
            store.saveServerExecution(tml.copy(startedAtMillis = 999))
            val loaded = store.loadServerExecutions()
            assertEquals(2, loaded.size)
            assertEquals(999L, loaded.first { it.software == ServerSoftware.TMODLOADER }.startedAtMillis)
            assertNotNull(loaded.firstOrNull { it == terraria })
        } finally {
            dir.deleteRecursively()
        }
    }
}
