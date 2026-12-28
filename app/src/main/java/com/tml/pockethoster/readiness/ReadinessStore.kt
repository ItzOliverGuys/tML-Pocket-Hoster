package com.tml.pockethoster.readiness

import com.tml.pockethoster.compat.CompatStatus
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.install.InstallLayout
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/**
 * Device-specific check results in `filesDir/readiness/`, kept apart from the researched
 * compatibility data (assets/compat/compatibility.json), which no device check ever changes:
 *
 *  - `runtime-<distro>@<dotnet version>.properties`: the last .NET run inside a distribution.
 *  - `profile-<id>.properties`: the last readiness report of a server profile, with timestamps.
 *  - `run-<software>@<version>@<runtime>@<runtime version>@<distro>.properties`: a server of that
 *    combination reached the started state on this device ([ServerExecutionRecord]).
 */
class ReadinessStore(private val filesDir: File) {
    private val dir: File get() = File(filesDir, "readiness")

    fun saveRuntimeCheck(r: RuntimeCheckRecord) = write(
        runtimeFile(r.distroId, r.dotnetVersion),
        Properties().apply {
            setProperty("distro", r.distroId)
            setProperty("dotnet", r.dotnetVersion)
            setProperty("ok", r.ok.toString())
            setProperty("runtimes", r.runtimes.joinToString("\n"))
            r.hostArchitecture?.let { setProperty("hostArchitecture", it) }
            r.icu?.let { setProperty("icu", it.toString()) }
            r.processArchitecture?.let { setProperty("processArchitecture", it) }
            r.frameworkDescription?.let { setProperty("framework", it) }
            r.gcHeapHardLimit?.let { setProperty("gcHeapHardLimit", it) }
            setProperty("detail", r.detail.take(4000))
            setProperty("checkedAt", r.checkedAtMillis.toString())
        },
    )

    fun loadRuntimeCheck(distroId: String, dotnetVersion: String): RuntimeCheckRecord? = read(runtimeFile(distroId, dotnetVersion))?.let { p ->
        runCatching {
            RuntimeCheckRecord(
                distroId = p.getProperty("distro")!!,
                dotnetVersion = p.getProperty("dotnet")!!,
                ok = p.getProperty("ok").toBoolean(),
                runtimes = p.getProperty("runtimes").orEmpty().lines().filter { it.isNotBlank() },
                hostArchitecture = p.getProperty("hostArchitecture"),
                icu = p.getProperty("icu")?.toBooleanStrictOrNull(),
                processArchitecture = p.getProperty("processArchitecture"),
                frameworkDescription = p.getProperty("framework"),
                gcHeapHardLimit = p.getProperty("gcHeapHardLimit"),
                detail = p.getProperty("detail").orEmpty(),
                checkedAtMillis = p.getProperty("checkedAt")!!.toLong(),
            )
        }.getOrNull()
    }

    /** Saves (or replaces) the proof that this combination started a server on this device. */
    fun saveServerExecution(r: ServerExecutionRecord) = write(
        File(dir, "$RUN_PREFIX${InstallLayout.safeSegment(r.key)}.properties"),
        Properties().apply {
            setProperty("software", r.software.storageKey)
            setProperty("softwareVersion", r.softwareVersion)
            setProperty("runtimeType", r.runtimeType.key)
            setProperty("runtimeVersion", r.runtimeVersion)
            setProperty("distro", r.distroId)
            r.architecture?.let { setProperty("architecture", it) }
            setProperty("startedAt", r.startedAtMillis.toString())
        },
    )

    /** Every saved server start on this device; unreadable files are skipped. */
    fun loadServerExecutions(): List<ServerExecutionRecord> =
        (dir.listFiles { f -> f.isFile && f.name.startsWith(RUN_PREFIX) && f.name.endsWith(".properties") } ?: emptyArray())
            .mapNotNull { f -> read(f)?.let(::parseServerExecution) }

    private fun parseServerExecution(p: Properties): ServerExecutionRecord? = runCatching {
        val softwareKey = p.getProperty("software")!!
        ServerExecutionRecord(
            software = ServerSoftware.entries.first { it.storageKey == softwareKey },
            softwareVersion = p.getProperty("softwareVersion")!!,
            runtimeType = ServerExecutionRecord.RuntimeKind.parse(p.getProperty("runtimeType"))!!,
            runtimeVersion = p.getProperty("runtimeVersion")!!,
            distroId = p.getProperty("distro")!!,
            architecture = p.getProperty("architecture"),
            startedAtMillis = p.getProperty("startedAt")!!.toLong(),
        )
    }.getOrNull()

    fun saveReport(r: ReadinessReport) = write(
        File(dir, "profile-${InstallLayout.safeSegment(r.profileId)}.properties"),
        Properties().apply {
            setProperty("profile", r.profileId)
            setProperty("state", r.state.name)
            setProperty("compatStatus", r.compatStatus.name)
            setProperty("blockers", r.blockers.joinToString("\n"))
            setProperty("checks", r.checks.joinToString("\n") { "${it.id}\t${it.status.name}\t${it.label}\t${it.detail.replace('\n', ' ')}" })
            r.lastVerifiedAtMillis?.let { setProperty("lastVerifiedAt", it.toString()) }
            setProperty("checkedAt", r.checkedAtMillis.toString())
        },
    )

    /** The saved state of a profile's last report, for showing before a new evaluation lands. */
    fun loadReportState(profileId: String): Pair<ReadinessState, Long>? =
        read(File(dir, "profile-${InstallLayout.safeSegment(profileId)}.properties"))?.let { p ->
            runCatching { ReadinessState.valueOf(p.getProperty("state")!!) to p.getProperty("checkedAt")!!.toLong() }.getOrNull()
        }

    fun loadReportCompat(profileId: String): CompatStatus? =
        read(File(dir, "profile-${InstallLayout.safeSegment(profileId)}.properties"))?.getProperty("compatStatus")
            ?.let { runCatching { CompatStatus.valueOf(it) }.getOrNull() }

    private companion object {
        const val RUN_PREFIX = "run-"
    }

    private fun runtimeFile(distroId: String, version: String) =
        File(dir, "runtime-${InstallLayout.safeSegment("$distroId@$version")}.properties")

    private fun read(file: File): Properties? {
        if (!file.isFile) return null
        return runCatching { Properties().apply { file.inputStream().use { load(it) } } }.getOrNull()
    }

    private fun write(file: File, p: Properties) {
        val parent = file.parentFile ?: throw IOException("No parent")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Could not create ${parent.name}")
        val temp = File(parent, ".${file.name}.tmp")
        temp.outputStream().use { out ->
            p.store(out, null)
            out.fd.sync()
        }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}
