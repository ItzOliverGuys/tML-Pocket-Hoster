package com.tml.pockethoster.linux

import com.tml.pockethoster.text.SharedStrings
import com.tml.pockethoster.text.SharedText

// frpc log recognition, shared by the Android (PRoot frpc) and iOS (in-app frpc library) tunnels.

sealed class FrpLogEvent {
    /**
     * "try to connect to server...": frpc is connecting. After a login it means the relay session
     * dropped; the apps then stop frpc instead of letting it reconnect (see [isSessionLost]).
     */
    data object Connecting : FrpLogEvent()
    data object LoggedIn : FrpLogEvent()
    data object ProxyStarted : FrpLogEvent()

    /**
     * frpc could not reach the game server for one player connection ("connect to local service
     * [127.0.0.1:N] error"). The tunnel itself is up; that player is dropped.
     */
    data class LocalServiceUnreachable(val detail: String) : FrpLogEvent()

    /**
     * The relay session is failing (heartbeat timeout, a work connection that could not be
     * opened or written). Players already joining through it stall or drop.
     */
    data class SessionTrouble(val detail: String, val sessionLost: Boolean = false) : FrpLogEvent()
    data class Error(val detail: String, val portConflict: Boolean = false, val portInUse: Boolean = false) : FrpLogEvent()
}

/** What both apps say when a relay session that was up drops; nothing reconnects on its own. */
fun frpRelayDroppedDetail(): String = SharedStrings.get(SharedText.FRP_RELAY_DROPPED)

/**
 * True when [event], seen after frpc logged in ([loggedIn]), means the relay session is gone: a
 * reconnect attempt ("try to connect to server") or a heartbeat timeout. The apps stop frpc then.
 */
fun FrpLogEvent?.isSessionLost(loggedIn: Boolean): Boolean = loggedIn && when (this) {
    FrpLogEvent.Connecting -> true
    is FrpLogEvent.SessionTrouble -> sessionLost
    else -> false
}

/** Recognizes key lifecycle lines from `frpc` output (0.68 through 0.72 wording). Pure, unit-tested. */
object FrpLogParser {
    private val ANSI = Regex("""\u001B\[[0-9;]*[A-Za-z]""")
    private val LOCAL_SERVICE = Regex("""connect to local service \[([^\]]+)] error: (.*)$""", RegexOption.IGNORE_CASE)

    fun stripAnsi(line: String): String = ANSI.replace(line, "")

    fun parse(rawLine: String): FrpLogEvent? {
        val line = stripAnsi(rawLine).trim()
        if (line.isEmpty()) return null
        val lower = line.lowercase()
        return when {
            "start proxy success" in lower -> FrpLogEvent.ProxyStarted
            "login to server success" in lower -> FrpLogEvent.LoggedIn
            "try to connect to server" in lower -> FrpLogEvent.Connecting
            "connect to local service" in lower -> {
                val m = LOCAL_SERVICE.find(line)
                val target = m?.groupValues?.get(1) ?: SharedStrings.get(SharedText.FRP_THE_GAME_SERVER)
                val why = m?.groupValues?.get(2)?.trim().orEmpty()
                FrpLogEvent.LocalServiceUnreachable(
                    SharedStrings.get(SharedText.FRP_LOCAL_UNREACHABLE, target, if (why.isNotEmpty()) " ($why)" else ""),
                )
            }
            "heartbeat timeout" in lower ->
                FrpLogEvent.SessionTrouble(SharedStrings.get(SharedText.FRP_HEARTBEAT_TIMEOUT), sessionLost = true)
            "start new connection to server error" in lower || "work connection write to server error" in lower ->
                FrpLogEvent.SessionTrouble(
                    SharedStrings.get(SharedText.FRP_CONNECTION_FAILED, line),
                )
            "端口未授权" in line || "port not allowed" in lower || "port not authorized" in lower ->
                FrpLogEvent.Error(
                    SharedStrings.get(SharedText.FRP_PORT_REFUSED),
                    portConflict = true,
                )
            "port already used" in lower || "port unavailable" in lower ->
                FrpLogEvent.Error(
                    SharedStrings.get(SharedText.FRP_PORT_IN_USE),
                    portConflict = true,
                    portInUse = true,
                )
            "already exists" in lower && "proxy" in lower ->
                FrpLogEvent.Error(
                    SharedStrings.get(SharedText.FRP_TUNNEL_HELD),
                )
            "exceed the max_ports_per_client" in lower ->
                FrpLogEvent.Error(SharedStrings.get(SharedText.FRP_MAX_PORTS))
            "start error" in lower -> FrpLogEvent.Error(line)
            "token in login doesn't match" in lower || "authorization failed" in lower ->
                FrpLogEvent.Error(
                    SharedStrings.get(SharedText.FRP_TOKEN_REJECTED, "https://freefrp.com/"),
                )
            ("connect to server error" in lower || "login to the server failed" in lower || "login to server failed" in lower) &&
                ("no such host" in lower || "server misbehaving" in lower) ->
                FrpLogEvent.Error(SharedStrings.get(SharedText.FRP_DNS))
            ("connect to server error" in lower || "login to the server failed" in lower || "login to server failed" in lower) &&
                ("connection refused" in lower || "i/o timeout" in lower || "network is unreachable" in lower) ->
                FrpLogEvent.Error(
                    SharedStrings.get(SharedText.FRP_UNREACHABLE),
                )
            "login to server failed" in lower || "login to the server failed" in lower || "connect to server error" in lower ->
                FrpLogEvent.Error(line)
            else -> null
        }
    }
}
