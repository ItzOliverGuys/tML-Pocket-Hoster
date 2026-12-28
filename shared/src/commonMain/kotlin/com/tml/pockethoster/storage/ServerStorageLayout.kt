package com.tml.pockethoster.storage

import com.tml.pockethoster.text.SharedText
import com.tml.pockethoster.text.SharedStrings

/**
 * The on-disk layout of servers, shared by Android and iOS. Paths are plain strings joined with
 * '/', so both platforms build the same tree from their own root:
 *
 * ```
 * <root>/servers/<server-uuid>/          the server's own files (what Files shows)
 *     serverconfig.txt                   written before each start
 *     SaveData/Worlds/                   worlds (*.wld)
 *     SaveData/Mods/                     tModLoader mods (Android only)
 *     SaveData/Plugins/, SaveData/ResourcePacks/   (Android only)
 *     logs/latest.log                    console output of the last run
 * <profiles root>/profiles/<server-uuid>/server.properties   the server's profile, never in Files
 * ```
 *
 * Android's root is the app's `filesDir`; iOS's servers root is `Documents/tML Pocket Hoster`
 * (shown in the Files app) and its profiles root is Application Support.
 */
object ServerStorageLayout {
    const val APP_DIR_NAME = "tML Pocket Hoster"
    const val SERVERS_DIR_NAME = "servers"
    const val PROFILES_DIR_NAME = "profiles"
    const val PROFILE_FILE_NAME = "server.properties"
    const val SAVE_DATA_DIR_NAME = "SaveData"
    const val WORLDS_DIR_NAME = "Worlds"
    const val MODS_DIR_NAME = "Mods"
    const val PLUGINS_DIR_NAME = "Plugins"
    const val RESOURCE_PACKS_DIR_NAME = "ResourcePacks"
    const val LOGS_DIR_NAME = "logs"
    const val SERVER_CONFIG_FILE_NAME = "serverconfig.txt"
    const val LATEST_LOG_FILE_NAME = "latest.log"

    fun serversDir(root: String): String = join(root, SERVERS_DIR_NAME)
    fun serverDir(root: String, serverId: String): String = join(serversDir(root), serverId)
    fun saveDataDir(root: String, serverId: String): String = join(serverDir(root, serverId), SAVE_DATA_DIR_NAME)
    fun worldsDir(root: String, serverId: String): String = join(saveDataDir(root, serverId), WORLDS_DIR_NAME)
    fun modsDir(root: String, serverId: String): String = join(saveDataDir(root, serverId), MODS_DIR_NAME)
    fun pluginsDir(root: String, serverId: String): String = join(saveDataDir(root, serverId), PLUGINS_DIR_NAME)
    fun resourcePacksDir(root: String, serverId: String): String = join(saveDataDir(root, serverId), RESOURCE_PACKS_DIR_NAME)
    fun logsDir(root: String, serverId: String): String = join(serverDir(root, serverId), LOGS_DIR_NAME)
    fun serverConfigFile(root: String, serverId: String): String = join(serverDir(root, serverId), SERVER_CONFIG_FILE_NAME)
    fun latestLogFile(root: String, serverId: String): String = join(logsDir(root, serverId), LATEST_LOG_FILE_NAME)

    fun profilesDir(root: String): String = join(root, PROFILES_DIR_NAME)
    fun profileDir(root: String, serverId: String): String = join(profilesDir(root), serverId)
    fun profileFile(root: String, serverId: String): String = join(profileDir(root, serverId), PROFILE_FILE_NAME)

    /** A server ID as the apps create them: a lowercase UUID string (36 characters). */
    fun isValidServerId(serverId: String): Boolean {
        if (serverId.length != 36) return false
        return serverId.withIndex().all { (i, c) ->
            if (i == 8 || i == 13 || i == 18 || i == 23) c == '-' else c in '0'..'9' || c in 'a'..'f'
        }
    }

    /** A single path segment that cannot leave its folder ("", ".", "..", separators, control characters). */
    fun isSafeSegment(segment: String): Boolean =
        segment.isNotBlank() &&
            segment != "." &&
            segment != ".." &&
            !segment.contains('/') &&
            !segment.contains('\\') &&
            segment.none { it.isISOControl() }

    /** The same user-facing filename rules as Android's Files screen, or null when [name] is fine. */
    fun fileNameProblem(name: String): String? = when {
        name.isBlank() -> SharedStrings.get(SharedText.STORAGE_NAME_ENTER)
        name == "." || name == ".." -> SharedStrings.get(SharedText.STORAGE_NAME_RESERVED)
        name.contains('/') || name.contains('\\') -> SharedStrings.get(SharedText.STORAGE_NAME_SLASH)
        name.any { it.isISOControl() } -> SharedStrings.get(SharedText.STORAGE_NAME_CONTROL)
        name.any { it in ":*?\"<>|" } -> SharedStrings.get(SharedText.STORAGE_NAME_INVALID_CHARS)
        name.endsWith('.') || name.endsWith(' ') -> SharedStrings.get(SharedText.STORAGE_NAME_TRAILING)
        name.startsWith(' ') -> SharedStrings.get(SharedText.STORAGE_NAME_LEADING_SPACE)
        name.encodeToByteArray().size > 255 -> SharedStrings.get(SharedText.STORAGE_NAME_TOO_LONG)
        else -> null
    }

    private fun join(parent: String, child: String): String = parent.trimEnd('/') + "/" + child
}
