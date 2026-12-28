@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.UnsafeNumber::class)

package com.tml.pockethoster.engine

import com.tml.pockethoster.text.SharedText
import com.tml.pockethoster.text.SharedStrings
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.posix.AF_INET
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.IPPROTO_TCP
import platform.posix.O_NONBLOCK
import platform.posix.POLLOUT
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.close
import platform.posix.connect
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.getsockopt
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import platform.posix.strerror

/** A TCP connect with a timeout (IPv4 literal hosts only), for Test Relay Connection. */
internal object TcpProbe {
    fun connect(ipv4: String, port: Int, timeoutMs: Int): String? = memScoped {
        val fd = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP)
        if (fd < 0) return SharedStrings.get(SharedText.IOSL_PROBE_NO_SOCKET)
        try {
            val addr = alloc<sockaddr_in>()
            addr.sin_len = sizeOf<sockaddr_in>().convert()
            addr.sin_family = AF_INET.convert()
            addr.sin_port = (((port and 0xFF) shl 8) or ((port shr 8) and 0xFF)).convert()
            val octets = ipv4.trim().split('.').map { it.toIntOrNull() ?: -1 }
            if (octets.size != 4 || octets.any { it !in 0..255 }) return SharedStrings.get(SharedText.IOSL_PROBE_BAD_ADDRESS, ipv4)
            // s_addr is in network byte order; Apple CPUs are little-endian.
            addr.sin_addr.s_addr = (octets[0].toUInt() or (octets[1].toUInt() shl 8) or
                (octets[2].toUInt() shl 16) or (octets[3].toUInt() shl 24)).convert()
            fcntl(fd, F_SETFL, fcntl(fd, F_GETFL, 0) or O_NONBLOCK)
            if (connect(fd, addr.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) == 0) return null
            val p = alloc<pollfd>()
            p.fd = fd
            p.events = POLLOUT.convert()
            val ready = poll(p.ptr, 1u, timeoutMs)
            if (ready == 0) return SharedStrings.get(SharedText.IOSL_PROBE_NO_ANSWER, ipv4, port, timeoutMs / 1000)
            if (ready < 0) return SharedStrings.get(SharedText.IOSL_PROBE_WAIT_FAILED, strerror(errno)?.toKString())
            val err = alloc<IntVar>()
            val len = alloc<socklen_tVar>()
            len.value = sizeOf<IntVar>().convert()
            getsockopt(fd, SOL_SOCKET, SO_ERROR, err.ptr, len.ptr)
            if (err.value != 0) SharedStrings.get(SharedText.IOSL_PROBE_CONNECT_FAILED, ipv4, port, strerror(err.value)?.toKString()) else null
        } finally {
            close(fd)
        }
    }
}
