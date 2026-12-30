package io.github.gladtbam.koi.feature.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.IconButton
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import kotlinx.coroutines.launch

/** 打开系统的语音输入，说完把文字交给 [onSpoken]。没有语音输入的盒子上为 null。 */
@Composable
internal fun rememberVoiceSearch(onSpoken: (String) -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val voicePrompt = stringResource(R.string.search_voice_prompt)
    val voiceIntent = remember(voicePrompt) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    // Android 11 起要在清单的 <queries> 里声明，才查得到别的应用
    val voiceAvailable = remember(voiceIntent) { voiceIntent.resolveActivity(context.packageManager) != null }
    val currentOnSpoken by rememberUpdatedState(onSpoken)
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (result.resultCode == Activity.RESULT_OK && !spoken.isNullOrEmpty()) {
            currentOnSpoken(spoken)
        }
    }
    if (!voiceAvailable) return null
    return {
        try {
            voiceLauncher.launch(voiceIntent)
        } catch (_: ActivityNotFoundException) {
            // 语音输入在页面打开后被卸载或停用了，按了没反应就是
        }
    }
}

@Composable
internal fun VoiceButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(VoiceButtonSize)
            .onFocusChanged { focused = it.isFocused },
    ) {
        KoiIcon(icon = KoiIcons.Mic, contentDescription = stringResource(R.string.search_voice), filled = focused)
    }
}

/** 和输入框的框一样高：上下各 12dp 内边距加一行 24sp 的文字。 */
private val VoiceButtonSize = 48.dp
