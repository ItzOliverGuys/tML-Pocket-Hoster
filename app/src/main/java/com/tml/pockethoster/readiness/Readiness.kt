package com.tml.pockethoster.readiness

import com.tml.pockethoster.compat.CompatStatus
import com.tml.pockethoster.domain.LinuxEnvironment
import com.tml.pockethoster.domain.ServerSoftware
import com.tml.pockethoster.install.ComponentId
import com.tml.pockethoster.install.DependencyRecord
import com.tml.pockethoster.install.InstallJob
import com.tml.pockethoster.install.InstallationsOverview
import com.tml.pockethoster.install.InstalledComponent
import com.tml.pockethoster.install.JobPhase
import com.tml.pockethoster.install.VersionOrder
import com.tml.pockethoster.install.component
import com.tml.pockethoster.linux.DependencySet
import com.tml.pockethoster.linux.DependencySetId
import com.tml.pockethoster.linux.DependencySets
import com.tml.pockethoster.linux.DpkgDatabase
import com.tml.pockethoster.linux.GuestArch
import com.tml.pockethoster.linux.NativeCheckReport
import com.tml.pockethoster.linux.NativeLibStatus
import com.tml.pockethoster.linux.ProotAvailability
import androidx.annotation.StringRes
import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R

/**
 * How ready a server profile is to run on this device, from checks done on this device. This is
 * separate from the researched compatibility status ([CompatStatus], compatibility.json), which
 * is shown alongside it and never changed by a check here.
 *
 *  - READY: every required check passed, and a server of this exact combination (software
 *    version, runtime version, distribution) has started on this device at least once: the host
 *    service saw it reach the started state and saved a [ServerExecutionRecord].
 *  - UNVERIFIED: every dependency check passed (installed, right architecture, runtime starts),
 *    but no server of this combination has started here yet. One successful start makes it READY.
 *  - NEEDS_INSTALLATION: something required is missing and the app can install it.
 *  - NEEDS_ATTENTION: a check failed (install or verification failure, wrong-architecture or
 *    missing native library, runtime that does not start, PRoot missing from this build).
 *  - UNSUPPORTED: cannot work on this device as configured (not ARM64, no ARM64 build, a runtime
 *    the app does not offer).
 */
enum class ReadinessState(@StringRes private val labelRes: Int, val rank: Int) {
    UNSUPPORTED(R.string.check_status_unsupported, 0),
    NEEDS_ATTENTION(R.string.dependency_status_verify_failed, 1),
    NEEDS_INSTALLATION(R.string.readiness_state_needs_installation, 2),
    UNVERIFIED(R.string.readiness_state_unverified, 3),
    READY(R.string.readiness_state_ready, 4);

    val label: String get() = AppStrings.get(labelRes)
}

enum class CheckStatus(@StringRes private val labelRes: Int) {
    PASSED(R.string.check_status_passed),
    MISSING(R.string.modlist_missing),
    FAILED(R.string.job_phase_failed),
    UNSUPPORTED(R.string.check_status_unsupported),
    NOT_CHECKED(R.string.check_status_not_checked),
    /** Passed, with an optional limitation (e.g. Steam unavailable). */
    LIMITED(R.string.check_status_limited);

    val label: String get() = AppStrings.get(labelRes)
}

data class ReadinessCheck(val id: String, val label: String, val status: CheckStatus, val detail: String)

/** The result of a .NET run inside a distribution, saved per distribution and runtime version. */
data class RuntimeCheckRecord(
    val distroId: String,
    val dotnetVersion: String,
    val ok: Boolean,
    /** "Microsoft.NETCore.App 8.0.34", … from dotnet --list-runtimes. */
    val runtimes: List<String>,
    val hostArchitecture: String?,
    /** True when the managed check program ran and reported ICU in use. */
    val icu: Boolean?,
    val processArchitecture: String?,
    val frameworkDescription: String?,
    val gcHeapHardLimit: String?,
    val detail: String,
    val checkedAtMillis: Long,
)

/** Everything one readiness evaluation looks at; gathered by the caller, so this stays pure. */
data class ReadinessInput(
    val profileId: String,
    val software: ServerSoftware,
    val softwareVersion: String?,
    val linux: LinuxEnvironment?,
    /** The .NET runtime version saved in the profile at creation. */
    val profileDotnet: String?,
    val deviceAbis: List<String>,
    val installed: List<InstalledComponent>,
    val jobs: List<InstallJob>,
    /** The profile's distribution dpkg database, or null when it is not installed. */
    val dpkg: DpkgDatabase?,
    val dependencyRecords: List<DependencyRecord>,
    val proot: ProotAvailability,
    val runtimeCheck: RuntimeCheckRecord?,
    /** Native libraries of the installed server software, null when not installed or not checked. */
    val softwareNatives: NativeCheckReport?,
    /** Native libraries of the .NET runtime, null when not installed or not checked. */
    val runtimeNatives: NativeCheckReport?,
    /** From the recommendation engine (compatibility.json), shown alongside, never changed. */
    val compatStatus: CompatStatus,
    val compatReason: String?,
    /** True when the profile enables Public IP hosting (`frpc`). */
    val publicIpEnabled: Boolean = false,
    /**
     * Forces READY's execution condition (tests). Normally false: the engine matches
     * [serverExecutions] against this profile's software, runtime and distribution instead.
     */
    val serverExecutionVerified: Boolean = false,
    /** Every server start saved on this device ([ReadinessStore.loadServerExecutions]). */
    val serverExecutions: List<ServerExecutionRecord> = emptyList(),
    val nowMillis: Long,
    val targetArch: GuestArch = GuestArch.ARM64,
)

data class ReadinessReport(
    val profileId: String,
    val state: ReadinessState,
    val checks: List<ReadinessCheck>,
    /** Short reasons for the state, most important first. */
    val blockers: List<String>,
    val explanation: String,
    val compatStatus: CompatStatus,
    val software: String,
    val distro: String?,
    val cpuArchitecture: String,
    val requiredRuntime: String?,
    val detectedRuntime: String?,
    val requiredPackages: List<String>,
    val missingPackages: List<String>,
    val nativeSummary: String?,
    /** When the newest device check (dependency verification, runtime run or server start) happened. */
    val lastVerifiedAtMillis: Long?,
    /** The server start on this device that proves this combination, when there is one. */
    val verifiedBy: ServerExecutionRecord? = null,
    val checkedAtMillis: Long,
)

object ReadinessEngine {
    val NO_EXECUTION_TEST: String
        get() = AppStrings.get(R.string.readiness_no_execution_test)

    fun evaluate(input: ReadinessInput): ReadinessReport {
        val checks = mutableListOf<ReadinessCheck>()
        val arm64 = "arm64-v8a" in input.deviceAbis
        val arm32 = "armeabi-v7a" in input.deviceAbis
        val supportedArm = arm64 || arm32
        val cpu = input.deviceAbis.firstOrNull() ?: "unknown"
        val linux = input.linux
        val distro = linux?.component
        val softwareComponent = input.software.component

        // Device
        checks += when {
            arm64 -> ReadinessCheck("device", AppStrings.get(R.string.readiness_cpu), CheckStatus.PASSED, AppStrings.get(R.string.readiness_this_device_runs_arm64_v8a, input.deviceAbis.joinToString()))
            arm32 -> ReadinessCheck("device", AppStrings.get(R.string.readiness_cpu), CheckStatus.PASSED, AppStrings.get(R.string.readiness_this_device_runs_armeabi_v7a, input.deviceAbis.joinToString()))
            else -> ReadinessCheck("device", AppStrings.get(R.string.readiness_cpu), CheckStatus.UNSUPPORTED, AppStrings.get(R.string.readiness_this_device_reports_only_arm64, input.deviceAbis.joinToString().ifEmpty { AppStrings.get(R.string.readiness_no_abis) }))
        }

        // Server software
        val software = input.installed.filter { it.component == softwareComponent }
            .let { list -> input.softwareVersion?.let { v -> list.firstOrNull { it.version == v } } ?: list.maxWithOrNull { a, b -> VersionOrder.compare(a.version, b.version) } }
        checks += when {
            input.software == ServerSoftware.TERRARIA && software != null -> ReadinessCheck(
                "software", "Terraria ${software.version}", CheckStatus.PASSED,
                AppStrings.get(R.string.readiness_server_files_installed_terrariaserver_exe),
            )
            input.software == ServerSoftware.TERRARIA -> ReadinessCheck(
                "software", "Terraria ${input.softwareVersion ?: ""}".trim(), CheckStatus.MISSING,
                AppStrings.get(R.string.readiness_server_files_not_installed_install),
            )
            software != null -> ReadinessCheck("software", "tModLoader ${software.version}", CheckStatus.PASSED, AppStrings.get(R.string.readiness_installed, software.architecture))
            else -> ReadinessCheck("software", "tModLoader ${input.softwareVersion ?: ""}".trim(), CheckStatus.MISSING, AppStrings.get(R.string.readiness_not_installed_install_it_in))
        }

        // Linux environment
        val distroInstalled = distro?.let { d -> input.installed.firstOrNull { it.component == d } }
        checks += when {
            linux == null -> ReadinessCheck("distro", AppStrings.get(R.string.recommendation_linux), CheckStatus.MISSING, AppStrings.get(R.string.readiness_this_profile_has_no_linux))
            distroInstalled == null -> ReadinessCheck("distro", distro!!.displayName, CheckStatus.MISSING, AppStrings.get(R.string.readiness_not_installed))
            else -> ReadinessCheck("distro", distro!!.displayName, CheckStatus.PASSED, AppStrings.get(R.string.readiness_installed_2, distroInstalled.version, distroInstalled.architecture))
        }

        // PRoot
        checks += when (val p = input.proot) {
            ProotAvailability.Available -> ReadinessCheck("proot", "PRoot", CheckStatus.PASSED, AppStrings.get(R.string.readiness_bundled_proot_is_present, input.targetArch.dpkgArch))
            is ProotAvailability.Unavailable -> ReadinessCheck("proot", "PRoot", if (supportedArm && !p.unsupportedAbi) CheckStatus.FAILED else CheckStatus.UNSUPPORTED, p.reason)
        }

        // Public IP tunnel client (only checked when Public IP hosting is enabled on the profile)
        if (input.publicIpEnabled) {
            val frpcInstalled = input.installed.firstOrNull { it.component == ComponentId.FRP_CLIENT }
            checks += if (frpcInstalled != null) {
                ReadinessCheck(
                    "frpc",
                    AppStrings.get(R.string.readiness_public_ip_tunnel_frpc),
                    CheckStatus.PASSED,
                    AppStrings.get(R.string.readiness_installed_2, frpcInstalled.version, frpcInstalled.architecture),
                )
            } else {
                ReadinessCheck(
                    "frpc",
                    AppStrings.get(R.string.readiness_public_ip_tunnel_frpc),
                    CheckStatus.MISSING,
                    AppStrings.get(R.string.readiness_public_ip_is_enabled_but),
                )
            }
        }

        // Runtime and its packages
        var requiredRuntime: String? = null
        var detectedRuntime: String? = null
        /** The exact runtime version a server start is matched on (.NET version or mono-runtime package version). */
        var exactRuntime: String? = null
        var requiredPackages = emptyList<String>()
        var missingPackages = emptyList<String>()
        val setId = if (input.software == ServerSoftware.TERRARIA) DependencySetId.MONO else DependencySetId.DOTNET8
        if (input.software == ServerSoftware.TMODLOADER) {
            val need = software?.requiredDotnet
            val channel = need?.let(InstallationsOverview::channelOfVersion) ?: "8.0"
            requiredRuntime = AppStrings.get(R.string.readiness_net_microsoft_netcore_app, need ?: "$channel.x")
            val dotnet = input.installed.filter {
                it.component == ComponentId.DOTNET_RUNTIME &&
                    InstallationsOverview.channelOf(it) == channel &&
                    it.architecture == input.targetArch.dpkgArch
            }
                .filter { need == null || VersionOrder.compare(it.version, need) >= 0 }
                .maxWithOrNull { a, b -> VersionOrder.compare(a.version, b.version) }
            detectedRuntime = dotnet?.let { ".NET ${it.version}" }
            exactRuntime = dotnet?.version
            checks += when {
                channel != "8.0" -> ReadinessCheck("runtime", ".NET $channel", CheckStatus.UNSUPPORTED, AppStrings.get(R.string.readiness_this_tmodloader_needs_net_the, channel))
                dotnet == null -> ReadinessCheck("runtime", AppStrings.get(R.string.readiness_net_8_runtime), CheckStatus.MISSING, AppStrings.get(R.string.readiness_no_net_8_runtime_is, need?.let { " ≥ $it" } ?: ""))
                else -> ReadinessCheck("runtime", ".NET ${dotnet.version}", CheckStatus.PASSED, AppStrings.get(R.string.readiness_installed_and_shared_by_all))
            }
        } else {
            requiredRuntime = AppStrings.get(R.string.readiness_mono_distribution_package)
        }
        val set: DependencySet? = distro?.let { DependencySets.get(it, setId) }
        if (set != null) {
            requiredPackages = set.packageNames
            val db = input.dpkg
            val record = input.dependencyRecords.firstOrNull { it.distro == distro && it.setId == setId.id }
            val job = input.jobs.filter { it.isDependency && it.component == distro && it.dependencySet == setId.id }.maxByOrNull { it.updatedAtMillis }
            missingPackages = if (db != null && distroInstalled != null) DependencySets.missing(set, db) else set.packageNames
            checks += when {
                distroInstalled == null || db == null -> ReadinessCheck("packages", set.id.title, CheckStatus.MISSING, AppStrings.get(R.string.readiness_installed_inside_after_it_is, distro.displayName, set.packageNames.joinToString()))
                job != null && job.phase.active -> ReadinessCheck("packages", set.id.title, CheckStatus.MISSING, AppStrings.get(R.string.readiness_installing, job.phaseLabel))
                missingPackages.isNotEmpty() && job?.phase == JobPhase.FAILED -> ReadinessCheck("packages", set.id.title, CheckStatus.FAILED, AppStrings.get(R.string.readiness_install_failed_missing, job.error ?: AppStrings.get(R.string.readiness_see_installations), missingPackages.joinToString()))
                missingPackages.isNotEmpty() -> ReadinessCheck("packages", set.id.title, CheckStatus.MISSING, AppStrings.get(R.string.readiness_missing_in, distro.displayName, missingPackages.joinToString()))
                record != null && !record.verified -> ReadinessCheck("packages", set.id.title, CheckStatus.FAILED, AppStrings.get(R.string.readiness_installed_but_verification_failed) + record.items.filter { !it.ok }.joinToString("; ") { "${it.name}: ${it.detail}" })
                else -> {
                    val expectedArch = distroInstalled?.architecture ?: input.targetArch.dpkgArch
                    val wrongArch = set.packageNames.mapNotNull { db.get(it) }.filter { it.architecture != expectedArch && it.architecture != "all" }
                    if (wrongArch.isNotEmpty()) {
                        ReadinessCheck("packages", set.id.title, CheckStatus.FAILED, AppStrings.get(R.string.depov_wrong_architecture) + wrongArch.joinToString { "${it.name} (${it.architecture})" })
                    } else {
                        ReadinessCheck(
                            "packages", set.id.title, CheckStatus.PASSED,
                            AppStrings.get(R.string.readiness_all_installed_all_per_dpkg, expectedArch) + (record?.let { AppStrings.get(R.string.readiness_verified, if (it.verified) "OK" else AppStrings.get(R.string.readiness_with_failures)) } ?: AppStrings.get(R.string.readiness_not_verified_by_the_app)),
                        )
                    }
                }
            }
            if (input.software == ServerSoftware.TERRARIA) {
                val mono = db?.get("mono-runtime")?.takeIf { it.installed }
                detectedRuntime = mono?.let { AppStrings.get(R.string.readiness_mono_runtime, it.version, it.architecture) }
                exactRuntime = mono?.version
            }
        }

        // A server of this exact combination started on this device.
        val verifiedBy = ServerExecutions.find(
            input.serverExecutions,
            input.software,
            software?.version ?: input.softwareVersion,
            exactRuntime,
            distro?.id,
        )

        // .NET actually starting inside the distribution
        if (input.software == ServerSoftware.TMODLOADER) {
            val rc = input.runtimeCheck
            checks += when {
                rc == null -> ReadinessCheck("runtime-run", AppStrings.get(R.string.readiness_net_runs_in, distro?.displayName ?: AppStrings.get(R.string.readiness_linux)), CheckStatus.NOT_CHECKED, AppStrings.get(R.string.readiness_not_checked_yet_use_check))
                !rc.ok -> ReadinessCheck("runtime-run", AppStrings.get(R.string.readiness_net_runs_in, distro?.displayName ?: AppStrings.get(R.string.readiness_linux)), CheckStatus.FAILED, rc.detail)
                rc.icu == false -> ReadinessCheck("runtime-run", AppStrings.get(R.string.readiness_net_runs_in, distro?.displayName ?: AppStrings.get(R.string.readiness_linux)), CheckStatus.FAILED, AppStrings.get(R.string.readiness_icu_is_not_in_use, rc.detail))
                else -> ReadinessCheck(
                    "runtime-run", AppStrings.get(R.string.readiness_net_runs_in, distro?.displayName ?: AppStrings.get(R.string.readiness_linux)), CheckStatus.PASSED,
                    listOfNotNull(rc.frameworkDescription, rc.processArchitecture?.let { "process $it" }, if (rc.icu == true) AppStrings.get(R.string.readiness_icu_loaded) else null, rc.gcHeapHardLimit?.let { AppStrings.get(R.string.readiness_gc_heap_limit, it) }).joinToString(", "),
                )
            }
            if (rc != null && detectedRuntime != null && rc.runtimes.none { it.endsWith(detectedRuntime.removePrefix(".NET ")) }) {
                // The check ran with another runtime version than the installed one.
                checks.removeAt(checks.lastIndex)
                checks += ReadinessCheck("runtime-run", AppStrings.get(R.string.readiness_net_runs_in, distro?.displayName ?: AppStrings.get(R.string.readiness_linux)), CheckStatus.NOT_CHECKED, AppStrings.get(R.string.readiness_the_last_check_used_another))
            }
            // A server that started with this .NET proves .NET runs here, even without a separate
            // check (or after an older failed one).
            val last = checks.last()
            if (verifiedBy != null && last.id == "runtime-run" &&
                (last.status == CheckStatus.NOT_CHECKED || (last.status == CheckStatus.FAILED && (rc?.checkedAtMillis ?: 0L) < verifiedBy.startedAtMillis))
            ) {
                checks[checks.lastIndex] = last.copy(status = CheckStatus.PASSED, detail = AppStrings.get(R.string.readiness_runtime_proven_by_server_start, verifiedBy.runtimeVersion))
            }
        }

        // The server itself starting here (informational; READY depends on it below).
        if (verifiedBy != null) {
            checks += ReadinessCheck(
                "server-run",
                AppStrings.get(R.string.readiness_server_started_here),
                CheckStatus.PASSED,
                AppStrings.get(R.string.readiness_server_started_here_detail, verifiedBy.softwareVersion, verifiedBy.runtimeVersion),
            )
        }

        // Native libraries
        val nativeSummary = nativeSummary(input.softwareNatives, input.runtimeNatives)
        input.softwareNatives?.let { r -> checks += nativeCheck("software-natives", AppStrings.get(R.string.readiness_tmodloader_native_libraries), r) }
        input.runtimeNatives?.let { r -> checks += nativeCheck("runtime-natives", AppStrings.get(R.string.readiness_net_native_libraries), r) }
        if (input.software == ServerSoftware.TMODLOADER && software != null && input.softwareNatives == null) {
            checks += ReadinessCheck("software-natives", AppStrings.get(R.string.readiness_tmodloader_native_libraries), CheckStatus.NOT_CHECKED, AppStrings.get(R.string.readiness_not_checked_yet))
        }

        // State
        val blockers = mutableListOf<String>()
        val unsupported = checks.filter { it.status == CheckStatus.UNSUPPORTED }
        val failed = checks.filter { it.status == CheckStatus.FAILED }
        val missing = checks.filter { it.status == CheckStatus.MISSING }
        val notChecked = checks.filter { it.status == CheckStatus.NOT_CHECKED }
        val state = when {
            unsupported.isNotEmpty() || input.compatStatus == CompatStatus.UNSUPPORTED -> ReadinessState.UNSUPPORTED
            failed.isNotEmpty() -> ReadinessState.NEEDS_ATTENTION
            missing.isNotEmpty() -> ReadinessState.NEEDS_INSTALLATION
            notChecked.isNotEmpty() -> ReadinessState.NEEDS_ATTENTION
            input.serverExecutionVerified || verifiedBy != null -> ReadinessState.READY
            else -> ReadinessState.UNVERIFIED
        }
        unsupported.forEach { blockers += "${it.label}: ${it.detail}" }
        if (input.compatStatus == CompatStatus.UNSUPPORTED && unsupported.isEmpty()) {
            blockers += AppStrings.get(R.string.readiness_compatibility_data_unsupported, input.compatReason.orEmpty()).trim()
        }
        failed.forEach { blockers += "${it.label}: ${it.detail}" }
        missing.forEach { blockers += "${it.label}: ${it.detail}" }
        notChecked.forEach { blockers += "${it.label}: ${it.detail}" }
        val explanation = when (state) {
            ReadinessState.READY -> AppStrings.get(R.string.readiness_every_required_check_passed_including)
            ReadinessState.UNVERIFIED -> NO_EXECUTION_TEST
            ReadinessState.NEEDS_INSTALLATION -> AppStrings.get(R.string.readiness_something_required_is_not_installed)
            ReadinessState.NEEDS_ATTENTION -> AppStrings.get(R.string.readiness_a_check_failed_or_has)
            ReadinessState.UNSUPPORTED -> AppStrings.get(R.string.readiness_this_configuration_cannot_run_on)
        }
        val lastVerified = listOfNotNull(
            input.runtimeCheck?.checkedAtMillis,
            input.dependencyRecords.filter { it.distro == distro }.maxOfOrNull { it.verifiedAtMillis },
            input.softwareNatives?.checkedAtMillis,
            verifiedBy?.startedAtMillis,
        ).maxOrNull()
        return ReadinessReport(
            profileId = input.profileId,
            state = state,
            checks = checks,
            blockers = blockers,
            explanation = explanation,
            compatStatus = input.compatStatus,
            software = listOfNotNull(if (input.software == ServerSoftware.TERRARIA) "Terraria" else "tModLoader", input.softwareVersion).joinToString(" "),
            distro = distro?.displayName,
            cpuArchitecture = cpu,
            requiredRuntime = requiredRuntime,
            detectedRuntime = detectedRuntime,
            requiredPackages = requiredPackages,
            missingPackages = missingPackages,
            nativeSummary = nativeSummary,
            lastVerifiedAtMillis = lastVerified,
            verifiedBy = verifiedBy,
            checkedAtMillis = input.nowMillis,
        )
    }

    private fun nativeCheck(id: String, label: String, r: NativeCheckReport): ReadinessCheck {
        val required = r.requiredProblems
        val limited = r.optionalLimitations
        return when {
            required.isNotEmpty() -> ReadinessCheck(
                id, label, CheckStatus.FAILED,
                required.joinToString("; ") { lib ->
                    val deps = lib.needed.filter { it.lookup != com.tml.pockethoster.linux.DependencyLookup.FOUND }
                    "${lib.path.substringAfterLast('/')}: ${lib.status.label}" +
                        (if (deps.isNotEmpty()) " (" + deps.joinToString { "${it.name} ${it.lookup.label}" } + ")" else "") +
                        (if (lib.status == NativeLibStatus.WRONG_ARCH && lib.machine != null) " — ${lib.machine.label}" else "")
                },
            )
            limited.isNotEmpty() -> ReadinessCheck(
                id, label, CheckStatus.LIMITED,
                AppStrings.get(R.string.readiness_of_usable_optional, r.libraries.size - limited.size, r.libraries.size) +
                    limited.joinToString("; ") { "${it.path.substringAfterLast('/')} (${it.note ?: it.status.label})" },
            )
            else -> ReadinessCheck(id, label, CheckStatus.PASSED, AppStrings.get(R.string.readiness_libraries_all_aarch64_with_their, r.libraries.size))
        }
    }

    private fun nativeSummary(software: NativeCheckReport?, runtime: NativeCheckReport?): String? {
        if (software == null && runtime == null) return null
        fun s(name: String, r: NativeCheckReport) =
            AppStrings.get(R.string.readiness_compatible_problems_optional_limitations, name, r.libraries.count { it.status == NativeLibStatus.OK }, r.requiredProblems.size, r.optionalLimitations.size)
        return listOfNotNull(software?.let { s("tModLoader", it) }, runtime?.let { s(".NET", it) }).joinToString("; ")
    }
}
