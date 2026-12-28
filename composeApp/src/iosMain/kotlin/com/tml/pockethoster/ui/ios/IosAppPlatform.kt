@file:OptIn(ExperimentalForeignApi::class)

package com.tml.pockethoster.ui.ios

import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.engine.DarwinFs
import com.tml.pockethoster.engine.DarwinPaths
import com.tml.pockethoster.engine.DarwinServerStore
import com.tml.pockethoster.engine.IosFrpTunnel
import com.tml.pockethoster.engine.MonoHost
import com.tml.pockethoster.domain.FreeFrpRelay
import com.tml.pockethoster.sync.core.DarwinSyncCoordinator
import com.tml.pockethoster.ui.app.HomeSyncBadge
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSinceNow
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import com.tml.pockethoster.storage.ServerStorageLayout
import com.tml.pockethoster.ui.app.AppPlatform
import com.tml.pockethoster.ui.app.ServerFileEntry
import com.tml.pockethoster.ui.app.TextFileResult
import com.tml.pockethoster.ui.app.WorldSnapshotInfo
import com.tml.pockethoster.ui.app.AUTO_SNAPSHOTS_KEPT
import com.tml.pockethoster.domain.TerrariaServerConfigText
import com.tml.pockethoster.domain.WorldFileChoice
import com.tml.pockethoster.domain.WorldFileInfo
import platform.Foundation.timeIntervalSince1970
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.stringByResolvingSymlinksInPath
import platform.Foundation.stringByStandardizingPath
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject
import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString

/**
 * What iOS offers the shared UI. The Darwin engine runs vanilla Terraria inside the app, so there
 * is no tModLoader (no JIT), no force stop (no separate process) and no RAM allocation.
 *
 * Server profiles are saved by [DarwinServerStore] (Android's server.properties format) and each
 * server's files are in `Documents/tML Pocket Hoster/servers/<uuid>/`, which the Files app also
 * shows. The Files tab works on one server's folder at a time and never shows that path.
 */
class IosAppPlatform(
    private val paths: DarwinPaths,
    private val syncCoordinator: DarwinSyncCoordinator = DarwinSyncCoordinator(paths),
) : AppPlatform {
    private val store = DarwinServerStore(paths)

    override val displayName: String = "iOS"
    override val tModLoaderSupported: Boolean = true
    override val forceStopSupported: Boolean = false
    override val memoryAllocationSupported: Boolean = true
    override val fileOperationsSupported: Boolean = true
    override val profilesPersisted: Boolean = true
    override val importExportSupported: Boolean = true

    /** Only when this build links the in-app frpc library (CI builds it into the IPA). */
    override val publicIpSupported: Boolean by lazy { IosFrpTunnel(paths).isAvailable }

    override fun testRelay(onDone: (Boolean, String) -> Unit) {
        MonoHost.startThread("relay-test") {
            val started = NSDate()
            val error = IosFrpTunnel.testRelay()
            val ms = (-started.timeIntervalSinceNow * 1000).toLong()
            val ok = error == null
            val message = if (ok) resString(Res.string.relay_answered_in_ms, FreeFrpRelay.LABEL, ms) else "${FreeFrpRelay.LABEL}: $error"
            dispatch_async(dispatch_get_main_queue()) { onDone(ok, message) }
        }
    }

    override fun loadServers(): List<ServerConfig> = runCatching { store.load() }.getOrDefault(emptyList())

    override fun loadHomeSyncBadges(): Map<String, HomeSyncBadge> = runCatching {
        syncCoordinator.store.loadAllLinks().associate { link ->
            link.serverId to HomeSyncBadge(
                groupId = link.groupId,
                groupName = link.groupName,
                syncIntervalMinutes = link.syncIntervalMinutes,
            )
        }
    }.getOrDefault(emptyMap())

    override fun refreshHomeSyncBadges(onDone: (Map<String, HomeSyncBadge>) -> Unit) {
        MonoHost.startThread("ios-sync-badges") {
            val links = runCatching { syncCoordinator.store.loadAllLinks() }.getOrDefault(emptyList())
            val session = runCatching { syncCoordinator.store.loadSession() }.getOrNull()
            val badges = if (links.isEmpty() || session == null) {
                loadHomeSyncBadges()
            } else {
                val remoteById = runCatching { syncCoordinator.api.listGroups().associateBy { it.id } }
                    .getOrDefault(emptyMap())
                links.associate { link ->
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
            }
            dispatch_async(dispatch_get_main_queue()) { onDone(badges) }
        }
    }

    override fun saveServer(server: ServerConfig): String? =
        runCatching { store.save(server) }.exceptionOrNull()?.let { it.message ?: resString(Res.string.ios_could_not_save_server) }

    override fun deleteServer(serverId: String): String? =
        runCatching { store.delete(serverId) }.exceptionOrNull()?.let { it.message ?: resString(Res.string.ios_could_not_delete_server) }

    override fun serverFolderEntries(serverId: String): List<ServerFileEntry> = listServerFolder(serverId, emptyList())

    override fun listServerFolder(serverId: String, path: List<String>): List<ServerFileEntry> {
        val dir = resolve(serverId, path) ?: return emptyList()
        if (!DarwinFs.isDirectory(dir)) return emptyList()
        return DarwinFs.list(dir)
            .filter { ServerStorageLayout.isSafeSegment(it) }
            .map { name ->
                val child = "$dir/$name"
                val isDir = DarwinFs.isDirectory(child)
                ServerFileEntry(
                    name = name,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) null else DarwinFs.size(child),
                    childCount = if (isDir) DarwinFs.list(child).size else null,
                )
            }
            .sortedWith(compareByDescending<ServerFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    override fun readTextFile(serverId: String, path: List<String>): TextFileResult {
        val file = resolve(serverId, path)?.takeIf { path.isNotEmpty() } ?: return TextFileResult.Failed(resString(Res.string.ios_invalid_path))
        if (DarwinFs.isDirectory(file)) return TextFileResult.Failed(resString(Res.string.ios_not_a_file))
        val size = DarwinFs.size(file) ?: return TextFileResult.Failed(resString(Res.string.ios_file_not_found))
        if (size > MAX_EDITABLE_BYTES) return TextFileResult.TooLarge(size, MAX_EDITABLE_BYTES)
        val bytes = DarwinFs.read(file) ?: return TextFileResult.Failed(resString(Res.string.ios_could_not_read_file))
        if (bytes.any { it == 0.toByte() }) return TextFileResult.NotText
        val text = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull()
            ?: return TextFileResult.NotText
        return TextFileResult.Text(text)
    }

    override fun writeTextFile(serverId: String, path: List<String>, text: String): String? {
        val file = resolve(serverId, path)?.takeIf { path.isNotEmpty() } ?: return resString(Res.string.ios_invalid_path)
        if (DarwinFs.isDirectory(file)) return resString(Res.string.ios_not_a_file)
        return if (DarwinFs.write(file, text.encodeToByteArray())) null else resString(Res.string.ios_could_not_save_file)
    }

    override fun createFolder(serverId: String, parent: List<String>, name: String): String? {
        ServerStorageLayout.fileNameProblem(name)?.let { return it }
        val dir = resolve(serverId, parent) ?: return resString(Res.string.ios_invalid_path)
        if (!DarwinFs.isDirectory(dir)) DarwinFs.mkdirs(dir)
        if (DarwinFs.exists("$dir/$name")) return resString(Res.string.files_rename_duplicate)
        return if (DarwinFs.mkdirs("$dir/$name")) null else resString(Res.string.ios_could_not_create_folder)
    }

    override fun createTextFile(serverId: String, parent: List<String>, name: String): String? {
        ServerStorageLayout.fileNameProblem(name)?.let { return it }
        val dir = resolve(serverId, parent) ?: return resString(Res.string.ios_invalid_path)
        if (DarwinFs.exists("$dir/$name")) return resString(Res.string.files_rename_duplicate)
        return if (DarwinFs.write("$dir/$name", ByteArray(0))) null else resString(Res.string.ios_could_not_create_file)
    }

    override fun renameItem(serverId: String, path: List<String>, newName: String): String? {
        if (path.isEmpty()) return resString(Res.string.ios_cannot_rename_server_folder)
        ServerStorageLayout.fileNameProblem(newName)?.let { return it }
        val item = resolve(serverId, path) ?: return resString(Res.string.ios_invalid_path)
        if (!DarwinFs.exists(item)) return resString(Res.string.ios_item_not_found)
        val target = item.substringBeforeLast('/') + "/" + newName
        if (newName == path.last()) return null
        if (DarwinFs.exists(target)) return resString(Res.string.files_rename_duplicate)
        return if (DarwinFs.move(item, target)) null else resString(Res.string.ios_could_not_rename)
    }

    override fun deleteItem(serverId: String, path: List<String>): String? {
        if (path.isEmpty()) return resString(Res.string.ios_cannot_delete_server_folder)
        val item = resolve(serverId, path) ?: return resString(Res.string.ios_invalid_path)
        return if (DarwinFs.remove(item)) null else resString(Res.string.ios_could_not_delete)
    }

    override fun importInto(serverId: String, parent: List<String>, onDone: (String?) -> Unit) {
        val dir = resolve(serverId, parent) ?: return onDone(resString(Res.string.ios_invalid_path))
        DarwinFs.mkdirs(dir)
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem, UTTypeFolder), asCopy = true)
        picker.allowsMultipleSelection = true
        val delegate = ImportDelegate { urls ->
            pickerDelegate = null
            if (urls == null) return@ImportDelegate onDone(null)
            var failed = 0
            urls.forEach { url ->
                val source = url.path
                if (source == null) {
                    failed++
                    return@forEach
                }
                val name = source.substringAfterLast('/')
                val target = DarwinFs.uniqueChild(dir, name)
                if (!DarwinFs.move(source, target) && !DarwinFs.copy(source, target)) failed++
            }
            onDone(if (failed > 0) resString(Res.string.ios_items_not_imported, failed) else null)
        }
        pickerDelegate = delegate
        picker.delegate = delegate
        if (!present(picker)) {
            pickerDelegate = null
            onDone(resString(Res.string.ios_could_not_open_picker))
        }
    }

    override fun exportItem(serverId: String, path: List<String>, onDone: (String?) -> Unit) {
        val item = resolve(serverId, path)?.takeIf { path.isNotEmpty() && DarwinFs.exists(it) } ?: return onDone(resString(Res.string.ios_item_not_found))
        val sheet = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(item)), applicationActivities = null)
        val presenter = topViewController() ?: return onDone(resString(Res.string.ios_could_not_open_share))
        // iPad shows the sheet as a popover, which needs an anchor.
        sheet.popoverPresentationController?.sourceView = presenter.view
        presenter.presentViewController(sheet, animated = true, completion = null)
        onDone(null)
    }

    // World snapshots: copies of the world's files (.wld, .twld and their .bak) in
    // <server>/WorldBackups/<createdMs>-<auto|manual>/, so the Files app shows them too.
    override val worldSnapshotsSupported: Boolean = true

    private fun snapshotsDir(serverId: String) = "${paths.serverDir(serverId)}/$SNAPSHOTS_DIR"

    private fun worldFiles(server: ServerConfig): List<String> {
        val base = TerrariaServerConfigText.worldFileName(server)
        return DarwinFs.list(paths.worldsDir(server.id)).filter { it.startsWith("$base.") }
    }

    override fun listWorldFiles(server: ServerConfig): List<WorldFileInfo> {
        if (!ServerStorageLayout.isSafeSegment(server.id)) return emptyList()
        val dir = paths.worldsDir(server.id)
        return WorldFileChoice.selectable(
            DarwinFs.list(dir).filter { WorldFileChoice.isSelectableFileName(it) }.mapNotNull { name ->
                val path = "$dir/$name"
                if (DarwinFs.isDirectory(path) || DarwinFs.isSymlink(path)) return@mapNotNull null
                WorldFileInfo(
                    baseName = name.removeSuffix(WorldFileChoice.WORLD_EXTENSION),
                    sizeBytes = DarwinFs.size(path) ?: 0L,
                    lastModifiedMs = DarwinFs.modifiedMs(path) ?: 0L,
                )
            },
        )
    }

    override fun worldFileExists(server: ServerConfig): Boolean =
        DarwinFs.exists("${paths.worldsDir(server.id)}/${TerrariaServerConfigText.worldFileName(server)}.wld")

    override fun listWorldSnapshots(server: ServerConfig): List<WorldSnapshotInfo> {
        if (!ServerStorageLayout.isSafeSegment(server.id)) return emptyList()
        val dir = snapshotsDir(server.id)
        if (!DarwinFs.isDirectory(dir)) return emptyList()
        return DarwinFs.list(dir).mapNotNull { id ->
            val created = id.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
            val folder = "$dir/$id"
            if (!DarwinFs.isDirectory(folder)) return@mapNotNull null
            val files = DarwinFs.list(folder)
            WorldSnapshotInfo(
                id = id,
                createdAtMs = created,
                automatic = id.endsWith("-auto"),
                sizeBytes = files.sumOf { DarwinFs.size("$folder/$it") ?: 0L },
                fileCount = files.size,
            )
        }.sortedByDescending { it.createdAtMs }
    }

    override fun createWorldSnapshot(server: ServerConfig, automatic: Boolean): String? {
        if (!ServerStorageLayout.isSafeSegment(server.id)) return resString(Res.string.ios_invalid_server)
        val files = worldFiles(server)
        if (files.isEmpty()) return resString(Res.string.ios_world_not_generated)
        val now = (NSDate().timeIntervalSince1970 * 1000).toLong()
        val id = "$now-${if (automatic) "auto" else "manual"}"
        val folder = "${snapshotsDir(server.id)}/$id"
        if (!DarwinFs.mkdirs(folder)) return resString(Res.string.ios_could_not_create_backup_folder)
        val worlds = paths.worldsDir(server.id)
        val failed = files.count { !DarwinFs.copy("$worlds/$it", "$folder/$it") }
        if (failed > 0) {
            DarwinFs.remove(folder)
            return resString(Res.string.ios_could_not_copy_world)
        }
        if (automatic) {
            listWorldSnapshots(server).filter { it.automatic }.drop(AUTO_SNAPSHOTS_KEPT)
                .forEach { DarwinFs.remove("${snapshotsDir(server.id)}/${it.id}") }
        }
        return null
    }

    override fun restoreWorldSnapshot(server: ServerConfig, snapshotId: String): String? {
        if (!ServerStorageLayout.isSafeSegment(server.id) || !ServerStorageLayout.isSafeSegment(snapshotId)) return resString(Res.string.ios_invalid_backup)
        val folder = "${snapshotsDir(server.id)}/$snapshotId"
        val files = DarwinFs.list(folder)
        if (files.isEmpty()) return resString(Res.string.ios_backup_not_found)
        val worlds = paths.worldsDir(server.id)
        DarwinFs.mkdirs(worlds)
        // Keep what is being replaced as one more automatic backup, so a restore can be undone.
        if (worldFiles(server).isNotEmpty()) createWorldSnapshot(server, automatic = true)
        worldFiles(server).forEach { DarwinFs.remove("$worlds/$it") }
        val failed = files.count { !DarwinFs.copy("$folder/$it", "$worlds/$it") }
        return if (failed == 0) null else resString(Res.string.ios_could_not_restore_files, failed)
    }

    override fun deleteWorldSnapshot(server: ServerConfig, snapshotId: String): String? {
        if (!ServerStorageLayout.isSafeSegment(server.id) || !ServerStorageLayout.isSafeSegment(snapshotId)) return resString(Res.string.ios_invalid_backup)
        return if (DarwinFs.remove("${snapshotsDir(server.id)}/$snapshotId")) null else resString(Res.string.ios_could_not_delete_backup)
    }

    /** Not known yet: reading the Wi-Fi address needs network APIs this build does not use. */
    override fun lanEndpoint(port: Int): String? = null

    /**
     * The absolute path of [path] inside [serverId]'s folder, or null when any segment is unsafe or
     * the resolved path (symbolic links followed) would leave that folder.
     */
    private fun resolve(serverId: String, path: List<String>): String? {
        if (!ServerStorageLayout.isSafeSegment(serverId) || path.any { !ServerStorageLayout.isSafeSegment(it) }) return null
        val base = paths.serverDir(serverId)
        DarwinFs.mkdirs(base)
        val joined = (listOf(base) + path).joinToString("/")
        val realBase = canonical(base)
        val realParent = canonical(joined.substringBeforeLast('/'))
        val inside = joined == base || realParent == realBase || realParent.startsWith("$realBase/")
        if (!inside) return null
        // The last segment itself may not be a link out of the folder either.
        if (path.isNotEmpty() && DarwinFs.isSymlink(joined)) {
            val target = canonical(joined)
            if (target != realBase && !target.startsWith("$realBase/")) return null
        }
        return joined
    }

    @Suppress("CAST_NEVER_SUCCEEDS")
    private fun canonical(path: String): String =
        ((path as NSString).stringByResolvingSymlinksInPath as NSString).stringByStandardizingPath

    private var pickerDelegate: ImportDelegate? = null

    private fun present(controller: UIViewController): Boolean {
        val presenter = topViewController() ?: return false
        presenter.presentViewController(controller, animated = true, completion = null)
        return true
    }

    private fun topViewController(): UIViewController? {
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
        while (true) top = top.presentedViewController ?: break
        return top
    }

    private class ImportDelegate(private val onPicked: (List<NSURL>?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            onPicked(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
        }

        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
            onPicked(null)
        }
    }

    private companion object {
        /** The same limit as Android's text editor (TextFiles.MAX_EDITABLE_BYTES). */
        const val MAX_EDITABLE_BYTES: Long = 2L * 1024 * 1024
        const val SNAPSHOTS_DIR = "WorldBackups"
    }
}
