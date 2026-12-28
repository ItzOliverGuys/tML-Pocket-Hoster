package com.tml.pockethoster.readiness

import com.tml.pockethoster.domain.ServerSoftware

/**
 * Proof from this device: a server of [software] [softwareVersion], run with [runtimeType]
 * [runtimeVersion] inside the distribution [distroId], reached the started state (the host
 * service saw "Server started" / "Listening on port"). Saved once per combination by
 * [ReadinessStore.saveServerExecution]; a newer start of the same combination replaces it.
 */
data class ServerExecutionRecord(
    val software: ServerSoftware,
    val softwareVersion: String,
    val runtimeType: RuntimeKind,
    /** The exact runtime: the installed .NET version (8.0.22) or the distribution's mono-runtime package version. */
    val runtimeVersion: String,
    val distroId: String,
    /** The guest architecture the server ran as (arm64, armhf), when known. */
    val architecture: String?,
    val startedAtMillis: Long,
) {
    enum class RuntimeKind(val key: String) {
        DOTNET("dotnet"),
        MONO("mono"),
        ;

        companion object {
            fun parse(value: String?): RuntimeKind? = entries.firstOrNull { it.key == value }
            fun of(software: ServerSoftware): RuntimeKind = if (software == ServerSoftware.TERRARIA) MONO else DOTNET
        }
    }

    /** The combination this record proves; two records with the same key replace each other. */
    val key: String
        get() = listOf(software.storageKey, normalize(softwareVersion), runtimeType.key, runtimeVersion.trim(), distroId).joinToString("@")

    companion object {
        internal fun normalize(version: String): String = version.trim().removePrefix("v").removePrefix("V")
    }
}

/** Pure matching of [ServerExecutionRecord]s against what a profile or recommendation would run. */
object ServerExecutions {
    /**
     * The newest record for exactly this combination: software, software version, runtime
     * version and distribution. Null when any part is unknown or nothing matches.
     */
    fun find(
        records: List<ServerExecutionRecord>,
        software: ServerSoftware,
        softwareVersion: String?,
        runtimeVersion: String?,
        distroId: String?,
    ): ServerExecutionRecord? {
        if (softwareVersion.isNullOrBlank() || runtimeVersion.isNullOrBlank() || distroId.isNullOrBlank()) return null
        val v = ServerExecutionRecord.normalize(softwareVersion)
        return records
            .filter {
                it.software == software &&
                    ServerExecutionRecord.normalize(it.softwareVersion) == v &&
                    it.runtimeType == ServerExecutionRecord.RuntimeKind.of(software) &&
                    it.runtimeVersion.trim() == runtimeVersion.trim() &&
                    it.distroId == distroId
            }
            .maxByOrNull { it.startedAtMillis }
    }

    /**
     * For a recommendation, which knows the runtime only as a channel (.NET "8.0") or as "the
     * distribution's Mono": the newest record for this software version and distribution whose
     * runtime is in [runtimeChannel] (any version of it when null). When [exactRuntimes] is not
     * empty (the runtime versions installed right now), the record must use one of them, so a
     * start with a runtime that has since been replaced no longer counts.
     */
    fun findForChannel(
        records: List<ServerExecutionRecord>,
        software: ServerSoftware,
        softwareVersion: String?,
        distroId: String?,
        runtimeChannel: String? = null,
        exactRuntimes: Collection<String> = emptyList(),
    ): ServerExecutionRecord? {
        if (softwareVersion.isNullOrBlank() || distroId.isNullOrBlank()) return null
        val v = ServerExecutionRecord.normalize(softwareVersion)
        val exact = exactRuntimes.map { it.trim() }.toSet()
        return records
            .filter {
                it.software == software &&
                    ServerExecutionRecord.normalize(it.softwareVersion) == v &&
                    it.runtimeType == ServerExecutionRecord.RuntimeKind.of(software) &&
                    it.distroId == distroId &&
                    (runtimeChannel == null || it.runtimeVersion == runtimeChannel || it.runtimeVersion.startsWith("$runtimeChannel.")) &&
                    (exact.isEmpty() || it.runtimeVersion.trim() in exact)
            }
            .maxByOrNull { it.startedAtMillis }
    }

    /** The newest record for [software] [softwareVersion] with any runtime and distribution. */
    fun findAny(records: List<ServerExecutionRecord>, software: ServerSoftware, softwareVersion: String?): ServerExecutionRecord? {
        if (softwareVersion.isNullOrBlank()) return null
        val v = ServerExecutionRecord.normalize(softwareVersion)
        return records.filter { it.software == software && ServerExecutionRecord.normalize(it.softwareVersion) == v }.maxByOrNull { it.startedAtMillis }
    }
}
