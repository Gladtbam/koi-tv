package io.github.gladtbam.koi.core.telemetry

import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.protocol.Mechanism
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryStackFrame
import io.sentry.protocol.SentryStackTrace
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Date

/**
 * 没开错误报告时记在电视上的一次崩溃。只记异常和调用栈，等用户决定发不发；发的时候再转成 Sentry 的事件。
 * [exceptions] 从最外层的异常到最里层的原因。
 */
@Serializable
internal data class CrashRecord(
    val timeMillis: Long,
    val thread: String,
    val exceptions: List<ExceptionRecord>,
) {

    /** 显示给用户看的一句话：最外层的异常和信息，已经去掉网址和令牌。 */
    fun summary(): String {
        val outer = exceptions.firstOrNull() ?: return ""
        val value = ReportScrubber.text(outer.value)?.takeIf { it.isNotBlank() }
        val text = if (value == null) outer.type else "${outer.type}: $value"
        return if (text.length <= MAX_SUMMARY) text else text.take(MAX_SUMMARY - 1) + "…"
    }

    /** Sentry 的事件：异常从最里层的原因排到最外层，调用栈从最早的调用排到出错的地方。 */
    fun toSentryEvent(): SentryEvent = SentryEvent(Date(timeMillis)).apply {
        level = SentryLevel.FATAL
        exceptions = this@CrashRecord.exceptions.asReversed().map { record ->
            SentryException().apply {
                type = record.type
                module = record.module
                value = record.value
                stacktrace = SentryStackTrace(record.frames.asReversed().map { it.toSentryFrame() })
                mechanism = Mechanism().apply {
                    type = "UncaughtExceptionHandler"
                    isHandled = false
                }
            }
        }
        setTag("thread", thread)
        // 区别于开着错误报告时 Sentry 直接发的：这一份是下次打开时用户同意后才发的
        setTag("report", "deferred")
    }

    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        private const val MAX_CAUSES = 10
        private const val MAX_FRAMES = 128
        private const val MAX_SUMMARY = 240
        private const val APP_PACKAGE = "io.github.gladtbam.koi"

        private val JSON = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String): CrashRecord? = runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull()

        fun of(error: Throwable, thread: String, timeMillis: Long): CrashRecord {
            val chain = generateSequence(error) { current -> current.cause?.takeIf { it !== current } }
                .take(MAX_CAUSES)
                .toList()
            return CrashRecord(
                timeMillis = timeMillis,
                thread = thread,
                exceptions = chain.map { throwable ->
                    val type = throwable.javaClass
                    ExceptionRecord(
                        type = type.simpleName.ifEmpty { type.name },
                        module = type.`package`?.name,
                        value = throwable.message,
                        frames = throwable.stackTrace.take(MAX_FRAMES).map { frame ->
                            FrameRecord(
                                module = frame.className,
                                function = frame.methodName,
                                filename = frame.fileName,
                                lineno = frame.lineNumber.takeIf { it >= 0 },
                                native = frame.isNativeMethod,
                            )
                        },
                    )
                },
            )
        }

        private fun FrameRecord.toSentryFrame() = SentryStackFrame().apply {
            module = this@toSentryFrame.module
            function = this@toSentryFrame.function
            filename = this@toSentryFrame.filename
            lineno = this@toSentryFrame.lineno
            isNative = native
            isInApp = this@toSentryFrame.module?.startsWith(APP_PACKAGE) == true
        }
    }
}

@Serializable
internal data class ExceptionRecord(
    val type: String,
    val module: String?,
    val value: String?,
    /** 从出错的地方往外，和 Java 的调用栈一样。 */
    val frames: List<FrameRecord>,
)

@Serializable
internal data class FrameRecord(
    val module: String?,
    val function: String,
    val filename: String?,
    val lineno: Int?,
    val native: Boolean = false,
)
