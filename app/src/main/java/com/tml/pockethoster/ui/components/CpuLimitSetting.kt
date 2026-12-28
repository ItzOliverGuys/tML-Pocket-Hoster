package com.tml.pockethoster.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.tml.pockethoster.R
import com.tml.pockethoster.domain.CpuLimit
import com.tml.pockethoster.linux.CpuAffinity
import kotlin.math.roundToInt

// Shared by Server settings → Performance and the Create server wizard's Memory step, below RAM.

/** The phone's CPU cores, detected once per screen. */
@Composable
fun rememberPhoneCoreCount(): Int = remember { CpuAffinity.deviceCoreCount() }

/** "2 of 8 cores (25%)", or "No limit (all 8 cores)" for [cores] null or every core. */
@Composable
fun cpuCoresLabel(cores: Int?, deviceCores: Int): String {
    val total = deviceCores.coerceAtLeast(1)
    val n = CpuLimit.normalizeCores(cores, total)
    return if (n == null) {
        stringResource(R.string.cpu_no_limit_all_cores, total)
    } else {
        stringResource(R.string.cpu_cores_value_android, n, total, CpuLimit.percentOfDevice(n, total))
    }
}

/**
 * How many CPU cores this server may use, 1 to all of the phone's cores (the right end = no limit,
 * the default). Held by CPU affinity on the server's whole process tree (see CpuAffinity).
 */
@Composable
fun CpuLimitSetting(
    cores: Int?,
    enabled: Boolean,
    onCoresChange: (Int?) -> Unit,
) {
    val total = rememberPhoneCoreCount()
    val available = remember { CpuAffinity.hostTasksetAvailable() }
    val shown = CpuLimit.normalizeCores(cores, total) ?: total

    Text(
        text = stringResource(R.string.cpu_device_cores, total),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Text(
        text = cpuCoresLabel(cores, total),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
    // A one-core phone has nothing to limit: the slider would have no range.
    if (total > 1) {
        Slider(
            value = shown.toFloat(),
            onValueChange = { pos -> onCoresChange(CpuLimit.normalizeCores(pos.roundToInt(), total)) },
            valueRange = 1f..total.toFloat(),
            steps = (total - 2).coerceAtLeast(0),
            enabled = enabled && available,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.cpu_slider_one_core),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.cpu_slider_max_no_limit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (!available) {
        Text(
            text = stringResource(R.string.cpu_limit_unavailable_android),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.error,
        )
    }
    Text(
        text = stringResource(R.string.cpu_limit_hint_android),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
