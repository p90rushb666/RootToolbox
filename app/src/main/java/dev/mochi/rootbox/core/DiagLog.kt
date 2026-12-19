package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel { INFO, WARN, ERROR }

data class LogEntry(
    val time: Long,
    val level: LogLevel,
    val scope: String,
    val message: String,
) {
    fun format(): String = "${DiagLog.clock(time)} ${level.name.padEnd(5)} [$scope] $message"
}

/**
 * In-memory diagnostic ring buffer. Every root, network and file operation reports here so the
 * diagnostics page can export a single copyable report.
 */
object DiagLog {

    private const val MAX_ENTRIES = 600

    /**
     * 日志脱敏兜底。
     *
     * 正常情况下 [Shell] 的敏感命令不会把输出写进日志；这一层是防「将来有人新增了读 keybox
     * 的命令却忘了标记 sensitive」——只要正文里出现私钥块或超长 base64，落日志前一律打码。
     * 这样即使日志被复制/落盘，也不会把 keybox 私钥带出去。
     */
    private val privateKeyBlock =
        Regex("""(<PrivateKey[^>]*>)[\s\S]*?(</PrivateKey>)""", RegexOption.IGNORE_CASE)

    /** 80 字符以上的连续 base64：私钥、证书、长 token 都属于这一类。 */
    private val longBase64 = Regex("""[A-Za-z0-9+/]{80,}={0,2}""")

    /**
     * 按 64 / 76 列折行的 base64 块：每行 40+ 个 base64 字符且连续多行。
     * 单行 80+ 的 [longBase64] 匹配不到折行后的证书 / 私钥 —— 必须整块打码。
     */
    private val foldedBase64 = Regex("""(?:[A-Za-z0-9+/]{40,}\r?\n){1,}[A-Za-z0-9+/]{16,}={0,2}""")

    fun redact(text: String): String = text
        .replace(privateKeyBlock) { m ->
            "${m.groupValues[1]}[REDACTED]${m.groupValues[2]}"
        }
        .replace(foldedBase64, "[REDACTED]")
        .replace(longBase64, "[REDACTED]")

    private val lock = Any()
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    private val clockFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun clock(time: Long): String = synchronized(clockFormat) { clockFormat.format(Date(time)) }

    fun info(scope: String, message: String) = append(LogLevel.INFO, scope, message)

    fun warn(scope: String, message: String) = append(LogLevel.WARN, scope, message)

    fun error(scope: String, message: String, throwable: Throwable? = null) {
        val detail = if (throwable == null) {
            message
        } else {
            // 错误日志保留前几层堆栈（完整栈太长会挤掉环形缓冲区里的其它记录）。
            val frames = throwable.stackTrace.take(6).joinToString(" | ") { frame ->
                "at ${frame.className}.${frame.methodName}(${frame.fileName ?: "?"}:${frame.lineNumber})"
            }
            buildString {
                append(message).append(" | ").append(throwable.javaClass.simpleName).append(": ").append(throwable.message)
                if (frames.isNotBlank()) append("\n").append(frames)
            }
        }
        append(LogLevel.ERROR, scope, detail)
    }

    private fun append(level: LogLevel, scope: String, message: String) {
        // 所有日志在入库前统一脱敏：内存里不存敏感内容，复制/崩溃落盘时也就不会泄露。
        val entry = LogEntry(System.currentTimeMillis(), level, scope, redact(message))
        synchronized(lock) {
            val current = _entries.value
            _entries.value = if (current.size >= MAX_ENTRIES) {
                current.subList(current.size - MAX_ENTRIES + 1, current.size) + entry
            } else {
                current + entry
            }
        }
    }

    fun clear() {
        synchronized(lock) { _entries.value = emptyList() }
    }

    fun dump(header: String): String = buildString {
        appendLine(header)
        appendLine("=".repeat(48))
        val snapshot = _entries.value
        if (snapshot.isEmpty()) {
            appendLine(T("(无日志)"))
        } else {
            snapshot.forEach { appendLine(it.format()) }
        }
    }
}
