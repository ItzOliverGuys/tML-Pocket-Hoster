package com.tml.pockethoster.ui.components

import androidx.compose.runtime.Composable
import com.tml.pockethoster.domain.ServerConfigCategory
import com.tml.pockethoster.domain.ServerConfigParameter
import com.tml.pockethoster.domain.ServerConfigParameters
import com.tml.pockethoster.domain.ServerConfigValueIssue
import com.tml.pockethoster.domain.ServerConfigValueType
import com.tml.pockethoster.ui.res.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * Localized text for the serverconfig.txt editor. The shared module keeps only the config keys,
 * values and an English fallback; everything the editor shows is read here from string resources.
 * The language option labels stay as their own names (endonyms), like a language picker.
 */

private val PARAMETER_TEXT: Map<String, Pair<StringResource, StringResource>> = mapOf(
    "worldrollbackstokeep" to (Res.string.cfgp_worldrollbackstokeep_label to Res.string.cfgp_worldrollbackstokeep_desc),
    "language" to (Res.string.cfgp_language_label to Res.string.cfgp_language_desc),
    "npcstream" to (Res.string.cfgp_npcstream_label to Res.string.cfgp_npcstream_desc),
    "secure" to (Res.string.cfgp_secure_label to Res.string.cfgp_secure_desc),
    "banlist" to (Res.string.cfgp_banlist_label to Res.string.cfgp_banlist_desc),
    "priority" to (Res.string.cfgp_priority_label to Res.string.cfgp_priority_desc),
    "slowliquids" to (Res.string.cfgp_slowliquids_label to Res.string.cfgp_slowliquids_desc),
    "journeypermission_time_setfrozen" to (Res.string.cfgp_jp_time_setfrozen_label to Res.string.cfgp_jp_time_setfrozen_desc),
    "journeypermission_time_setdawn" to (Res.string.cfgp_jp_time_setdawn_label to Res.string.cfgp_jp_time_setdawn_desc),
    "journeypermission_time_setnoon" to (Res.string.cfgp_jp_time_setnoon_label to Res.string.cfgp_jp_time_setnoon_desc),
    "journeypermission_time_setdusk" to (Res.string.cfgp_jp_time_setdusk_label to Res.string.cfgp_jp_time_setdusk_desc),
    "journeypermission_time_setmidnight" to (Res.string.cfgp_jp_time_setmidnight_label to Res.string.cfgp_jp_time_setmidnight_desc),
    "journeypermission_godmode" to (Res.string.cfgp_jp_godmode_label to Res.string.cfgp_jp_godmode_desc),
    "journeypermission_wind_setstrength" to (Res.string.cfgp_jp_wind_setstrength_label to Res.string.cfgp_jp_wind_setstrength_desc),
    "journeypermission_rain_setstrength" to (Res.string.cfgp_jp_rain_setstrength_label to Res.string.cfgp_jp_rain_setstrength_desc),
    "journeypermission_time_setspeed" to (Res.string.cfgp_jp_time_setspeed_label to Res.string.cfgp_jp_time_setspeed_desc),
    "journeypermission_rain_setfrozen" to (Res.string.cfgp_jp_rain_setfrozen_label to Res.string.cfgp_jp_rain_setfrozen_desc),
    "journeypermission_wind_setfrozen" to (Res.string.cfgp_jp_wind_setfrozen_label to Res.string.cfgp_jp_wind_setfrozen_desc),
    "journeypermission_increaseplacementrange" to (Res.string.cfgp_jp_increaseplacementrange_label to Res.string.cfgp_jp_increaseplacementrange_desc),
    "journeypermission_setdifficulty" to (Res.string.cfgp_jp_setdifficulty_label to Res.string.cfgp_jp_setdifficulty_desc),
    "journeypermission_biomespread_setfrozen" to (Res.string.cfgp_jp_biomespread_setfrozen_label to Res.string.cfgp_jp_biomespread_setfrozen_desc),
    "journeypermission_setspawnrate" to (Res.string.cfgp_jp_setspawnrate_label to Res.string.cfgp_jp_setspawnrate_desc),
)

private val PRIORITY_OPTIONS: Map<String, StringResource> = mapOf(
    "0" to Res.string.cfgopt_priority_0,
    "1" to Res.string.cfgopt_priority_1,
    "2" to Res.string.cfgopt_priority_2,
    "3" to Res.string.cfgopt_priority_3,
    "4" to Res.string.cfgopt_priority_4,
    "5" to Res.string.cfgopt_priority_5,
)

private val JOURNEY_OPTIONS: Map<String, StringResource> = mapOf(
    "0" to Res.string.cfgopt_journey_0,
    "1" to Res.string.cfgopt_journey_1,
    "2" to Res.string.cfgopt_journey_2,
)

@Composable
fun ServerConfigCategory.labelText(): String = stringResource(
    when (this) {
        ServerConfigCategory.WORLD -> Res.string.cfgcat_world_label
        ServerConfigCategory.SERVER -> Res.string.cfgcat_server_label
        ServerConfigCategory.NETWORK -> Res.string.cfgcat_network_label
        ServerConfigCategory.SECURITY -> Res.string.cfgcat_security_label
        ServerConfigCategory.PERFORMANCE -> Res.string.cfgcat_performance_label
        ServerConfigCategory.JOURNEY -> Res.string.cfgcat_journey_label
    },
)

@Composable
fun ServerConfigCategory.infoText(): String = stringResource(
    when (this) {
        ServerConfigCategory.WORLD -> Res.string.cfgcat_world_info
        ServerConfigCategory.SERVER -> Res.string.cfgcat_server_info
        ServerConfigCategory.NETWORK -> Res.string.cfgcat_network_info
        ServerConfigCategory.SECURITY -> Res.string.cfgcat_security_info
        ServerConfigCategory.PERFORMANCE -> Res.string.cfgcat_performance_info
        ServerConfigCategory.JOURNEY -> Res.string.cfgcat_journey_info
    },
)

@Composable
fun ServerConfigParameter.labelText(): String = PARAMETER_TEXT[key]?.let { stringResource(it.first) } ?: label

@Composable
fun ServerConfigParameter.descriptionText(): String = PARAMETER_TEXT[key]?.let { stringResource(it.second) } ?: description

/** The label of one of a choice parameter's options; [fallback] when there is no resource for it. */
@Composable
fun ServerConfigParameter.optionLabelText(value: String, fallback: String): String {
    val res = when {
        key == ServerConfigParameters.KEY_PRIORITY -> PRIORITY_OPTIONS[value]
        key.startsWith("journeypermission_") -> JOURNEY_OPTIONS[value]
        else -> null
    }
    return res?.let { stringResource(it) } ?: fallback
}

/** The choice options with localized labels, in their order. */
@Composable
fun ServerConfigParameter.localizedOptions(type: ServerConfigValueType.Choice): List<Pair<String, String>> =
    type.options.map { (value, label) -> value to optionLabelText(value, label) }

/** The text shown for [value]: an option's label, On/Off, or the value itself. */
@Composable
fun ServerConfigParameter.displayValueText(value: String): String = when (val t = type) {
    is ServerConfigValueType.Choice -> t.options.firstOrNull { it.first == value }
        ?.let { stringResource(Res.string.cfgval_option, optionLabelText(it.first, it.second), value) }
        ?: value
    ServerConfigValueType.Bool -> stringResource(if (value == "1") Res.string.cfgval_on else Res.string.cfgval_off)
    else -> value.ifEmpty { stringResource(Res.string.cfgval_empty) }
}

@Composable
fun ServerConfigValueIssue.text(): String = when (this) {
    ServerConfigValueIssue.NotANumber -> stringResource(Res.string.cfgerr_not_a_number)
    is ServerConfigValueIssue.OutOfRange -> stringResource(Res.string.cfgerr_out_of_range, min, max)
    ServerConfigValueIssue.NotABool -> stringResource(Res.string.cfgerr_not_bool)
    ServerConfigValueIssue.NotAnOption -> stringResource(Res.string.cfgerr_not_an_option)
    ServerConfigValueIssue.Empty -> stringResource(Res.string.cfgerr_empty)
    is ServerConfigValueIssue.TooLong -> stringResource(Res.string.cfgerr_too_long, maxLength)
    ServerConfigValueIssue.MultiLine -> stringResource(Res.string.cfgerr_multiline)
}
