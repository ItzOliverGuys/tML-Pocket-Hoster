package com.tml.pockethoster.desktop.mods

import com.tml.pockethoster.ui.res.*
import com.tml.pockethoster.ui.resString

import com.tml.pockethoster.domain.ModReference
import com.tml.pockethoster.domain.ModSide
import com.tml.pockethoster.domain.TmodMetadata

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInput
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.Channels
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

val MOD_INTERNAL_NAME_REGEX = Regex("""[\p{L}\p{Nl}_][\p{L}\p{Nl}\p{M}\p{Nd}\p{Pc}]{0,127}""")

object TmodReader {
    private const val MAX_ICON_BYTES = 512 * 1024
    private const val MAX_INFO_BYTES = 1024 * 1024
    private const val MAX_CACHED_MODS = 512

    private data class CachedMetadata(
        val sizeBytes: Long,
        val lastModified: Long,
        val metadata: TmodMetadata,
    )

    private val metadataCache = ConcurrentHashMap<String, CachedMetadata>()

    /**
     * Reads `.tmod` metadata using an in-memory cache validated by `(length, lastModified)`.
     * Avoids reopening and inflating every `.tmod` binary when switching servers or toggling mods.
     */
    fun readCached(file: File): TmodMetadata {
        val key = file.absolutePath
        val len = file.length()
        val mtime = file.lastModified()
        metadataCache[key]?.let { cached ->
            if (cached.sizeBytes == len && cached.lastModified == mtime) {
                return cached.metadata
            }
        }
        val parsed = read(file, verifyHash = false)
        if (metadataCache.size >= MAX_CACHED_MODS) {
            metadataCache.clear()
        }
        metadataCache[key] = CachedMetadata(len, mtime, parsed)
        return parsed
    }

    fun invalidateCache(file: File) {
        metadataCache.remove(file.absolutePath)
    }

    fun clearCache() {
        metadataCache.clear()
    }

    private val ICON_CANDIDATES = listOf(
        "icon_workshop.png",
        "icon.png",
        "icon_small.png",
        "icon_workshop.webp",
        "icon.webp",
        "icon_small.webp",
        "icon_workshop.gif",
        "icon.gif",
        "icon_small.gif",
    )

    fun read(file: File, verifyHash: Boolean = false): TmodMetadata =
        RandomAccessFile(file, "r").use { input ->
            fun integer(): Int = Integer.reverseBytes(input.readInt())
            fun string(): String = readString(input)

            val magic = ByteArray(4).also(input::readFully)
            require(String(magic, Charsets.US_ASCII) == "TMOD") {
                resString(Res.string.dtmod_invalid_header)
            }
            val loader = string()
            require(
                (loader.substringBefore('.').toIntOrNull() ?: 0) >= 1 || loader.startsWith("0.11"),
            ) {
                resString(Res.string.dtmod_legacy_format, loader)
            }

            val hash = ByteArray(20).also(input::readFully)
            // Skip 256-byte RSA signature
            input.seek(input.filePointer + 256)

            val length = integer()
            val hashStart = input.filePointer
            require(length >= 0 && input.length() - hashStart == length.toLong()) {
                resString(Res.string.dtmod_truncated)
            }

            val name = string()
            require(name.matches(MOD_INTERNAL_NAME_REGEX)) {
                resString(Res.string.dtmod_invalid_name, name)
            }
            val version = string()
            val count = integer()
            require(count in 1..100_000) { resString(Res.string.dtmod_invalid_count) }

            data class InfoEntry(val unpacked: Int, val packed: Int, val offset: Long)

            val tableBuffer = object : BufferedInputStream(Channels.newInputStream(input.channel)) {
                val unreadBytes get() = this.count - pos
            }
            val table = DataInputStream(tableBuffer)
            var infoEntry: InfoEntry? = null
            var offset = 0L

            repeat(count) {
                val path = readString(table)
                val unpacked = Integer.reverseBytes(table.readInt())
                val packed = Integer.reverseBytes(table.readInt())
                require(unpacked >= 0 && packed >= 0) { resString(Res.string.dtmod_invalid_entry_size) }
                if (path == "Info") {
                    if (infoEntry != null) throw IOException(resString(Res.string.dtmod_duplicate_info))
                    infoEntry = InfoEntry(unpacked, packed, offset)
                }
                offset += packed.toLong()
                require(offset <= length.toLong()) { resString(Res.string.dtmod_table_exceeds) }
            }

            val dataStart = input.filePointer - tableBuffer.unreadBytes
            require(dataStart + offset == input.length()) { resString(Res.string.dtmod_payload_incomplete) }

            val info = infoEntry ?: throw IOException(resString(Res.string.dtmod_missing_info))
            require(info.unpacked <= MAX_INFO_BYTES && info.packed <= MAX_INFO_BYTES) {
                resString(Res.string.dtmod_info_too_large)
            }

            if (verifyHash) {
                input.seek(hashStart)
                val digest = MessageDigest.getInstance("SHA-1")
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
                require(MessageDigest.isEqual(hash, digest.digest())) {
                    resString(Res.string.dtmod_sha1_failed)
                }
            }

            input.seek(dataStart + info.offset)
            val raw = ByteArray(info.packed).also(input::readFully)
            val bytes = if (info.unpacked == info.packed) {
                raw
            } else {
                inflateRawDeflate(raw, info.unpacked, MAX_INFO_BYTES)
            }

            var title = name
            var author = ""
            var description = ""
            var sideCode = 0
            val deps = mutableListOf<String>()
            val optionalDeps = mutableListOf<String>()
            val textTags = setOf("version", "homepage", "eacPath", "buildVersion", "modSource")
            val flagTags = setOf(
                "noCompile",
                "!playableOnPreview",
                "translationMod",
                "libraryMod",
                "!hideCode",
                "!hideResources",
                "includeSource",
            )

            DataInputStream(ByteArrayInputStream(bytes)).use { reader ->
                fun text() = readString(reader)
                while (true) {
                    val tag = text()
                    if (tag.isEmpty()) break
                    when (tag) {
                        "displayName" -> title = text()
                        "author" -> author = text()
                        "description" -> description = text()
                        "side" -> sideCode = reader.readUnsignedByte()
                        "dllReferences",
                        "modReferences",
                        "weakReferences",
                        "sortBefore",
                        "sortAfter",
                        -> {
                            var entry = text()
                            var items = 0
                            while (entry.isNotEmpty()) {
                                require(++items <= 4096) { resString(Res.string.dtmod_reference_list_too_long) }
                                if (tag == "modReferences") deps.add(entry)
                                if (tag == "weakReferences") optionalDeps.add(entry)
                                entry = text()
                            }
                        }
                        in textTags -> text()
                        in flagTags -> Unit
                        else -> break
                    }
                }
            }

            TmodMetadata(
                name = name,
                version = version,
                loaderVersion = loader,
                title = title,
                author = author,
                description = description,
                dependencies = deps,
                side = ModSide.fromCode(sideCode),
                sizeBytes = file.length(),
                optionalDependencies = optionalDeps,
            )
        }

    fun readIconBytes(file: File): ByteArray? = runCatching {
        RandomAccessFile(file, "r").use { input ->
            fun integer(): Int = Integer.reverseBytes(input.readInt())
            fun string(): String = readString(input)

            val magic = ByteArray(4).also(input::readFully)
            if (String(magic, Charsets.US_ASCII) != "TMOD") return@use null
            string() // loaderVersion
            input.seek(input.filePointer + 20 + 256)
            val dataLength = integer()
            if (dataLength < 0 || input.length() - input.filePointer != dataLength.toLong()) {
                return@use null
            }
            string() // name
            string() // version
            val count = integer()
            if (count !in 1..100_000) return@use null

            data class Entry(val name: String, val size: Int, val packed: Int, val offset: Long)
            val entries = ArrayList<Entry>()
            val tableBuffer = object : BufferedInputStream(Channels.newInputStream(input.channel)) {
                val unreadBytes get() = this.count - pos
            }
            val table = DataInputStream(tableBuffer)
            var offset = 0L
            repeat(count) {
                val name = readString(table)
                val size = Integer.reverseBytes(table.readInt())
                val packed = Integer.reverseBytes(table.readInt())
                if (size < 0 || packed < 0) return@use null
                entries.add(Entry(name, size, packed, offset))
                offset += packed.toLong()
                if (offset > dataLength.toLong()) return@use null
            }

            val dataStart = input.filePointer - tableBuffer.unreadBytes
            if (dataStart + offset != input.length()) return@use null

            val icon = ICON_CANDIDATES.firstNotNullOfOrNull { target ->
                entries.firstOrNull {
                    it.name.equals(target, ignoreCase = true) &&
                        it.size in 1..MAX_ICON_BYTES &&
                        it.packed in 1..MAX_ICON_BYTES
                }
            } ?: return@use null

            if (dataStart + icon.offset + icon.packed > input.length()) return@use null
            input.seek(dataStart + icon.offset)
            val packed = ByteArray(icon.packed).also(input::readFully)
            val bytes = if (icon.size == icon.packed) {
                packed
            } else {
                inflateRawDeflate(packed, icon.size, MAX_ICON_BYTES)
            }
            if (isSupportedImage(bytes)) bytes else null
        }
    }.getOrNull()

    private fun inflateRawDeflate(packed: ByteArray, expectedSize: Int, maxSize: Int): ByteArray =
        InflaterInputStream(ByteArrayInputStream(packed), Inflater(true)).use { stream ->
            val output = ByteArrayOutputStream(minOf(expectedSize, maxSize))
            val buffer = ByteArray(8192)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                require(output.size() + read <= expectedSize && output.size() + read <= maxSize) {
                    resString(Res.string.dtmod_entry_too_big)
                }
                output.write(buffer, 0, read)
            }
            require(output.size() == expectedSize) {
                resString(Res.string.dtmod_entry_size_mismatch)
            }
            output.toByteArray()
        }

    private fun readString(input: DataInput): String {
        var size = 0
        var shift = 0
        while (true) {
            val next = input.readUnsignedByte()
            require(shift < 28 || next <= 7) { resString(Res.string.dtmod_invalid_string_length) }
            size = size or ((next and 127) shl shift)
            if (next and 128 == 0) break
            shift += 7
            require(shift <= 28) { resString(Res.string.dtmod_invalid_string_length) }
        }
        require(size in 0..262_144) { resString(Res.string.dtmod_string_too_long) }
        return ByteArray(size).also(input::readFully).toString(Charsets.UTF_8)
    }

    private fun isSupportedImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val isGif = bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x38.toByte()
        val isWebp = String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
        return isPng || isGif || isWebp
    }
}
