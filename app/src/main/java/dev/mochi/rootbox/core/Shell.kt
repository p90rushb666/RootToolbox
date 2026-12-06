package dev.mochi.rootbox.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

data class ShellResult(
    val code: Int,
    val out: String,
    val err: String,
    val timedOut: Boolean = false,
    /** 输出超过内部上限被截断：调用方必须把它当作「数据不完整」处理，不能照常解析。 */
    val truncated: Boolean = false,
) {
    val ok: Boolean get() = code == 0 && !timedOut

    fun brief(): String = buildString {
        append("exit=").append(code)
        if (timedOut) append(" (timeout)")
        if (truncated) append(" (truncated)")
        if (out.isNotBlank()) append(" | out=").append(out.trim().take(400))
        if (err.isNotBlank()) append(" | err=").append(err.trim().take(400))
    }
}

/**
 * Thin wrapper around `su -c`. Every privileged read/write in the app goes through here so the
 * diagnostics page sees exactly what the device answered.
 */
object Shell {

    const val DEFAULT_TIMEOUT_MS = 20_000L

    /** 单次命令最多保留多少输出；超过部分丢弃，避免 `cat` 大文件/异常脚本把内存吃满。 */
    private const val MAX_OUTPUT_BYTES = 8 * 1024 * 1024

    /**
     * @param sensitive 命令输出可能含私钥 / 证书等敏感内容时传 true：
     *   日志只记录退出码、耗时与输出长度，**绝不记录输出正文**。
     */
    suspend fun su(
        script: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        sensitive: Boolean = false,
    ): ShellResult = exec(arrayOf("su", "-c", script), timeoutMs, sensitive)

    suspend fun exec(
        command: Array<String>,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        sensitive: Boolean = false,
    ): ShellResult =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            val result = try {
                val process = ProcessBuilder(*command)
                    .redirectErrorStream(false)
                    .start()
                process.outputStream.close()

                val outStream = Drainer(process.inputStream)
                val errStream = Drainer(process.errorStream)
                outStream.start()
                errStream.start()

                val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
                if (!finished) {
                    process.destroy()
                    if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
                }
                outStream.join(2_000)
                errStream.join(2_000)
                ShellResult(
                    code = if (finished) process.exitValue() else -1,
                    out = outStream.text(),
                    err = errStream.text(),
                    timedOut = !finished,
                    truncated = outStream.truncated || errStream.truncated,
                )
            } catch (t: Throwable) {
                ShellResult(code = -2, out = "", err = "${t.javaClass.simpleName}: ${t.message}")
            }
            val summary = if (sensitive) {
                // 敏感命令只记「跑了什么、成没成、多大」，正文一个字都不进日志。
                "${command.firstOrNull() ?: "?"} (sensitive) -> exit=${result.code}" +
                    (if (result.timedOut) " (timeout)" else "") +
                    " | out=${result.out.length}B err=${result.err.length}B"
            } else {
                "${command.firstOrNull() ?: "?"} -> ${result.brief()}"
            } + " (${System.currentTimeMillis() - started}ms)"
            // 命令失败（退出码非 0 / 超时 / 无法启动）要记 error，否则诊断页里一片 info 看不到问题。
            if (result.ok) DiagLog.info("shell", summary) else DiagLog.error("shell", summary)
            result
        }

    /**
     * Streams [bytes] into [path] as root. Writing through stdin keeps the XML out of any shell
     * quoting rules, which matters because keybox.xml contains `$`, quotes and newlines.
     */
    suspend fun suWrite(path: String, bytes: ByteArray): ShellResult = withContext(Dispatchers.IO) {
        val quoted = shQuote(path)
        val result = try {
            val process = ProcessBuilder("su", "-c", "cat > $quoted").start()
            val errStream = Drainer(process.errorStream)
            val outStream = Drainer(process.inputStream)
            errStream.start()
            outStream.start()
            process.outputStream.use { it.write(bytes); it.flush() }
            val finished = process.waitFor(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroy()
                process.destroyForcibly()
            }
            outStream.join(2_000)
            errStream.join(2_000)
            ShellResult(
                code = if (finished) process.exitValue() else -1,
                out = outStream.text(),
                err = errStream.text(),
                timedOut = !finished,
                truncated = outStream.truncated || errStream.truncated,
            )
        } catch (t: Throwable) {
            ShellResult(code = -2, out = "", err = "${t.javaClass.simpleName}: ${t.message}")
        }
        DiagLog.info("shell", "write ${bytes.size}B -> $path ${result.brief()}")
        result
    }

    private class Drainer(private val input: InputStream) : Thread() {
        private val buffer = ByteArrayOutputStream()

        /** 输出被截断过（超过上限），由调用方决定要不要标记。 */
        @Volatile
        var truncated: Boolean = false
            private set

        init {
            isDaemon = true
        }

        override fun run() {
            try {
                input.use { stream ->
                    val chunk = ByteArray(8 * 1024)
                    while (true) {
                        val read = stream.read(chunk)
                        if (read < 0) break
                        synchronized(buffer) {
                            // 上限只防异常大输出，正常 keybox / 模块列表远小于这个值。
                            val room = MAX_OUTPUT_BYTES - buffer.size()
                            if (room <= 0) {
                                truncated = true
                            } else {
                                buffer.write(chunk, 0, minOf(read, room))
                                if (read > room) truncated = true
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                // A failed read only costs log detail.
            }
        }

        fun text(): String = synchronized(buffer) { buffer.toString("UTF-8") }
    }
}

/** Quotes a path or value for a `sh -c` command line. */
internal fun shQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
