package com.tml.pockethoster.sync.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncCoreTest {
    @Test
    fun sha256MatchesNistTestVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            SyncSha256.hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            SyncSha256.hex("abc".encodeToByteArray()),
        )
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            SyncSha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()),
        )
    }

    @Test
    fun jsonParsesAndRoundTripsEscapesNumbersNullsAndNestedObjects() {
        val sample = """{"ok":true,"count":42,"nullVal":null,"text":"hello \"world\"\nline2\u0021","arr":[1,false,"x"]}"""
        val parsed = SyncJson.parse(sample) as SyncJson.Obj
        assertTrue(parsed.bool("ok"))
        assertEquals(42, parsed.int("count"))
        assertNull(parsed.nonBlankStr("nullVal"))
        assertEquals("hello \"world\"\nline2!", parsed.str("text"))
        assertEquals(3, parsed.arr("arr").size)

        val reparsed = SyncJson.parse(parsed.stringify()) as SyncJson.Obj
        assertEquals(parsed.str("text"), reparsed.str("text"))
        assertEquals(parsed.int("count"), reparsed.int("count"))
    }

    @Test
    fun parseSyncAuthCallbackCodeHandlesValidAndInvalidUrls() {
        assertEquals("abc_123-XYZ", parseSyncAuthCallbackCode("tmlhoster://auth/callback?code=abc_123-XYZ"))
        assertEquals("a+b c", parseSyncAuthCallbackCode("tmlhoster://auth/callback?foo=1&code=a%2Bb%20c"))
        assertNull(parseSyncAuthCallbackCode("https://example.com/auth/callback?code=abc"))
        assertNull(parseSyncAuthCallbackCode("tmlhoster://other/path?code=abc"))
        assertNull(parseSyncAuthCallbackCode("tmlhoster://auth/callback?code="))
    }

    @Test
    fun syncStorePersistsUrlSessionAndLinks() {
        val io = MemoryFileIo()
        val store = SyncCoreStore(io)

        assertEquals(DEFAULT_SYNC_SERVER_URL, store.getServerUrl())
        assertEquals("https://sync.example.com", store.setServerUrl("sync.example.com/"))
        assertEquals("https://sync.example.com", store.getServerUrl())

        val session = SyncSession(SyncUser("u1", "Gurt"), "acc1", "ref1", 1234L)
        store.saveSession(session)
        assertEquals(session, store.loadSession())

        val link = ServerSyncLink(
            serverId = "s1",
            groupId = "g1",
            groupName = "Calamity iOS",
            localWorldRevision = 4,
            localWorldSha256 = "deadbeef",
            syncIntervalMinutes = 5,
            lastSyncedAtMillis = 9999L,
        )
        store.saveLink(link)
        assertEquals(link, store.getLinkForServer("s1"))
        assertEquals(link, store.getLinkForGroup("g1"))

        store.removeLinkForServer("s1")
        assertNull(store.getLinkForServer("s1"))
        store.clearSession()
        assertNull(store.loadSession())
    }

    @Test
    fun syncZipRoundTripsDeterministicallyAndBlocksZipSlip() {
        val codec = StoredOnlyCodec()
        val entries = listOf(
            SyncZipEntryData("Worlds/MyWorld.wld", "world-data-123".encodeToByteArray()),
            SyncZipEntryData("Worlds/MyWorld.twld", "mod-world-data".encodeToByteArray()),
            SyncZipEntryData("ModConfigs/Calamity.json", """{"bosses":true}""".encodeToByteArray()),
        )
        val zipA = SyncZip.pack(entries, codec)
        val zipB = SyncZip.pack(entries.reversed(), codec)
        assertEquals(SyncSha256.hex(zipA), SyncSha256.hex(zipB))

        val unpacked = SyncZip.unpackWorldBundle(zipA, codec, targetWorldFileName = "LocalWorld")
        assertEquals(3, unpacked.size)
        val byPath = unpacked.associate { it.path to it.bytes.decodeToString() }
        assertEquals("world-data-123", byPath["Worlds/LocalWorld.wld"])
        assertEquals("mod-world-data", byPath["Worlds/LocalWorld.twld"])
        assertEquals("""{"bosses":true}""", byPath["ModConfigs/Calamity.json"])

        val evilZip = SyncZip.pack(listOf(SyncZipEntryData("Worlds/../../evil.wld", "bad".encodeToByteArray())), codec)
        assertFailsWith<IllegalArgumentException> {
            SyncZip.unpackWorldBundle(evilZip, codec)
        }
    }

    @Test
    fun syncClientHandlesAuthConfigDiscordExchangeAutoRefreshAndWorldSync() {
        val store = SyncCoreStore(MemoryFileIo())
        store.setServerUrl("https://sync.test")
        var refreshed = false
        val worldPayload = "fake-zip-bytes".encodeToByteArray()
        val worldSha = SyncSha256.hex(worldPayload)

        val transport = object : SyncHttpTransport {
            override fun request(
                method: String,
                url: String,
                headers: Map<String, String>,
                body: ByteArray?,
                timeoutSeconds: Int,
            ): SyncHttpResponse {
                val path = url.removePrefix("https://sync.test")
                return when {
                    method == "GET" && path == "/auth/config" -> jsonResp(
                        200,
                        """{"discordEnabled":true,"passwordRegisterEnabled":false,"passwordLoginEnabled":true,"requireGuild":false,"minDiscordAccountAgeDays":14,"limits":{"allowCustomModUploads":false}}""",
                    )
                    method == "POST" && path == "/auth/discord/exchange" -> {
                        val reqObj = SyncJson.parseObjectOrNull(body!!.decodeToString())!!
                        assertEquals("code-ios-1", reqObj.str("code"))
                        jsonResp(
                            200,
                            """{"user":{"id":"u-ios","username":"ios_player"},"accessToken":"expired-acc","refreshToken":"ref-1"}""",
                        )
                    }
                    method == "POST" && path == "/auth/refresh" -> {
                        refreshed = true
                        jsonResp(
                            200,
                            """{"user":{"id":"u-ios","username":"ios_player"},"accessToken":"fresh-acc","refreshToken":"ref-2"}""",
                        )
                    }
                    headers["Authorization"] != "Bearer fresh-acc" -> jsonResp(401, """{"error":"Expired"}""")
                    method == "GET" && path == "/groups" -> jsonResp(
                        200,
                        """{"groups":[{"id":"g1","name":"iOS Squad","role":"owner","ownerId":"u-ios","inviteCode":"ABCD2345","software":"terraria","softwareVersion":"1.4.4.9","modManifestRevision":0,"createdAt":1000,"host":{"active":false},"world":{"name":"Home","revision":1,"sha256":"$worldSha","sizeBytes":${worldPayload.size},"updatedAt":2000,"updatedBy":"u-ios","expiresAt":999999,"expiryWarning":null}}]}""",
                    )
                    method == "GET" && path == "/groups/g1/world" && headers["If-None-Match"] == "\"$worldSha\"" -> SyncHttpResponse(
                        304,
                        mapOf("X-World-Revision" to "1", "X-World-Sha256" to worldSha),
                        ByteArray(0),
                    )
                    method == "GET" && path == "/groups/g1/world" -> SyncHttpResponse(
                        200,
                        mapOf("X-World-Revision" to "1", "X-World-Sha256" to worldSha),
                        worldPayload,
                    )
                    else -> jsonResp(404, """{"error":"Not found"}""")
                }
            }
        }

        val client = SyncCoreClient(store, transport, nowMillis = { 5000L })

        val cfg = client.getAuthConfig()
        assertTrue(cfg.discordEnabled)
        assertFalse(cfg.passwordRegisterEnabled)
        assertFalse(cfg.allowCustomModUploads)
        assertEquals("https://sync.test/auth/discord/start?client=ios", client.discordStartUrl("ios"))

        val session = client.exchangeDiscordCode(" code-ios-1 ")
        assertEquals("ios_player", session.user.username)

        val groups = client.listGroups()
        assertTrue(refreshed)
        assertEquals(1, groups.size)
        assertEquals("iOS Squad", groups[0].name)
        assertEquals("fresh-acc", store.loadSession()?.accessToken)

        val dl = client.downloadWorld("g1")
        assertFalse(dl.notModified)
        assertEquals(1, dl.revision)
        assertNotNull(dl.bytes)
        assertEquals("fake-zip-bytes", dl.bytes!!.decodeToString())

        val cached = client.downloadWorld("g1", ifNoneMatchSha256 = worldSha)
        assertTrue(cached.notModified)
    }

    private fun jsonResp(status: Int, json: String) =
        SyncHttpResponse(status, mapOf("Content-Type" to "application/json"), json.encodeToByteArray())

    private class MemoryFileIo : SyncFileIo {
        private val files = LinkedHashMap<String, String>()
        override fun readText(name: String): String? = files[name]
        override fun writeText(name: String, content: String): Boolean {
            files[name] = content
            return true
        }
        override fun delete(name: String) {
            files.remove(name)
        }
    }

    /** Minimal CRC-32 + store-only codec for pure commonTest verification (real deflate/inflate tested in DarwinSyncTest). */
    private class StoredOnlyCodec : SyncZipCodec {
        override fun deflateRaw(data: ByteArray): ByteArray = data
        override fun inflateRaw(name: String, packed: ByteArray, expectedSize: Long): ByteArray = packed
        override fun crc32(data: ByteArray): Long {
            var crc = 0xFFFFFFFFL
            for (b in data) {
                crc = crc xor (b.toLong() and 0xFFL)
                repeat(8) {
                    crc = if ((crc and 1L) != 0L) (crc ushr 1) xor 0xEDB88320L else (crc ushr 1)
                }
            }
            return (crc xor 0xFFFFFFFFL) and 0xFFFFFFFFL
        }
    }
}
