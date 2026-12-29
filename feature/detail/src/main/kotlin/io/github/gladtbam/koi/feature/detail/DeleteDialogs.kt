package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.RefuseRemoteInput
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.PromptDialog
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.seriesTitle
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.workTitle

/**
 * 详情页的“删除”按钮和它的两次确认，删掉后调 [onDeleted]。账号没有删除权限时不显示。
 * 焦点每次都先在“取消”上，连着按确认键不会删掉。
 */
@Composable
internal fun DeleteButton(
    detail: ItemDetail,
    onDeleted: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DeleteViewModel = hiltViewModel(),
) {
    if (!detail.canDelete) return
    val step by viewModel.step.collectAsStateWithLifecycle()
    OutlinedButton(onClick = {
        viewModel.ask(detail.item.id)
    }, modifier = modifier) { Text(stringResource(R.string.detail_delete)) }
    LaunchedEffect(step) { if (step == DeleteStep.Deleted) onDeleted() }
    step?.let {
        DeleteDialog(
            step = it,
            detail = detail,
            onConfirmOnce = viewModel::confirmOnce,
            onConfirmTwice = { viewModel.confirmTwice(detail.item.id) },
            onDismiss = viewModel::dismiss,
        )
    }
}

@Composable
private fun DeleteDialog(
    step: DeleteStep,
    detail: ItemDetail,
    onConfirmOnce: () -> Unit,
    onConfirmTwice: () -> Unit,
    onDismiss: () -> Unit,
) {
    val name = fullName(detail.item)
    when (step) {
        is DeleteStep.Asking -> ConfirmPrompt(
            title = stringResource(R.string.detail_delete_title, name),
            body = whatIsDeleted(detail, step.paths),
            onDismiss = onDismiss,
            confirm = R.string.detail_delete_continue to onConfirmOnce,
        )
        // 换一个新的对话框，焦点重新放到“取消”上
        DeleteStep.Confirming -> key(step) {
            ConfirmPrompt(
                title = stringResource(R.string.detail_delete_confirm_title),
                body = stringResource(R.string.detail_delete_confirm_body, name),
                onDismiss = onDismiss,
                confirm = R.string.detail_delete_confirm to onConfirmTwice,
            )
        }
        DeleteStep.Deleting -> ConfirmPrompt(
            title = stringResource(R.string.detail_deleting),
            body = stringResource(R.string.detail_deleting_body),
            onDismiss = onDismiss,
        )
        DeleteStep.Failed -> ConfirmPrompt(
            title = stringResource(R.string.detail_delete_failed),
            body = stringResource(R.string.detail_delete_failed_body),
            onDismiss = onDismiss,
            dismissText = R.string.detail_delete_close,
        )
        DeleteStep.Deleted -> Unit
    }
}

/** 一步确认：[confirm] 是确认按钮的文字和动作，没有时只有关闭按钮；[dismissText] 为 null 时没有关闭按钮。 */
@Composable
internal fun ConfirmPrompt(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    confirm: Pair<Int, () -> Unit>? = null,
    dismissText: Int? = R.string.detail_delete_cancel.takeIf { confirm != null },
) {
    RefuseRemoteInput()
    PromptDialog(
        spoken = spokenList(title, body),
        onDismiss = onDismiss,
        maxWidth = 760.dp,
    ) { initialFocus: FocusRequester ->
        Text(text = title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (dismissText == null) return@PromptDialog
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onDismiss, modifier = Modifier.focusRequester(initialFocus)) {
                Text(stringResource(dismissText))
            }
            confirm?.let { (text, onConfirm) -> OutlinedButton(onClick = onConfirm) { Text(stringResource(text)) } }
        }
    }
}

/** 单集写上剧名和集号，免得删错。 */
@Composable
internal fun fullName(item: MediaItem): String = if (item.type == MediaType.EPISODE) {
    joinWithDot(listOfNotNull(seriesTitle(item), episodeCode(item), item.name))
} else {
    workTitle(item)
}

/**
 * 会删掉什么。服务器列出了文件时照着列；没列出时按服务器的规则说明：单集只删自己的文件，
 * 电影单独放在一个文件夹里时，整个文件夹都会删掉。
 */
@Composable
private fun whatIsDeleted(detail: ItemDetail, paths: List<String>): String {
    if (paths.isNotEmpty()) {
        val shown = paths.take(MAX_PATHS).joinToString("\n")
        val more = paths.size - MAX_PATHS
        val list = if (more > 0) {
            shown + "\n" + pluralStringResource(R.plurals.detail_delete_more_paths, more, more)
        } else {
            shown
        }
        return stringResource(R.string.detail_delete_paths) + "\n" + list
    }
    return stringResource(
        if (detail.item.type == MediaType.EPISODE) {
            R.string.detail_delete_episode_body
        } else {
            R.string.detail_delete_film_body
        },
    )
}

/** 列太多时放不下，剩下的只写数量。 */
private const val MAX_PATHS = 6
