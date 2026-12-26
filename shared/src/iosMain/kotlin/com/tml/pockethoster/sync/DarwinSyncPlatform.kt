@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.tml.pockethoster.sync.core

import com.tml.pockethoster.engine.DarwinFs
import com.tml.pockethoster.engine.toByteArray
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.DISPATCH_TIME_FOREVER
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.zlib.Z_DEFAULT_COMPRESSION
import platform.zlib.Z_DEFAULT_STRATEGY
import platform.zlib.Z_DEFLATED
import platform.zlib.Z_FINISH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.crc32
import platform.zlib.deflate
import platform.zlib.deflateEnd
import platform.zlib.deflateInit2_
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion

/**
 * Atomic file store under Application Support (`<dataDir>/sync/`), outside the user-visible
 * Documents folder so iOS Files app never exposes auth or refresh tokens.
 */
class DarwinSyncFileIo(private val dir: String) : SyncFileIo {
    override fun readText(name: String): String? =
        DarwinFs.read("$dir/$name")?.decodeToString()

    override fun writeText(name: String, content: String): Boolean =
        DarwinFs.write("$dir/$name", content.encodeToByteArray())

    override fun delete(name: String) {
        DarwinFs.remove("$dir/$name")
    }
}

/** Blocking `NSURLSession` HTTP transport for `SyncCoreClient` (call off the main thread). */
class DarwinSyncHttpTransport : SyncHttpTransport {
    override fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        timeoutSeconds: Int,
    ): SyncHttpResponse {
        val nsUrl = NSURL.URLWithString(url) ?: throw SyncApiException(0, "Invalid URL: $url")
        val req = NSMutableURLRequest.requestWithURL(nsUrl)
        req.setHTTPMethod(method)
        req.setTimeoutInterval(timeoutSeconds.toDouble())
        for ((k, v) in headers) {
            req.setValue(v, forHTTPHeaderField = k)
        }
        if (body != null) {
            val nsData = if (body.isEmpty()) {
                NSData()
            } else {
                body.usePinned { NSData.create(bytes = it.addressOf(0), length = body.size.convert()) }
            }
            req.setHTTPBody(nsData)
        }

        val done = dispatch_semaphore_create(0)
        var status = 0
        var respBytes = ByteArray(0)
        val respHeaders = LinkedHashMap<String, String>()
        var errorMsg: String? = null

        NSURLSession.sharedSession.dataTaskWithRequest(req) { data, response, error ->
            if (error != null) {
                errorMsg = error.localizedDescription
            } else {
                val http = response as? NSHTTPURLResponse
                status = http?.statusCode?.toInt() ?: 0
                respBytes = data?.toByteArray() ?: ByteArray(0)
                http?.allHeaderFields?.forEach { (k, v) ->
                    val ks = k?.toString()
                    val vs = v?.toString()
                    if (ks != null && vs != null) respHeaders[ks] = vs
                }
            }
            dispatch_semaphore_signal(done)
        }.resume()
        dispatch_semaphore_wait(done, DISPATCH_TIME_FOREVER)

        errorMsg?.let { throw SyncApiException(0, it) }
        if (status == 0) throw SyncApiException(0, "No HTTP response from sync server")
        return SyncHttpResponse(statusCode = status, headers = respHeaders, body = respBytes)
    }
}

/** Native iOS `platform.zlib` raw deflate/inflate + CRC-32 codec for [SyncZip]. */
object DarwinZipCodec : SyncZipCodec {
    override fun deflateRaw(data: ByteArray): ByteArray {
        if (data.isEmpty()) return ByteArray(0)
        val bound = data.size + (data.size / 1024) + 128
        val out = ByteArray(bound)
        var written = 0
        memScoped {
            val stream = alloc<z_stream>()
            stream.zalloc = null
            stream.zfree = null
            stream.opaque = null
            val version = zlibVersion()?.toKString()
            if (deflateInit2_(
                    stream.ptr,
                    Z_DEFAULT_COMPRESSION,
                    Z_DEFLATED,
                    -15,
                    8,
                    Z_DEFAULT_STRATEGY,
                    version,
                    sizeOf<z_stream>().toInt(),
                ) != Z_OK
            ) {
                throw IllegalStateException("zlib could not start deflate")
            }
            try {
                data.usePinned { input ->
                    out.usePinned { output ->
                        stream.next_in = input.addressOf(0).reinterpret<UByteVar>()
                        stream.avail_in = data.size.convert()
                        stream.next_out = output.addressOf(0).reinterpret<UByteVar>()
                        stream.avail_out = out.size.convert()
                        val rc = deflate(stream.ptr, Z_FINISH)
                        if (rc != Z_STREAM_END) throw IllegalStateException("zlib deflate failed ($rc)")
                        written = stream.total_out.toInt()
                    }
                }
            } finally {
                deflateEnd(stream.ptr)
            }
        }
        return out.copyOf(written)
    }

    override fun inflateRaw(name: String, packed: ByteArray, expectedSize: Long): ByteArray {
        if (expectedSize > Int.MAX_VALUE) throw IllegalStateException("$name is too large")
        val out = ByteArray(expectedSize.toInt())
        if (expectedSize == 0L) return out
        memScoped {
            val stream = alloc<z_stream>()
            stream.zalloc = null
            stream.zfree = null
            stream.opaque = null
            stream.next_in = null
            stream.avail_in = 0u
            val version = zlibVersion()?.toKString()
            if (inflateInit2_(stream.ptr, -15, version, sizeOf<z_stream>().toInt()) != Z_OK) {
                throw IllegalStateException("$name: zlib could not start inflate")
            }
            try {
                packed.usePinned { input ->
                    out.usePinned { output ->
                        stream.next_in = input.addressOf(0).reinterpret<UByteVar>()
                        stream.avail_in = packed.size.convert()
                        stream.next_out = output.addressOf(0).reinterpret<UByteVar>()
                        stream.avail_out = out.size.convert()
                        val rc = inflate(stream.ptr, Z_FINISH)
                        if (rc != Z_STREAM_END) throw IllegalStateException("$name: corrupt deflate data (zlib $rc)")
                        if (stream.total_out.toLong() != expectedSize) {
                            throw IllegalStateException("$name: size mismatch (expected $expectedSize, got ${stream.total_out})")
                        }
                    }
                }
            } finally {
                inflateEnd(stream.ptr)
            }
        }
        return out
    }

    override fun crc32(data: ByteArray): Long {
        if (data.isEmpty()) return 0L
        return data.usePinned {
            crc32(0u, it.addressOf(0).reinterpret(), data.size.convert()).toLong() and 0xFFFFFFFFL
        }
    }
}
