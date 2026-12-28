package com.tml.pockethoster.ui.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tml.pockethoster.domain.CpuLimit
import com.tml.pockethoster.domain.ServerConfig
import com.tml.pockethoster.ui.res.*
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

// The per-server CPU limit on PC (a percent of the machine, a hard cap) and iOS (worker threads,
// approximate), next to the RAM slider in Create server and Server settings → Performance.

/** The slider position for [server]'s saved limit (no limit = the right end). */
internal fun AppPlatform.cpuSliderInitial(server: ServerConfig?): Float = when (cpuLimitMode) {
    CpuLimitMode.PERCENT -> (server?.cpuLimitPercent ?: CpuLimit.MAX_PERCENT).toFloat()
    CpuLimitMode.THREADS -> {
        val cores = cpuCoreCount.coerceAtLeast(1)
        (server?.cpuCoreLimit?.coerceIn(1, cores) ?: cores).toFloat()
    }
    null -> 0f
}

/** [this] server with the limit at slider position [value] (the right end saves no limit). */
internal fun ServerConfig.withCpuSlider(value: Float, platform: AppPlatform): ServerConfig = when (platform.cpuLimitMode) {
    CpuLimitMode.PERCENT -> copy(cpuLimitPercent = CpuLimit.normalizePercent(CpuLimit.snapPercent(value)))
    CpuLimitMode.THREADS -> copy(cpuCoreLimit = CpuLimit.normalizeCores(value.roundToInt(), platform.cpuCoreCount))
    null -> this
}

/** The limit at slider position [value] in words ("50% of the CPU (8 cores)", "No limit (all 8 cores)"). */
@Composable
internal fun cpuLimitLabel(value: Float, platform: AppPlatform): String {
    val cores = platform.cpuCoreCount.coerceAtLeast(1)
    return when (platform.cpuLimitMode) {
        CpuLimitMode.PERCENT -> {
            val pct = CpuLimit.snapPercent(value)
            if (pct >= CpuLimit.MAX_PERCENT) stringResource(Res.string.cpu_no_limit_all_cores, cores)
            else stringResource(Res.string.cpu_percent_value, pct, cores)
        }
        CpuLimitMode.THREADS -> {
            val n = value.roundToInt().coerceIn(1, cores)
            if (n >= cores) stringResource(Res.string.cpu_no_limit_all_cores, cores)
            else stringResource(Res.string.cpu_threads_value, n, cores, CpuLimit.percentOfDevice(n, cores))
        }
        null -> ""
    }
}

/** The CPU limit control; shows nothing when the platform has no CPU limit. */
@Composable
internal fun CpuLimitSlider(
    platform: AppPlatform,
    value: Float,
    onChange: (Float) -> Unit,
    onChangeFinished: (() -> Unit)? = null,
) {
    val mode = platform.cpuLimitMode ?: return
    val cores = platform.cpuCoreCount.coerceAtLeast(1)
    val unavailable = platform.cpuLimitUnavailableReason
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            cpuLimitLabel(value, platform),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            stringResource(Res.string.cpu_device_cores, cores),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val range: ClosedFloatingPointRange<Float>
        val steps: Int
        val minLabel: String
        when (mode) {
            CpuLimitMode.PERCENT -> {
                range = CpuLimit.MIN_PERCENT.toFloat()..CpuLimit.MAX_PERCENT.toFloat()
                steps = ((CpuLimit.MAX_PERCENT - CpuLimit.MIN_PERCENT) / CpuLimit.PERCENT_STEP - 1).coerceAtLeast(0)
                minLabel = stringResource(Res.string.cpu_slider_min_percent, CpuLimit.MIN_PERCENT)
            }
            CpuLimitMode.THREADS -> {
                range = 1f..cores.toFloat()
                steps = (cores - 2).coerceAtLeast(0)
                minLabel = stringResource(Res.string.cpu_slider_one_thread)
            }
        }
        // A one-core device has nothing to limit: the slider would have no range.
        if (range.endInclusive > range.start) {
            Slider(
                value = value.coerceIn(range.start, range.endInclusive),
                onValueChange = onChange,
                onValueChangeFinished = onChangeFinished,
                valueRange = range,
                steps = steps,
                enabled = unavailable == null,
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    minLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(Res.string.cpu_slider_max_no_limit),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            stringResource(if (mode == CpuLimitMode.PERCENT) Res.string.cpu_limit_hint_pc else Res.string.cpu_limit_hint_ios),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (unavailable != null) {
            Text(unavailable, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else {
            platform.cpuLimitMethodNote?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
