package com.tml.pockethoster.sync.core

/** Minimal key-to-atomic-file storage interface (Application Support on iOS, in-memory in tests). */
interface SyncFileIo {
    fun readText(name: String): String?
    fun writeText(name: String, content: String): Boolean
    fun delete(name: String)
}

/** Persistent store for sync server URL, auth session, and server<->group links. */
class SyncCoreStore(private val io: SyncFileIo) {
    fun getServerUrl(): String {
        val raw = io.readText(CONFIG_FILE) ?: return DEFAULT_SYNC_SERVER_URL
        val url = SyncJson.parseObjectOrNull(raw)?.str("serverUrl").orEmpty()
        return normalizeUrl(url).ifEmpty { DEFAULT_SYNC_SERVER_URL }
    }

    fun setServerUrl(url: String): String {
        val normalized = normalizeUrl(url).ifEmpty { DEFAULT_SYNC_SERVER_URL }
        io.writeText(CONFIG_FILE, SyncJson.obj("serverUrl" to SyncJson.of(normalized)).stringify())
        return normalized
    }

    fun loadSession(): SyncSession? {
        val raw = io.readText(SESSION_FILE) ?: return null
        val obj = SyncJson.parseObjectOrNull(raw) ?: return null
        val id = obj.nonBlankStr("userId") ?: return null
        val username = obj.nonBlankStr("username") ?: return null
        val access = obj.nonBlankStr("accessToken") ?: return null
        val refresh = obj.nonBlankStr("refreshToken") ?: return null
        return SyncSession(
            user = SyncUser(id = id, username = username),
            accessToken = access,
            refreshToken = refresh,
            updatedAtMillis = obj.long("updatedAt", 0L),
        )
    }

    fun saveSession(session: SyncSession) {
        val json = SyncJson.obj(
            "userId" to SyncJson.of(session.user.id),
            "username" to SyncJson.of(session.user.username),
            "accessToken" to SyncJson.of(session.accessToken),
            "refreshToken" to SyncJson.of(session.refreshToken),
            "updatedAt" to SyncJson.of(session.updatedAtMillis),
        )
        io.writeText(SESSION_FILE, json.stringify())
    }

    fun clearSession() {
        io.delete(SESSION_FILE)
    }

    fun loadAllLinks(): List<ServerSyncLink> {
        val raw = io.readText(LINKS_FILE) ?: return emptyList()
        val arr = SyncJson.parseArrayOrNull(raw) ?: return emptyList()
        return arr.items.mapNotNull { item ->
            val obj = item as? SyncJson.Obj ?: return@mapNotNull null
            val serverId = obj.nonBlankStr("serverId") ?: return@mapNotNull null
            val groupId = obj.nonBlankStr("groupId") ?: return@mapNotNull null
            ServerSyncLink(
                serverId = serverId,
                groupId = groupId,
                groupName = obj.nonBlankStr("groupName") ?: groupId,
                localWorldRevision = obj.int("localWorldRevision", 0),
                localWorldSha256 = obj.nonBlankStr("localWorldSha256"),
                localModManifestRevision = obj.int("localModManifestRevision", 0),
                syncIntervalMinutes = obj.int("syncIntervalMinutes", ServerSyncLink.DEFAULT_SYNC_INTERVAL_MINUTES),
                lastSyncedAtMillis = obj.longOrNull("lastSyncedAt"),
            )
        }
    }

    fun getLinkForServer(serverId: String): ServerSyncLink? =
        loadAllLinks().firstOrNull { it.serverId == serverId }

    fun getLinkForGroup(groupId: String): ServerSyncLink? =
        loadAllLinks().firstOrNull { it.groupId == groupId }

    fun saveLink(link: ServerSyncLink) {
        val updated = loadAllLinks().filterNot { it.serverId == link.serverId } + link
        writeLinks(updated)
    }

    fun removeLinkForServer(serverId: String) {
        val updated = loadAllLinks().filterNot { it.serverId == serverId }
        writeLinks(updated)
    }

    private fun writeLinks(links: List<ServerSyncLink>) {
        val arr = SyncJson.arr(
            links.map { link ->
                SyncJson.obj(
                    "serverId" to SyncJson.of(link.serverId),
                    "groupId" to SyncJson.of(link.groupId),
                    "groupName" to SyncJson.of(link.groupName),
                    "localWorldRevision" to SyncJson.of(link.localWorldRevision),
                    "localWorldSha256" to SyncJson.of(link.localWorldSha256),
                    "localModManifestRevision" to SyncJson.of(link.localModManifestRevision),
                    "syncIntervalMinutes" to SyncJson.of(link.syncIntervalMinutes),
                    "lastSyncedAt" to (link.lastSyncedAtMillis?.let(SyncJson::of) ?: SyncJson.Null),
                )
            },
        )
        io.writeText(LINKS_FILE, arr.stringify())
    }

    companion object {
        private const val CONFIG_FILE = "config.json"
        private const val SESSION_FILE = "session.json"
        private const val LINKS_FILE = "links.json"

        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}
