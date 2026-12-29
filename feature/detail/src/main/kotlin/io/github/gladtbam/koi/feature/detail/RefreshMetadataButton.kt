package io.github.gladtbam.koi.feature.detail

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.ChoicePanel

/**
 * 详情页的“刷新资料”：从右侧弹出面板，选补全缺少的还是全部替换。后一种会覆盖手动改过的，再确认一次，焦点先在“取消”上。
 * 只给管理员显示；服务器自己去读，读好以后这一页在后台刷新。
 */
@Composable
internal fun RefreshMetadataButton(
    item: MediaItem,
    modifier: Modifier = Modifier,
    viewModel: RefreshMetadataViewModel = hiltViewModel(),
) {
    val available by viewModel.available.collectAsStateWithLifecycle()
    if (!available || item.type !in REFRESHABLE) return
    val step by viewModel.step.collectAsStateWithLifecycle()
    OutlinedButton(onClick = viewModel::ask, modifier = modifier) { Text(stringResource(R.string.detail_refresh)) }

    val context = LocalContext.current
    val acceptedText = stringResource(R.string.detail_refresh_accepted)
    val failedText = stringResource(R.string.detail_refresh_failed)
    LaunchedEffect(step) {
        val result = when (step) {
            RefreshStep.ACCEPTED -> acceptedText
            RefreshStep.FAILED -> failedText
            else -> return@LaunchedEffect
        }
        Toast.makeText(context, result, Toast.LENGTH_LONG).show()
        viewModel.dismiss()
    }
    when (step) {
        RefreshStep.CHOOSING -> {
            val fillText = stringResource(R.string.detail_refresh_fill)
            val fillDetail = stringResource(R.string.detail_refresh_fill_detail)
            val replaceText = stringResource(R.string.detail_refresh_replace)
            val replaceDetail = stringResource(R.string.detail_refresh_replace_detail)
            ChoicePanel(
                title = stringResource(R.string.detail_refresh),
                options = listOf(false, true),
                isSelected = { false },
                label = { replace -> if (replace) replaceText else fillText },
                optionDetail = { replace -> if (replace) replaceDetail else fillDetail },
                onSelect = { replace -> if (replace) viewModel.askReplaceAll() else viewModel.fillMissing(item) },
                onDismiss = viewModel::dismiss,
                // 选完就到下一步，面板自己会收起
                closeOnSelect = false,
                showSelection = false,
            )
        }
        RefreshStep.CONFIRMING_REPLACE -> ConfirmPrompt(
            title = stringResource(R.string.detail_refresh_confirm_title, fullName(item)),
            body = stringResource(
                if (item.type == MediaType.SERIES) {
                    R.string.detail_refresh_confirm_series_body
                } else {
                    R.string.detail_refresh_confirm_body
                },
            ),
            onDismiss = viewModel::dismiss,
            confirm = R.string.detail_refresh_confirm to { viewModel.replaceAll(item) },
        )
        else -> Unit
    }
}

private val REFRESHABLE = setOf(MediaType.MOVIE, MediaType.SERIES, MediaType.EPISODE)
