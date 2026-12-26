package com.tml.pockethoster.sync.core

/** Default public backend URL deployed on Cloudflare Workers + D1 + R2. */
const val DEFAULT_SYNC_SERVER_URL = "https://tml-pocket-sync.giancedeic.workers.dev"

data class SyncUser(
    val id: String,
    val username: String,
)

data class SyncAuthConfig(
    val discordEnabled: Boolean = false,
    val passwordRegisterEnabled: Boolean = true,
    val passwordLoginEnabled: Boolean = true,
    val requireGuild: Boolean = false,
    val guildInviteUrl: String? = null,
    val minDiscordAccountAgeDays: Int = 14,
    val allowCustomModUploads: Boolean = true,
)

data class SyncSession(
    val user: SyncUser,
    val accessToken: String,
    val refreshToken: String,
    val updatedAtMillis: Long,
)

data class SyncHostStatus(
    val active: Boolean,
    val userId: String? = null,
    val username: String? = null,
    val address: String? = null,
    val startedAtMillis: Long? = null,
    val leaseExpiresAtMillis: Long? = null,
)

data class SyncExpiryWarning(
    val expiresAtMillis: Long,
    val daysRemaining: Int,
    val message: String,
)

data class SyncWorldInfo(
    val name: String?,
    val revision: Int,
    val sha256: String?,
    val sizeBytes: Long,
    val updatedAtMillis: Long?,
    val updatedBy: String?,
    val expiresAtMillis: Long?,
    val expiryWarning: SyncExpiryWarning?,
)

data class SyncGroupMember(
    val id: String,
    val username: String,
    val role: String,
    val joinedAtMillis: Long,
)

data class SyncCustomMod(
    val name: String,
    val sha256: String,
    val sizeBytes: Long,
)

data class SyncModManifest(
    val enabled: List<String> = emptyList(),
    val workshopIds: List<String> = emptyList(),
    val customMods: List<SyncCustomMod> = emptyList(),
)

data class SyncGroup(
    val id: String,
    val name: String,
    val role: String,
    val ownerId: String,
    val inviteCode: String,
    val software: String,
    val softwareVersion: String?,
    val world: SyncWorldInfo,
    val modManifestRevision: Int,
    val host: SyncHostStatus,
    val createdAtMillis: Long,
    val members: List<SyncGroupMember> = emptyList(),
    val modManifest: SyncModManifest? = null,
)

data class SyncLeaseClaim(
    val leaseToken: String,
    val leaseExpiresAtMillis: Long,
    val leaseTtlSeconds: Int,
    val host: SyncHostStatus,
    val worldRevision: Int,
    val worldSha256: String?,
    val modManifestRevision: Int,
)

data class SyncWorldUploadResult(
    val unchanged: Boolean,
    val revision: Int,
    val sha256: String,
    val sizeBytes: Long,
)

data class SyncWorldDownloadResult(
    val notModified: Boolean,
    val revision: Int,
    val sha256: String?,
    val sizeBytes: Long,
    val bytes: ByteArray? = null,
)

data class SyncModManifestResponse(
    val revision: Int,
    val software: String,
    val softwareVersion: String?,
    val manifest: SyncModManifest,
)

data class ServerSyncLink(
    val serverId: String,
    val groupId: String,
    val groupName: String,
    val localWorldRevision: Int = 0,
    val localWorldSha256: String? = null,
    val localModManifestRevision: Int = 0,
    val syncIntervalMinutes: Int = DEFAULT_SYNC_INTERVAL_MINUTES,
    val lastSyncedAtMillis: Long? = null,
) {
    companion object {
        const val DEFAULT_SYNC_INTERVAL_MINUTES = 10
        val INTERVAL_OPTIONS = listOf(0, 5, 10, 15)
    }
}

class SyncApiException(
    val statusCode: Int,
    override val message: String,
    val conflictHost: SyncHostStatus? = null,
    val retryAfterSeconds: Int? = null,
    val currentRevision: Int? = null,
) : Exception(message)

/** Extracts the one-time Discord login code from `tmlhoster://auth/callback?code=...`. */
fun parseSyncAuthCallbackCode(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    val schemeEnd = trimmed.indexOf("://")
    if (schemeEnd <= 0) return null
    val scheme = trimmed.substring(0, schemeEnd).lowercase()
    if (scheme != "tmlhoster") return null
    val rest = trimmed.substring(schemeEnd + 3)
    val pathPart = rest.substringBefore('?').trimEnd('/')
    if (!pathPart.equals("auth/callback", ignoreCase = true)) return null
    val query = rest.substringAfter('?', "")
    if (query.isEmpty()) return null
    for (pair in query.split('&')) {
        val eq = pair.indexOf('=')
        if (eq <= 0) continue
        if (pair.substring(0, eq) == "code") {
            return percentDecode(pair.substring(eq + 1)).trim().takeIf { it.isNotEmpty() }
        }
    }
    return null
}

internal fun percentEncode(value: String): String {
    val bytes = value.encodeToByteArray()
    val hex = "0123456789ABCDEF"
    return buildString(bytes.size) {
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isUnreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (isUnreserved) {
                append(c.toChar())
            } else {
                append('%')
                append(hex[(c ushr 4) and 0xF])
                append(hex[c and 0xF])
            }
        }
    }
}

internal fun percentDecode(value: String): String {
    val out = ByteArray(value.length)
    var outIdx = 0
    var i = 0
    while (i < value.length) {
        val ch = value[i]
        when {
            ch == '+' -> {
                out[outIdx++] = ' '.code.toByte()
                i++
            }
            ch == '%' && i + 2 < value.length -> {
                val hi = value[i + 1].digitToIntOrNull(16)
                val lo = value[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    out[outIdx++] = ((hi shl 4) or lo).toByte()
                    i += 3
                } else {
                    out[outIdx++] = ch.code.toByte()
                    i++
                }
            }
            else -> {
                out[outIdx++] = ch.code.toByte()
                i++
            }
        }
    }
    return out.decodeToString(0, outIdx)
}
