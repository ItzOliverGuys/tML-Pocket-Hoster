package com.tml.pockethoster.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorldTransferTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class MemorySource(
        override val name: String,
        private val bytes: ByteArray,
    ) : ImportSource {
        override val isDirectory: Boolean = false
        override fun children(): List<ImportSource> = emptyList()
        override fun openInputStream(): InputStream = ByteArrayInputStream(bytes)
    }

    @Test
    fun importsWldAndTwldNormalizingCaseAndRoundTripsZipExport() {
        val worlds = temp.newFolder("Worlds")
        val result = WorldTransfer.importWorldSources(
            worldsDir = worlds,
            sources = listOf(
                MemorySource("Story_Of_Red_Cloud.WLD", "wld-payload".toByteArray()),
                MemorySource("Story_Of_Red_Cloud.TWLD", "twld-payload".toByteArray()),
            ),
        )
        assertEquals("Story_Of_Red_Cloud", result.primaryWorldBaseName)
        assertTrue(result.includesTwld)
        assertTrue(File(worlds, "Story_Of_Red_Cloud.wld").isFile)
        assertTrue(File(worlds, "Story_Of_Red_Cloud.twld").isFile)
        assertEquals("Story_Of_Red_Cloud-world.zip", WorldTransfer.suggestedExportFileName(worlds, "Story_Of_Red_Cloud"))

        val exportedBytes = ByteArrayOutputStream()
        val exportedNames = WorldTransfer.exportWorldToStream(worlds, "Story_Of_Red_Cloud", exportedBytes)
        assertEquals(listOf("Story_Of_Red_Cloud.wld", "Story_Of_Red_Cloud.twld"), exportedNames)

        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(exportedBytes.toByteArray())).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes().decodeToString()
            }
        }
        assertEquals("wld-payload", entries["Story_Of_Red_Cloud.wld"])
        assertEquals("twld-payload", entries["Story_Of_Red_Cloud.twld"])

        // Re-import the exported ZIP into a fresh server folder
        val worlds2 = temp.newFolder("Worlds2")
        val reimported = WorldTransfer.importWorldSources(
            worldsDir = worlds2,
            sources = listOf(MemorySource("Story_Of_Red_Cloud-world.zip", exportedBytes.toByteArray())),
        )
        assertEquals("Story_Of_Red_Cloud", reimported.primaryWorldBaseName)
        assertTrue(reimported.includesTwld)
        assertEquals("wld-payload", File(worlds2, "Story_Of_Red_Cloud.wld").readText())
        assertEquals("twld-payload", File(worlds2, "Story_Of_Red_Cloud.twld").readText())
    }

    @Test
    fun exportsPlainWldWhenNoTwldExists() {
        val worlds = temp.newFolder("VanillaWorlds")
        File(worlds, "Classic.wld").writeText("vanilla-data")
        assertFalse(WorldTransfer.hasCompanionTwld(worlds, "Classic"))
        assertEquals("Classic.wld", WorldTransfer.suggestedExportFileName(worlds, "Classic"))

        val out = ByteArrayOutputStream()
        val names = WorldTransfer.exportWorldToStream(worlds, "Classic", out)
        assertEquals(listOf("Classic.wld"), names)
        assertEquals("vanilla-data", out.toByteArray().decodeToString())
    }

    @Test(expected = IOException::class)
    fun blocksZipTraversalInWorldArchive() {
        val worlds = temp.newFolder("SafeWorlds")
        val badZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("../evil.wld"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()

        WorldTransfer.importWorldSources(worlds, listOf(MemorySource("bad.zip", badZip)))
    }

    @Test
    fun detectsTwldImportedWithoutMatchingWld() {
        val worlds = temp.newFolder("TwldOnlyWorlds")
        val missing = WorldTransfer.importWorldSources(
            worlds,
            listOf(MemorySource("Funny_Moss.twld", "mod-data".toByteArray())),
        )
        assertEquals(null, missing.primaryWorldBaseName)
        assertTrue(missing.missingMatchingWld)

        // Once matching .wld exists, importing .twld again should not warn
        File(worlds, "Funny_Moss.wld").writeText("wld-data")
        val paired = WorldTransfer.importWorldSources(
            worlds,
            listOf(MemorySource("Funny_Moss.twld", "mod-data-v2".toByteArray())),
        )
        assertFalse(paired.missingMatchingWld)
    }
}
