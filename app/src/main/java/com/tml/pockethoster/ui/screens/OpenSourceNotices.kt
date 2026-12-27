package com.tml.pockethoster.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.annotation.StringRes
import com.tml.pockethoster.AppStrings

/** Where a listed component comes from, which decides the obligations that apply. */
enum class NoticeGroup(@StringRes private val titleRes: Int) {
    APP(R.string.oss_group_app),
    BUNDLED(R.string.oss_group_bundled),
    DOWNLOADED(R.string.oss_group_downloaded);

    val title: String get() = AppStrings.get(titleRes)
}

/** A component, its license and where its source is. [licenseAsset] is null when no copy ships. */
data class OpenSourceNotice(
    val name: String,
    val license: String,
    @StringRes val usage: Int,
    val source: String,
    val licenseAsset: String?,
    val group: NoticeGroup,
)

/**
 * Every third-party component the app ships or installs. Keep in sync with app/build.gradle.kts,
 * workshop-bridge/PocketHoster.Workshop.csproj (and SteamKit2's own dependencies),
 * native/proot/build-proot.sh, native/proot/SOURCES.md and THIRD_PARTY_NOTICES.md.
 */
object OpenSourceNotices {
    val ALL = listOf(
        OpenSourceNotice(
            name = "tML Pocket Hoster",
            license = "GPL-3.0",
            usage = R.string.oss_usage_tml_pocket_hoster,
            source = "https://github.com/ItzOliverGuys/tML-Pocket-Hoster",
            licenseAsset = "licenses/GPL-3.0.txt",
            group = NoticeGroup.APP,
        ),
        OpenSourceNotice(
            name = "PRoot 5.1.107.105 (termux/proot)",
            license = "GPL-2.0-or-later",
            usage = R.string.oss_usage_proot_5_1,
            source = "https://github.com/termux/proot/tree/313522956f1b189a231ae26e06b345c323eb8f44",
            licenseAsset = "licenses/proot-COPYING.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "libtalloc 2.5.0 (Samba)",
            license = "LGPL-3.0-or-later",
            usage = R.string.oss_usage_libtalloc_2_5,
            source = "https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz",
            licenseAsset = "licenses/talloc-LGPL-3.0.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "AndroidX and Jetpack Compose (Google)",
            license = "Apache-2.0",
            usage = R.string.oss_usage_androidx_and_jetpack,
            source = "https://android.googlesource.com/platform/frameworks/support",
            licenseAsset = "licenses/Apache-2.0.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "Kotlin standard library and kotlinx.coroutines (JetBrains)",
            license = "Apache-2.0",
            usage = R.string.oss_usage_kotlin_standard_library,
            source = "https://github.com/JetBrains/kotlin",
            licenseAsset = "licenses/Apache-2.0.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "Apache Commons Compress 1.28.0",
            license = "Apache-2.0",
            usage = R.string.oss_usage_apache_commons_compress,
            source = "https://github.com/apache/commons-compress",
            licenseAsset = "licenses/Apache-2.0.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "SteamKit2 3.5.0 (SteamRE)",
            license = "LGPL-2.1",
            usage = R.string.oss_usage_steamkit2_3_5,
            source = "https://github.com/SteamRE/SteamKit",
            licenseAsset = "licenses/SteamKit2-LGPL-2.1.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "protobuf-net 3.4.30 (Marc Gravell)",
            license = "Apache-2.0",
            usage = R.string.oss_usage_protobuf_net_3,
            source = "https://github.com/protobuf-net/protobuf-net",
            licenseAsset = "licenses/protobuf-net-Apache-2.0.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "ZstdSharp.Port 0.8.8 (Oleg Stepanischev)",
            license = "MIT",
            usage = R.string.oss_usage_protobuf_net_3,
            source = "https://github.com/oleg-st/ZstdSharp",
            licenseAsset = "licenses/ZstdSharp-MIT.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "System.IO.Hashing 10.0.12 (.NET Foundation)",
            license = "MIT",
            usage = R.string.oss_usage_system_io_hashing,
            source = "https://github.com/dotnet/runtime",
            licenseAsset = "licenses/dotnet-runtime-MIT.txt",
            group = NoticeGroup.BUNDLED,
        ),
        OpenSourceNotice(
            name = "Debian 13 (trixie) root filesystem",
            license = "Debian Free Software Guidelines (per-package licenses)",
            usage = R.string.oss_usage_debian_13_trixie,
            source = "https://github.com/debuerreotype/docker-debian-artifacts",
            licenseAsset = null,
            group = NoticeGroup.DOWNLOADED,
        ),
        OpenSourceNotice(
            name = "Mono (Debian package mono-runtime)",
            license = "MIT (runtime) and others, per Debian package",
            usage = R.string.oss_usage_mono_debian_package,
            source = "https://packages.debian.org/trixie/mono-runtime",
            licenseAsset = null,
            group = NoticeGroup.DOWNLOADED,
        ),
        OpenSourceNotice(
            name = ".NET 8 Runtime (Microsoft)",
            license = "MIT",
            usage = R.string.oss_usage_net_8_runtime,
            source = "https://github.com/dotnet/runtime",
            licenseAsset = "licenses/dotnet-runtime-MIT.txt",
            group = NoticeGroup.DOWNLOADED,
        ),
        OpenSourceNotice(
            name = "tModLoader",
            license = "MIT",
            usage = R.string.app_oss_usage_tmodloader,
            source = "https://github.com/tModLoader/tModLoader",
            licenseAsset = null,
            group = NoticeGroup.DOWNLOADED,
        ),
        OpenSourceNotice(
            name = "Terraria Dedicated Server (Re-Logic)",
            license = "Proprietary, © Re-Logic",
            usage = R.string.oss_usage_terraria_dedicated_server,
            source = "https://terraria.org",
            licenseAsset = null,
            group = NoticeGroup.DOWNLOADED,
        ),
        OpenSourceNotice(
            name = "frp (fatedier/frp)",
            license = "Apache-2.0",
            usage = R.string.oss_usage_frp_fatedier_frp,
            source = "https://github.com/fatedier/frp",
            licenseAsset = "licenses/Apache-2.0.txt",
            group = NoticeGroup.DOWNLOADED,
        ),
    )

    @StringRes
    val WRITTEN_OFFER: Int = R.string.oss_written_offer

    @StringRes
    val DISCLAIMER: Int = R.string.oss_disclaimer
}

@Composable
internal fun OpenSourceNoticesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var open by remember { mutableStateOf<OpenSourceNotice?>(null) }
    val text by produceState<String?>(null, open) {
        val notice = open
        value = if (notice == null) null else withContext(Dispatchers.IO) {
            runCatching { context.assets.open(notice.licenseAsset!!).bufferedReader().use { it.readText() } }.getOrNull()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(open?.name ?: stringResource(R.string.oss_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val notice = open
                if (notice != null) {
                    Text(text ?: stringResource(R.string.readiness_loading), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                } else {
                    Text(stringResource(OpenSourceNotices.DISCLAIMER), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    NoticeGroup.entries.forEach { group ->
                        Text(group.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                        OpenSourceNotices.ALL.filter { it.group == group }.forEach { n ->
                            Column(modifier = Modifier.padding(bottom = 4.dp)) {
                                Text(n.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("${n.license} · ${stringResource(n.usage)}", style = MaterialTheme.typography.bodySmall)
                                Text(n.source, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                if (n.licenseAsset != null) {
                                    TextButton(onClick = { open = n }) { Text(stringResource(R.string.oss_view_license)) }
                                }
                            }
                        }
                    }
                    Text(stringResource(OpenSourceNotices.WRITTEN_OFFER), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (open != null) open = null else onDismiss() }) {
                Text(stringResource(if (open != null) R.string.back else R.string.oss_close))
            }
        },
    )
}
