package com.tml.pockethoster.linux

import com.tml.pockethoster.install.ComponentId
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import com.tml.pockethoster.AppStrings
import com.tml.pockethoster.R

enum class SelfTestStatus { PASS, FAIL, SKIP }

/**
 * One line of the Linux environment self-test. Every PASS or FAIL comes from a real command run
 * in the distribution through PRoot (its exit code and output), or, for the PRoot binaries, from
 * the files themselves on the Android side; a SKIP says why the command was not run.
 */
data class SelfTestCheck(
    val id: String,
    val title: String,
    val status: SelfTestStatus,
    val detail: String,
    /** The guest command line; null for host checks and skipped checks. */
    val command: String? = null,
    /** For checks made on the Android side (no command): what was examined. */
    val examined: String? = null,
    val exitCode: Int? = null,
    val durationMillis: Long = 0,
    /** The end of the command's output, for the log. */
    val output: String = "",
)

data class SelfTestReport(
    val distroId: String,
    val distroName: String,
    val distroVersion: String?,
    /** Device and build facts printed at the top of the log (model, Android, ABIs, app version). */
    val header: List<Pair<String, String>>,
    val checks: List<SelfTestCheck>,
    val startedAtMillis: Long,
    val durationMillis: Long,
    val cancelled: Boolean = false,
) {
    val passed: Int get() = checks.count { it.status == SelfTestStatus.PASS }
    val failed: Int get() = checks.count { it.status == SelfTestStatus.FAIL }
    val skipped: Int get() = checks.count { it.status == SelfTestStatus.SKIP }

    /** True when nothing failed, something actually ran, and the run was not cancelled. */
    val ok: Boolean get() = failed == 0 && passed > 0 && !cancelled

    fun summary(): String =
        (if (cancelled) AppStrings.get(R.string.selftest_cancelled) else "") +
            AppStrings.get(R.string.selftest_passed_failed_skipped_in, passed, failed, skipped, LinuxSelfTest.formatDuration(durationMillis))

    /** Plain text the user can copy or share; holds no file contents beyond command output. */
    fun toLog(): String = buildString {
        appendLine("tML Pocket Hoster - Linux environment self-test")
        appendLine("Distribution: $distroName${distroVersion?.let { " ($it)" } ?: ""} [$distroId]")
        appendLine("Started: ${LinuxSelfTest.formatTimestamp(startedAtMillis)}")
        header.forEach { (k, v) -> appendLine("$k: $v") }
        appendLine("Result: ${if (ok) "PASS" else "FAIL"} - ${summary()}")
        appendLine()
        checks.forEach { c ->
            appendLine("[${c.status}] ${c.title} (${LinuxSelfTest.formatDuration(c.durationMillis)})")
            c.command?.let { appendLine("  \$ $it") }
            c.examined?.let { appendLine("  examined: $it") }
            c.exitCode?.let { appendLine("  exit code: $it") }
            appendLine("  ${c.detail}")
            if (c.output.isNotBlank()) {
                c.output.trimEnd().lines().forEach { appendLine("  | $it") }
            }
            appendLine()
        }
    }
}

/** What the self-test needs to know about the installed .NET 8 runtime, bound at /opt/dotnet. */
data class SelfTestDotnet(
    val version: String,
    /** True when RuntimeCheck.dll is bound at [DotnetProbe.CHECK_GUEST_DIR]. */
    val checkProgramBound: Boolean,
)

data class SelfTestInput(
    val distro: ComponentId,
    val distroVersion: String?,
    val environment: ProotEnvironment,
    val availability: ProotAvailability,
    /** Runs `apt-get update` (uses data); only when the user said yes. */
    val includeNetwork: Boolean,
    /** The installed .NET 8 runtime, null when none is installed. */
    val dotnet: SelfTestDotnet?,
    val totalRamBytes: Long?,
    val header: List<Pair<String, String>> = emptyList(),
    val targetArch: GuestArch = GuestArch.ARM64,
)

/**
 * Runs real checks inside one installed distribution and evaluates each from its command's exit
 * code and output. The evaluation functions are pure, so they are unit-tested against recorded
 * output; [run] only strings them together with a [GuestRunner].
 */
class LinuxSelfTest(
    private val input: SelfTestInput,
    private val runner: GuestRunner,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun run(
        cancel: CancelSignal = CancelSignal { false },
        onRunning: (String) -> Unit = {},
        onCheck: (SelfTestCheck) -> Unit = {},
    ): SelfTestReport {
        val start = clock()
        val checks = mutableListOf<SelfTestCheck>()
        var cancelled = false
        fun add(c: SelfTestCheck) {
            checks += c
            runCatching { onCheck(c) }
        }
        fun skipRest(ids: List<Pair<String, String>>, why: String) = ids.forEach { (id, title) -> add(skip(id, title, why)) }

        val guestChecks = listOf(
            "root-id" to AppStrings.get(R.string.selftest_fake_root_id_u_0),
            "arch" to AppStrings.get(R.string.selftest_dpkg_architecture_is, input.targetArch.dpkgArch),
            "os-release" to AppStrings.get(R.string.selftest_etc_os_release_matches, input.distro.displayName),
            "dpkg-audit" to AppStrings.get(R.string.selftest_dpkg_database_healthy_dpkg_audit),
            "packages" to AppStrings.get(R.string.selftest_package_states_dpkg_query),
            "network" to AppStrings.get(R.string.selftest_dns_and_network_apt_get),
            "icu" to AppStrings.get(R.string.selftest_icu_library_loadable_ldconfig_p),
            "mono" to AppStrings.get(R.string.selftest_mono_runs_mono_version),
            "dotnet-list" to AppStrings.get(R.string.selftest_net_runtimes_dotnet_list_runtimes),
            "dotnet-probe" to AppStrings.get(R.string.selftest_net_runtime_check_program),
        )

        onRunning("PRoot")
        add(timed("proot-available", AppStrings.get(R.string.selftest_proot_available_for_this_build)) { evaluateAvailability(input.availability, input.targetArch) })
        onRunning("PRoot binaries")
        add(timed("proot-binaries", AppStrings.get(R.string.selftest_proot_binaries_in_nativelibrarydir)) {
            evaluateBinaries(listOf(input.environment.prootBinary, input.environment.loaderBinary).map(BinaryFacts::of), input.targetArch)
        })
        if (checks.any { it.status == SelfTestStatus.FAIL }) {
            skipRest(guestChecks, AppStrings.get(R.string.selftest_not_run_proot_is_not))
            return report(checks, start, cancelled = false)
        }

        var index = 0
        fun next(): Pair<String, String> = guestChecks[index++]
        fun guest(
            command: List<String>,
            env: Map<String, String> = emptyMap(),
            timeout: Long = 120_000,
            evaluate: (GuestResult) -> Evaluation,
        ): Boolean {
            val (id, title) = next()
            if (cancel.isCancelled()) {
                cancelled = true
                add(skip(id, title, AppStrings.get(R.string.selftest_not_run_cancelled)))
                return false
            }
            onRunning(title)
            val r = runner.run(command, env, timeout, cancel)
            if (r.cancelled) cancelled = true
            val e = if (r.startError != null || r.timedOut || r.cancelled) Evaluation(false, r.describe()) else evaluate(r)
            add(fromResult(id, title, r, e))
            return e.ok
        }

        guest(listOf("id", "-u")) { evaluateRootId(it) }
        guest(listOf("dpkg", "--print-architecture")) { evaluateArchitecture(it, input.targetArch) }
        guest(listOf("cat", "/etc/os-release")) { evaluateOsRelease(it, input.distro) }
        guest(listOf("dpkg", "--audit")) { evaluateDpkgAudit(it) }
        var states: Map<String, String> = emptyMap()
        guest(listOf("dpkg-query", "-W", "-f=\${db:Status-Abbrev}\\t\${binary:Package}\\n")) { r ->
            states = parsePackageStates(r.stdout)
            evaluatePackageStates(r, states)
        }

        if (input.includeNetwork) {
            guest(AptDependencyInstaller.APT_GET + AptDependencyInstaller.UPDATE_OPTIONS + "update", timeout = 10 * 60_000L) { evaluateAptUpdate(it) }
        } else {
            val (id, title) = next()
            add(skip(id, title, AppStrings.get(R.string.selftest_not_run_you_chose_not)))
        }

        val dotnetSet = DependencySets.get(input.distro, DependencySetId.DOTNET8)
        val missingDeps = dotnetSet?.packageNames?.filter { !isInstalled(states, it) } ?: listOf(AppStrings.get(R.string.selftest_no_net_8_set_for))
        val icuMajor = DependencySets.icuMajor(input.distro)
        if (missingDeps.isEmpty() && icuMajor != null) {
            guest(listOf("/sbin/ldconfig", "-p"), timeout = 60_000) { evaluateIcu(it, icuMajor, input.targetArch) }
        } else {
            val (id, title) = next()
            add(skip(id, title, AppStrings.get(R.string.selftest_not_run_net_8_dependencies, missingDeps.joinToString())))
        }

        if (isInstalled(states, "mono-runtime")) {
            guest(listOf("mono", "--version")) { evaluateMono(it) }
        } else {
            val (id, title) = next()
            add(skip(id, title, AppStrings.get(R.string.selftest_not_run_mono_runtime_is)))
        }

        val dotnet = input.dotnet
        var listed = false
        if (dotnet != null) {
            listed = guest(listOf(DotnetProbe.HOST, "--list-runtimes"), DotnetProbe.env(input.totalRamBytes)) { evaluateDotnetList(it, dotnet.version) }
        } else {
            val (id, title) = next()
            add(skip(id, title, AppStrings.get(R.string.selftest_not_run_no_net_8)))
        }

        when {
            dotnet == null -> next().let { (id, title) -> add(skip(id, title, AppStrings.get(R.string.selftest_not_run_no_net_8))) }
            !dotnet.checkProgramBound -> next().let { (id, title) -> add(skip(id, title, AppStrings.get(R.string.selftest_not_run_runtimecheck_dll_is))) }
            missingDeps.isNotEmpty() -> next().let { (id, title) -> add(skip(id, title, AppStrings.get(R.string.selftest_not_run_net_8_dependencies_2))) }
            !listed -> next().let { (id, title) -> add(skip(id, title, AppStrings.get(R.string.selftest_not_run_dotnet_list_runtimes))) }
            else -> guest(
                listOf(DotnetProbe.HOST, "${DotnetProbe.CHECK_GUEST_DIR}/${DotnetProbe.CHECK_DLL}"),
                DotnetProbe.env(input.totalRamBytes),
                timeout = 180_000,
            ) { evaluateRuntimeCheck(it) }
        }
        return report(checks, start, cancelled)
    }

    private fun report(checks: List<SelfTestCheck>, start: Long, cancelled: Boolean) = SelfTestReport(
        distroId = input.distro.id,
        distroName = input.distro.displayName,
        distroVersion = input.distroVersion,
        header = input.header,
        checks = checks.toList(),
        startedAtMillis = start,
        durationMillis = clock() - start,
        cancelled = cancelled,
    )

    private fun timed(id: String, title: String, block: () -> Pair<Evaluation, String>): SelfTestCheck {
        val t = clock()
        val (e, examined) = block()
        return SelfTestCheck(id, title, if (e.ok) SelfTestStatus.PASS else SelfTestStatus.FAIL, e.detail, examined = examined, durationMillis = clock() - t)
    }

    private fun skip(id: String, title: String, why: String) = SelfTestCheck(id, title, SelfTestStatus.SKIP, why)

    private fun fromResult(id: String, title: String, r: GuestResult, e: Evaluation) = SelfTestCheck(
        id = id,
        title = title,
        status = if (e.ok) SelfTestStatus.PASS else SelfTestStatus.FAIL,
        detail = e.detail,
        command = r.command.joinToString(" "),
        exitCode = r.exitCode,
        durationMillis = r.durationMillis,
        // The full package list is long; the log keeps only the packages left half done.
        output = if (id == "packages" && r.ok) halfDoneLines(r.stdout) else tailOf(r),
    )

    /** Facts about one PRoot file, read on the Android side (no execution). */
    data class BinaryFacts(
        val name: String,
        val path: String,
        val exists: Boolean,
        val executable: Boolean,
        val sizeBytes: Long,
        /** The ELF machine, or null when the file is missing or not ELF. */
        val machine: ElfMachine?,
        val is64Bit: Boolean,
    ) {
        companion object {
            fun of(file: File): BinaryFacts {
                val exists = file.isFile
                val elf = if (exists) runCatching { ElfReader.read(file) }.getOrNull() else null
                return BinaryFacts(file.name, file.absolutePath, exists, exists && file.canExecute(), if (exists) file.length() else 0, elf?.machine, elf?.is64Bit == true)
            }
        }
    }

    data class Evaluation(val ok: Boolean, val detail: String)

    companion object {
        private const val TAIL_LINES = 40
        private const val TAIL_CHARS = 4000

        fun tailOf(r: GuestResult): String {
            val text = (r.stdout.trimEnd() + (if (r.stderr.isNotBlank()) "\n[stderr]\n" + r.stderr.trimEnd() else "")).trim()
            return text.lines().takeLast(TAIL_LINES).joinToString("\n").takeLast(TAIL_CHARS)
        }

        fun halfDoneLines(stdout: String): String {
            val bad = interrupted(parsePackageStates(stdout)).toSet()
            return stdout.lines().filter { line -> line.substringAfter('\t', "").trim().substringBefore(':') in bad }.joinToString("\n")
        }

        fun evaluateAvailability(a: ProotAvailability, targetArch: GuestArch = GuestArch.ARM64): Pair<Evaluation, String> = when (a) {
            ProotAvailability.Available -> Evaluation(true, AppStrings.get(R.string.selftest_device_and_build_are_proot, targetArch.androidAbi)) to AppStrings.get(R.string.selftest_abi_nativelibrarydir_and_root_filesystem)
            is ProotAvailability.Unavailable -> Evaluation(false, a.reason) to AppStrings.get(R.string.selftest_abi_nativelibrarydir_and_root_filesystem)
        }

        fun evaluateBinaries(files: List<BinaryFacts>, targetArch: GuestArch = GuestArch.ARM64): Pair<Evaluation, String> {
            val problems = mutableListOf<String>()
            val facts = files.map { f ->
                when {
                    !f.exists -> { problems += AppStrings.get(R.string.selftest_is_missing, f.name); AppStrings.get(R.string.selftest_missing, f.name) }
                    !f.executable -> { problems += AppStrings.get(R.string.selftest_is_not_executable, f.name); AppStrings.get(R.string.selftest_not_executable, f.name) }
                    f.machine != targetArch.elfMachine || f.is64Bit != targetArch.is64Bit -> {
                        problems += AppStrings.get(R.string.selftest_is_not, f.name, f.machine?.label ?: AppStrings.get(R.string.selftest_not_an_elf_file), targetArch.archLabel)
                        "${f.name}: ${f.machine?.label ?: "not ELF"}"
                    }
                    else -> AppStrings.get(R.string.selftest_bytes_executable, f.name, f.sizeBytes, targetArch.archLabel)
                }
            }
            val examined = files.joinToString(", ") { it.path }
            return if (problems.isEmpty()) Evaluation(true, facts.joinToString("; ")) to examined
            else Evaluation(false, problems.joinToString("; ")) to examined
        }

        fun evaluateRootId(r: GuestResult): Evaluation {
            val out = r.stdout.trim()
            return when {
                !r.ok -> Evaluation(false, AppStrings.get(R.string.selftest_id_u_failed_exit, r.exitCode))
                out == "0" -> Evaluation(true, AppStrings.get(R.string.selftest_uid_0_proot_fake_root))
                else -> Evaluation(false, AppStrings.get(R.string.selftest_uid_is_expected_0, out))
            }
        }

        fun evaluateArchitecture(r: GuestResult, targetArch: GuestArch = GuestArch.ARM64): Evaluation {
            val out = r.stdout.trim()
            return when {
                !r.ok -> Evaluation(false, AppStrings.get(R.string.selftest_dpkg_print_architecture_failed_exit, r.exitCode))
                out == targetArch.dpkgArch -> Evaluation(true, targetArch.dpkgArch)
                else -> Evaluation(false, AppStrings.get(R.string.selftest_dpkg_reports_expected, out, targetArch.dpkgArch))
            }
        }

        /** KEY=value pairs of os-release(5), quotes removed. */
        fun parseOsRelease(text: String): Map<String, String> = text.lines().mapNotNull { line ->
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) return@mapNotNull null
            val i = t.indexOf('=')
            if (i <= 0) return@mapNotNull null
            t.substring(0, i) to t.substring(i + 1).trim().removeSurrounding("\"").removeSurrounding("'")
        }.toMap()

        /** The os-release ID and VERSION_ID each distribution must report. */
        fun expectedOsRelease(distro: ComponentId): Pair<String, String>? = when (distro) {
            ComponentId.DEBIAN_13 -> "debian" to "13"
            else -> null
        }

        fun evaluateOsRelease(r: GuestResult, distro: ComponentId): Evaluation {
            if (!r.ok) return Evaluation(false, AppStrings.get(R.string.selftest_cat_etc_os_release_failed, r.exitCode))
            val kv = parseOsRelease(r.stdout)
            val pretty = kv["PRETTY_NAME"] ?: AppStrings.get(R.string.selftest_no_pretty_name)
            val (id, version) = expectedOsRelease(distro) ?: return Evaluation(false, AppStrings.get(R.string.selftest_no_expected_os_release_for, distro.displayName))
            val okId = kv["ID"] == id
            val okVersion = kv["VERSION_ID"] == version
            return if (okId && okVersion) Evaluation(true, AppStrings.get(R.string.selftest_id_version_id, pretty, id, version))
            else Evaluation(false, AppStrings.get(R.string.selftest_id_version_id_expected_id, pretty, kv["ID"], kv["VERSION_ID"], id, version))
        }

        /** `dpkg --audit` prints nothing and exits 0 when no package is broken or half done. */
        fun evaluateDpkgAudit(r: GuestResult): Evaluation {
            val out = r.stdout.trim()
            return when {
                r.ok && out.isEmpty() -> Evaluation(true, AppStrings.get(R.string.selftest_no_half_installed_unconfigured_or))
                out.isNotEmpty() -> Evaluation(false, AppStrings.get(R.string.selftest_dpkg_audit_reports_problems) + out.lines().first().take(200))
                else -> Evaluation(false, AppStrings.get(R.string.selftest_dpkg_audit_failed_exit, r.exitCode))
            }
        }

        /** Package name (architecture qualifier removed) to the three-letter db:Status-Abbrev, e.g. "ii ". */
        fun parsePackageStates(stdout: String): Map<String, String> = stdout.lines().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab < 0) return@mapNotNull null
            val abbrev = line.substring(0, tab).padEnd(3)
            val name = line.substring(tab + 1).trim().substringBefore(':')
            if (name.isEmpty()) null else name to abbrev
        }.toMap()

        /** Installed means dpkg's current state is "i" (installed, second letter of the abbreviation). */
        fun isInstalled(states: Map<String, String>, name: String): Boolean = states[name]?.getOrNull(1) == 'i'

        /**
         * Half-done states (second letter): U unpacked, F half-configured, H half-installed,
         * W triggers-awaited, t triggers-pending; third letter R means reinstall required.
         */
        fun interrupted(states: Map<String, String>): List<String> =
            states.filter { (_, a) -> a.getOrNull(1) in setOf('U', 'F', 'H', 'W', 't') || a.getOrNull(2) == 'R' }.keys.sorted()

        fun evaluatePackageStates(r: GuestResult, states: Map<String, String>): Evaluation {
            if (!r.ok) return Evaluation(false, AppStrings.get(R.string.selftest_dpkg_query_failed_exit, r.exitCode))
            if (states.isEmpty()) return Evaluation(false, AppStrings.get(R.string.selftest_dpkg_query_listed_no_packages))
            val bad = interrupted(states)
            val installed = states.keys.count { isInstalled(states, it) }
            return if (bad.isEmpty()) Evaluation(true, AppStrings.get(R.string.selftest_packages_installed_none_half_installed, installed))
            else Evaluation(false, AppStrings.get(R.string.selftest_package_s_left_half_done, bad.size, bad.take(10).joinToString()) + if (bad.size > 10) ", …" else "")
        }

        private val APT_FAIL = Regex("""^(E:|W: Failed to fetch|Err:)|Temporary failure resolving|Could not resolve""", RegexOption.MULTILINE)

        fun evaluateAptUpdate(r: GuestResult): Evaluation {
            val all = r.stdout + "\n" + r.stderr
            val hits = all.lines().count { it.startsWith("Hit:") || it.startsWith("Get:") }
            val failure = all.lines().firstOrNull { APT_FAIL.containsMatchIn(it) }
            return when {
                r.ok && failure == null && hits > 0 -> Evaluation(true, AppStrings.get(R.string.selftest_reached_the_package_servers_hit, hits))
                failure != null -> Evaluation(false, failure.trim().take(240))
                else -> Evaluation(false, AppStrings.get(R.string.selftest_apt_get_update_failed_exit, r.exitCode))
            }
        }

        fun evaluateIcu(r: GuestResult, icuMajor: Int, targetArch: GuestArch = GuestArch.ARM64): Evaluation {
            if (!r.ok) return Evaluation(false, AppStrings.get(R.string.selftest_ldconfig_p_failed_exit, r.exitCode))
            val line = r.stdout.lines().firstOrNull { it.contains("libicuuc.so.$icuMajor") && targetArch.ldconfigMatches(it) }
            return if (line != null) Evaluation(true, line.trim()) else Evaluation(false, AppStrings.get(R.string.selftest_libicuuc_so_is_not_in, icuMajor, targetArch.archLabel))
        }

        fun evaluateMono(r: GuestResult): Evaluation {
            val parsed = MonoVersion.parse(r.stdout)
            return when {
                r.ok && parsed != null -> Evaluation(true, AppStrings.get(R.string.selftest_mono, parsed.version) + (parsed.architecture?.let { AppStrings.get(R.string.selftest_architecture, it) } ?: ""))
                parsed == null && r.ok -> Evaluation(false, AppStrings.get(R.string.selftest_mono_version_printed_no_version))
                else -> Evaluation(false, AppStrings.get(R.string.selftest_mono_version_failed_exit, r.exitCode))
            }
        }

        fun evaluateDotnetList(r: GuestResult, version: String): Evaluation {
            val runtimes = DotnetProbe.parseListRuntimes(r.stdout)
            val names = runtimes.joinToString { "${it.framework} ${it.version}" }.ifEmpty { "none" }
            return when {
                !r.ok -> Evaluation(false, AppStrings.get(R.string.selftest_dotnet_list_runtimes_failed_exit, r.exitCode))
                runtimes.any { it.framework == "Microsoft.NETCore.App" && it.version == version } -> Evaluation(true, names)
                else -> Evaluation(false, AppStrings.get(R.string.selftest_microsoft_netcore_app_not_listed, version, names))
            }
        }

        fun evaluateRuntimeCheck(r: GuestResult): Evaluation {
            val kv = DotnetProbe.parseRuntimeCheck(r.stdout)
            val result = kv["result"]
            return when {
                r.ok && result == "ok" -> Evaluation(
                    true,
                    AppStrings.get(R.string.selftest_ran_as_icu_in_use, kv["framework"] ?: ".NET", kv["process_arch"] ?: "?", kv["icu"]),
                )
                result == "no-icu" -> Evaluation(false, AppStrings.get(R.string.selftest_runtime_started_but_icu_is, kv["globalization_invariant"]))
                else -> Evaluation(false, AppStrings.get(R.string.selftest_runtime_check_failed_exit, r.exitCode) + (result?.let { AppStrings.get(R.string.selftest_result, it) } ?: ""))
            }
        }

        fun formatDuration(millis: Long): String = when {
            millis < 1000 -> "$millis ms"
            millis < 60_000 -> String.format(Locale.US, "%.1f s", millis / 1000.0)
            else -> AppStrings.get(R.string.selftest_min_s, millis / 60_000, (millis % 60_000) / 1000)
        }

        fun formatTimestamp(millis: Long): String =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(millis))
    }
}
