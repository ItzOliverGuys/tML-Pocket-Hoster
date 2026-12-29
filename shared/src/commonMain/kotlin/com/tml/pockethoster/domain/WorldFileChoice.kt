package com.tml.pockethoster.domain

/** One world in a server's world folder: `<baseName>.wld`, its size and when it last changed. */
data class WorldFileInfo(
    val baseName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val hasTwld: Boolean = false,
) {
    val fileName: String get() = baseName + WorldFileChoice.WORLD_EXTENSION
}

/**
 * Choosing which world a server loads when its world folder holds several `.wld` files.
 *
 * Only `<name>.wld` files are worlds to choose from: backups (`.wld.bak`, `.bak`), tModLoader's
 * companion `.twld` (it follows its `.wld` by name) and temporary files are not. With fewer than
 * two worlds there is nothing to choose and the server loads the world named after its world name,
 * as it always has. A saved choice whose file is gone is cleared and the same fallback applies.
 */
object WorldFileChoice {
    const val WORLD_EXTENSION = ".wld"
    private val FORBIDDEN_FILE_CHARS = Regex("""[\\/:*?"<>|]""")

    /** True for a file name that is a world to choose: `<name>.wld`, not a backup, `.twld` or hidden file. */
    fun isSelectableFileName(fileName: String): Boolean {
        if (!fileName.endsWith(WORLD_EXTENSION)) return false
        return isValidBaseName(fileName.removeSuffix(WORLD_EXTENSION))
    }

    /** True when [baseName] can name a world file in the world folder (no path, no hidden file). */
    fun isValidBaseName(baseName: String): Boolean =
        baseName.isNotBlank() &&
            baseName == baseName.trim() &&
            !baseName.startsWith(".") &&
            !FORBIDDEN_FILE_CHARS.containsMatchIn(baseName) &&
            baseName.none { it.isISOControl() }

    /** The worlds to choose from among [files], sorted by name (case-insensitive). */
    fun selectable(files: List<WorldFileInfo>): List<WorldFileInfo> =
        files.filter { isSelectableFileName(it.fileName) }
            .distinctBy { it.baseName }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.baseName })

    /** The worlds to choose from among plain file names (sizes and dates unknown). */
    fun selectableNames(fileNames: List<String>): List<String> =
        fileNames.filter(::isSelectableFileName).map { it.removeSuffix(WORLD_EXTENSION) }.distinct()
            .sortedWith(String.CASE_INSENSITIVE_ORDER)

    /** True when the folder holds two or more worlds, so the "World to load" picker is shown. */
    fun shouldOfferChoice(worlds: List<WorldFileInfo>): Boolean = selectable(worlds).size >= 2

    /**
     * True when the user should see the "World to load" picker for [server]: when 2+ worlds exist,
     * a world choice is already saved, or even a single imported `.wld` exists whose file name
     * differs from the default name derived from [ServerConfig.world].
     */
    fun shouldOfferChoice(worlds: List<WorldFileInfo>, server: ServerConfig): Boolean {
        val available = selectable(worlds)
        if (available.size >= 2) return true
        if (server.world.selectedWorldFile != null) return true
        val defaultName = TerrariaServerConfigText.defaultWorldFileName(server)
        return available.any { it.baseName != defaultName }
    }

    /** [server] loading [baseName] (null for the default world from its world name). */
    fun select(server: ServerConfig, baseName: String?): ServerConfig {
        val value = baseName?.takeIf { isValidBaseName(it) }
        return if (server.world.selectedWorldFile == value) server
        else server.copy(world = server.world.copy(selectedWorldFile = value))
    }

    /**
     * [server] with its saved choice checked against the worlds that exist ([availableBaseNames],
     * file names without ".wld"): kept when that world is there, cleared when it is gone or not a
     * valid name, so the server falls back to the world named after its world name.
     */
    fun validated(server: ServerConfig, availableBaseNames: Collection<String>): ServerConfig {
        val selected = server.world.selectedWorldFile ?: return server
        return if (isValidBaseName(selected) && selected in availableBaseNames) server else select(server, null)
    }

    /** [validated] reading the world folder's file names ([fileNames], with extensions). */
    fun validatedAgainstFiles(server: ServerConfig, fileNames: Collection<String>): ServerConfig =
        validated(server, selectableNames(fileNames.toList()))
}
