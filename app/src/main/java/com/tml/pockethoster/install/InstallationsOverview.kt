package com.tml.pockethoster.install

import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.readiness.ServerExecutionRecord
import com.tml.pockethoster.readiness.ServerExecutions
import com.tml.pockethoster.linux.GuestArch
import androidx.annotation.StringRes
import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R

/** What the installer needs to know about the phone and app ABI. */
data class DeviceInfo(
    val supportedAbis: List<String>,
    val freeBytes: Long,
    val appAbi: String? = null,
) {
    val targetArch: GuestArch? get() = GuestArch.forAndroid(supportedAbis, appAbi)
    val isSupportedArm: Boolean get() = targetArch != null
    val isArm64: Boolean get() = targetArch == GuestArch.ARM64
}

object CompatibilityChecker {
    val TMODLOADER_UNVERIFIED: String
        get() = AppStrings.get(R.string.instov_tml_unverified)

    val TERRARIA_UNVERIFIED: String
        get() = AppStrings.get(R.string.instov_terraria_unverified)

    /** Bytes an install needs free: the download plus its unpacked size (estimated). */
    fun requiredBytes(artifact: RemoteArtifact): Long? =
        artifact.sizeBytes?.let { (it + it * artifact.component.expansionFactor).toLong() }

    /**
     * [executions]: servers that started on this device. A Terraria or tModLoader version with a
     * saved start is [Compatibility.VerifiedOnDevice] instead of [Compatibility.Unverified].
     */
    fun evaluate(artifact: RemoteArtifact, device: DeviceInfo, executions: List<ServerExecutionRecord> = emptyList()): Compatibility {
        artifact.notInstallableReason?.let { return Compatibility.Incompatible(it) }
        if (artifact.format == null) return Compatibility.Incompatible(AppStrings.get(R.string.instov_upstream_package_format_is_not))
        val target = device.targetArch
        if (target == null) {
            val abiNote = device.appAbi?.let { "$it on ${device.supportedAbis.joinToString().ifEmpty { "unknown" }}" }
                ?: device.supportedAbis.joinToString().ifEmpty { AppStrings.get(R.string.readiness_no_abis) }
            return Compatibility.Incompatible(
                AppStrings.get(R.string.instov_this_device_app_runs_as, abiNote) +
                    AppStrings.get(R.string.instov_these_are_linux_arm_builds),
            )
        }
        val arch = artifact.architecture
        if (artifact.component != ComponentId.TMODLOADER_SERVER &&
            artifact.component != ComponentId.TERRARIA_SERVER &&
            arch != target.dpkgArch
        ) {
            return Compatibility.Incompatible(AppStrings.get(R.string.instov_upstream_build_is_not, arch, target.dpkgArch))
        }
        val required = requiredBytes(artifact)
        if (required != null && device.freeBytes < required) {
            return Compatibility.Incompatible(
                AppStrings.get(R.string.instov_needs_about_free_download_and, Bytes.format(required), Bytes.format(device.freeBytes)),
            )
        }
        if (artifact.component == ComponentId.TMODLOADER_SERVER || artifact.component == ComponentId.TERRARIA_SERVER) {
            verifiedOnDevice(artifact.component, artifact.version, executions)?.let { return it }
        }
        if (artifact.component == ComponentId.TMODLOADER_SERVER) return Compatibility.Unverified(TMODLOADER_UNVERIFIED)
        if (artifact.component == ComponentId.TERRARIA_SERVER) return Compatibility.Unverified(TERRARIA_UNVERIFIED)
        return Compatibility.Compatible
    }

    /** [Compatibility.VerifiedOnDevice] when a server of this version started on this device. */
    fun verifiedOnDevice(component: ComponentId, version: String, executions: List<ServerExecutionRecord>): Compatibility.VerifiedOnDevice? {
        val software = when (component) {
            ComponentId.TMODLOADER_SERVER -> ServerSoftware.TMODLOADER
            ComponentId.TERRARIA_SERVER -> ServerSoftware.TERRARIA
            else -> return null
        }
        val run = ServerExecutions.findAny(executions, software, version) ?: return null
        return Compatibility.VerifiedOnDevice(
            AppStrings.get(
                R.string.instov_verified_on_device,
                run.softwareVersion,
                if (run.runtimeType == ServerExecutionRecord.RuntimeKind.MONO) "Mono" else ".NET",
                run.runtimeVersion,
                ComponentId.entries.firstOrNull { it.id == run.distroId }?.displayName ?: run.distroId,
            ),
        )
    }
}

enum class LineStatus(@StringRes private val labelRes: Int) {
    INSTALLED(R.string.installations_detail_installed_at),
    NOT_INSTALLED(R.string.deps_not_installed),
    UPDATE_AVAILABLE(R.string.line_status_update_available),
    IN_PROGRESS(R.string.create_installing),
    PAUSED(R.string.job_phase_paused),
    FAILED(R.string.line_status_failed),
    NOT_COMPATIBLE(R.string.line_status_not_compatible),
    UNKNOWN(R.string.line_status_unknown);

    val label: String get() = AppStrings.get(labelRes)
}

enum class LineAction { INSTALL, UPDATE, PAUSE, RESUME, CANCEL, RETRY }

/**
 * One card on the Installations screen: a product line (a distribution, a .NET channel,
 * Terraria, tModLoader) with what is installed, what upstream offers and what can be done.
 */
data class InstallationLine(
    val key: String,
    val component: ComponentId,
    val title: String,
    val installed: List<InstalledComponent>,
    /** Newest installable version upstream offers, if any. */
    val latest: RemoteArtifact?,
    /** Every version upstream lists for this line, newest first (installable or not). */
    val versions: List<RemoteArtifact>,
    val compatibility: Compatibility?,
    val job: InstallJob?,
    val status: LineStatus,
    val statusText: String,
    val actions: Set<LineAction>,
    /** Removal is offered per installed version, and only while no job touches the line. */
    val canRemove: Boolean,
    val notes: List<String>,
    val catalogError: String?,
) {
    val displayVersion: String? get() = installed.firstOrNull()?.version ?: latest?.version ?: versions.firstOrNull()?.version
    val architecture: String get() = installed.firstOrNull()?.architecture ?: latest?.architecture ?: versions.firstOrNull()?.architecture ?: "arm64"
}

data class InstallationSection(val category: ComponentCategory, val lines: List<InstallationLine>)

object InstallationsOverview {
    fun build(
        catalog: List<CatalogEntry>?,
        installed: List<InstalledComponent>,
        jobs: List<InstallJob>,
        device: DeviceInfo,
        /** Servers that started on this device; they turn the Terraria / tModLoader lines Verified. */
        executions: List<ServerExecutionRecord> = emptyList(),
    ): List<InstallationSection> {
        // Dependency jobs (apt inside a distribution) have their own lines (DependencyOverview).
        val jobs = jobs.filter { it.isArchive }
        fun entry(c: ComponentId) = catalog?.firstOrNull { it.component == c }
        val lines = mutableListOf<InstallationLine>()

        for (c in ComponentId.entries.filter { it.category == ComponentCategory.LINUX_DISTRIBUTION }) {
            val e = entry(c)
            lines += line(c.id, c, c.displayName, e?.artifacts.orEmpty(), installed.filter { it.component == c }, jobs.filter { it.component == c }, device, catalog == null, e?.error)
        }

        val dotnetEntry = entry(ComponentId.DOTNET_RUNTIME)
        val dotnetInstalled = installed.filter { it.component == ComponentId.DOTNET_RUNTIME }
        // Only the offered channel (8.0) gets a line by default. A runtime of another channel
        // installed by an earlier version (e.g. 10.0) still gets its own line, so it stays
        // visible and can be removed by the user; it is never deleted automatically.
        val channels = (DotnetSource.CHANNELS + dotnetInstalled.map { channelOf(it) }).distinct().sortedWith(VersionOrder)
        for (ch in channels) {
            val artifacts = dotnetEntry?.artifacts.orEmpty().filter { it.channel == ch }
            val inChannel = dotnetInstalled.filter { channelOf(it) == ch }
            val chJobs = jobs.filter { it.component == ComponentId.DOTNET_RUNTIME && (it.channel ?: channelOfVersion(it.version)) == ch }
            val notes = mutableListOf<String>()
            artifacts.firstOrNull()?.let { a ->
                if (a.isEndOfLife) notes += AppStrings.get(R.string.instov_net_reached_end_of_support, ch, a.eolDate?.let { " on ${it.take(10)}" } ?: "")
                else if (a.eolDate != null) notes += AppStrings.get(R.string.instov_supported_until, a.eolDate.take(10), a.supportPhase)
            }
            val tmlNeeds = installed.filter { it.component == ComponentId.TMODLOADER_SERVER }.mapNotNull { it.requiredDotnet }.distinct()
            tmlNeeds.filter { channelOfVersion(it) == ch }.forEach { notes += AppStrings.get(R.string.instov_required_by_an_installed_tmodloader, it) }
            lines += line(
                "dotnet-$ch", ComponentId.DOTNET_RUNTIME, AppStrings.get(R.string.instov_net_runtime, ch), artifacts, inChannel, chJobs, device,
                catalog == null, dotnetEntry?.error, notes,
            )
        }

        val terraria = entry(ComponentId.TERRARIA_SERVER)
        lines += line(
            "terraria", ComponentId.TERRARIA_SERVER, ComponentId.TERRARIA_SERVER.displayName, terraria?.artifacts.orEmpty(),
            installed.filter { it.component == ComponentId.TERRARIA_SERVER }, jobs.filter { it.component == ComponentId.TERRARIA_SERVER },
            device, catalog == null, terraria?.error, executions = executions,
        )

        val tml = entry(ComponentId.TMODLOADER_SERVER)
        val tmlInstalled = installed.filter { it.component == ComponentId.TMODLOADER_SERVER }
        val tmlNotes = mutableListOf<String>()
        val dotnetVersions = dotnetInstalled.map { it.version }
        tmlInstalled.forEach { inst ->
            val need = inst.requiredDotnet
            tmlNotes += if (need == null) {
                AppStrings.get(R.string.instov_required_net_version_not_found, inst.version)
            } else {
                val ch = channelOfVersion(need)
                val match = dotnetVersions.filter { channelOfVersion(it) == ch && VersionOrder.compare(it, need) >= 0 }.maxWithOrNull(VersionOrder)
                AppStrings.get(R.string.instov_requires_net_from_tmodloader_runtimeconfig, inst.version, need) +
                    (match?.let { AppStrings.get(R.string.instov_net_is_installed, it) } ?: AppStrings.get(R.string.instov_no_matching_net_runtime_is, ch))
            }
        }
        if (tmlInstalled.isEmpty()) tmlNotes += AppStrings.get(R.string.instov_the_required_net_version_is)
        lines += line(
            "tmodloader", ComponentId.TMODLOADER_SERVER, ComponentId.TMODLOADER_SERVER.displayName,
            tml?.artifacts.orEmpty(), tmlInstalled, jobs.filter { it.component == ComponentId.TMODLOADER_SERVER },
            device, catalog == null, tml?.error, tmlNotes,
            preferStable = true,
            executions = executions,
        )

        val frp = entry(ComponentId.FRP_CLIENT)
        val frpNotes = listOf(
            AppStrings.get(R.string.instov_reverse_tunnels_tcp_connections_from),
        )
        lines += line(
            ComponentId.FRP_CLIENT.id, ComponentId.FRP_CLIENT, ComponentId.FRP_CLIENT.displayName,
            frp?.artifacts.orEmpty(), installed.filter { it.component == ComponentId.FRP_CLIENT },
            jobs.filter { it.component == ComponentId.FRP_CLIENT },
            device, catalog == null, frp?.error, frpNotes,
            preferStable = true,
        )

        return ComponentCategory.entries.map { cat -> InstallationSection(cat, lines.filter { it.component.category == cat }) }
    }

    private fun line(
        key: String,
        component: ComponentId,
        title: String,
        artifacts: List<RemoteArtifact>,
        installedHere: List<InstalledComponent>,
        jobsHere: List<InstallJob>,
        device: DeviceInfo,
        loading: Boolean,
        catalogError: String?,
        notes: List<String> = emptyList(),
        preferStable: Boolean = false,
        executions: List<ServerExecutionRecord> = emptyList(),
    ): InstallationLine {
        val versions = artifacts.sortedWith { a, b -> VersionOrder.compare(b.version, a.version) }
        val installable = versions.filter { it.notInstallableReason == null }
        val latest = (if (preferStable) installable.firstOrNull { !it.prerelease } else null) ?: installable.firstOrNull()
        val reference = latest ?: versions.firstOrNull()
        val installedSorted = installedHere.sortedWith { a, b -> VersionOrder.compare(b.version, a.version) }
        // The newest upstream version decides; a start of an installed version also counts as
        // proof for the line (the detail names which version it was).
        val compatibility = reference?.let { CompatibilityChecker.evaluate(it, device, executions) }?.let { c ->
            if (c !is Compatibility.Unverified) c
            else installedSorted.firstNotNullOfOrNull { CompatibilityChecker.verifiedOnDevice(component, it.version, executions) } ?: c
        }
        val newestInstalled = installedSorted.firstOrNull()
        val job = jobsHere.filter { !it.phase.finished }.maxByOrNull { it.createdAtMillis }
            ?: jobsHere.filter { it.phase == JobPhase.FAILED }.maxByOrNull { it.updatedAtMillis }
        val updateAvailable = newestInstalled != null && latest != null && VersionOrder.compare(latest.version, newestInstalled.version) > 0
        val canInstall = compatibility?.installable == true && latest != null

        val status = when {
            job != null && job.phase.active -> LineStatus.IN_PROGRESS
            job?.phase == JobPhase.PAUSED -> LineStatus.PAUSED
            newestInstalled != null && updateAvailable && compatibility?.installable == true -> LineStatus.UPDATE_AVAILABLE
            newestInstalled != null -> LineStatus.INSTALLED
            job?.phase == JobPhase.FAILED -> LineStatus.FAILED
            compatibility is Compatibility.Incompatible -> LineStatus.NOT_COMPATIBLE
            loading -> LineStatus.UNKNOWN
            else -> LineStatus.NOT_INSTALLED
        }
        val statusText = when (status) {
            LineStatus.IN_PROGRESS -> job!!.phase.label + (job.downloadFraction?.takeIf { job.phase == JobPhase.DOWNLOADING }?.let { " · ${(it * 100).toInt()}%" } ?: "")
            LineStatus.NOT_COMPATIBLE -> when {
                !device.isSupportedArm -> AppStrings.get(R.string.line_status_not_compatible)
                reference?.notInstallableReason != null -> status.label
                else -> AppStrings.get(R.string.instov_cannot_install)
            }
            LineStatus.UPDATE_AVAILABLE -> AppStrings.get(R.string.instov_update_available, latest!!.version)
            else -> status.label
        }
        val actions = mutableSetOf<LineAction>()
        when {
            job != null && job.phase.active -> {
                actions += LineAction.CANCEL
                if (job.phase == JobPhase.DOWNLOADING && job.rangeSupported == true) actions += LineAction.PAUSE
            }
            job?.phase == JobPhase.PAUSED -> actions += setOf(LineAction.RESUME, LineAction.CANCEL)
            else -> {
                if (job?.phase == JobPhase.FAILED && compatibility?.installable == true && newestInstalled == null) actions += LineAction.RETRY
                else if (canInstall && newestInstalled == null) actions += LineAction.INSTALL
                if (canInstall && updateAvailable) actions += LineAction.UPDATE
            }
        }
        val allNotes = notes.toMutableList()
        if (catalogError != null) allNotes += AppStrings.get(R.string.installations_versions_failed, catalogError)
        if (job?.phase == JobPhase.FAILED) job.error?.let { allNotes += it }
        if (job?.phase == JobPhase.PAUSED) job.pauseReason?.let { allNotes += it }
        return InstallationLine(
            key = key,
            component = component,
            title = title,
            installed = installedSorted,
            latest = latest,
            versions = versions,
            compatibility = compatibility,
            job = job,
            status = status,
            statusText = statusText,
            actions = actions,
            canRemove = job == null || !job.phase.active,
            notes = allNotes,
            catalogError = catalogError,
        )
    }

    fun channelOf(installed: InstalledComponent): String = installed.channel ?: channelOfVersion(installed.version)

    fun channelOfVersion(version: String): String = version.split('.').take(2).joinToString(".")
}
