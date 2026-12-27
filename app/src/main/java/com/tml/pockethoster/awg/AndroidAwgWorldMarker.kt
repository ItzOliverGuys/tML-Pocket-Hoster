package com.tml.pockethoster.awg

import android.content.Context
import com.tml.pockethoster.data.ServerRuntimePaths
import com.tml.pockethoster.domain.AwgWorldMarker
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.domain.TerrariaServerConfigGenerator
import java.io.File

/** Android storage for [AwgWorldMarker]: a sidecar in `files/awg-previews/` per server. */
object AndroidAwgWorldMarker {
    private fun sidecar(context: Context, serverId: String): File =
        File(File(context.filesDir, "awg-previews"), AwgWorldMarker.sidecarFileName(serverId))

    private fun currentWorldFile(context: Context, server: ServerConfig): File =
        File(
            ServerRuntimePaths.worldsDir(context.filesDir, server.id),
            "${TerrariaServerConfigGenerator.worldFileName(server)}.wld",
        )

    /** Records [worldFile] (just imported by Terra AWG) as the server's AWG-made world. */
    fun record(context: Context, serverId: String, worldFile: File) {
        runCatching {
            val file = sidecar(context, serverId)
            file.parentFile?.mkdirs()
            val entry = AwgWorldMarker.Entry(worldFile.name, readGuid(worldFile))
            file.writeText(AwgWorldMarker.render(entry), Charsets.UTF_8)
        }
    }

    fun clear(context: Context, serverId: String) {
        runCatching { sidecar(context, serverId).delete() }
    }

    /** True when the server's current world file is still the one Terra AWG generated. Reads files; call off the main thread. */
    fun isAwgWorld(context: Context, server: ServerConfig): Boolean = runCatching {
        val marker = sidecar(context, server.id).takeIf { it.isFile }?.readText(Charsets.UTF_8)
            ?.let { AwgWorldMarker.parse(it) } ?: return false
        val world = currentWorldFile(context, server)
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
