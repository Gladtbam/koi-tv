package io.github.gladtbam.koi.core.telemetry

/**
 * 错误报告发到哪里、怎么标记，由 app 在构建时决定。
 *
 * @property dsn 开发者部署的 GlitchTip 项目的 DSN；为空时这个安装包不发报告，也不询问用户
 * @property environment 正式版为 release，调试版为 debug
 * @property tags 每份报告都带的标签，比如安装包类型和构建的提交号
 */
data class TelemetryConfig(
    val dsn: String,
    val environment: String,
    val tags: Map<String, String> = emptyMap(),
)
