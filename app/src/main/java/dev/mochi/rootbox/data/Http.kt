package dev.mochi.rootbox.data

import dev.mochi.rootbox.core.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 用户主动取消下载：不算网络失败，不写错误日志。 */
class DownloadCancelledException : Exception("下载已取消")

object Http {

    private const val USER_AGENT = "RootToolbox/${dev.mochi.rootbox.BuildConfig.VERSION_NAME} (Android; root toolbox)"

    /** 默认上限：索引 / JSON / keybox 都远小于此；大文件（模块 zip）由调用方显式放宽。 */
    const val DEFAULT_MAX_BYTES = 8L * 1024 * 1024

    /**
     * 只允许 HTTPS。第三方 updateJson 若给出 `http://` 地址，直接拒绝而不是让系统静默失败，
     * 避免中间人替换 keybox / 模块内容。
     */
    private fun checkedUrl(raw: String): URL {
        val url = URL(raw)
        require(url.protocol.equals("https", true)) {
            "只允许 https 地址，已拒绝 ${url.protocol}://${url.host}"
        }
        return url
    }

    suspend fun getText(url: String, maxBytes: Long = DEFAULT_MAX_BYTES): String =
        String(getBytes(url, maxBytes), Charsets.UTF_8)

    suspend fun getBytes(
        url: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        /** 放在最后，保持 `getBytes(url) { read, total -> ... }` 的尾随 lambda 写法可用。 */
        onProgress: ((read: Long, total: Long) -> Unit)? = null,
    ): ByteArray = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        var completionHandle: kotlinx.coroutines.DisposableHandle? = null
        try {
            connection = (checkedUrl(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json, application/xml, text/plain, */*")
            }
            // cancel 时断开连接，避免阻塞的 read 一直等到超时。
            completionHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) runCatching { connection?.disconnect() }
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val errorBody = connection.errorStream?.readBytes()?.toString(Charsets.UTF_8)?.take(180).orEmpty()
                throw HttpException("HTTP $code ${connection.responseMessage.orEmpty()}".trim() + if (errorBody.isNotBlank()) " | $errorBody" else "")
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1L
            // 响应头先拦一道；同时避免 total 超过 Int.MAX 时 (toInt) 溢出成负数。
            if (total > maxBytes) {
                throw HttpException("响应过大（$total 字节，上限 $maxBytes），已中止")
            }
            val initialSize = if (total in 1..Int.MAX_VALUE.toLong()) total.toInt() else 16 * 1024
            val output = ByteArrayOutputStream(initialSize)
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                var readTotal = 0L
                var lastReportAt = 0L
                var lastReported = -1L
                while (true) {
                    // 用户取消时协程不再 active；抛专用异常，不记网络失败日志。
                    val job = currentCoroutineContext()[kotlinx.coroutines.Job]
                    if (job?.isActive == false) throw DownloadCancelledException()
                    val read = try {
                        input.read(buffer)
                    } catch (t: Throwable) {
                        // cancel 会 disconnect 连接让阻塞的 read 立即返回，这里同样归类为取消。
                        if (currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false) {
                            throw DownloadCancelledException()
                        }
                        throw t
                    }
                    if (read < 0) {
                        // 结束前补一次最终值，保证进度条能走到 100%。
                        if (onProgress != null && lastReported != readTotal) {
                            onProgress.invoke(readTotal, total)
                        }
                        break
                    }
                    readTotal += read
                    // 没有 Content-Length 的响应也要在读取过程中拦住，防止无限流把内存吃爆。
                    if (readTotal > maxBytes) {
                        throw HttpException("响应超过 $maxBytes 字节上限，已中止")
                    }
                    output.write(buffer, 0, read)
                    // 每 16KB 回调一次太密（50MB ≈ 3000 次，每次都驱动界面重组），限制到 5 次/秒。
                    if (onProgress != null) {
                        val now = System.currentTimeMillis()
                        if (now - lastReportAt >= 200) {
                            lastReportAt = now
                            lastReported = readTotal
                            onProgress.invoke(readTotal, total)
                        }
                    }
                }
            }
            val bytes = output.toByteArray()
            DiagLog.info("http", "GET $url -> ${bytes.size}B")
            bytes
        } catch (t: DownloadCancelledException) {
            throw t
        } catch (t: CancellationException) {
            throw t
        } catch (t: Throwable) {
            DiagLog.error("http", "GET $url 失败", t)
            throw t
        } finally {
            completionHandle?.dispose()
            connection?.disconnect()
        }
    }

    /**
     * POSTs [body] as JSON and returns the response text.
     *
     * The body is **never** written to the diagnostics log, so callers can safely post sensitive
     * payloads (tokens, certificates) without them ending up in the in-memory report.
     */
    suspend fun postJson(
        url: String,
        body: ByteArray,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 30_000,
    ): String = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (checkedUrl(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = timeoutMs
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
            }
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
            DiagLog.info("http", "POST ${URL(url).host} -> HTTP $code (${body.size}B 已省略)")
            if (code !in 200..299) {
                throw HttpException("HTTP $code ${connection.responseMessage.orEmpty()}".trim() + if (text.isNotBlank()) " | ${text.take(180)}" else "")
            }
            text
        } catch (t: Throwable) {
            DiagLog.error("http", "POST ${runCatching { URL(url).host }.getOrDefault("?")} 失败: ${t.javaClass.simpleName}: ${t.message}")
            throw t
        } finally {
            connection?.disconnect()
        }
    }

    class HttpException(message: String) : Exception(message)
}
