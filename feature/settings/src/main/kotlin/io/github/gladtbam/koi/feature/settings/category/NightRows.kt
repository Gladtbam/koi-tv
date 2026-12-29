package io.github.gladtbam.koi.feature.settings.category

import android.content.Context
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.NightSchedule
import io.github.gladtbam.koi.core.model.PictureBrightness
import io.github.gladtbam.koi.core.ui.ChoiceSettingRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.feature.settings.R
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/** “夜间自动调整”的几行：开没开，开着时从几点到几点、调到多暗、要不要打开夜间模式。 */
internal fun LazyListScope.nightRows(
    night: NightSchedule,
    onChange: ((NightSchedule) -> NightSchedule) -> Unit,
    focusMemory: FocusMemory,
) {
    item(key = "nightSchedule") {
        SwitchSettingRow(
            title = stringResource(R.string.settings_night_schedule),
            detail = stringResource(R.string.settings_night_schedule_detail),
            checked = night.enabled,
            onChange = { enabled -> onChange { it.copy(enabled = enabled) } },
            modifier = Modifier.settingRow(focusMemory, "nightSchedule"),
        )
    }
    if (!night.enabled) return
    item(key = "nightStart") {
        HourSettingRow(
            title = stringResource(R.string.settings_night_start),
            hours = NightSchedule.STARTS,
            selected = night.startHour,
            onSelect = { hour -> onChange { it.copy(startHour = hour) } },
            modifier = Modifier.settingRow(focusMemory, "nightStart"),
        )
    }
    item(key = "nightEnd") {
        HourSettingRow(
            title = stringResource(R.string.settings_night_end),
            hours = NightSchedule.ENDS,
            selected = night.endHour,
            onSelect = { hour -> onChange { it.copy(endHour = hour) } },
            modifier = Modifier.settingRow(focusMemory, "nightEnd"),
        )
    }
    item(key = "nightBrightness") {
        ChoiceSettingRow(
            title = stringResource(R.string.settings_night_brightness),
            value = brightnessText(night.brightnessPercent),
            options = BRIGHTNESS_OPTIONS,
            isSelected = { it == night.brightnessPercent },
            label = { brightnessText(it) },
            onSelect = { percent -> onChange { it.copy(brightnessPercent = percent) } },
            modifier = Modifier.settingRow(focusMemory, "nightBrightness"),
        )
    }
    item(key = "nightSound") {
        SwitchSettingRow(
            title = stringResource(R.string.settings_night_sound),
            detail = stringResource(R.string.settings_night_sound_detail),
            checked = night.nightMode,
            onChange = { enabled -> onChange { it.copy(nightMode = enabled) } },
            modifier = Modifier.settingRow(focusMemory, "nightSound"),
        )
    }
}

private val BRIGHTNESS_OPTIONS: List<Int> =
    (PictureBrightness.DEFAULT_PERCENT downTo PictureBrightness.MIN_PERCENT step PictureBrightness.STEP_PERCENT)
        .toList()

@Composable
private fun brightnessText(percent: Int): String = if (percent == PictureBrightness.DEFAULT_PERCENT) {
    stringResource(R.string.settings_night_brightness_off)
} else {
    percentText(percent)
}

private fun percentText(percent: Int): String = NumberFormat.getPercentInstance().format(percent / 100.0)

/** 选几点。 */
@Composable
internal fun HourSettingRow(
    title: String,
    hours: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    ChoiceSettingRow(
        title = title,
        value = hourText(context, selected),
        options = hours,
        isSelected = { it == selected },
        label = { hourText(context, it) },
        onSelect = onSelect,
        modifier = modifier,
    )
}

/** 按系统的 12 或 24 小时制写，如“7:00”。 */
private fun hourText(context: Context, hour: Int): String =
    clockFormat(context).format(Date.from(LocalDate.now().atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant()))
