package com.tml.pockethoster.sync.core

import com.tml.pockethoster.engine.DarwinFs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

class DarwinSyncTest {
    private val root = NSTemporaryDirectory().trimEnd('/') + "/tph-sync-" + NSUUID().UUIDString

    @AfterTest
    fun tearDown() {
        DarwinFs.remove(root)
    }

    @Test
    fun darwinZipCodecDeflatesInflatesAndChecksCrcDeterministically() {
        val wldBytes = "Terraria-world-payload-".repeat(200).encodeToByteArray()
        val cfgBytes = """{"bosses":true,"rate":2}""".encodeToByteArray()
        val entries = listOf(
            SyncZipEntryData("Worlds/Test.wld", wldBytes),
            SyncZipEntryData("ModConfigs/Calamity.json", cfgBytes),
        )
        val zipA = SyncZip.pack(entries, DarwinZipCodec)
        val zipB = SyncZip.pack(entries.reversed(), DarwinZipCodec)
        assertEquals(SyncSha256.hex(zipA), SyncSha256.hex(zipB))

        val extracted = SyncZip.unpackWorldBundle(zipA, DarwinZipCodec, targetWorldFileName = "Renamed")
        val byPath = extracted.associate { it.path to it.bytes.decodeToString() }
        assertEquals(wldBytes.decodeToString(), byPath["Worlds/Renamed.wld"])
        assertEquals(cfgBytes.decodeToString(), byPath["ModConfigs/Calamity.json"])
    }

    @Test
    fun darwinSyncFileIoPersistsStoreInPrivateDir() {
        val store = SyncCoreStore(DarwinSyncFileIo("$root/sync"))
        store.setServerUrl("sync.example.com")
        val session = SyncSession(SyncUser("u-ios", "Gurt"), "acc", "ref", 42L)
        store.saveSession(session)

        val reloaded = SyncCoreStore(DarwinSyncFileIo("$root/sync"))
        assertEquals("https://sync.example.com", reloaded.getServerUrl())
        assertEquals(session, reloaded.loadSession())
        reloaded.clearSession()
        assertNull(reloaded.loadSession())
    }
}
