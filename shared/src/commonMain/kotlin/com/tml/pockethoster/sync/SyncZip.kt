package com.tml.pockethoster.sync.core

import com.tml.pockethoster.install.ZipStructure

/** Platform deflate/inflate + CRC-32 primitives (zlib on iOS, java.util.zip on JVM tests). */
interface SyncZipCodec {
    fun deflateRaw(data: ByteArray): ByteArray
    fun inflateRaw(name: String, packed: ByteArray, expectedSize: Long): ByteArray
    fun crc32(data: ByteArray): Long
}

data class SyncZipEntryData(
    val path: String,
    val bytes: ByteArray,
)

/**
 * Deterministic ZIP bundler and zip-slip-safe extractor matching Android/Desktop `WorldSyncPacker`
 * (`Worlds/<name>.wld`, `Worlds/<name>.twld`, `ModConfigs/<name>.{json,txt,cfg,toml,ini}`).
 */
object SyncZip {
    const val MAX_EXTRACT_BYTES: Long = 512L * 1024L * 1024L
    val ALLOWED_CONFIG_EXTS = setOf("json", "txt", "cfg", "toml", "ini")

    private const val LOC_SIG = 0x04034b50L
    private const val CEN_SIG = 0x02014b50L
    private const val EOCD_SIG = 0x06054b50L

    /** Builds a deterministic standard ZIP with zero timestamps and lexicographically sorted entries. */
    fun pack(entries: List<SyncZipEntryData>, codec: SyncZipCodec): ByteArray {
        val sorted = entries.sortedBy { it.path }
        val localChunks = ArrayList<ByteArray>(sorted.size * 2)
        val centralChunks = ArrayList<ByteArray>(sorted.size)
        var offset = 0L

        for (item in sorted) {
            val nameBytes = item.path.encodeToByteArray()
            val raw = item.bytes
            val crc = codec.crc32(raw)
            val deflated = if (raw.isEmpty()) raw else codec.deflateRaw(raw)
            val useDeflate = raw.isNotEmpty() && deflated.size < raw.size
            val method = if (useDeflate) ZipStructure.DEFLATED else ZipStructure.STORED
            val payload = if (useDeflate) deflated else raw

            val local = ByteArray(ZipStructure.LOC_SIZE + nameBytes.size)
            putU32(local, 0, LOC_SIG)
            putU16(local, 4, 20)
            putU16(local, 6, ZipStructure.FLAG_UTF8)
            putU16(local, 8, method)
            putU16(local, 10, 0) // mod time = 0 for deterministic SHA-256
            putU16(local, 12, 0) // mod date = 0
            putU32(local, 14, crc)
            putU32(local, 18, payload.size.toLong())
            putU32(local, 22, raw.size.toLong())
            putU16(local, 26, nameBytes.size)
            putU16(local, 28, 0)
            nameBytes.copyInto(local, ZipStructure.LOC_SIZE)

            localChunks += local
            if (payload.isNotEmpty()) localChunks += payload

            val cen = ByteArray(46 + nameBytes.size)
            putU32(cen, 0, CEN_SIG)
            putU16(cen, 4, 20)
            putU16(cen, 6, 20)
            putU16(cen, 8, ZipStructure.FLAG_UTF8)
            putU16(cen, 10, method)
            putU16(cen, 12, 0)
            putU16(cen, 14, 0)
            putU32(cen, 16, crc)
            putU32(cen, 20, payload.size.toLong())
            putU32(cen, 24, raw.size.toLong())
            putU16(cen, 28, nameBytes.size)
            putU16(cen, 30, 0)
            putU16(cen, 32, 0)
            putU16(cen, 34, 0)
            putU16(cen, 36, 0)
            putU32(cen, 38, 0)
            putU32(cen, 42, offset)
            nameBytes.copyInto(cen, 46)
            centralChunks += cen

            offset += local.size.toLong() + payload.size.toLong()
        }

        val cdSize = centralChunks.sumOf { it.size.toLong() }
        val eocd = ByteArray(ZipStructure.EOCD_SIZE)
        putU32(eocd, 0, EOCD_SIG)
        putU16(eocd, 4, 0)
        putU16(eocd, 6, 0)
        putU16(eocd, 8, sorted.size)
        putU16(eocd, 10, sorted.size)
        putU32(eocd, 12, cdSize)
        putU32(eocd, 16, offset)
        putU16(eocd, 20, 0)

        val totalSize = (offset + cdSize + eocd.size).toInt()
        val out = ByteArray(totalSize)
        var pos = 0
        for (c in localChunks) {
            c.copyInto(out, pos)
            pos += c.size
        }
        for (c in centralChunks) {
            c.copyInto(out, pos)
            pos += c.size
        }
        eocd.copyInto(out, pos)
        return out
    }

    /**
     * Safely unpacks a synced world ZIP bundle, enforcing zip-slip protection, allowed folder/extension
     * rules, CRC-32 integrity, and [MAX_EXTRACT_BYTES] zip-bomb protection.
     */
    fun unpackWorldBundle(
        zipBytes: ByteArray,
        codec: SyncZipCodec,
        targetWorldFileName: String? = null,
    ): List<SyncZipEntryData> {
        val fileSize = zipBytes.size.toLong()
        val tailLen = ZipStructure.tailLength(fileSize).toInt()
        val tail = zipBytes.copyOfRange(zipBytes.size - tailLen, zipBytes.size)
        val loc = ZipStructure.locateDirectory(tail, fileSize)
        val cd = zipBytes.copyOfRange(loc.offset.toInt(), (loc.offset + loc.size).toInt())
        val entries = ZipStructure.parseDirectory(cd, loc.count)

        val out = ArrayList<SyncZipEntryData>()
        var totalBytes = 0L
        var sawWld = false

        for (entry in entries) {
            if (entry.isDirectory) continue
            val normalized = entry.name.replace('\\', '/').trimStart('/')
            if (normalized.contains('\u0000') || normalized.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
                throw IllegalArgumentException("Blocked unsafe path in sync bundle: ${entry.name}")
            }
            val parts = normalized.split('/')
            val destPath: String = when {
                parts.size == 2 && parts[0] == "Worlds" -> {
                    val fileName = parts[1]
                    val lower = fileName.lowercase()
                    val ext = when {
                        lower.endsWith(".wld") -> {
                            sawWld = true
                            ".wld"
                        }
                        lower.endsWith(".twld") -> ".twld"
                        else -> throw IllegalArgumentException("Unexpected world entry: $normalized")
                    }
                    val mapped = targetWorldFileName?.trim()?.takeIf { it.isNotEmpty() }?.let { "$it$ext" } ?: fileName
                    "Worlds/$mapped"
                }
                parts.size == 2 && parts[0] == "ModConfigs" -> {
                    val fileName = parts[1]
                    val ext = fileName.substringAfterLast('.', "").lowercase()
                    if (ext !in ALLOWED_CONFIG_EXTS) continue
                    "ModConfigs/$fileName"
                }
                else -> continue
            }

            ZipStructure.checkExtractable(entry)
            totalBytes += entry.uncompressedSize
            if (totalBytes > MAX_EXTRACT_BYTES) {
                throw IllegalArgumentException("Sync bundle exceeds maximum extract size")
            }

            val lho = entry.localHeaderOffset.toInt()
            val localHeader = zipBytes.copyOfRange(lho, lho + ZipStructure.LOC_SIZE)
            val dataStart = ZipStructure.dataStart(entry, localHeader, fileSize).toInt()
            val packed = zipBytes.copyOfRange(dataStart, dataStart + entry.compressedSize.toInt())
            val data = if (entry.method == ZipStructure.STORED) {
                packed
            } else {
                codec.inflateRaw(entry.name, packed, entry.uncompressedSize)
            }
            if (data.size.toLong() != entry.uncompressedSize) {
                throw IllegalArgumentException("${entry.name}: size mismatch")
            }
            if (codec.crc32(data) != entry.crc32) {
                throw IllegalArgumentException("${entry.name}: CRC-32 mismatch")
            }
            out += SyncZipEntryData(destPath, data)
        }

        if (!sawWld) {
            throw IllegalArgumentException("Sync bundle did not contain a .wld world file")
        }
        return out
    }

    private fun putU16(buf: ByteArray, at: Int, v: Int) {
        buf[at] = (v and 0xFF).toByte()
        buf[at + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putU32(buf: ByteArray, at: Int, v: Long) {
        buf[at] = (v and 0xFFL).toByte()
        buf[at + 1] = ((v ushr 8) and 0xFFL).toByte()
        buf[at + 2] = ((v ushr 16) and 0xFFL).toByte()
        buf[at + 3] = ((v ushr 24) and 0xFFL).toByte()
    }
}
