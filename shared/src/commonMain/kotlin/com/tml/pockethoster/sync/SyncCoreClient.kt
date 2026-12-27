package com.tml.pockethoster.sync.core

import com.tml.pockethoster.text.SharedStrings
import com.tml.pockethoster.text.SharedText

data class SyncHttpResponse(
    val statusCode: Int,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    fun header(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    fun bodyText(): String = body.decodeToString()
}

interface SyncHttpTransport {
    fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        timeoutSeconds: Int = 60,
    ): SyncHttpResponse
}

/**
 * Pure-Kotlin client for `tML-Pocket-Sync`, shared across KMP targets (used on iOS via
 * `NSURLSession` and tested directly on JVM). Automatically refreshes expired JWTs once.
 */
class SyncCoreClient(
    val store: SyncCoreStore,
    private val transport: SyncHttpTransport,
    private val nowMillis: () -> Long,
) {
    private val baseUrl: String get() = store.getServerUrl().trimEnd('/')

    fun checkHealth(): Boolean {
        val resp = requestJson("GET", "/health", body = null, auth = false)
        return resp.bool("ok", false)
    }

    fun getAuthConfig(): SyncAuthConfig {
        return try {
            val resp = requestJson("GET", "/auth/config", body = null, auth = false)
            val limits = resp.obj("limits")
            SyncAuthConfig(
                discordEnabled = resp.bool("discordEnabled", false),
                passwordRegisterEnabled = resp.bool("passwordRegisterEnabled", true),
                passwordLoginEnabled = resp.bool("passwordLoginEnabled", true),
                requireGuild = resp.bool("requireGuild", false),
                guildInviteUrl = resp.nonBlankStr("guildInviteUrl"),
                minDiscordAccountAgeDays = resp.int("minDiscordAccountAgeDays", 14),
                allowCustomModUploads = limits?.bool("allowCustomModUploads", true) ?: true,
            )
        } catch (err: SyncApiException) {
            if (err.statusCode == 404) SyncAuthConfig() else throw err
        }
    }

    fun discordStartUrl(client: String = "ios", desktopPort: Int? = null): String {
        val portParam = if (desktopPort != null) "&port=$desktopPort" else ""
        return "$baseUrl/auth/discord/start?client=${percentEncode(client)}$portParam"
    }

    fun exchangeDiscordCode(code: String): SyncSession {
        val resp = requestJson(
            method = "POST",
            path = "/auth/discord/exchange",
            body = SyncJson.obj("code" to SyncJson.of(code.trim())),
            auth = false,
        )
        return parseAndSaveSession(resp)
    }

    fun register(username: String, password: String): SyncSession {
        val resp = requestJson(
            method = "POST",
            path = "/auth/register",
            body = SyncJson.obj("username" to SyncJson.of(username.trim()), "password" to SyncJson.of(password)),
            auth = false,
        )
        return parseAndSaveSession(resp)
    }

    fun login(username: String, password: String): SyncSession {
        val resp = requestJson(
            method = "POST",
            path = "/auth/login",
            body = SyncJson.obj("username" to SyncJson.of(username.trim()), "password" to SyncJson.of(password)),
            auth = false,
        )
        return parseAndSaveSession(resp)
    }

    fun logout() {
        val session = store.loadSession()
        if (session != null) {
            runCatching {
                requestJson(
                    method = "POST",
                    path = "/auth/logout",
                    body = SyncJson.obj("refreshToken" to SyncJson.of(session.refreshToken)),
                    auth = false,
                )
            }
        }
        store.clearSession()
    }

    fun listGroups(): List<SyncGroup> {
        val resp = requestJson("GET", "/groups", body = null, auth = true)
        return resp.arr("groups").mapNotNull { (it as? SyncJson.Obj)?.let(::parseGroup) }
    }

    fun createGroup(
        name: String,
        software: String = "terraria",
        softwareVersion: String? = null,
        worldName: String? = null,
    ): SyncGroup {
        val fields = LinkedHashMap<String, SyncJson>()
        fields["name"] = SyncJson.of(name.trim())
        fields["software"] = SyncJson.of(software)
        softwareVersion?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["softwareVersion"] = SyncJson.of(it) }
        worldName?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["worldName"] = SyncJson.of(it) }
        val resp = requestJson("POST", "/groups", body = SyncJson.Obj(fields), auth = true)
        return parseGroup(resp.obj("group") ?: throw SyncApiException(500, "Missing group in response"))
    }

    fun joinGroup(inviteCode: String): SyncGroup {
        val resp = requestJson(
            method = "POST",
            path = "/groups/join",
            body = SyncJson.obj("inviteCode" to SyncJson.of(inviteCode.trim())),
            auth = true,
        )
        return parseGroup(resp.obj("group") ?: throw SyncApiException(500, "Missing group in response"))
    }

    fun getGroup(groupId: String): SyncGroup {
        val resp = requestJson("GET", "/groups/${percentEncode(groupId)}", body = null, auth = true)
        return parseGroup(resp.obj("group") ?: throw SyncApiException(500, "Missing group in response"))
    }

    fun rotateInvite(groupId: String): String {
        val resp = requestJson(
            method = "POST",
            path = "/groups/${percentEncode(groupId)}/invite/rotate",
            body = SyncJson.obj(),
            auth = true,
        )
        return resp.nonBlankStr("inviteCode") ?: throw SyncApiException(500, "Missing inviteCode")
    }

    fun leaveGroup(groupId: String) {
        requestJson("POST", "/groups/${percentEncode(groupId)}/leave", body = SyncJson.obj(), auth = true)
    }

    fun deleteGroup(groupId: String) {
        requestJson("DELETE", "/groups/${percentEncode(groupId)}", body = null, auth = true)
    }

    fun removeMember(groupId: String, userId: String) {
        requestJson(
            "DELETE",
            "/groups/${percentEncode(groupId)}/members/${percentEncode(userId)}",
            body = null,
            auth = true,
        )
    }

    fun claimHost(groupId: String, address: String? = null): SyncLeaseClaim {
        val fields = LinkedHashMap<String, SyncJson>()
        address?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["address"] = SyncJson.of(it) }
        val resp = requestJson("POST", "/groups/${percentEncode(groupId)}/host/claim", body = SyncJson.Obj(fields), auth = true)
        return SyncLeaseClaim(
            leaseToken = resp.nonBlankStr("leaseToken") ?: throw SyncApiException(500, "Missing leaseToken"),
            leaseExpiresAtMillis = resp.long("leaseExpiresAt", 0L),
            leaseTtlSeconds = resp.int("leaseTtlSeconds", 180),
            host = parseHost(resp.obj("host")),
            worldRevision = resp.int("worldRevision", 0),
            worldSha256 = resp.nonBlankStr("worldSha256"),
            modManifestRevision = resp.int("modManifestRevision", 0),
        )
    }

    fun heartbeatHost(groupId: String, leaseToken: String, address: String? = null) {
        val body = if (address != null) SyncJson.obj("address" to SyncJson.of(address)) else SyncJson.obj()
        requestJson(
            method = "POST",
            path = "/groups/${percentEncode(groupId)}/host/heartbeat",
            body = body,
            auth = true,
            extraHeaders = mapOf("X-Host-Lease" to leaseToken),
        )
    }

    fun releaseHost(groupId: String, leaseToken: String) {
        requestJson(
            method = "POST",
            path = "/groups/${percentEncode(groupId)}/host/release",
            body = SyncJson.obj(),
            auth = true,
            extraHeaders = mapOf("X-Host-Lease" to leaseToken),
        )
    }

    fun keepAliveWorld(groupId: String) {
        requestJson("POST", "/groups/${percentEncode(groupId)}/world/keep-alive", body = SyncJson.obj(), auth = true)
    }

    fun uploadWorld(
        groupId: String,
        leaseToken: String,
        zipBytes: ByteArray,
        sha256: String,
        baseRevision: Int,
        worldName: String? = null,
    ): SyncWorldUploadResult {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/zip"
        headers["X-Host-Lease"] = leaseToken
        headers["X-World-Sha256"] = sha256
        headers["X-Base-Revision"] = baseRevision.toString()
        worldName?.trim()?.takeIf { it.isNotEmpty() }?.let { headers["X-World-Name"] = it }

        val resp = requestWithAutoRefresh(
            method = "PUT",
            path = "/groups/${percentEncode(groupId)}/world",
            extraHeaders = headers,
            body = zipBytes,
            timeoutSeconds = 180,
        )
        val json = SyncJson.parseObjectOrNull(resp.bodyText()) ?: SyncJson.obj()
        return SyncWorldUploadResult(
            unchanged = json.bool("unchanged", false),
            revision = json.int("revision", baseRevision),
            sha256 = json.nonBlankStr("sha256") ?: sha256,
            sizeBytes = json.long("sizeBytes", zipBytes.size.toLong()),
        )
    }

    fun downloadWorld(
        groupId: String,
        ifNoneMatchSha256: String? = null,
        revision: Int? = null,
    ): SyncWorldDownloadResult {
        val query = if (revision != null) "?revision=$revision" else ""
        val extra = if (!ifNoneMatchSha256.isNullOrBlank()) {
            mapOf("If-None-Match" to "\"$ifNoneMatchSha256\"")
        } else {
            emptyMap()
        }
        val resp = requestWithAutoRefresh(
            method = "GET",
            path = "/groups/${percentEncode(groupId)}/world$query",
            extraHeaders = extra,
            body = null,
            accept304 = true,
            timeoutSeconds = 180,
        )
        val rev = resp.header("X-World-Revision")?.toIntOrNull() ?: (revision ?: 0)
        val remoteSha = resp.header("X-World-Sha256")
            ?: resp.header("ETag")?.trim()?.removePrefix("W/")?.trim('"')
        if (resp.statusCode == 304) {
            return SyncWorldDownloadResult(
                notModified = true,
                revision = rev,
                sha256 = remoteSha ?: ifNoneMatchSha256,
                sizeBytes = 0L,
                bytes = null,
            )
        }
        if (!remoteSha.isNullOrBlank()) {
            val actual = SyncSha256.hex(resp.body)
            if (!actual.equals(remoteSha, ignoreCase = true)) {
                throw SyncApiException(502, SharedStrings.get(SharedText.SYNC_WORLD_SHA_FAILED))
            }
        }
        return SyncWorldDownloadResult(
            notModified = false,
            revision = rev,
            sha256 = remoteSha,
            sizeBytes = resp.body.size.toLong(),
            bytes = resp.body,
        )
    }

    fun getMods(groupId: String): SyncModManifestResponse {
        val resp = requestJson("GET", "/groups/${percentEncode(groupId)}/mods", body = null, auth = true)
        return SyncModManifestResponse(
            revision = resp.int("revision", 0),
            software = resp.nonBlankStr("software") ?: "tmodloader",
            softwareVersion = resp.nonBlankStr("softwareVersion"),
            manifest = parseManifest(resp.obj("manifest")),
        )
    }

    fun putMods(
        groupId: String,
        manifest: SyncModManifest,
        software: String = "tmodloader",
        softwareVersion: String? = null,
        leaseToken: String? = null,
    ): SyncModManifestResponse {
        val manifestObj = SyncJson.obj(
            "enabled" to SyncJson.arr(manifest.enabled.map(SyncJson::of)),
            "workshopIds" to SyncJson.arr(manifest.workshopIds.map(SyncJson::of)),
            "customMods" to SyncJson.arr(
                manifest.customMods.map {
                    SyncJson.obj(
                        "name" to SyncJson.of(it.name),
                        "sha256" to SyncJson.of(it.sha256),
                        "sizeBytes" to SyncJson.of(it.sizeBytes),
                    )
                },
            ),
        )
        val fields = LinkedHashMap<String, SyncJson>()
        fields["software"] = SyncJson.of(software)
        softwareVersion?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["softwareVersion"] = SyncJson.of(it) }
        fields["manifest"] = manifestObj

        val extra = if (!leaseToken.isNullOrBlank()) mapOf("X-Host-Lease" to leaseToken) else emptyMap()
        val resp = requestJson("PUT", "/groups/${percentEncode(groupId)}/mods", body = SyncJson.Obj(fields), auth = true, extraHeaders = extra)
        return SyncModManifestResponse(
            revision = resp.int("revision", 0),
            software = resp.nonBlankStr("software") ?: software,
            softwareVersion = resp.nonBlankStr("softwareVersion"),
            manifest = parseManifest(resp.obj("manifest")),
        )
    }

    private fun requestJson(
        method: String,
        path: String,
        body: SyncJson.Obj?,
        auth: Boolean,
        extraHeaders: Map<String, String> = emptyMap(),
    ): SyncJson.Obj {
        val headers = LinkedHashMap<String, String>(extraHeaders)
        headers["Accept"] = "application/json"
        val bodyBytes = if (body != null) {
            headers["Content-Type"] = "application/json"
            body.stringify().encodeToByteArray()
        } else {
            null
        }
        val resp = if (auth) {
            requestWithAutoRefresh(method, path, headers, bodyBytes)
        } else {
            val raw = transport.request(method, "$baseUrl$path", headers, bodyBytes)
            if (raw.statusCode !in 200..299) throw parseError(raw)
            raw
        }
        return SyncJson.parseObjectOrNull(resp.bodyText()) ?: SyncJson.obj()
    }

    private fun requestWithAutoRefresh(
        method: String,
        path: String,
        extraHeaders: Map<String, String>,
        body: ByteArray?,
        accept304: Boolean = false,
        timeoutSeconds: Int = 60,
    ): SyncHttpResponse {
        var session = store.loadSession() ?: throw SyncApiException(401, SharedStrings.get(SharedText.SYNC_NOT_SIGNED_IN))
        var attemptedRefresh = false
        while (true) {
            val headers = LinkedHashMap<String, String>(extraHeaders)
            headers["Authorization"] = "Bearer ${session.accessToken}"
            val resp = transport.request(method, "$baseUrl$path", headers, body, timeoutSeconds)
            if (resp.statusCode in 200..299 || (accept304 && resp.statusCode == 304)) {
                return resp
            }
            if (resp.statusCode == 401 && !attemptedRefresh) {
                attemptedRefresh = true
                val refreshed = refreshSession(session)
                if (refreshed != null) {
                    session = refreshed
                    continue
                }
                store.clearSession()
                throw SyncApiException(401, SharedStrings.get(SharedText.SYNC_SESSION_EXPIRED))
            }
            throw parseError(resp)
        }
    }

    private fun refreshSession(current: SyncSession): SyncSession? {
        return runCatching {
            val bodyBytes = SyncJson.obj("refreshToken" to SyncJson.of(current.refreshToken)).stringify().encodeToByteArray()
            val resp = transport.request(
                method = "POST",
                url = "$baseUrl/auth/refresh",
                headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
                body = bodyBytes,
            )
            if (resp.statusCode !in 200..299) return null
            val obj = SyncJson.parseObjectOrNull(resp.bodyText()) ?: return null
            parseAndSaveSession(obj)
        }.getOrNull()
    }

    private fun parseError(resp: SyncHttpResponse): SyncApiException {
        val json = SyncJson.parseObjectOrNull(resp.bodyText())
        val msg = json?.nonBlankStr("error") ?: SharedStrings.get(SharedText.SYNC_SERVER_ERROR, resp.statusCode)
        val host = json?.obj("host")?.let(::parseHost)
        val retryAfter = resp.header("Retry-After")?.toIntOrNull()
            ?: json?.intOrNull("retryAfterSeconds")?.takeIf { it > 0 }
        val currentRev = json?.intOrNull("currentRevision")
        return SyncApiException(
            statusCode = resp.statusCode,
            message = msg,
            conflictHost = host,
            retryAfterSeconds = retryAfter,
            currentRevision = currentRev,
        )
    }

    private fun parseAndSaveSession(resp: SyncJson.Obj): SyncSession {
        val userObj = resp.obj("user") ?: throw SyncApiException(500, "Missing user in auth response")
        val session = SyncSession(
            user = SyncUser(
                id = userObj.nonBlankStr("id") ?: throw SyncApiException(500, "Missing user.id"),
                username = userObj.nonBlankStr("username") ?: throw SyncApiException(500, "Missing user.username"),
            ),
            accessToken = resp.nonBlankStr("accessToken") ?: throw SyncApiException(500, "Missing accessToken"),
            refreshToken = resp.nonBlankStr("refreshToken") ?: throw SyncApiException(500, "Missing refreshToken"),
            updatedAtMillis = nowMillis(),
        )
        store.saveSession(session)
        return session
    }

    private fun parseHost(obj: SyncJson.Obj?): SyncHostStatus {
        if (obj == null || !obj.bool("active", false)) return SyncHostStatus(active = false)
        return SyncHostStatus(
            active = true,
            userId = obj.nonBlankStr("userId"),
            username = obj.nonBlankStr("username"),
            address = obj.nonBlankStr("address"),
            startedAtMillis = obj.longOrNull("startedAt")?.takeIf { it > 0L },
            leaseExpiresAtMillis = obj.longOrNull("leaseExpiresAt")?.takeIf { it > 0L },
        )
    }

    private fun parseWorld(obj: SyncJson.Obj?): SyncWorldInfo {
        if (obj == null) return SyncWorldInfo(null, 0, null, 0L, null, null, null, null)
        val warnObj = obj.obj("expiryWarning")
        val warning = if (warnObj != null) {
            SyncExpiryWarning(
                expiresAtMillis = warnObj.long("expiresAt", 0L),
                daysRemaining = warnObj.int("daysRemaining", 1),
                message = warnObj.nonBlankStr("message") ?: SharedStrings.get(SharedText.SYNC_BACKUP_EXPIRING),
            )
        } else {
            null
        }
        return SyncWorldInfo(
            name = obj.nonBlankStr("name"),
            revision = obj.int("revision", 0),
            sha256 = obj.nonBlankStr("sha256"),
            sizeBytes = obj.long("sizeBytes", 0L),
            updatedAtMillis = obj.longOrNull("updatedAt"),
            updatedBy = obj.nonBlankStr("updatedBy"),
            expiresAtMillis = obj.longOrNull("expiresAt"),
            expiryWarning = warning,
        )
    }

    private fun parseManifest(obj: SyncJson.Obj?): SyncModManifest {
        if (obj == null) return SyncModManifest()
        val enabled = obj.arr("enabled").mapNotNull { (it as? SyncJson.Str)?.value }
        val workshopIds = obj.arr("workshopIds").mapNotNull { (it as? SyncJson.Str)?.value }
        val customMods = obj.arr("customMods").mapNotNull { item ->
            val c = item as? SyncJson.Obj ?: return@mapNotNull null
            val name = c.nonBlankStr("name") ?: return@mapNotNull null
            val sha = c.nonBlankStr("sha256") ?: return@mapNotNull null
            SyncCustomMod(name = name, sha256 = sha, sizeBytes = c.long("sizeBytes", 0L))
        }
        return SyncModManifest(enabled = enabled, workshopIds = workshopIds, customMods = customMods)
    }

    private fun parseGroup(obj: SyncJson.Obj): SyncGroup {
        val members = obj.arr("members").mapNotNull { item ->
            val m = item as? SyncJson.Obj ?: return@mapNotNull null
            val id = m.nonBlankStr("id") ?: return@mapNotNull null
            val username = m.nonBlankStr("username") ?: return@mapNotNull null
            SyncGroupMember(
                id = id,
                username = username,
                role = m.nonBlankStr("role") ?: "member",
                joinedAtMillis = m.long("joinedAt", 0L),
            )
        }
        return SyncGroup(
            id = obj.nonBlankStr("id") ?: throw SyncApiException(500, "Missing group.id"),
            name = obj.nonBlankStr("name") ?: SharedStrings.get(SharedText.SYNC_DEFAULT_GROUP_NAME),
            role = obj.nonBlankStr("role") ?: "member",
            ownerId = obj.nonBlankStr("ownerId") ?: "",
            inviteCode = obj.nonBlankStr("inviteCode") ?: "",
            software = obj.nonBlankStr("software") ?: "tmodloader",
            softwareVersion = obj.nonBlankStr("softwareVersion"),
            world = parseWorld(obj.obj("world")),
            modManifestRevision = obj.int("modManifestRevision", 0),
            host = parseHost(obj.obj("host")),
            createdAtMillis = obj.long("createdAt", 0L),
            members = members,
            modManifest = obj.obj("modManifest")?.let(::parseManifest),
        )
    }
}
