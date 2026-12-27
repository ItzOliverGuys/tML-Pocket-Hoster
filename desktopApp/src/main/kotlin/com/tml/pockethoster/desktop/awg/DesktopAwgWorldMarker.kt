package com.tml.pockethoster.desktop.awg

import com.tml.pockethoster.desktop.DesktopPaths
import com.tml.pockethoster.domain.AwgWorldMarker
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigText
import java.io.File

/** Desktop storage for [AwgWorldMarker]: a sidecar in the AWG previews folder per server. */
object DesktopAwgWorldMarker {
    private fun sidecar(paths: DesktopPaths, serverId: String): File =
        File(paths.awgPreviewsDir, AwgWorldMarker.sidecarFileName(serverId))

    /** Records [worldFile] (just imported by Terra AWG, no mod world generation) as the server's AWG-made world. */
    fun record(paths: DesktopPaths, serverId: String, worldFile: File) {
        runCatching {
            val file = sidecar(paths, serverId)
            file.parentFile?.mkdirs()
            val entry = AwgWorldMarker.Entry(worldFile.name, readGuid(worldFile))
            file.writeText(AwgWorldMarker.render(entry), Charsets.UTF_8)
        }
    }

    fun clear(paths: DesktopPaths, serverId: String) {
        runCatching { sidecar(paths, serverId).delete() }
    }

    /** True when the server's current world file is still the one Terra AWG generated. */
    fun isAwgWorld(paths: DesktopPaths, server: ServerConfig): Boolean = runCatching {
        val marker = sidecar(paths, server.id).takeIf { it.isFile }?.readText(Charsets.UTF_8)
            ?.let { AwgWorldMarker.parse(it) } ?: return false
        val world = File(paths.worldsDir(server.id), "${TerrariaServerConfigText.worldFileName(server)}.wld")
        if (!world.isFile || world.length() == 0L) return false
        AwgWorldMarker.matches(marker, world.name, readGuid(world))
    }.getOrDefault(false)

    private fun readGuid(worldFile: File): String? = runCatching {
        worldFile.inputStream().use { input ->
            val buf = ByteArray(AwgWorldMarker.HEADER_BYTES)
            var read = 0
            while (read < buf.size) {
                val n = input.read(buf, read, buf.size - read)
                if (n <= 0) break
                read += n
            }
            AwgWorldMarker.readWorldGuid(buf.copyOf(read))
        }
    }.getOrNull()
}
