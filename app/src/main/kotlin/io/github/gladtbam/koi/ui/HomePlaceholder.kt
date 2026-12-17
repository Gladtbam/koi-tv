package io.github.gladtbam.koi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.player.engine.DeviceTier

/** 骨架阶段的占位首页，之后换成服务器连接和媒体库首页。 */
@Composable
fun HomePlaceholder(versionName: String, deviceTier: DeviceTier, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            // 电视安全区：四周约留 5%
            modifier = Modifier.padding(horizontal = 48.dp, vertical = 27.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Koi", style = MaterialTheme.typography.headlineLarge)
            Text(
                text = "$versionName · 设备档位：${deviceTier.label}",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val DeviceTier.label: String
    get() = when (this) {
        DeviceTier.HIGH -> "高"
        DeviceTier.MID -> "中"
        DeviceTier.LOW -> "低"
    }

@Preview(device = "id:tv_1080p")
@Composable
private fun HomePlaceholderPreview() {
    KoiTheme {
        HomePlaceholder(versionName = "0.1.0-dev", deviceTier = DeviceTier.MID)
    }
}
