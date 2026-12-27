package io.github.gladtbam.koi.feature.settings.category

import android.content.Context
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeMode
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeSettings
import io.github.gladtbam.koi.core.designsystem.theme.KoiThemeStyle
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.feature.settings.R
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * 主题的几行：要不要切换，用哪一套，会切换时浅色和深色各用哪一套、白天从几点到几点。
 * 选了马上换，不用重建页面；整页会重新挂到新的主题下，焦点由页面放回原处。
 */
internal fun LazyListScope.themeRows(
    theme: KoiThemeSettings,
    onChange: ((KoiThemeSettings) -> KoiThemeSettings) -> Unit,
    focusMemory: FocusMemory,
) {
    item(key = "themeMode") {
        OptionSettingRow(
            title = stringResource(R.string.settings_theme_mode),
            options = KoiThemeMode.entries,
            selected = theme.mode,
            text = ::themeModeText,
            onSelect = { mode -> onChange { it.copy(mode = mode) } },
            modifier = Modifier.settingRow(focusMemory, "themeMode"),
            panelDescription = stringResource(R.string.settings_theme_description),
        )
    }
    if (theme.mode == KoiThemeMode.FIXED) {
        item(key = "theme") {
            OptionSettingRow(
                title = stringResource(R.string.settings_theme),
                options = KoiThemeStyle.entries,
                selected = theme.fixed,
                text = { style -> themeName(style) to themeDetail(style) },
                onSelect = { style -> onChange { it.copy(fixed = style) } },
                modifier = Modifier.settingRow(focusMemory, "theme"),
                panelDescription = stringResource(R.string.settings_theme_description),
            )
        }
        return
    }
    item(key = "lightTheme") {
        OptionSettingRow(
            title = stringResource(R.string.settings_theme_light),
            options = KoiThemeStyle.LIGHT,
            selected = theme.light,
            text = { themeName(it) to null },
            onSelect = { style -> onChange { it.copy(lightChoice = style) } },
            modifier = Modifier.settingRow(focusMemory, "lightTheme"),
        )
    }
    item(key = "darkTheme") {
        OptionSettingRow(
            title = stringResource(R.string.settings_theme_dark),
            options = KoiThemeStyle.DARK,
            selected = theme.dark,
            text = { style -> themeName(style) to themeDetail(style).takeIf { style == KoiThemeStyle.BLACK } },
            onSelect = { style -> onChange { it.copy(darkChoice = style) } },
            modifier = Modifier.settingRow(focusMemory, "darkTheme"),
            panelDescription = stringResource(R.string.settings_theme_description),
        )
    }
    if (theme.mode != KoiThemeMode.BY_TIME) return
    item(key = "dayStart") {
        HourSettingRow(
            title = stringResource(R.string.settings_theme_day_start),
            hours = KoiThemeSettings.DAY_STARTS,
            selected = theme.dayStartHour,
            onSelect = { hour -> onChange { it.copy(dayStartHour = hour) } },
            modifier = Modifier.settingRow(focusMemory, "dayStart"),
        )
    }
    item(key = "dayEnd") {
        HourSettingRow(
            title = stringResource(R.string.settings_theme_day_end),
            hours = KoiThemeSettings.DAY_ENDS,
            selected = theme.dayEndHour,
            onSelect = { hour -> onChange { it.copy(dayEndHour = hour) } },
            modifier = Modifier.settingRow(focusMemory, "dayEnd"),
        )
    }
}

@Composable
private fun HourSettingRow(title: String, hours: IntRange, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    ChoiceSettingRow(
        title = title,
        value = hourText(context, selected),
        options = hours.toList(),
        isSelected = { it == selected },
        label = { hourText(context, it) },
        onSelect = onSelect,
        modifier = modifier,
    )
}

/** 按系统的 12 或 24 小时制写，如“7:00”。 */
private fun hourText(context: Context, hour: Int): String =
    clockFormat(context).format(Date.from(LocalDate.now().atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant()))

private fun themeModeText(mode: KoiThemeMode): Pair<Int, Int?> = when (mode) {
    KoiThemeMode.FIXED -> R.string.settings_theme_mode_fixed to null
    KoiThemeMode.BY_TIME -> R.string.settings_theme_mode_time to R.string.settings_theme_mode_time_detail
    KoiThemeMode.SYSTEM -> R.string.settings_theme_mode_system to R.string.settings_theme_mode_system_detail
}

private fun themeName(style: KoiThemeStyle): Int = when (style) {
    KoiThemeStyle.BLUE -> R.string.theme_blue
    KoiThemeStyle.KOI_RED -> R.string.theme_koi_red
    KoiThemeStyle.MATCHA -> R.string.theme_matcha
    KoiThemeStyle.LAVENDER -> R.string.theme_lavender
    KoiThemeStyle.BLACK -> R.string.theme_black
    KoiThemeStyle.SKY -> R.string.theme_sky
    KoiThemeStyle.CREAM -> R.string.theme_cream
    KoiThemeStyle.MINT -> R.string.theme_mint
    KoiThemeStyle.SAKURA -> R.string.theme_sakura
}

private fun themeDetail(style: KoiThemeStyle): Int? = when {
    style == KoiThemeStyle.BLUE -> R.string.theme_blue_detail
    style == KoiThemeStyle.BLACK -> R.string.theme_black_detail
    style.isLight -> R.string.theme_light_detail
    else -> null
}
