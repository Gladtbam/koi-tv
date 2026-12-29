package io.github.gladtbam.koi.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.ItemImage
import java.text.BreakIterator

/**
 * 账号的头像，圆形。没设头像、还没加载出来或者加载失败时，显示名字的首字。
 * 旁边总写着账号的名字，所以读屏时跳过。颜色跟着所在的行走，获得焦点时也看得清。
 */
@Composable
fun AccountAvatar(userName: String, image: ItemImage?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(LocalContentColor.current.copy(alpha = BackgroundAlpha))
            .notSpoken(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initialOf(userName),
            // 字的大小跟着圆走，不跟文字样式
            style = LocalTextStyle.current
                .copy(fontSize = with(LocalDensity.current) { (size * INITIAL_SHARE).toSp() }),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        if (image != null) NetworkImage(image = image, modifier = Modifier.fillMaxSize())
    }
}

/** 名字的第一个字，字母用大写。表情之类由几个字符组成的算一个字。 */
internal fun initialOf(userName: String): String {
    val name = userName.trim()
    val characters = BreakIterator.getCharacterInstance().apply { setText(name) }
    val end = characters.next()
    return if (end == BreakIterator.DONE) "" else name.substring(0, end).uppercase()
}

private const val BackgroundAlpha = 0.14f
private const val INITIAL_SHARE = 0.45f

@Preview
@Composable
private fun AccountAvatarPreview() {
    KoiTheme {
        Surface { AccountAvatar(userName = "koi", image = null, size = 56.dp) }
    }
}
