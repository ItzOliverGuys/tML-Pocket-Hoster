package com.tml.pockethoster.sync.core

import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.engine.DarwinFs
import com.tml.pockethoster.engine.DarwinPaths
import kotlin.concurrent.AtomicInt
import kotlin.concurrent.AtomicLong
import kotlin.concurrent.AtomicReference
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

/** Active cloud hosting lease held while a linked server is running on iOS. */
class DarwinActiveSyncSession(
    val server: ServerConfig,
    val link: ServerSyncLink,
    val leaseToken: String,
    val leaseTtlSeconds: Int,
    initialWorldRevision: Int,
    initialWorldSha256: String?,
    initialAddress: String?,
) {
    val lastWorldRevision = AtomicInt(initialWorldRevision)
    val lastWorldSha256 = AtomicReference(initialWorldSha256)
    val lastHeartbeatAtMillis = AtomicLong(nowMs())
    val lastPeriodicUploadAtMillis = AtomicLong(nowMs())
    val advertisedAddress = AtomicReference(initialAddress)

    private companion object {
        fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
    }
}

/**
 * Orchestrates automatic and manual Cloud Group Sync on iOS (matching Android & Desktop):
 * - Pre-start: claims exclusive host lease (blocks split-brain with live FRP address), pulls newer world bundle.
 * - While running: heartbeats every ~half-TTL (advertising live FRP address) and triggers periodic saves/uploads.
 * - On stop: uploads final world bundle and releases host lease.
 */
class DarwinSyncCoordinator(
    private val paths: DarwinPaths,
    val store: SyncCoreStore = SyncCoreStore(DarwinSyncFileIo("${paths.dataDir}/sync")),
    val api: SyncCoreClient = SyncCoreClient(
        store = store,
        transport = DarwinSyncHttpTransport(),
        nowMillis = { (NSDate().timeIntervalSince1970 * 1000.0).toLong() },
    ),
) {
    private fun modConfigsDir(serverId: String): String = "${paths.saveDataDir(serverId)}/ModConfigs"

    fun resolveWorldFileName(worldsDir: String, configuredName: String): String? {
        if (!DarwinFs.isDirectory(worldsDir)) return null
        val exact = "$configuredName.wld"
        if ((DarwinFs.size("$worldsDir/$exact") ?: 0L) > 0L) return exact

        val candidates = DarwinFs.list(worldsDir).filter { name ->
            name.lowercase().endsWith(".wld") && (DarwinFs.size("$worldsDir/$name") ?: 0L) > 0L
        }
        if (candidates.isEmpty()) return null
        val lowerTarget = exact.lowercase()
        return candidates.firstOrNull { it.lowercase() == lowerTarget } ?: candidates.first()
    }

    fun packServerWorld(server: ServerConfig): Pair<ByteArray, String>? {
        val worldsDir = paths.worldsDir(server.id)
        val wldName = resolveWorldFileName(worldsDir, TerrariaServerConfigText.worldFileName(server)) ?: return null
        val wldBytes = DarwinFs.read("$worldsDir/$wldName") ?: return null
        val entries = mutableListOf(SyncZipEntryData("Worlds/$wldName", wldBytes))

        val baseName = wldName.dropLast(4)
        val twldName = "$baseName.twld"
        val twldBytes = DarwinFs.read("$worldsDir/$twldName")?.takeIf { it.isNotEmpty() }
        if (twldBytes != null) {
            entries += SyncZipEntryData("Worlds/$twldName", twldBytes)
        }

        val cfgDir = modConfigsDir(server.id)
        if (DarwinFs.isDirectory(cfgDir)) {
            DarwinFs.list(cfgDir)
                .filter { name ->
                    val ext = name.substringAfterLast('.', "").lowercase()
                    ext in SyncZip.ALLOWED_CONFIG_EXTS && (DarwinFs.size("$cfgDir/$name") ?: 0L) > 0L
                }
                .sortedBy { it.lowercase() }
                .forEach { name ->
                    val bytes = DarwinFs.read("$cfgDir/$name")
                    if (bytes != null) entries += SyncZipEntryData("ModConfigs/$name", bytes)
                }
        }

        val zipBytes = SyncZip.pack(entries, DarwinZipCodec)
        return zipBytes to SyncSha256.hex(zipBytes)
    }

    fun extractWorldIntoServer(server: ServerConfig, zipBytes: ByteArray): List<String> {
        val targetWorld = TerrariaServerConfigText.worldFileName(server)
        val extracted = SyncZip.unpackWorldBundle(zipBytes, DarwinZipCodec, targetWorldFileName = targetWorld)
        val worldsDir = paths.worldsDir(server.id)
        val cfgDir = modConfigsDir(server.id)
        DarwinFs.mkdirs(worldsDir)
        for (entry in extracted) {
            val dest = when {
                entry.path.startsWith("Worlds/") -> "$worldsDir/${entry.path.removePrefix("Worlds/")}"
                entry.path.startsWith("ModConfigs/") -> {
                    DarwinFs.mkdirs(cfgDir)
                    "$cfgDir/${entry.path.removePrefix("ModConfigs/")}"
                }
                else -> continue
            }
            if (!DarwinFs.write(dest, entry.bytes)) {
                throw IllegalStateException("Could not write ${entry.path}")
            }
        }
        return extracted.map { it.path }
    }

    /** Called off the main thread right before launching [server]. */
    fun prepareForHost(
        server: ServerConfig,
        publicAddress: String?,
        log: (String, Boolean) -> Unit,
    ): DarwinActiveSyncSession? {
        val link = store.getLinkForServer(server.id) ?: return null
        if (store.loadSession() == null) {
            log("[Cloud Sync] Linked to ${link.groupName}, but not signed in — starting locally.", false)
            return null
        }

        log("[Cloud Sync] Claiming host lease for '${link.groupName}'…", false)
        val claim = try {
            api.claimHost(link.groupId, address = publicAddress)
        } catch (err: SyncApiException) {
            if (err.statusCode == 409 && err.conflictHost?.active == true) {
                val hostName = err.conflictHost.username ?: "another member"
                val addrHint = err.conflictHost.address?.takeIf { it.isNotBlank() }?.let { " Join via $it." }.orEmpty()
                throw IllegalStateException("Cannot start: '$hostName' is already hosting '${link.groupName}'.$addrHint")
            }
            log("[Cloud Sync] Host lease warning (${err.message}) — continuing locally.", true)
            return null
        } catch (err: Throwable) {
            log("[Cloud Sync] Network error claiming lease (${err.message}) — continuing locally.", true)
            return null
        }

        var localRev = link.localWorldRevision
        var localSha = link.localWorldSha256

        try {
            val worldsDir = paths.worldsDir(server.id)
            val localExists = resolveWorldFileName(worldsDir, TerrariaServerConfigText.worldFileName(server)) != null

            if (claim.worldRevision > 0 && (claim.worldRevision > localRev || !localExists || claim.worldSha256 != localSha)) {
                log("[Cloud Sync] Downloading cloud world rev #${claim.worldRevision}…", false)
                val dl = api.downloadWorld(
                    groupId = link.groupId,
                    ifNoneMatchSha256 = if (localExists) localSha else null,
                )
                if (!dl.notModified && dl.bytes != null) {
                    extractWorldIntoServer(server, dl.bytes)
                    localRev = dl.revision
                    localSha = dl.sha256
                    log("[Cloud Sync] Synced world rev #$localRev.", false)
                }
            }

            val updatedLink = link.copy(
                localWorldRevision = localRev,
                localWorldSha256 = localSha,
                lastSyncedAtMillis = nowMs(),
            )
            store.saveLink(updatedLink)

            return DarwinActiveSyncSession(
                server = server,
                link = updatedLink,
                leaseToken = claim.leaseToken,
                leaseTtlSeconds = claim.leaseTtlSeconds.coerceAtLeast(60),
                initialWorldRevision = localRev,
                initialWorldSha256 = localSha,
                initialAddress = publicAddress,
            )
        } catch (err: Throwable) {
            runCatching { api.releaseHost(link.groupId, claim.leaseToken) }
            throw err
        }
    }

    /** Sends lease heartbeat if due, and returns true if a periodic save + upload is due. */
    fun heartbeatAndCheckPeriodicUpload(
        session: DarwinActiveSyncSession,
        publicAddress: String?,
        log: (String, Boolean) -> Unit,
    ): Boolean {
        val now = nowMs()
        val hbIntervalMs = ((session.leaseTtlSeconds * 1000L) / 2L).coerceIn(30_000L, 120_000L)
        val addrChanged = !publicAddress.isNullOrBlank() && publicAddress != session.advertisedAddress.value
        if (addrChanged || now - session.lastHeartbeatAtMillis.value >= hbIntervalMs) {
            runCatching {
                api.heartbeatHost(
                    groupId = session.link.groupId,
                    leaseToken = session.leaseToken,
                    address = publicAddress ?: session.advertisedAddress.value,
                )
                session.lastHeartbeatAtMillis.value = now
                if (!publicAddress.isNullOrBlank()) session.advertisedAddress.value = publicAddress
            }.onFailure { err ->
                log("[Cloud Sync] Heartbeat warning: ${err.message}", true)
            }
        }
        val intervalMins = session.link.syncIntervalMinutes
        return intervalMins > 0 && (now - session.lastPeriodicUploadAtMillis.value >= intervalMins * 60_000L)
    }

    fun uploadWorld(session: DarwinActiveSyncSession, log: (String, Boolean) -> Unit) {
        try {
            val packed = packServerWorld(session.server)
            if (packed != null) {
                val (zipBytes, sha) = packed
                if (sha != session.lastWorldSha256.value) {
                    val upload = api.uploadWorld(
                        groupId = session.link.groupId,
                        leaseToken = session.leaseToken,
                        zipBytes = zipBytes,
                        sha256 = sha,
                        baseRevision = session.lastWorldRevision.value,
                        worldName = session.server.world.worldName,
                    )
                    session.lastWorldRevision.value = upload.revision
                    session.lastWorldSha256.value = upload.sha256
                    log("[Cloud Sync] Uploaded world rev #${upload.revision} (${upload.sizeBytes / 1024L} KB).", false)
                }
            }
            val now = nowMs()
            session.lastPeriodicUploadAtMillis.value = now
            store.saveLink(
                session.link.copy(
                    localWorldRevision = session.lastWorldRevision.value,
                    localWorldSha256 = session.lastWorldSha256.value,
                    lastSyncedAtMillis = now,
                ),
            )
        } catch (err: Throwable) {
            log("[Cloud Sync] Upload warning: ${err.message}", true)
        }
    }

    fun releaseSession(session: DarwinActiveSyncSession, log: (String, Boolean) -> Unit) {
        runCatching {
            api.releaseHost(session.link.groupId, session.leaseToken)
            log("[Cloud Sync] Released host lease for '${session.link.groupName}'.", false)
        }.onFailure { err ->
            log("[Cloud Sync] Lease release warning: ${err.message}", true)
        }
    }

    fun pullGroupIntoServer(group: SyncGroup, server: ServerConfig): String {
        val existingLink = store.getLinkForServer(server.id)
        val worldsDir = paths.worldsDir(server.id)
        val localExists = resolveWorldFileName(worldsDir, TerrariaServerConfigText.worldFileName(server)) != null
        val dl = api.downloadWorld(
            groupId = group.id,
            ifNoneMatchSha256 = if (localExists) existingLink?.localWorldSha256 else null,
        )
        if (!dl.notModified && dl.bytes != null) {
            extractWorldIntoServer(server, dl.bytes)
        }
        store.saveLink(
            ServerSyncLink(
                serverId = server.id,
                groupId = group.id,
                groupName = group.name,
                localWorldRevision = dl.revision,
                localWorldSha256 = dl.sha256,
                localModManifestRevision = existingLink?.localModManifestRevision ?: 0,
                syncIntervalMinutes = existingLink?.syncIntervalMinutes ?: ServerSyncLink.DEFAULT_SYNC_INTERVAL_MINUTES,
                lastSyncedAtMillis = nowMs(),
            ),
        )
        return if (dl.notModified) "Already up to date with ${group.name} (rev #${dl.revision})."
        else "Pulled rev #${dl.revision} from ${group.name} into ${server.name}."
    }

    fun pushServerToGroup(group: SyncGroup, server: ServerConfig): String {
        val existingLink = store.getLinkForServer(server.id)
        val packed = packServerWorld(server)
            ?: throw IllegalStateException("No world file found yet for ${server.name}. Start the server once to create the world.")
        val (zipBytes, sha) = packed
        val claim = api.claimHost(group.id, address = null)
        try {
            val upload = api.uploadWorld(
                groupId = group.id,
                leaseToken = claim.leaseToken,
                zipBytes = zipBytes,
                sha256 = sha,
                baseRevision = claim.worldRevision,
                worldName = server.world.worldName,
            )
            store.saveLink(
                ServerSyncLink(
                    serverId = server.id,
                    groupId = group.id,
                    groupName = group.name,
                    localWorldRevision = upload.revision,
                    localWorldSha256 = upload.sha256,
                    localModManifestRevision = claim.modManifestRevision,
                    syncIntervalMinutes = existingLink?.syncIntervalMinutes ?: ServerSyncLink.DEFAULT_SYNC_INTERVAL_MINUTES,
                    lastSyncedAtMillis = nowMs(),
                ),
            )
            return if (upload.unchanged) "Cloud world is already up to date (rev #${upload.revision})."
            else "Uploaded ${server.name} to ${group.name} (rev #${upload.revision}, ${upload.sizeBytes / 1024L} KB)."
        } finally {
            runCatching { api.releaseHost(group.id, claim.leaseToken) }
        }
    }

    private fun nowMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
}
