package com.tml.pockethoster.sync

import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R

import android.content.Context
import com.tml.pockethoster.data.ModRepository
import com.tml.pockethoster.data.ServerRepository
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.ServerDraft
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.domain.TerrariaServerConfigGenerator
import com.tml.pockethoster.domain.TmodReader
import com.tml.pockethoster.linux.MemoryAllocation
import com.tml.pockethoster.runtime.WorkshopBridgeClient
import com.tml.pockethoster.runtime.WorkshopContentInstaller
import java.io.File
import java.util.Locale

data class ShareServerResult(
    val group: SyncGroup,
    val link: ServerSyncLink,
    val summary: String,
)

data class MissingModsSummary(
    val totalEnabled: Int,
    val missingModIds: List<String>,
    val missingWorkshopIds: List<String>,
    val missingCustomMods: List<SyncCustomMod>,
) {
    val hasMissing: Boolean get() = missingModIds.isNotEmpty() || missingCustomMods.isNotEmpty()
}

class ActiveSyncSession(
    val serverId: String,
    val groupId: String,
    val groupName: String,
    val leaseToken: String,
    val worldFileName: String,
    val worldName: String,
    val syncIntervalMinutes: Int,
    @Volatile var currentRevision: Int,
    @Volatile var lastUploadedSha256: String?,
    @Volatile var lastHeartbeatAtMillis: Long,
    @Volatile var lastAddressSent: String?,
)

/**
 * Coordinates cloud group hosting and world/mod synchronization between [SyncApiClient],
 * [SyncStore], [WorldSyncPacker], and Hoster's server storage.
 */
class ServerSyncCoordinator(
    private val filesDir: File,
    val store: SyncStore = SyncStore(filesDir),
    val api: SyncApiClient = SyncApiClient(store),
) {
    private val tempDir = File(File(filesDir, "sync"), "tmp")

    fun findLocalWorldFile(server: ServerConfig): File? =
        WorldSyncPacker.resolveWorldFile(
            worldsDir = ServerRuntimePaths.worldsDir(filesDir, server.id),
            worldFileName = TerrariaServerConfigGenerator.worldFileName(server),
        )

    /**
     * One-tap Aternos-style Share: creates a shared group for [server], links it locally,
     * and optionally uploads the existing world + modpack right away.
     */
    fun shareLocalServer(
        server: ServerConfig,
        groupName: String,
        uploadWorld: Boolean = true,
        uploadMods: Boolean = true,
    ): ShareServerResult {
        val software = if (server.software == ServerSoftware.TERRARIA) "terraria" else "tmodloader"
        val created = api.createGroup(
            name = groupName.trim().ifBlank { server.name },
            software = software,
            softwareVersion = server.version,
            worldName = server.world.worldName,
        )
        var link = ServerSyncLink(
            serverId = server.id,
            groupId = created.id,
            groupName = created.name,
        )
        store.saveLink(link)

        val notes = mutableListOf(AppStrings.get(R.string.sync_note_shared, server.name))
        if (uploadWorld && findLocalWorldFile(server) != null) {
            runCatching { pushWorldNow(server) }
                .onSuccess { notes += AppStrings.get(R.string.sync_note_world_uploaded) }
                .onFailure { notes += AppStrings.get(R.string.sync_note_world_skipped, it.message) }
            link = store.getLinkForServer(server.id) ?: link
        }
        if (uploadMods && server.software.supportsMods) {
            val modRepo = ModRepository(
                modsDir = ServerRuntimePaths.modsDir(filesDir, server.id),
                libraryDir = ServerRuntimePaths.sharedModsLibraryDir(filesDir),
            )
            if (modRepo.listMods().any { it.enabled }) {
                runCatching { pushModManifestFromServer(server) }
                    .onSuccess { notes += AppStrings.get(R.string.sync_note_modpack_uploaded) }
                    .onFailure { notes += AppStrings.get(R.string.sync_note_mods_skipped, it.message) }
                link = store.getLinkForServer(server.id) ?: link
            }
        }
        val refreshedGroup = runCatching { api.getGroup(created.id) }.getOrDefault(created)
        return ShareServerResult(group = refreshedGroup, link = link, summary = notes.joinToString(" · "))
    }

    /**
     * Creates a matching local server profile for a joined shared group and links it so it
     * immediately appears on the main Servers screen ready to host.
     */
    fun createLinkedLocalServer(
        repository: ServerRepository,
        group: SyncGroup,
    ): ServerConfig {
        val software = if (group.software.equals("terraria", ignoreCase = true)) {
            ServerSoftware.TERRARIA
        } else {
            ServerSoftware.TMODLOADER
        }
        val safeName = group.name.trim().replace(Regex("""[\p{Cntrl}]"""), "").take(48).ifBlank { AppStrings.get(R.string.sync_default_server_name) }
        val rawWorldName = group.world.name?.takeIf { !it.equals("null", ignoreCase = true) }
        val safeWorld = (rawWorldName ?: group.name)
            .trim()
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .take(48)
            .ifBlank { "SharedWorld" }
        val safeVersion = group.softwareVersion?.takeIf { !it.equals("null", ignoreCase = true) }
        val created = repository.createServer(
            ServerDraft(
                name = safeName,
                software = software,
                version = safeVersion,
                worldName = safeWorld,
            ),
        )
        if (software.supportsMods) {
            ServerRuntimePaths.ensureSubdirectories(filesDir, created.id)
        } else {
            ServerRuntimePaths.worldsDir(filesDir, created.id).mkdirs()
            ServerRuntimePaths.logsDir(filesDir, created.id).mkdirs()
        }
        store.saveLink(
            ServerSyncLink(
                serverId = created.id,
                groupId = group.id,
                groupName = group.name,
            ),
        )
        return created
    }

    /**
     * Manual world upload when offline (e.g. uploading an existing world before friends join).
     * Claims a short host lease, verifies no newer cloud revision would be clobbered unless
     * [forceOverwrite] is true, uploads the world bundle, and releases the lease.
     */
    fun pushWorldNow(
        server: ServerConfig,
        forceOverwrite: Boolean = false,
    ): String {
        val link = store.getLinkForServer(server.id)
            ?: throw IllegalStateException(AppStrings.get(R.string.sync_not_linked_shared))
        val worldFileName = TerrariaServerConfigGenerator.worldFileName(server)
        val worldsDir = ServerRuntimePaths.worldsDir(filesDir, server.id)
        val modConfigsDir = ServerRuntimePaths.modConfigsDir(filesDir, server.id)
        val outZip = File(tempDir, "manual-push-${server.id}.zip")

        val packed = try {
            WorldSyncPacker.packWorldBundle(
                worldsDir = worldsDir,
                modConfigsDir = if (server.software.supportsMods) modConfigsDir.takeIf { it.isDirectory } else null,
                worldFileName = worldFileName,
                outputZip = outZip,
            ) ?: throw IllegalStateException(AppStrings.get(R.string.sync_no_local_world))
        } catch (err: Exception) {
            outZip.delete()
            throw err
        }

        val claim = try {
            api.claimHost(link.groupId, address = null)
        } catch (err: SyncApiException) {
            outZip.delete()
            if (err.statusCode == 409) {
                val who = err.conflictHost?.username ?: AppStrings.get(R.string.sync_another_friend)
                throw SyncApiException(409, AppStrings.get(R.string.sync_hosting_wait_upload, who), err.conflictHost)
            }
            throw err
        }

        try {
            if (!forceOverwrite && claim.worldRevision > link.localWorldRevision && claim.worldSha256 != packed.sha256) {
                throw SyncApiException(
                    409,
                    AppStrings.get(R.string.sync_cloud_newer, claim.worldRevision, link.localWorldRevision),
                    currentRevision = claim.worldRevision,
                )
            }
            val result = api.uploadWorld(
                groupId = link.groupId,
                leaseToken = claim.leaseToken,
                bundle = packed,
                baseRevision = claim.worldRevision,
                worldName = server.world.worldName,
            )
            store.saveLink(
                link.copy(
                    localWorldRevision = result.revision,
                    localWorldSha256 = result.sha256,
                    lastSyncedAtMillis = System.currentTimeMillis(),
                ),
            )
            return if (result.unchanged) {
                AppStrings.get(R.string.sync_cloud_identical, result.revision)
            } else {
                AppStrings.get(R.string.sync_uploaded_world, result.revision, MemoryAllocation.formatBytes(result.sizeBytes))
            }
        } finally {
            outZip.delete()
            runCatching { api.releaseHost(link.groupId, claim.leaseToken) }
        }
    }

    /** Checks which mods from [manifest] are missing on this device for [server]. */
    fun inspectMissingMods(server: ServerConfig, manifest: SyncModManifest): MissingModsSummary {
        val libraryDir = ServerRuntimePaths.sharedModsLibraryDir(filesDir)
        val modRepo = ModRepository(
            modsDir = ServerRuntimePaths.modsDir(filesDir, server.id),
            libraryDir = libraryDir,
        )
        val installed = modRepo.listMods()
        val installedIds = installed.map { it.id.lowercase(Locale.US) }.toSet()
        val installedWorkshopIds = installed.mapNotNull { it.workshopId?.trim() }.toSet()

        val missingIds = manifest.enabled.filter { it.lowercase(Locale.US) !in installedIds }
        val missingWorkshop = manifest.workshopIds.filter { it.isNotBlank() && it !in installedWorkshopIds }.distinct()
        val missingCustom = manifest.customMods.filter { custom ->
            val f = File(libraryDir, custom.name)
            !(f.isFile && runCatching { WorldSyncPacker.sha256File(f) == custom.sha256 }.getOrDefault(false))
        }
        return MissingModsSummary(
            totalEnabled = manifest.enabled.size,
            missingModIds = missingIds,
            missingWorkshopIds = missingWorkshop,
            missingCustomMods = missingCustom,
        )
    }

    /**
     * Downloads missing custom `.tmod` files and installs missing Steam Workshop mods via
     * Hoster's built-in [WorkshopBridgeClient], then aligns `enabled.json` to the group's modpack.
     */
    fun syncAndInstallMods(
        context: Context,
        server: ServerConfig,
        groupId: String,
        onProgress: (String) -> Unit = {},
    ): String {
        if (!server.software.supportsMods) return AppStrings.get(R.string.sync_vanilla_no_mods)
        onProgress(AppStrings.get(R.string.sync_fetching_modpack))
        val resp = api.getMods(groupId)
        val manifest = resp.manifest
        if (resp.revision == 0 && manifest.enabled.isEmpty() && manifest.workshopIds.isEmpty() && manifest.customMods.isEmpty()) {
            return AppStrings.get(R.string.sync_no_modpack)
        }

        val libraryDir = ServerRuntimePaths.sharedModsLibraryDir(filesDir).apply { mkdirs() }
        val modRepo = ModRepository(
            modsDir = ServerRuntimePaths.modsDir(filesDir, server.id),
            libraryDir = libraryDir,
        )

        var downloadedCustom = 0
        var replacedCustom = 0
        val serverModsDir = ServerRuntimePaths.modsDir(filesDir, server.id)
        manifest.customMods.forEachIndexed { idx, custom ->
            val safeName = safeCustomModFileName(custom.name) ?: return@forEachIndexed
            val target = File(libraryDir, safeName)
            val alreadyValid = target.isFile && runCatching { WorldSyncPacker.sha256File(target) == custom.sha256 }.getOrDefault(false)
            if (!alreadyValid) {
                onProgress(AppStrings.get(R.string.sync_downloading_custom_mod, idx + 1, manifest.customMods.size, safeName))
                api.downloadCustomMod(groupId, custom.sha256, target)
                downloadedCustom++
            }
            // Mod IDs, not just file names: any other copy of the same mod (older version, other
            // file name) is removed so the shared custom version is the one that loads.
            replacedCustom += pruneOtherCopiesOfSameMod(target, libraryDir, serverModsDir)
        }

        val installedWorkshop = modRepo.listMods().mapNotNull { it.workshopId?.trim() }.toSet()
        val missingWorkshopIds = manifest.workshopIds.filter { it.isNotBlank() && it !in installedWorkshop }.distinct()
        var downloadedWorkshop = 0
        val workshopFailures = mutableListOf<String>()

        missingWorkshopIds.forEachIndexed { idx, wid ->
            onProgress(AppStrings.get(R.string.sync_installing_workshop_mod, idx + 1, missingWorkshopIds.size, wid))
            runCatching {
                val dl = WorkshopBridgeClient.download(
                    context = context,
                    appId = WorkshopBridgeClient.APP_TMODLOADER,
                    workshopId = wid,
                ) { stage, pct ->
                    onProgress(AppStrings.get(R.string.sync_workshop_mod_progress, idx + 1, missingWorkshopIds.size, wid, stage, pct))
                }
                WorkshopContentInstaller.installForServer(
                    context = context,
                    filesDir = filesDir,
                    serverId = server.id,
                    download = dl,
                    isPlugin = false,
                    autoEnable = false,
                )
            }.onSuccess {
                downloadedWorkshop++
            }.onFailure { err ->
                workshopFailures += "#$wid (${err.message ?: AppStrings.get(R.string.sync_failed)})"
            }
        }

        modRepo.replaceEnabledIds(manifest.enabled)
        store.getLinkForServer(server.id)?.let { existing ->
            store.saveLink(
                existing.copy(
                    localModManifestRevision = resp.revision,
                    lastSyncedAtMillis = System.currentTimeMillis(),
                ),
            )
        }

        val stillMissing = inspectMissingMods(server, manifest).missingModIds
        val parts = mutableListOf(AppStrings.get(R.string.sync_synced_mods, manifest.enabled.size, resp.revision))
        if (downloadedWorkshop > 0) parts += AppStrings.get(R.string.sync_part_workshop_installed, downloadedWorkshop)
        if (downloadedCustom > 0) parts += AppStrings.get(R.string.sync_part_custom_downloaded, downloadedCustom)
        if (replacedCustom > 0) parts += AppStrings.get(R.string.sync_part_replaced, replacedCustom)
        if (workshopFailures.isNotEmpty()) parts += AppStrings.get(R.string.sync_part_workshop_failed, workshopFailures.size)
        if (stillMissing.isNotEmpty()) parts += AppStrings.get(R.string.sync_part_still_missing, stillMissing.size, stillMissing.take(3).joinToString(", "))
        return parts.joinToString(" · ")
    }

    /**
     * Deletes every `.tmod` in [dirs] that holds the same mod ID as [keep] but is a different
     * file, so one mod ID resolves to exactly one file: the version the shared modpack has.
     */
    private fun pruneOtherCopiesOfSameMod(keep: File, vararg dirs: File): Int {
        if (!keep.isFile) return 0
        val keepId = runCatching { TmodReader.readCached(keep) }.getOrNull()?.name?.lowercase(Locale.US) ?: return 0
        var removed = 0
        dirs.distinct().forEach { dir ->
            dir.listFiles()
                ?.filter { it.isFile && it.extension.equals("tmod", ignoreCase = true) && it.name != keep.name }
                ?.forEach { other ->
                    val otherId = runCatching { TmodReader.readCached(other) }.getOrNull()?.name?.lowercase(Locale.US)
                    if (otherId == keepId && other.delete()) removed++
                }
        }
        return removed
    }

    /**
     * Claims the group's exclusive host lease and pulls any newer cloud world/mod manifest before
     * Terraria/tModLoader launches. Returns null if [server] is not linked to a cloud group.
     */
    fun prepareForHost(
        server: ServerConfig,
        onLog: (String, Boolean) -> Unit,
    ): ActiveSyncSession? {
        val link = store.getLinkForServer(server.id) ?: return null
        if (store.loadSession() == null) {
            throw SyncApiException(
                401,
                AppStrings.get(R.string.app_sync_not_signed_in, link.groupName),
            )
        }

        val initialAddr = server.publicIp.takeIf { it.enabled }?.publicEndpoint(server.world.port)
        onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_claiming_lock, link.groupName)), false)
        val claim = try {
            api.claimHost(link.groupId, address = initialAddr)
        } catch (err: SyncApiException) {
            if (err.statusCode == 409) {
                val host = err.conflictHost
                val who = host?.username ?: AppStrings.get(R.string.sync_another_member)
                val where = host?.address?.let { AppStrings.get(R.string.sync_host_at, it) }.orEmpty()
                throw SyncApiException(
                    409,
                    AppStrings.get(R.string.sync_already_hosted, link.groupName, who + where),
                    conflictHost = host,
                )
            }
            throw err
        }

        var currentRev = claim.worldRevision
        var currentSha = link.localWorldSha256
        val worldFileName = TerrariaServerConfigGenerator.worldFileName(server)
        val worldsDir = ServerRuntimePaths.worldsDir(filesDir, server.id)
        val modConfigsDir = ServerRuntimePaths.modConfigsDir(filesDir, server.id)

        try {
            if (claim.worldRevision > 0) {
                val localWldExists = File(worldsDir, "$worldFileName.wld").isFile
                val needsPull = !localWldExists ||
                    claim.worldRevision != link.localWorldRevision ||
                    (claim.worldSha256 != null && claim.worldSha256 != link.localWorldSha256)

                if (needsPull) {
                    onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_pulling_world, claim.worldRevision)), false)
                    val dlFile = File(tempDir, "pull-${server.id}.zip")
                    try {
                        val res = api.downloadWorld(
                            groupId = link.groupId,
                            destFile = dlFile,
                            ifNoneMatchSha256 = if (localWldExists) link.localWorldSha256 else null,
                        )
                        if (!res.notModified) {
                            val extracted = WorldSyncPacker.extractWorldBundle(
                                zipFile = dlFile,
                                worldsDir = worldsDir,
                                modConfigsDir = if (server.software.supportsMods) modConfigsDir else null,
                                targetWorldFileName = worldFileName,
                            )
                            currentRev = res.revision.takeIf { it > 0 } ?: claim.worldRevision
                            currentSha = res.sha256 ?: WorldSyncPacker.sha256File(dlFile)
                            onLog(
                                AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_pulled_rev, currentRev, MemoryAllocation.formatBytes(res.sizeBytes), extracted.size)),
                                false,
                            )
                        } else {
                            currentRev = claim.worldRevision
                            currentSha = claim.worldSha256 ?: link.localWorldSha256
                            onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_local_matches, currentRev)), false)
                        }
                    } finally {
                        dlFile.delete()
                    }
                } else {
                    onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_local_up_to_date, claim.worldRevision)), false)
                }
            } else {
                onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_no_cloud_world_initial)), false)
            }

            var syncedModRev = link.localModManifestRevision
            if (server.software.supportsMods && claim.modManifestRevision > 0 && claim.modManifestRevision != link.localModManifestRevision) {
                val modSummary = pullModManifestIntoServer(server, link.groupId, onLog)
                syncedModRev = modSummary.revision
            }

            store.saveLink(
                link.copy(
                    localWorldRevision = currentRev,
                    localWorldSha256 = currentSha,
                    localModManifestRevision = syncedModRev,
                    lastSyncedAtMillis = System.currentTimeMillis(),
                ),
            )
        } catch (err: Exception) {
            runCatching { api.releaseHost(link.groupId, claim.leaseToken) }
            throw err
        }

        return ActiveSyncSession(
            serverId = server.id,
            groupId = link.groupId,
            groupName = link.groupName,
            leaseToken = claim.leaseToken,
            worldFileName = worldFileName,
            worldName = server.world.worldName,
            syncIntervalMinutes = link.syncIntervalMinutes,
            currentRevision = currentRev,
            lastUploadedSha256 = currentSha,
            lastHeartbeatAtMillis = System.currentTimeMillis(),
            lastAddressSent = initialAddr,
        )
    }

    /** Sends a lease heartbeat every 75s or immediately when the live FRP address changes. */
    fun heartbeatIfDue(
        session: ActiveSyncSession,
        liveAddress: String?,
        nowMillis: Long = System.currentTimeMillis(),
        onLog: (String, Boolean) -> Unit,
    ) {
        val addressChanged = liveAddress != null && liveAddress != session.lastAddressSent
        val due = nowMillis - session.lastHeartbeatAtMillis >= HEARTBEAT_INTERVAL_MS
        if (!due && !addressChanged) return

        runCatching {
            api.heartbeatHost(
                groupId = session.groupId,
                leaseToken = session.leaseToken,
                address = if (addressChanged) liveAddress else null,
            )
        }.onSuccess {
            session.lastHeartbeatAtMillis = nowMillis
            if (addressChanged) {
                session.lastAddressSent = liveAddress
                onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_published_address, liveAddress, session.groupName)), false)
            }
        }.onFailure { err ->
            onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_heartbeat_warning, err.message ?: err.javaClass.simpleName)), true)
        }
    }

    /**
     * Packs and uploads the current world state if its SHA-256 changed since the last sync.
     * Safe to call after Terraria saves or right after the server exits cleanly.
     */
    fun uploadWorldNow(
        session: ActiveSyncSession,
        reason: String,
        onLog: (String, Boolean) -> Unit,
    ): Boolean {
        val worldsDir = ServerRuntimePaths.worldsDir(filesDir, session.serverId)
        val modConfigsDir = ServerRuntimePaths.modConfigsDir(filesDir, session.serverId)
        val outZip = File(tempDir, "push-${session.serverId}.zip")
        try {
            val packed = WorldSyncPacker.packWorldBundle(
                worldsDir = worldsDir,
                modConfigsDir = modConfigsDir.takeIf { it.isDirectory },
                worldFileName = session.worldFileName,
                outputZip = outZip,
            )
            if (packed == null) {
                onLog(AppStrings.get(R.string.sync_log_line_reason, reason, AppStrings.get(R.string.sync_no_wld_skip)), false)
                return false
            }

            if (packed.sha256 == session.lastUploadedSha256 && session.currentRevision > 0) {
                return false
            }

            val result = api.uploadWorld(
                groupId = session.groupId,
                leaseToken = session.leaseToken,
                bundle = packed,
                baseRevision = session.currentRevision,
                worldName = session.worldName,
            )
            session.currentRevision = result.revision
            session.lastUploadedSha256 = result.sha256

            store.getLinkForServer(session.serverId)?.let { existing ->
                store.saveLink(
                    existing.copy(
                        localWorldRevision = result.revision,
                        localWorldSha256 = result.sha256,
                        lastSyncedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
            if (!result.unchanged) {
                onLog(
                    AppStrings.get(R.string.sync_log_line_reason, reason, AppStrings.get(R.string.sync_uploaded_rev, result.revision, MemoryAllocation.formatBytes(result.sizeBytes))),
                    false,
                )
            }
            return !result.unchanged
        } catch (err: SyncApiException) {
            if (err.statusCode == 429 && err.retryAfterSeconds != null) {
                onLog(AppStrings.get(R.string.sync_log_line_reason, reason, AppStrings.get(R.string.sync_cooldown, err.retryAfterSeconds)), false)
            } else {
                onLog(AppStrings.get(R.string.sync_log_reason_failed, reason, err.message), true)
            }
            return false
        } catch (err: Exception) {
            onLog(AppStrings.get(R.string.sync_log_reason_failed, reason, err.message ?: err.javaClass.simpleName), true)
            return false
        } finally {
            outZip.delete()
        }
    }

    /** Uploads one final world snapshot (when requested) and releases the exclusive host lease. */
    fun releaseSession(
        session: ActiveSyncSession,
        uploadFinalWorld: Boolean,
        onLog: (String, Boolean) -> Unit,
    ) {
        if (uploadFinalWorld) {
            uploadWorldNow(session, reason = AppStrings.get(R.string.sync_reason_final_stop), onLog = onLog)
        }
        runCatching {
            api.releaseHost(session.groupId, session.leaseToken)
        }.onSuccess {
            onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_released_lock, session.groupName)), false)
        }.onFailure { err ->
            onLog(AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_release_notice, err.message ?: err.javaClass.simpleName)), true)
        }
    }

    /** Manual pull from Server Settings (does not claim host lease). */
    fun pullLatestToServer(server: ServerConfig, includeMods: Boolean = true): String {
        val link = store.getLinkForServer(server.id)
            ?: throw IllegalStateException(AppStrings.get(R.string.sync_not_linked_cloud))
        val worldFileName = TerrariaServerConfigGenerator.worldFileName(server)
        val worldsDir = ServerRuntimePaths.worldsDir(filesDir, server.id)
        val modConfigsDir = ServerRuntimePaths.modConfigsDir(filesDir, server.id)
        val dlFile = File(tempDir, "manual-pull-${server.id}.zip")
        val notes = mutableListOf<String>()

        var nextRev = link.localWorldRevision
        var nextSha = link.localWorldSha256
        try {
            val localWldExists = File(worldsDir, "$worldFileName.wld").isFile
            val dl = api.downloadWorld(
                groupId = link.groupId,
                destFile = dlFile,
                ifNoneMatchSha256 = if (localWldExists) link.localWorldSha256 else null,
            )
            if (dl.notModified) {
                notes += AppStrings.get(R.string.sync_world_up_to_date, dl.revision)
            } else {
                val files = WorldSyncPacker.extractWorldBundle(
                    zipFile = dlFile,
                    worldsDir = worldsDir,
                    modConfigsDir = if (server.software.supportsMods) modConfigsDir else null,
                    targetWorldFileName = worldFileName,
                )
                nextRev = dl.revision
                nextSha = dl.sha256 ?: WorldSyncPacker.sha256File(dlFile)
                notes += AppStrings.get(R.string.sync_pulled_world, nextRev, files.size)
            }
        } catch (err: SyncApiException) {
            if (err.statusCode == 404) {
                notes += AppStrings.get(R.string.sync_no_cloud_snapshot)
            } else {
                throw err
            }
        } finally {
            dlFile.delete()
        }

        var nextModRev = link.localModManifestRevision
        if (includeMods && server.software.supportsMods) {
            val modLogs = mutableListOf<String>()
            val modResp = pullModManifestIntoServer(server, link.groupId) { msg, _ -> modLogs += msg }
            nextModRev = modResp.revision
            if (modLogs.isNotEmpty()) notes += modLogs.last().removePrefix(AppStrings.get(R.string.sync_log_line, ""))
        }

        store.saveLink(
            link.copy(
                localWorldRevision = nextRev,
                localWorldSha256 = nextSha,
                localModManifestRevision = nextModRev,
                lastSyncedAtMillis = System.currentTimeMillis(),
            ),
        )
        return notes.joinToString(" · ")
    }

    /**
     * Manual push of the local server's mod manifest (and custom non-Workshop `.tmod` blobs) to its group.
     * Claims a temporary host lease so non-owner friends can also update the shared modpack when offline.
     */
    fun pushModManifestFromServer(server: ServerConfig): String {
        val link = store.getLinkForServer(server.id)
            ?: throw IllegalStateException(AppStrings.get(R.string.sync_not_linked_cloud))
        if (!server.software.supportsMods) {
            throw IllegalStateException(AppStrings.get(R.string.sync_vanilla_no_mods))
        }
        val modRepo = ModRepository(
            modsDir = ServerRuntimePaths.modsDir(filesDir, server.id),
            libraryDir = ServerRuntimePaths.sharedModsLibraryDir(filesDir),
        )
        val installed = modRepo.listMods()
        val enabledItems = installed.filter { it.enabled }
        val enabledIds = enabledItems.map { it.id }
        val workshopIds = enabledItems.mapNotNull { it.workshopId?.trim()?.takeIf { id -> id.matches(Regex("\\d+")) } }.distinct()
        val customMods = mutableListOf<SyncCustomMod>()

        val claim = try {
            api.claimHost(link.groupId, address = null)
        } catch (err: SyncApiException) {
            if (err.statusCode == 409) {
                val who = err.conflictHost?.username ?: AppStrings.get(R.string.sync_another_friend)
                throw SyncApiException(409, AppStrings.get(R.string.sync_hosting_wait_mods, who), err.conflictHost)
            }
            throw err
        }

        try {
            var skippedCustom = 0
            enabledItems.filter { it.workshopId.isNullOrBlank() && it.file.isFile }.forEach { mod ->
                val sha = WorldSyncPacker.sha256File(mod.file)
                try {
                    api.uploadCustomMod(link.groupId, mod.file, sha, leaseToken = claim.leaseToken)
                    customMods += SyncCustomMod(name = mod.fileName, sha256 = sha, sizeBytes = mod.file.length())
                } catch (err: SyncApiException) {
                    // Public sync servers disable raw custom .tmod uploads (Workshop-only); still push Workshop manifest.
                    if (err.statusCode == 403) skippedCustom += 1 else throw err
                }
            }

            val resp = api.putMods(
                groupId = link.groupId,
                manifest = SyncModManifest(enabled = enabledIds, workshopIds = workshopIds, customMods = customMods),
                software = "tmodloader",
                softwareVersion = server.version,
                leaseToken = claim.leaseToken,
            )
            store.saveLink(link.copy(localModManifestRevision = resp.revision, lastSyncedAtMillis = System.currentTimeMillis()))
            val skipNote = if (skippedCustom > 0) AppStrings.get(R.string.sync_skip_note, skippedCustom) else ""
            return AppStrings.get(R.string.sync_pushed_manifest, resp.revision, enabledIds.size, workshopIds.size, customMods.size, skipNote)
        } finally {
            runCatching { api.releaseHost(link.groupId, claim.leaseToken) }
        }
    }

    private fun pullModManifestIntoServer(
        server: ServerConfig,
        groupId: String,
        onLog: (String, Boolean) -> Unit,
    ): SyncModManifestResponse {
        val resp = api.getMods(groupId)
        val manifest = resp.manifest
        if (resp.revision == 0 && manifest.enabled.isEmpty() && manifest.customMods.isEmpty()) {
            return resp
        }
        val libraryDir = ServerRuntimePaths.sharedModsLibraryDir(filesDir).apply { mkdirs() }
        val modRepo = ModRepository(
            modsDir = ServerRuntimePaths.modsDir(filesDir, server.id),
            libraryDir = libraryDir,
        )

        var downloadedCustom = 0
        manifest.customMods.forEach { custom ->
            val safeName = safeCustomModFileName(custom.name) ?: return@forEach
            val target = File(libraryDir, safeName)
            val alreadyValid = target.isFile && runCatching { WorldSyncPacker.sha256File(target) == custom.sha256 }.getOrDefault(false)
            if (!alreadyValid) {
                api.downloadCustomMod(groupId, custom.sha256, target)
                downloadedCustom++
            }
        }

        modRepo.replaceEnabledIds(manifest.enabled)
        val installedLower = modRepo.listMods().map { it.id.lowercase(Locale.US) }.toSet()
        val missingMods = manifest.enabled.filter { it.lowercase(Locale.US) !in installedLower }
        if (missingMods.isNotEmpty()) {
            onLog(
                AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_missing_mods, missingMods.size, missingMods.take(4).joinToString(", "), manifest.workshopIds.take(5).joinToString(", "))),
                true,
            )
        } else {
            onLog(
                AppStrings.get(R.string.sync_log_line, AppStrings.get(R.string.sync_synced_modpack, resp.revision, manifest.enabled.size, if (downloadedCustom > 0) AppStrings.get(R.string.sync_custom_downloaded_suffix, downloadedCustom) else "")),
                false,
            )
        }
        return resp
    }

    private fun safeCustomModFileName(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..") || trimmed.contains('\u0000')) {
            return null
        }
        return if (trimmed.lowercase(Locale.US).endsWith(".tmod")) trimmed else null
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 45_000L
    }
}
