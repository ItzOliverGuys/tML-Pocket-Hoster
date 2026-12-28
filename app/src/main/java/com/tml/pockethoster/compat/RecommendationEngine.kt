package com.tml.pockethoster.compat

import androidx.annotation.StringRes
import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R

import com.tml.pockethoster.domain.LinuxEnvironment
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.install.CatalogEntry
import com.tml.pockethoster.install.ComponentId
import com.tml.pockethoster.install.DotnetSource
import com.tml.pockethoster.install.InstallJob
import com.tml.pockethoster.install.InstallationsOverview
import com.tml.pockethoster.install.InstalledComponent
import com.tml.pockethoster.install.RemoteArtifact
import com.tml.pockethoster.install.VersionOrder
import com.tml.pockethoster.install.component
import com.tml.pockethoster.linux.DependencySetId
import com.tml.pockethoster.linux.DependencySets
import com.tml.pockethoster.linux.DpkgDatabase
import com.tml.pockethoster.linux.GuestArch
import com.tml.pockethoster.readiness.ServerExecutionRecord
import com.tml.pockethoster.readiness.ServerExecutions

/** The CPU facts the engine needs, from Build.SUPPORTED_ABIS and ActivityManager.MemoryInfo. */
data class DeviceProfile(
    val supportedAbis: List<String>,
    /** ActivityManager.MemoryInfo.totalMem, or null when it could not be read. */
    val totalRamBytes: Long?,
    val appAbi: String? = null,
) {
    /** Architecture names as used in the data ("arm64", "x86_64", ...), in ABI order. */
    val archs: List<String> get() = supportedAbis.map(::archOfAbi).distinct()
    val targetArch: GuestArch? get() = GuestArch.forAndroid(supportedAbis, appAbi)
    val isSupportedArm: Boolean get() = targetArch != null
    val isArm64: Boolean get() = targetArch == GuestArch.ARM64
    val primaryArch: String? get() = appAbi?.let(::archOfAbi) ?: archs.firstOrNull()

    companion object {
        fun archOfAbi(abi: String): String = when (abi) {
            "arm64-v8a" -> "arm64"
            "armeabi-v7a", "armeabi" -> "arm32"
            "x86_64" -> "x86_64"
            "x86" -> "x86"
            else -> abi
        }
    }
}

data class RecommendationInput(
    val software: ServerSoftware,
    /** The version the user picked by hand, or null. Manual choice always wins in the wizard. */
    val selectedVersion: String?,
    val selectedLinux: LinuxEnvironment?,
    val device: DeviceProfile,
    /** Install records (manifests); the only source of "installed". */
    val installed: List<InstalledComponent>,
    val jobs: List<InstallJob> = emptyList(),
    /** Upstream versions, or null while they have not been loaded. */
    val catalog: List<CatalogEntry>?,
    /** Today as yyyy-MM-dd, for end-of-support checks. */
    val today: String,
    /** The dpkg database of each installed distribution; decides "installed" for packages. */
    val distroPackages: Map<ComponentId, DpkgDatabase> = emptyMap(),
    /** False when this build or device cannot run apt in a distribution (no PRoot, not arm64). */
    val packageInstallAvailable: Boolean = true,
    /** Why [packageInstallAvailable] is false. */
    val packageInstallUnavailableReason: String? = null,
    /** Servers that reached the started state on this device; a match turns the status Verified. */
    val serverExecutions: List<ServerExecutionRecord> = emptyList(),
)

enum class ComponentState(@StringRes private val labelRes: Int) {
    INSTALLED(R.string.installations_detail_installed_at),
    INSTALLING(R.string.create_installing),
    MISSING(R.string.deps_not_installed),
    /** Needed, but the app has no way to install it yet. */
    CANNOT_INSTALL(R.string.rec_state_cannot_install),
    /** Upstream publishes nothing this app may install on this device. */
    NOT_AVAILABLE(R.string.rec_state_not_available);

    val label: String get() = AppStrings.get(labelRes)
}

enum class RequiredKind { SERVER_SOFTWARE, LINUX_ENVIRONMENT, RUNTIME, SYSTEM_PACKAGE }

/** One thing the recommended configuration needs, with its real install state. */
data class RequiredComponent(
    val kind: RequiredKind,
    val name: String,
    val component: ComponentId?,
    val state: ComponentState,
    /** The installed version that satisfies the need (reused, never downloaded again). */
    val installedVersion: String?,
    /** The version to install when missing. */
    val recommendedVersion: String?,
    /** What the Install button hands to InstallationManager; null when nothing can be installed. */
    val artifact: RemoteArtifact?,
    val note: String?,
    /** For distribution packages: the set apt installs inside [component] (the distribution). */
    val dependencySet: DependencySetId? = null,
    /** For distribution packages: the packages the dpkg database does not list as installed. */
    val missingPackages: List<String> = emptyList(),
    /** For distribution packages: the distribution is installed and apt can run in it now. */
    val packagesInstallableNow: Boolean = false,
) {
    val canInstall: Boolean
        get() = state == ComponentState.MISSING && (
            (artifact != null && artifact.notInstallableReason == null) || (dependencySet != null && packagesInstallableNow)
            )
}

/** One way to run the chosen version (e.g. bundled x86-64 Mono vs. a distribution Mono). */
data class RuntimeOption(
    val entry: CompatEntry,
    val status: CompatStatus,
    val installableInApp: Boolean,
)

data class ArchitectureCheck(
    val deviceArch: String?,
    val supportedArchs: List<String>,
    val status: CompatStatus,
    val text: String,
)

data class Recommendation(
    val software: ServerSoftware,
    val selectedVersion: String?,
    val recommendedVersion: String?,
    val recommendedVersionInstalled: Boolean,
    /** Status of the version the components are listed for (the selected one, else the recommended one). */
    val effectiveVersion: String?,
    val selectedStatus: CompatStatus?,
    val runtimeType: RuntimeType?,
    /** e.g. "8.0" (the latest 8.0.x is installed when missing) or the Mono package line. */
    val runtimeVersion: String?,
    val runtimeDetail: String?,
    val runtimeOptions: List<RuntimeOption>,
    val distro: LinuxEnvironment,
    val distroStatus: CompatStatus,
    val architecture: ArchitectureCheck,
    val components: List<RequiredComponent>,
    val dependencies: List<String>,
    /** Status of the recommended configuration as a whole. */
    val status: CompatStatus,
    /** False when a required component can't be installed by the app. */
    val canSetUpInApp: Boolean,
    val warnings: List<String>,
    val why: List<String>,
    val sources: List<String>,
    val researchedOn: String,
    val minMemoryMb: Int?,
    val memoryNote: String?,
    /**
     * The server start on this device that proves the effective version with this runtime and
     * Linux environment. When set, [status] and [selectedStatus] are VERIFIED regardless of the
     * researched data, and architecture-only native library warnings are left out.
     */
    val verifiedOnDevice: ServerExecutionRecord? = null,
)

/**
 * Pure recommendation logic: takes the wizard selection, the device, install records and the
 * upstream catalog, and says which version, runtime and Linux environment to use and why. It
 * never claims more than [CompatibilityData] holds, and never installs anything.
 */
class RecommendationEngine(private val data: CompatibilityData) {

    private data class Candidate(val version: String, val artifact: RemoteArtifact?, val installed: Boolean) {
        val prerelease: Boolean get() = artifact?.prerelease == true
    }

    private data class Assessment(
        val version: String,
        val options: List<RuntimeOption>,
        val best: RuntimeOption?,
        val status: CompatStatus,
        val runtimeChannel: String?,
        val reason: String,
    )

    fun recommend(input: RecommendationInput): Recommendation {
        val componentId = input.software.component
        val softwareId = componentId.id
        val catalogEntry = input.catalog?.firstOrNull { it.component == componentId }
        val candidates = candidates(componentId, catalogEntry, input.installed)
        val assessments = candidates.associate { it.version to assess(softwareId, it.version, input) }

        val (recommended, versionWhy) = pickVersion(input.software, candidates, assessments)
        val effectiveVersion = input.selectedVersion ?: recommended?.version
        val effective = effectiveVersion?.let { assessments[it] ?: assess(softwareId, it, input) }
        val recommendedAssessment = recommended?.let { assessments[it.version] }

        val distro = recommendDistro()
        val best = effective?.best
        val distroStatus = best?.entry?.distros?.get(distro.storageKey) ?: CompatStatus.UNKNOWN
        val arch = architecture(input.device, best)

        val warnings = mutableListOf<String>()
        val why = mutableListOf<String>()
        val sources = linkedSetOf<String>()

        // --- Proof from this device: a server of this version, runtime and Linux started here.
        val verifiedOnDevice = if (effective == null) null else verifiedOnDevice(input, effective, distro)

        // --- Versions
        why += versionWhy
        data.versionMatching[softwareId]?.let { sources += it.sources }
        if (input.catalog == null) {
            warnings += AppStrings.get(R.string.rec_upstream_not_loaded_installed_only)
        } else if (catalogEntry?.error != null) {
            warnings += AppStrings.get(R.string.rec_upstream_failed, catalogEntry.error)
        }
        if (input.selectedVersion != null && recommended != null && input.selectedVersion != recommended.version) {
            val selectedStatus = effective?.status ?: CompatStatus.UNKNOWN
            warnings += AppStrings.get(R.string.rec_selected_vs_recommended, input.selectedVersion, selectedStatus.displayName, recommended.version,
                recommendedAssessment?.status?.displayName ?: CompatStatus.UNKNOWN.displayName)
        }
        if (effective != null) {
            if (effective.best == null) {
                warnings += AppStrings.get(R.string.rec_no_data_covers, input.software.displayName, effective.version)
            } else if (effective.status == CompatStatus.UNSUPPORTED) {
                warnings += "${input.software.displayName} ${effective.version}: ${effective.reason}"
            }
            if (candidates.firstOrNull { it.version == effective.version }?.prerelease == true) {
                warnings += AppStrings.get(R.string.rec_preview_build, effective.version)
            }
        }

        // --- Runtime
        val runtimeType = best?.entry?.runtimeType
        val runtimeChannel = effective?.runtimeChannel
        best?.let { option ->
            why += AppStrings.get(R.string.rec_why_runtime, option.entry.runtimeType.label, runtimeChannel ?: option.entry.runtimeVersion, option.entry.runtimeDetail.removeSuffix("."))
            why += option.entry.reason
            sources += option.entry.sources
            effective?.options.orEmpty().filter { it !== option }.forEach { other ->
                why += AppStrings.get(R.string.rec_why_not_recommended, other.entry.runtimeType.label, other.entry.runtimeVersion, other.status.displayName, other.entry.reason)
                sources += other.entry.sources
            }
            // A server that started here proves those libraries are not needed by it on this device.
            if (verifiedOnDevice == null) option.entry.nativeDependencies
                .filter { dep -> input.device.primaryArch != null && input.device.primaryArch !in dep.archs }
                .forEach { dep -> warnings += AppStrings.get(R.string.rec_dep_arch_only, dep.name, dep.archs.joinToString(), dep.note) }
        }
        if (runtimeType == RuntimeType.DOTNET && runtimeChannel != null) {
            data.runtime(RuntimeType.DOTNET, runtimeChannel)?.let { info ->
                sources += info.sources
                if (info.eolDate != null && info.eolDate <= input.today) {
                    warnings += AppStrings.get(R.string.rec_dotnet_eol, runtimeChannel, info.eolDate)
                }
            }
        }

        // --- Distro
        val distroProfile = data.distro(distro.storageKey)
        why += distroReason(distro, input.installed, distroProfile, runtimeType)
        distroProfile?.let { sources += it.sources }

        // --- Architecture
        why += arch.text

        // --- Components (install records only decide installed / missing)
        val components = components(input, effectiveVersion, best, runtimeChannel, distro, distroProfile, catalogEntry)
        components.filter { it.state == ComponentState.CANNOT_INSTALL || it.state == ComponentState.NOT_AVAILABLE }.forEach {
            warnings += AppStrings.get(R.string.rec_component_state, it.name, it.state.label) + (it.note?.let { n -> " $n" } ?: "")
        }

        val dependencies = buildList {
            best?.entry?.nativeDependencies?.forEach { add("${it.name} — ${it.archs.joinToString()}") }
            if (runtimeType == RuntimeType.DOTNET && distroProfile != null) {
                add(AppStrings.get(R.string.rec_base_system_has, distroProfile.displayName, distroProfile.presentPackages.joinToString()))
            }
        }

        val minMemory = best?.entry?.minMemoryMb
        val memoryNote = if (minMemory == null) {
            input.device.totalRamBytes?.let { AppStrings.get(R.string.rec_no_min_memory_ram, formatGb(it)) } ?: AppStrings.get(R.string.rec_no_min_memory)
        } else {
            null
        }

        val status = when {
            verifiedOnDevice != null -> CompatStatus.VERIFIED
            best == null || effective == null -> CompatStatus.UNKNOWN
            else -> CompatStatus.worst(listOf(effective.status, arch.status))
        }
        why += if (verifiedOnDevice != null) {
            AppStrings.get(
                R.string.rec_why_verified_on_device,
                input.software.displayName,
                verifiedOnDevice.softwareVersion,
                if (verifiedOnDevice.runtimeType == ServerExecutionRecord.RuntimeKind.MONO) "Mono" else ".NET",
                verifiedOnDevice.runtimeVersion,
                distro.component.displayName,
            )
        } else {
            AppStrings.get(R.string.rec_why_untested, data.researchedOn)
        }

        return Recommendation(
            software = input.software,
            selectedVersion = input.selectedVersion,
            recommendedVersion = recommended?.version,
            recommendedVersionInstalled = recommended?.installed == true,
            effectiveVersion = effectiveVersion,
            selectedStatus = if (verifiedOnDevice != null) CompatStatus.VERIFIED else effective?.status,
            runtimeType = runtimeType,
            runtimeVersion = when (runtimeType) {
                RuntimeType.DOTNET -> runtimeChannel
                RuntimeType.MONO -> distroProfile?.monoPackage ?: best?.entry?.runtimeVersion
                else -> best?.entry?.runtimeVersion
            },
            runtimeDetail = best?.entry?.runtimeDetail,
            runtimeOptions = effective?.options.orEmpty(),
            distro = distro,
            distroStatus = distroStatus,
            architecture = arch,
            components = components,
            dependencies = dependencies,
            status = status,
            canSetUpInApp = components.none { it.state == ComponentState.CANNOT_INSTALL || it.state == ComponentState.NOT_AVAILABLE },
            warnings = warnings.distinct(),
            why = why.distinct(),
            sources = sources.toList(),
            researchedOn = data.researchedOn,
            minMemoryMb = minMemory,
            memoryNote = memoryNote,
            verifiedOnDevice = verifiedOnDevice,
        )
    }

    /**
     * The newest server start on this device for [effective]'s version on [distro] (or the
     * selected Linux environment) with its runtime: the same .NET channel for tModLoader, Mono
     * for Terraria. When that runtime is installed right now, the start must have used the
     * installed version, so a start with a runtime that has since been replaced does not count.
     */
    private fun verifiedOnDevice(input: RecommendationInput, effective: Assessment, distro: LinuxEnvironment): ServerExecutionRecord? {
        if (input.serverExecutions.isEmpty()) return null
        val linux = (input.selectedLinux ?: distro).component
        val dotnet = effective.best?.entry?.runtimeType == RuntimeType.DOTNET
        val channel = if (dotnet) effective.runtimeChannel else null
        val exact = when (input.software) {
            ServerSoftware.TMODLOADER -> input.installed
                .filter { it.component == ComponentId.DOTNET_RUNTIME && (channel == null || InstallationsOverview.channelOf(it) == channel) }
                .map { it.version }
            ServerSoftware.TERRARIA -> listOfNotNull(input.distroPackages[linux]?.get("mono-runtime")?.takeIf { it.installed }?.version)
        }
        return ServerExecutions.findForChannel(input.serverExecutions, input.software, effective.version, linux.id, channel, exact)
    }

    private fun candidates(component: ComponentId, catalog: CatalogEntry?, installed: List<InstalledComponent>): List<Candidate> {
        val installedVersions = installed.filter { it.component == component }.map { it.version }.toSet()
        val fromCatalog = catalog?.artifacts.orEmpty().map { Candidate(it.version, it, it.version in installedVersions) }
        val onlyInstalled = installedVersions.filter { v -> fromCatalog.none { it.version == v } }.map { Candidate(it, null, true) }
        return (fromCatalog + onlyInstalled).sortedWith { a, b -> VersionOrder.compare(b.version, a.version) }
    }

    private fun assess(softwareId: String, version: String, input: RecommendationInput): Assessment {
        val entries = data.entriesFor(softwareId, version)
        // The installed tModLoader's own runtimeconfig beats the researched value.
        val installedNeed = input.installed.firstOrNull {
            it.component.id == softwareId && it.version == version
        }?.requiredDotnet
        val options = entries.map { entry ->
            var status = entry.status
            if (entry.runtimeType == RuntimeType.DOTNET) {
                val channel = installedNeed?.let(InstallationsOverview::channelOfVersion) ?: entry.runtimeVersion
                if (channel != DotnetSource.CHANNEL) status = CompatStatus.UNSUPPORTED
            }
            if (!input.device.archs.any { it in entry.supportedArchs }) status = CompatStatus.UNSUPPORTED
            RuntimeOption(entry, status, runtimeInstallable(entry))
        }
        val best = options.sortedWith(
            compareByDescending<RuntimeOption> { it.status.rank }.thenByDescending { it.installableInApp },
        ).firstOrNull()
        val channel = when {
            best?.entry?.runtimeType != RuntimeType.DOTNET -> null
            installedNeed != null -> InstallationsOverview.channelOfVersion(installedNeed)
            else -> best.entry.runtimeVersion
        }
        val reason = when {
            best == null -> AppStrings.get(R.string.rec_no_data_version)
            best.entry.runtimeType == RuntimeType.DOTNET && channel != DotnetSource.CHANNEL ->
                AppStrings.get(R.string.rec_needs_other_dotnet, channel, DotnetSource.CHANNEL, best.entry.reason)
            else -> best.entry.reason
        }
        return Assessment(version, options, best, best?.status ?: CompatStatus.UNKNOWN, channel, reason)
    }

    private fun runtimeInstallable(entry: CompatEntry): Boolean = when (entry.runtimeType) {
        RuntimeType.DOTNET -> entry.runtimeVersion == DotnetSource.CHANNEL
        RuntimeType.MONO -> data.runtimes.firstOrNull { it.runtimeType == RuntimeType.MONO }?.installableInApp == true
        RuntimeType.MONO_BUNDLED -> false
    }

    /**
     * Terraria: the newest official server, because players must run the same version.
     * tModLoader: the newest stable release whose runtime this app offers and whose status is not
     * Unsupported or Unknown; previews are skipped.
     */
    private fun pickVersion(
        software: ServerSoftware,
        candidates: List<Candidate>,
        assessments: Map<String, Assessment>,
    ): Pair<Candidate?, List<String>> {
        if (candidates.isEmpty()) {
            return null to listOf(AppStrings.get(R.string.rec_no_versions_known, software.displayName))
        }
        return when (software) {
            ServerSoftware.TERRARIA -> {
                val pick = candidates.first()
                pick to listOf(
                    AppStrings.get(R.string.rec_terraria_pick, pick.version, data.versionMatching[software.component.id]?.note ?: "").trimEnd(),
                )
            }
            ServerSoftware.TMODLOADER -> {
                val usable = candidates.filter {
                    val a = assessments[it.version]
                    a != null && a.status.rank >= CompatStatus.UNVERIFIED.rank && a.runtimeChannel == DotnetSource.CHANNEL
                }
                val pick = usable.firstOrNull { !it.prerelease } ?: usable.firstOrNull()
                if (pick == null) {
                    return null to listOf(
                        AppStrings.get(R.string.rec_no_tml_for_arm64, DotnetSource.CHANNEL),
                    )
                }
                val reasons = mutableListOf<String>()
                val skippedNewer = candidates.filter { VersionOrder.compare(it.version, pick.version) > 0 }
                val skippedPreviews = skippedNewer.filter { it.prerelease }.map { it.version }
                val skippedOther = skippedNewer.filter { !it.prerelease }.map { it.version }
                reasons += if (pick.prerelease) {
                    AppStrings.get(R.string.rec_tml_pick_release, pick.version, DotnetSource.CHANNEL)
                } else {
                    AppStrings.get(R.string.rec_tml_pick_stable, pick.version, DotnetSource.CHANNEL)
                }
                if (skippedPreviews.isNotEmpty()) reasons += AppStrings.get(R.string.rec_skipped_previews, skippedPreviews.joinToString())
                if (skippedOther.isNotEmpty()) {
                    reasons += AppStrings.get(R.string.rec_skipped_other, skippedOther.joinToString())
                }
                data.versionMatching[software.component.id]?.note?.let { reasons += it }
                pick to reasons
            }
        }
    }

    /** Debian 13, the only Linux environment the app offers. */
    private fun recommendDistro(): LinuxEnvironment = LinuxEnvironment.DEFAULT

    private fun distroReason(
        distro: LinuxEnvironment,
        installed: List<InstalledComponent>,
        profile: DistroProfile?,
        runtimeType: RuntimeType?,
    ): String {
        val name = profile?.displayName ?: distro.component.displayName
        val base = AppStrings.get(R.string.rec_linux_default, name)
        val detail = when (runtimeType) {
            RuntimeType.DOTNET -> profile?.dotnet8Note
            RuntimeType.MONO -> profile?.monoPackage?.let { AppStrings.get(R.string.rec_linux_packages, it) }
            else -> null
        }
        return base + (detail?.let { " $it" } ?: "")
    }

    private fun architecture(device: DeviceProfile, best: RuntimeOption?): ArchitectureCheck {
        val deviceArch = device.primaryArch
        val abis = device.supportedAbis.joinToString().ifEmpty { AppStrings.get(R.string.rec_no_abis) }
        if (best == null) {
            return ArchitectureCheck(deviceArch, emptyList(), CompatStatus.UNKNOWN, AppStrings.get(R.string.rec_arch_no_data, abis))
        }
        val supported = best.entry.supportedArchs
        val target = device.targetArch
        return when {
            target == null -> ArchitectureCheck(
                deviceArch, supported, CompatStatus.UNSUPPORTED,
                AppStrings.get(R.string.rec_arch_not_arm, device.appAbi ?: abis),
            )
            target.compatArch in supported -> ArchitectureCheck(
                deviceArch, supported, best.status,
                AppStrings.get(R.string.rec_arch_supported, abis, supported.joinToString()),
            )
            else -> ArchitectureCheck(
                deviceArch, supported, CompatStatus.UNSUPPORTED,
                AppStrings.get(R.string.rec_arch_unsupported, abis, supported.joinToString()),
            )
        }
    }

    private fun components(
        input: RecommendationInput,
        version: String?,
        best: RuntimeOption?,
        runtimeChannel: String?,
        distro: LinuxEnvironment,
        distroProfile: DistroProfile?,
        catalogEntry: CatalogEntry?,
    ): List<RequiredComponent> {
        val list = mutableListOf<RequiredComponent>()
        val softwareComponent = input.software.component
        val activeJobs = input.jobs.filter { it.phase.active && it.isArchive }

        // Server software
        if (version != null) {
            val installed = input.installed.firstOrNull { it.component == softwareComponent && it.version == version }
            val artifact = catalogEntry?.artifacts?.firstOrNull { it.version == version }
            val installing = activeJobs.any { it.component == softwareComponent && it.version == version }
            val state = when {
                installed != null -> ComponentState.INSTALLED
                installing -> ComponentState.INSTALLING
                artifact?.notInstallableReason != null -> ComponentState.NOT_AVAILABLE
                else -> ComponentState.MISSING
            }
            val note = when {
                state == ComponentState.NOT_AVAILABLE && best?.entry?.runtimeType == RuntimeType.MONO ->
                    AppStrings.get(R.string.rec_terraria_mono_note, artifact?.notInstallableReason)
                state == ComponentState.NOT_AVAILABLE -> artifact?.notInstallableReason
                state == ComponentState.MISSING && artifact == null -> AppStrings.get(R.string.rec_not_in_upstream)
                else -> null
            }
            list += RequiredComponent(
                RequiredKind.SERVER_SOFTWARE, "${softwareComponent.displayName} $version", softwareComponent, state,
                installed?.version, version, artifact?.takeIf { state == ComponentState.MISSING }, note,
            )
        }

        // Linux environment (the one the wizard has selected, else the recommended one)
        val linux = input.selectedLinux ?: distro
        val linuxComponent = linux.component
        val linuxInstalled = input.installed.firstOrNull { it.component == linuxComponent }
        val linuxArtifact = catalogEntry(input, linuxComponent)?.artifacts
            ?.filter { it.notInstallableReason == null }
            ?.maxWithOrNull { a, b -> VersionOrder.compare(a.version, b.version) }
        list += RequiredComponent(
            RequiredKind.LINUX_ENVIRONMENT, linuxComponent.displayName, linuxComponent,
            when {
                linuxInstalled != null -> ComponentState.INSTALLED
                activeJobs.any { it.component == linuxComponent } -> ComponentState.INSTALLING
                else -> ComponentState.MISSING
            },
            linuxInstalled?.version, linuxArtifact?.version, linuxArtifact?.takeIf { linuxInstalled == null },
            if (linuxInstalled == null && linuxArtifact == null) AppStrings.get(R.string.rec_upstream_not_loaded) else null,
        )

        // Runtime
        val entry = best?.entry
        when (entry?.runtimeType) {
            RuntimeType.DOTNET -> {
                val channel = runtimeChannel ?: entry?.runtimeVersion ?: DotnetSource.CHANNEL
                val minimum = input.installed.firstOrNull { it.component == softwareComponent && it.version == version }
                    ?.requiredDotnet ?: "$channel.0"
                val targetDpkgArch = input.device.targetArch?.dpkgArch
                // Any installed runtime of the same channel and matching guest arch is reused.
                val satisfying = input.installed
                    .filter {
                        it.component == ComponentId.DOTNET_RUNTIME &&
                            InstallationsOverview.channelOf(it) == channel &&
                            (targetDpkgArch == null || it.architecture == targetDpkgArch)
                    }
                    .filter { VersionOrder.compare(it.version, minimum) >= 0 }
                    .maxWithOrNull { a, b -> VersionOrder.compare(a.version, b.version) }
                val offered = channel == DotnetSource.CHANNEL
                val artifact = if (offered) {
                    catalogEntry(input, ComponentId.DOTNET_RUNTIME)?.artifacts
                        ?.filter { it.channel == channel || InstallationsOverview.channelOfVersion(it.version) == channel }
                        ?.maxWithOrNull { a, b -> VersionOrder.compare(a.version, b.version) }
                } else {
                    null
                }
                val installing = activeJobs.any {
                    it.component == ComponentId.DOTNET_RUNTIME && (it.channel ?: InstallationsOverview.channelOfVersion(it.version)) == channel
                }
                val state = when {
                    satisfying != null -> ComponentState.INSTALLED
                    !offered -> ComponentState.CANNOT_INSTALL
                    installing -> ComponentState.INSTALLING
                    else -> ComponentState.MISSING
                }
                list += RequiredComponent(
                    RequiredKind.RUNTIME, AppStrings.get(R.string.instov_net_runtime, channel), ComponentId.DOTNET_RUNTIME, state,
                    satisfying?.version, artifact?.version ?: if (offered) AppStrings.get(R.string.rec_channel_latest, channel) else null,
                    artifact?.takeIf { state == ComponentState.MISSING },
                    when (state) {
                        ComponentState.INSTALLED -> AppStrings.get(R.string.rec_dotnet_reused, minimum, channel, satisfying!!.version)
                        ComponentState.CANNOT_INSTALL -> AppStrings.get(R.string.rec_dotnet_offered_only, DotnetSource.CHANNEL)
                        else -> if (artifact == null) AppStrings.get(R.string.rec_upstream_not_loaded) else null
                    },
                )
                list += packageComponent(input, linux, DependencySetId.DOTNET8, RequiredKind.SYSTEM_PACKAGE)
            }
            RuntimeType.MONO -> {
                list += packageComponent(input, linux, DependencySetId.MONO, RequiredKind.RUNTIME)
            }
            RuntimeType.MONO_BUNDLED, null -> Unit
        }
        return list
    }

    /**
     * Distribution packages installed with apt inside [linux]: installed when the distribution's
     * dpkg database lists every package of the set, installing while a dependency job runs, else
     * missing (installable once the distribution is installed and PRoot can run).
     */
    private fun packageComponent(input: RecommendationInput, linux: LinuxEnvironment, setId: DependencySetId, kind: RequiredKind): RequiredComponent {
        val distro = linux.component
        val set = DependencySets.get(distro, setId)!!
        val distroInstalled = input.installed.any { it.component == distro }
        val db = input.distroPackages[distro]
        val missing = if (distroInstalled && db != null) DependencySets.missing(set, db) else set.packageNames
        val installing = input.jobs.any { it.isDependency && it.component == distro && it.dependencySet == setId.id && it.phase.active }
        val state = when {
            distroInstalled && db != null && missing.isEmpty() -> ComponentState.INSTALLED
            installing -> ComponentState.INSTALLING
            else -> ComponentState.MISSING
        }
        val name = when (setId) {
            DependencySetId.DOTNET8 -> AppStrings.get(R.string.rec_dotnet8_deps_name, setId.title, DependencySets.icuMajor(distro))
            DependencySetId.MONO -> AppStrings.get(R.string.rec_mono_deps_name)
        }
        val note = when {
            state == ComponentState.INSTALLED -> AppStrings.get(R.string.rec_pkgs_all_installed, set.packageNames.size, distro.displayName, set.packageNames.joinToString())
            !distroInstalled -> AppStrings.get(R.string.rec_pkgs_after_distro, distro.displayName, set.packageNames.joinToString())
            !input.packageInstallAvailable -> AppStrings.get(R.string.rec_pkgs_missing_unavailable, missing.joinToString(), input.packageInstallUnavailableReason ?: AppStrings.get(R.string.rec_pkg_installs_unavailable))
            else -> AppStrings.get(R.string.rec_pkgs_missing_in, distro.displayName, missing.joinToString())
        }
        val installedVersion = if (state == ComponentState.INSTALLED) {
            set.packageNames.firstOrNull { it.startsWith("libicu") || it == "mono-runtime" }?.let { db?.get(it) }?.let { "${it.name} ${it.version}" } ?: AppStrings.get(R.string.recommendation_installed)
        } else {
            null
        }
        return RequiredComponent(
            kind = kind,
            name = name,
            component = distro,
            state = state,
            installedVersion = installedVersion,
            recommendedVersion = if (state == ComponentState.MISSING) AppStrings.plural(R.plurals.rec_package_count, missing.size, missing.size) else null,
            artifact = null,
            note = note,
            dependencySet = setId,
            missingPackages = if (state == ComponentState.INSTALLED) emptyList() else missing,
            packagesInstallableNow = distroInstalled && db != null && input.packageInstallAvailable && !installing,
        )
    }

    private fun catalogEntry(input: RecommendationInput, component: ComponentId): CatalogEntry? =
        input.catalog?.firstOrNull { it.component == component }

    private fun formatGb(bytes: Long): String =
        AppStrings.get(R.string.unit_gb, String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0 * 1024.0)))
}

val ServerSoftware.displayName: String
    get() = when (this) {
        ServerSoftware.TERRARIA -> "Terraria"
        ServerSoftware.TMODLOADER -> "tModLoader"
    }
