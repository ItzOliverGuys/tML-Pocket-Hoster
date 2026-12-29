package com.tml.pockethoster.desktop

import com.tml.pockethoster.desktop.mods.DesktopModRepository
import com.tml.pockethoster.desktop.mods.TmodReader
import com.tml.pockethoster.desktop.sync.DesktopSyncCoordinator
import com.tml.pockethoster.desktop.sync.SyncStore
import com.tml.pockethoster.domain.DependencyReport
import com.tml.pockethoster.domain.FreeFrpRelay
import com.tml.pockethoster.domain.InstalledModInfo
import com.tml.pockethoster.domain.ModDependencyResolver
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.ui.app.AppUpdateCheckResult
import com.tml.pockethoster.ui.app.AppUpdateInfo
import com.tml.pockethoster.ui.app.HomeSyncBadge
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.domain.WorldFileChoice
import com.tml.pockethoster.domain.WorldFileInfo
import com.tml.pockethoster.storage.ServerProfileCodec
import com.tml.pockethoster.storage.ServerStorageLayout
import com.tml.pockethoster.ui.app.AUTO_SNAPSHOTS_KEPT
import com.tml.pockethoster.ui.app.AppPlatform
import com.tml.pockethoster.ui.app.ServerFileEntry
import com.tml.pockethoster.ui.app.TextFileResult
import com.tml.pockethoster.ui.app.WorldSnapshotInfo
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java.awt.Desktop
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import javax.swing.SwingUtilities
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString

/**
 * Desktop implementation of [AppPlatform] for Windows and Linux:
 * - Byte-compatible `server.properties` persistence via [ServerProfileCodec]
 * - Confined server folder browsing, UTF-8 text editing, and Swing file Import/Export
 * - Rolling compressed world snapshots (`.wld` + `.twld`)
 * - 3-second TCP relay reachability check for `freefrp.com`
 */
class DesktopAppPlatform(
    private val paths: DesktopPaths,
    totalSystemRamBytes: Long = DesktopLaunchBuilder.detectSystemRamBytes(),
    private val syncCoordinator: DesktopSyncCoordinator? = null,
    private val appUpdater: DesktopAppUpdater = DesktopAppUpdater(paths),
    private val onExitForUpdate: () -> Unit = {},
) : AppPlatform {
    override val displayName: String = paths.os.displayName
    override val appVersionLabel: String = appUpdater.buildInfo.label
    override val appUpdaterSupported: Boolean = true

    override fun checkForAppUpdate(onDone: (AppUpdateCheckResult) -> Unit) {
        Thread({
            onDone(appUpdater.checkForUpdate())
        }, "desktop-update-check").apply {
            isDaemon = true
            start()
        }
    }

    override fun downloadAndApplyUpdate(
        update: AppUpdateInfo,
        onProgress: (bytesDone: Long, bytesTotal: Long) -> Unit,
        onDone: (String?) -> Unit,
    ) {
        Thread({
            val msg = appUpdater.downloadAndLaunchInstaller(
                update = update,
                onProgress = onProgress,
                onReadyToExit = onExitForUpdate,
            )
            onDone(msg)
        }, "desktop-update-download").apply {
            isDaemon = true
            start()
        }
    }
    override val tModLoaderSupported: Boolean = true
    override val forceStopSupported: Boolean = true
    override val memoryAllocationSupported: Boolean = true
    override val maxMemoryMb: Int = DesktopLaunchBuilder.computeMaxServerMemoryMb(totalSystemRamBytes, paths.os)
    override val singleSessionTml: Boolean = false
    override val fileOperationsSupported: Boolean = true
    override val profilesPersisted: Boolean = true
    override val publicIpSupported: Boolean = true
    override val worldSnapshotsSupported: Boolean = true
    override val importExportSupported: Boolean = true
    override val worldTransferSupported: Boolean = true
    override val openInSystemExplorerSupported: Boolean = true
    override val zipSupported: Boolean = true
    override val tmlZipImportSupported: Boolean = true

    override fun enabledModCount(serverId: String): Int? = runCatching {
        val repo = DesktopModRepository(paths.modsDir(serverId), paths.sharedModsLibraryDir)
        repo.readEnabledIds().size
    }.getOrNull()

    override fun checkModDependencies(server: ServerConfig): DependencyReport {
        if (server.software != ServerSoftware.TMODLOADER) return DependencyReport.EMPTY
        return runCatching {
            val srvModsDir = paths.modsDir(server.id)
            val libDir = paths.sharedModsLibraryDir
            val repo = DesktopModRepository(srvModsDir, libDir)
            val enabledSet = repo.readEnabledIds().map { it.lowercase() }.toSet()
            if (enabledSet.isEmpty()) return DependencyReport.EMPTY

            val installed = mutableListOf<InstalledModInfo>()
            val seenFiles = HashSet<String>()
            listOf(srvModsDir, libDir).forEach { dir ->
                dir.listFiles()?.filter { it.isFile && it.name.endsWith(".tmod", ignoreCase = true) }?.forEach { file ->
                    if (!seenFiles.add(file.canonicalPath)) return@forEach
                    val meta = runCatching { TmodReader.readCached(file) }.getOrNull()
                    val modName = meta?.name?.ifBlank { file.nameWithoutExtension } ?: file.nameWithoutExtension
                    installed += InstalledModInfo(
                        name = modName,
                        version = meta?.version.orEmpty(),
                        enabled = modName.lowercase() in enabledSet,
                        displayName = meta?.cleanTitle ?: modName,
                        modReferences = meta?.dependencies.orEmpty(),
                        weakReferences = meta?.optionalDependencies.orEmpty(),
                    )
                }
            }
            ModDependencyResolver.check(installed)
        }.getOrDefault(DependencyReport.EMPTY)
    }

    override fun enableMods(server: ServerConfig, modIds: List<String>): String? = runCatching {
        val repo = DesktopModRepository(paths.modsDir(server.id), paths.sharedModsLibraryDir)
        modIds.forEach { repo.setModEnabled(it, true) }
        repo.syncEnabledModsToServerDir()
        null
    }.getOrElse { it.message ?: resString(Res.string.dplat_enable_deps_failed) }

    override fun loadHomeSyncBadges(): Map<String, HomeSyncBadge> = runCatching {
        val store = syncCoordinator?.store ?: SyncStore(paths.syncRootDir)
        store.loadAllLinks().associate { link ->
            link.serverId to HomeSyncBadge(
                groupId = link.groupId,
                groupName = link.groupName,
                syncIntervalMinutes = link.syncIntervalMinutes,
            )
        }
    }.getOrDefault(emptyMap())

    override fun refreshHomeSyncBadges(onDone: (Map<String, HomeSyncBadge>) -> Unit) {
        val coord = syncCoordinator ?: run {
            onDone(loadHomeSyncBadges())
            return
        }
        Thread({
            val store = coord.store
            val links = store.loadAllLinks()
            val session = store.loadSession()
            if (links.isEmpty() || session == null) {
                onDone(loadHomeSyncBadges())
                return@Thread
            }
            val remoteById = runCatching { coord.api.listGroups().associateBy { it.id } }.getOrDefault(emptyMap())
            val badges = links.associate { link ->
                val remote = remoteById[link.groupId]
                val host = remote?.host?.takeIf { it.active && it.userId != session.user.id }
                link.serverId to HomeSyncBadge(
                    groupId = link.groupId,
                    groupName = remote?.name ?: link.groupName,
                    hostedByOtherUsername = host?.username,
                    hostedByOtherAddress = host?.address,
                    syncIntervalMinutes = link.syncIntervalMinutes,
                )
            }
            onDone(badges)
        }, "desktop-sync-badges").apply {
            isDaemon = true
            start()
        }
    }

    override fun createZipArchive(
        serverId: String,
        parent: List<String>,
        itemNames: List<String>,
        archiveName: String,
    ): String? {
        if (itemNames.isEmpty()) return resString(Res.string.dplat_select_at_least_one)
        val safeArchiveName = archiveName.trim().let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }
        val outFile = resolveConfined(serverId, parent + safeArchiveName) ?: return resString(Res.string.dplat_invalid_archive_name)
        if (outFile.exists()) return resString(Res.string.dplat_archive_exists, safeArchiveName)
        return runCatching {
            outFile.parentFile?.mkdirs()
            ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                fun addRecursive(file: File, basePrefix: String) {
                    val entryName = if (basePrefix.isEmpty()) file.name else "$basePrefix/${file.name}"
                    if (file.isDirectory) {
                        val kids = file.listFiles().orEmpty()
                        if (kids.isEmpty()) {
                            zos.putNextEntry(ZipEntry("$entryName/"))
                            zos.closeEntry()
                        } else {
                            kids.forEach { addRecursive(it, entryName) }
                        }
                    } else if (file.isFile && file.canonicalPath != outFile.canonicalPath) {
                        zos.putNextEntry(ZipEntry(entryName))
                        FileInputStream(file).use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
                itemNames.forEach { name ->
                    val target = resolveConfined(serverId, parent + name) ?: return@forEach
                    if (target.exists()) addRecursive(target, "")
                }
            }
            null
        }.getOrElse {
            outFile.delete()
            it.message ?: resString(Res.string.dplat_zip_create_failed)
        }
    }

    override fun extractZipArchive(serverId: String, path: List<String>): String? {
        val zipFile = resolveConfined(serverId, path) ?: return resString(Res.string.dplat_invalid_zip_path)
        if (!zipFile.isFile) return resString(Res.string.dplat_zip_not_found)
        val destDir = zipFile.parentFile ?: return resString(Res.string.dplat_invalid_target_folder)
        val destCanonical = destDir.canonicalFile
        return runCatching {
            ZipFile(zipFile).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val cleanName = entry.name.replace('\\', '/').trimStart('/')
                    if (cleanName.isEmpty() || cleanName.contains("..")) continue
                    val out = File(destCanonical, cleanName).canonicalFile
                    if (!out.path.startsWith(destCanonical.path + File.separator) && out != destCanonical) {
                        throw SecurityException(resString(Res.string.dplat_unsafe_zip_path, entry.name))
                    }
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        zf.getInputStream(entry).use { input ->
                            FileOutputStream(out).use { output -> input.copyTo(output) }
                        }
                    }
                }
            }
            null
        }.getOrElse { it.message ?: resString(Res.string.dplat_zip_extract_failed) }
    }

    override fun importTmlZip(onDone: (String?) -> Unit) {
        SwingUtilities.invokeLater {
            val chooser = JFileChooser().apply {
                dialogTitle = resString(Res.string.dplat_select_custom_tml_zip)
                fileSelectionMode = JFileChooser.FILES_ONLY
                isMultiSelectionEnabled = false
            }
            val result = chooser.showOpenDialog(null)
            if (result != JFileChooser.APPROVE_OPTION) {
                onDone(null)
                return@invokeLater
            }
            val chosen = chooser.selectedFile
            Thread({
                val err = runCatching {
                    if (!chosen.isFile || !chosen.name.endsWith(".zip", ignoreCase = true)) {
                        return@runCatching resString(Res.string.dplat_choose_valid_zip)
                    }
                    paths.ensureBaseDirs()
                    chosen.copyTo(paths.tmlImportZip, overwrite = true)
                    null
                }.getOrElse { it.message ?: resString(Res.string.dplat_tml_zip_import_failed) }
                onDone(err)
            }, "desktop-import-tml-zip").apply {
                isDaemon = true
                start()
            }
        }
    }

    override fun openInSystemExplorer(serverId: String, path: List<String>): String? {
        val target = resolveConfined(serverId, path) ?: return resString(Res.string.dplat_invalid_folder_path)
        target.mkdirs()
        return openDirectoryInOs(target)
    }

    fun openDirectoryInOs(dir: File): String? = runCatching {
        dir.mkdirs()
        when (paths.os) {
            DesktopOs.LINUX -> {
                ProcessBuilder("xdg-open", dir.absolutePath).start()
            }
            else -> {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().open(dir)
                } else {
                    throw IllegalStateException(resString(Res.string.dplat_file_browser_unavailable))
                }
            }
        }
        null
    }.getOrElse { it.message ?: resString(Res.string.dplat_could_not_open_folder) }

    override fun testRelay(onDone: (Boolean, String) -> Unit) {
        Thread({
            val startNs = System.nanoTime()
            val result = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(FreeFrpRelay.HOST, FreeFrpRelay.CONTROL_PORT), 3_000)
                }
                val ms = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                true to resString(Res.string.relay_answered_in_ms, FreeFrpRelay.LABEL, ms)
            }.getOrElse { err ->
                false to "${FreeFrpRelay.LABEL}: ${err.message ?: err.javaClass.simpleName}"
            }
            SwingUtilities.invokeLater { onDone(result.first, result.second) }
        }, "desktop-relay-probe").apply {
            isDaemon = true
            start()
        }
    }

    override fun loadServers(): List<ServerConfig> {
        val dir = paths.profilesDir
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isDirectory && ServerStorageLayout.isValidServerId(it.name) }
            ?.mapNotNull { profileDir ->
                val prop = File(profileDir, ServerStorageLayout.PROFILE_FILE_NAME)
                if (!prop.isFile) return@mapNotNull null
                runCatching {
                    ServerProfileCodec.decode(prop.readText(Charsets.ISO_8859_1), expectedId = profileDir.name)
                }.getOrNull()
            }
            ?.sortedByDescending { it.createdAt }
            .orEmpty()
    }

    override fun saveServer(server: ServerConfig): String? = runCatching {
        require(ServerStorageLayout.isValidServerId(server.id)) { resString(Res.string.dplat_invalid_server_id) }
        paths.ensureBaseDirs()
        val pDir = paths.profileDir(server.id).apply { mkdirs() }
        val target = File(pDir, ServerStorageLayout.PROFILE_FILE_NAME)
        val tmp = File(pDir, "${target.name}.tmp")
        tmp.writeText(ServerProfileCodec.encode(server), Charsets.ISO_8859_1)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        paths.serverDir(server.id).mkdirs()
        null
    }.getOrElse { it.message ?: resString(Res.string.dplat_could_not_save_server) }

    override fun deleteServer(serverId: String): String? = runCatching {
        require(ServerStorageLayout.isValidServerId(serverId)) { resString(Res.string.dplat_invalid_server_id) }
        paths.serverDir(serverId).deleteRecursively()
        paths.profileDir(serverId).deleteRecursively()
        paths.snapshotsDir(serverId).deleteRecursively()
        paths.frpRunDir(serverId).deleteRecursively()
        null
    }.getOrElse { it.message ?: resString(Res.string.dplat_could_not_delete_server) }

    override fun serverFolderEntries(serverId: String): List<ServerFileEntry> =
        listServerFolder(serverId, emptyList())

    override fun listServerFolder(serverId: String, path: List<String>): List<ServerFileEntry> {
        val dir = resolveConfined(serverId, path) ?: return emptyList()
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { ServerStorageLayout.isSafeSegment(it.name) && !Files.isSymbolicLink(it.toPath()) }
            ?.map { child ->
                val isDir = child.isDirectory
                val childCount = if (isDir) {
                    child.listFiles()?.count { ServerStorageLayout.isSafeSegment(it.name) } ?: 0
                } else {
                    null
                }
                ServerFileEntry(
                    name = child.name,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) null else child.length(),
                    childCount = childCount,
                )
            }
            ?.sortedWith(compareByDescending<ServerFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            .orEmpty()
    }

    override fun readTextFile(serverId: String, path: List<String>): TextFileResult {
        val file = resolveConfined(serverId, path) ?: return TextFileResult.Failed(resString(Res.string.dplat_invalid_file_path))
        if (!file.isFile) return TextFileResult.Failed(resString(Res.string.dplat_file_not_found))
        val size = file.length()
        if (size > MAX_EDITOR_BYTES) return TextFileResult.TooLarge(size, MAX_EDITOR_BYTES)
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.any { it == 0.toByte() }) return TextFileResult.NotText
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text = decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            TextFileResult.Text(text)
        }.getOrElse { TextFileResult.NotText }
    }

    override fun writeTextFile(serverId: String, path: List<String>, text: String): String? {
        val file = resolveConfined(serverId, path) ?: return resString(Res.string.dplat_invalid_file_path)
        if (path.isEmpty()) return resString(Res.string.dplat_cannot_overwrite_server_folder)
        return runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            null
        }.getOrElse { it.message ?: resString(Res.string.dplat_could_not_save_file) }
    }

    override fun createFolder(serverId: String, parent: List<String>, name: String): String? {
        ServerStorageLayout.fileNameProblem(name)?.let { return it }
        val target = resolveConfined(serverId, parent + name) ?: return resString(Res.string.dplat_invalid_folder_path)
        if (target.exists()) return resString(Res.string.dplat_already_exists, name)
        return if (target.mkdirs()) null else resString(Res.string.dplat_could_not_create_folder, name)
    }

    override fun createTextFile(serverId: String, parent: List<String>, name: String): String? {
        ServerStorageLayout.fileNameProblem(name)?.let { return it }
        val target = resolveConfined(serverId, parent + name) ?: return resString(Res.string.dplat_invalid_file_path)
        if (target.exists()) return resString(Res.string.dplat_already_exists, name)
        return runCatching {
            target.parentFile?.mkdirs()
            target.writeText("", Charsets.UTF_8)
            null
        }.getOrElse { it.message ?: resString(Res.string.dplat_could_not_create_file, name) }
    }

    override fun renameItem(serverId: String, path: List<String>, newName: String): String? {
        if (path.isEmpty()) return resString(Res.string.dplat_cannot_rename_server_folder)
        ServerStorageLayout.fileNameProblem(newName)?.let { return it }
        val source = resolveConfined(serverId, path) ?: return resString(Res.string.dplat_invalid_source_path)
        val target = resolveConfined(serverId, path.dropLast(1) + newName) ?: return resString(Res.string.dplat_invalid_destination_name)
        if (!source.exists()) return resString(Res.string.dplat_item_not_found)
        if (target.exists()) return resString(Res.string.dplat_already_exists, newName)
        return if (source.renameTo(target)) null else resString(Res.string.dplat_could_not_rename)
    }

    override fun deleteItem(serverId: String, path: List<String>): String? {
        if (path.isEmpty()) return resString(Res.string.dplat_cannot_delete_server_folder)
        val target = resolveConfined(serverId, path) ?: return resString(Res.string.dplat_invalid_path)
        if (!target.exists()) return resString(Res.string.dplat_item_not_found)
        return if (target.deleteRecursively()) null else resString(Res.string.dplat_could_not_delete)
    }

    override fun importInto(serverId: String, parent: List<String>, onDone: (String?) -> Unit) {
        val destDir = resolveConfined(serverId, parent)
        if (destDir == null) {
            onDone(resString(Res.string.dplat_invalid_destination_folder))
            return
        }
        SwingUtilities.invokeLater {
            val chooser = JFileChooser().apply {
                dialogTitle = resString(Res.string.dplat_import_files_title)
                fileSelectionMode = JFileChooser.FILES_ONLY
                isMultiSelectionEnabled = true
            }
            val res = chooser.showOpenDialog(null)
            if (res != JFileChooser.APPROVE_OPTION) {
                onDone(null)
                return@invokeLater
            }
            val selected = chooser.selectedFiles?.toList().orEmpty()
            Thread({
                val err = runCatching {
                    destDir.mkdirs()
                    for (src in selected) {
                        if (!src.isFile) continue
                        val out = File(destDir, src.name)
                        src.copyTo(out, overwrite = true)
                    }
                    null
                }.getOrElse { it.message ?: resString(Res.string.dplat_import_failed) }
                SwingUtilities.invokeLater { onDone(err) }
            }, "desktop-import").start()
        }
    }

    override fun exportItem(serverId: String, path: List<String>, onDone: (String?) -> Unit) {
        val src = resolveConfined(serverId, path)
        if (src == null || !src.exists()) {
            onDone(resString(Res.string.dplat_item_not_found))
            return
        }
        SwingUtilities.invokeLater {
            val chooser = JFileChooser().apply {
                dialogTitle = resString(Res.string.dplat_export_title, src.name)
                selectedFile = File(src.name)
            }
            val res = chooser.showSaveDialog(null)
            if (res != JFileChooser.APPROVE_OPTION) {
                onDone(null)
                return@invokeLater
            }
            val dest = chooser.selectedFile
            Thread({
                val err = runCatching {
                    if (src.isDirectory) {
                        src.copyRecursively(dest, overwrite = true)
                    } else {
                        src.copyTo(dest, overwrite = true)
                    }
                    null
                }.getOrElse { it.message ?: resString(Res.string.dplat_export_failed) }
                SwingUtilities.invokeLater { onDone(err) }
            }, "desktop-export").start()
        }
    }

    override fun isAwgWorld(server: ServerConfig): Boolean =
        com.tml.pockethoster.desktop.awg.DesktopAwgWorldMarker.isAwgWorld(paths, server)

    override fun importWorld(server: ServerConfig, onDone: (importedBaseName: String?, error: String?) -> Unit) {
        SwingUtilities.invokeLater {
            val chooser = JFileChooser().apply {
                dialogTitle = resString(Res.string.world_transfer_import)
                fileSelectionMode = JFileChooser.FILES_ONLY
                isMultiSelectionEnabled = true
                fileFilter = FileNameExtensionFilter("Terraria Worlds (.wld, .twld, .zip)", "wld", "twld", "zip")
            }
            if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) {
                onDone(null, null)
                return@invokeLater
            }
            val picked = chooser.selectedFiles?.toList().orEmpty()
            Thread({
                val res = runCatching {
                    val worldsDir = paths.worldsDir(server.id).apply { mkdirs() }
                    var primaryBase: String? = null
                    var importedAny = false
                    for (src in picked) {
                        if (!src.isFile) continue
                        val lower = src.name.lowercase()
                        if (lower.endsWith(".zip")) {
                            val rootCanon = worldsDir.canonicalPath + File.separator
                            ZipFile(src).use { zip ->
                                val entries = zip.entries()
                                while (entries.hasMoreElements()) {
                                    val e = entries.nextElement()
                                    if (e.isDirectory) continue
                                    val leaf = e.name.replace('\\', '/').substringAfterLast('/').trim()
                                    if (leaf.startsWith("._")) continue
                                    val l = leaf.lowercase()
                                    val ext = when {
                                        l.endsWith(".wld") -> ".wld"
                                        l.endsWith(".twld") -> ".twld"
                                        else -> continue
                                    }
                                    val base = leaf.substring(0, leaf.length - ext.length).trim()
                                    if (!WorldFileChoice.isValidBaseName(base)) continue
                                    val dest = File(worldsDir, "$base$ext")
                                    if (!dest.canonicalPath.startsWith(rootCanon)) continue
                                    zip.getInputStream(e).use { input ->
                                        FileOutputStream(dest).use { out -> input.copyTo(out) }
                                    }
                                    importedAny = true
                                    if (ext == ".wld" && primaryBase == null) primaryBase = base
                                }
                            }
                        } else if (lower.endsWith(".wld") || lower.endsWith(".twld")) {
                            val ext = if (lower.endsWith(".wld")) ".wld" else ".twld"
                            val base = src.name.substring(0, src.name.length - ext.length).trim()
                            if (!WorldFileChoice.isValidBaseName(base)) continue
                            src.copyTo(File(worldsDir, "$base$ext"), overwrite = true)
                            importedAny = true
                            if (ext == ".wld" && primaryBase == null) primaryBase = base
                        }
                    }
                    if (!importedAny) throw IOException("No .wld, .twld, or world .zip files found")
                    primaryBase
                }
                SwingUtilities.invokeLater {
                    res.onSuccess { onDone(it, null) }
                        .onFailure { onDone(null, it.message ?: resString(Res.string.dplat_import_failed)) }
                }
            }, "desktop-import-world").start()
        }
    }

    override fun exportWorld(server: ServerConfig, baseName: String, onDone: (String?) -> Unit) {
        val worldsDir = paths.worldsDir(server.id)
        val wld = File(worldsDir, "$baseName.wld")
        if (!wld.isFile || wld.length() == 0L) {
            onDone(resString(Res.string.dplat_item_not_found))
            return
        }
        val twld = File(worldsDir, "$baseName.twld").takeIf { it.isFile && it.length() > 0L }
        val asZip = twld != null
        val suggested = if (asZip) "$baseName-world.zip" else "$baseName.wld"
        SwingUtilities.invokeLater {
            val chooser = JFileChooser().apply {
                dialogTitle = resString(Res.string.dplat_export_title, suggested)
                selectedFile = File(suggested)
            }
            if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) {
                onDone(null)
                return@invokeLater
            }
            val dest = chooser.selectedFile
            Thread({
                val err = runCatching {
                    if (asZip) {
                        ZipOutputStream(FileOutputStream(dest).buffered()).use { zos ->
                            for (f in listOfNotNull(wld, twld)) {
                                zos.putNextEntry(ZipEntry(f.name))
                                f.inputStream().buffered().use { it.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                    } else {
                        wld.copyTo(dest, overwrite = true)
                    }
                    null
                }.getOrElse { it.message ?: resString(Res.string.dplat_export_failed) }
                SwingUtilities.invokeLater { onDone(err) }
            }, "desktop-export-world").start()
        }
    }

    override fun listWorldFiles(server: ServerConfig): List<WorldFileInfo> {
        val dir = paths.worldsDir(server.id)
        val files = dir.listFiles() ?: return emptyList()
        return WorldFileChoice.selectable(
            files.filter { it.isFile && WorldFileChoice.isSelectableFileName(it.name) }.map {
                val base = it.name.removeSuffix(WorldFileChoice.WORLD_EXTENSION)
                WorldFileInfo(
                    baseName = base,
                    sizeBytes = it.length(),
                    lastModifiedMs = it.lastModified(),
                    hasTwld = File(dir, "$base.twld").let { twld -> twld.isFile && twld.length() > 0L },
                )
            },
        )
    }

    override fun worldFileExists(server: ServerConfig): Boolean {
        val baseName = TerrariaServerConfigText.worldFileName(server)
        return File(paths.worldsDir(server.id), "$baseName.wld").isFile
    }

    override fun listWorldSnapshots(server: ServerConfig): List<WorldSnapshotInfo> {
        val dir = paths.snapshotsDir(server.id)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.extension.equals("zip", ignoreCase = true) }
            ?.mapNotNull { file -> parseSnapshotMeta(file) }
            ?.sortedByDescending { it.createdAtMs }
            .orEmpty()
    }

    override fun createWorldSnapshot(server: ServerConfig, automatic: Boolean): String? = runCatching {
        val worldsDir = paths.worldsDir(server.id)
        val baseName = TerrariaServerConfigText.worldFileName(server)
        val worldFiles = listOf("$baseName.wld", "$baseName.twld")
            .map { File(worldsDir, it) }
            .filter { it.isFile }
        if (worldFiles.isEmpty()) return resString(Res.string.dplat_world_not_created)

        val snapDir = paths.snapshotsDir(server.id).apply { mkdirs() }
        val now = System.currentTimeMillis()
        val tag = if (automatic) "auto" else "manual"
        val snapFile = File(snapDir, "snap-$now-$tag-${worldFiles.size}.zip")
        ZipOutputStream(FileOutputStream(snapFile)).use { zos ->
            for (wf in worldFiles) {
                zos.putNextEntry(ZipEntry(wf.name))
                FileInputStream(wf).use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        if (automatic) {
            val autos = listWorldSnapshots(server).filter { it.automatic }
            if (autos.size > AUTO_SNAPSHOTS_KEPT) {
                autos.drop(AUTO_SNAPSHOTS_KEPT).forEach { old ->
                    File(snapDir, old.id).delete()
                }
            }
        }
        null
    }.getOrElse { it.message ?: resString(Res.string.dplat_snapshot_create_failed) }

    override fun restoreWorldSnapshot(server: ServerConfig, snapshotId: String): String? = runCatching {
        if (!ServerStorageLayout.isSafeSegment(snapshotId)) return resString(Res.string.dplat_invalid_snapshot_id)
        val snapFile = File(paths.snapshotsDir(server.id), snapshotId)
        if (!snapFile.isFile) return resString(Res.string.dplat_snapshot_not_found)
        val worldsDir = paths.worldsDir(server.id).apply { mkdirs() }
        val rootCanonical = worldsDir.canonicalPath + File.separator
        ZipFile(snapFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name.substringAfterLast('/').substringAfterLast('\\')
                if (!ServerStorageLayout.isSafeSegment(name)) continue
                val out = File(worldsDir, name)
                if (!out.canonicalPath.startsWith(rootCanonical)) continue
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
            }
        }
        null
    }.getOrElse { it.message ?: resString(Res.string.dplat_snapshot_restore_failed) }

    override fun deleteWorldSnapshot(server: ServerConfig, snapshotId: String): String? {
        if (!ServerStorageLayout.isSafeSegment(snapshotId)) return resString(Res.string.dplat_invalid_snapshot_id)
        val snapFile = File(paths.snapshotsDir(server.id), snapshotId)
        return if (!snapFile.exists() || snapFile.delete()) null else resString(Res.string.dplat_snapshot_delete_failed)
    }

    override fun lanEndpoint(port: Int): String? {
        val ip = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { it.inetAddresses.toList().filterIsInstance<Inet4Address>() }
                .firstOrNull { it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull() ?: "127.0.0.1"
        return "$ip:$port"
    }

    internal fun resolveConfined(serverId: String, path: List<String>): File? {
        if (!ServerStorageLayout.isValidServerId(serverId)) return null
        val root = paths.serverDir(serverId)
        var current = root
        for (segment in path) {
            if (!ServerStorageLayout.isSafeSegment(segment)) return null
            current = File(current, segment)
        }
        val rootCanon = root.canonicalPath
        val targetCanon = current.canonicalPath
        return if (targetCanon == rootCanon || targetCanon.startsWith(rootCanon + File.separator)) current else null
    }

    private fun parseSnapshotMeta(file: File): WorldSnapshotInfo {
        val match = SNAPSHOT_NAME_REGEX.matchEntire(file.name)
        val created = match?.groupValues?.get(1)?.toLongOrNull() ?: file.lastModified()
        val auto = match?.groupValues?.get(2) == "auto"
        val count = match?.groupValues?.get(3)?.toIntOrNull() ?: 1
        return WorldSnapshotInfo(
            id = file.name,
            createdAtMs = created,
            automatic = auto,
            sizeBytes = file.length(),
            fileCount = count,
        )
    }

    companion object {
        private const val MAX_EDITOR_BYTES = 2L * 1024L * 1024L
        private val SNAPSHOT_NAME_REGEX = Regex("""^snap-(\d+)-(auto|manual)-(\d+)\.zip$""")
    }
}
