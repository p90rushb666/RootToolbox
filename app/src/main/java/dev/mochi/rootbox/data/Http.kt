package dev.mochi.rootbox.data

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import dev.mochi.rootbox.core.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 用户主动取消下载：不算网络失败，不写错误日志。 */
class DownloadCancelledException : Exception(T("下载已取消"))

object Http {

    private const val USER_AGENT = "RootToolbox/${dev.mochi.rootbox.BuildConfig.VERSION_NAME} (Android; root toolbox)"

    /** 默认上限：索引 / JSON / keybox 都远小于此；大文件（模块 zip）由调用方显式放宽。 */
    const val DEFAULT_MAX_BYTES = 8L * 1024 * 1024

    /** 整个请求（连接 + 重定向 + 读完响应体）的总时限：单次读超时拦不住「慢慢滴」的服务端。 */
    const val DEFAULT_TOTAL_TIMEOUT_MS = 120_000L

    /** 最多跟随多少次重定向；每一跳都会重新校验协议。 */
    private const val MAX_REDIRECTS = 5

    /** 错误响应体最多读多少字节（之前用 readBytes() 无上限整读，恶意/异常响应可以吃满内存）。 */
    private const val MAX_ERROR_BODY_BYTES = 4096

    /**
     * 只允许 HTTPS。第三方 updateJson 若给出 `http://` 地址，直接拒绝而不是让系统静默失败，
     * 避免中间人替换 keybox / 模块内容。
     */
    private fun checkedUrl(raw: String): URL {
        val url = URL(raw)
        require(url.protocol.equals("https", true)) {
            tf("只允许 https 地址，已拒绝 %s://%s", url.protocol, url.host)
        }
        return url
    }

    /**
     * 打开连接并**手动**跟随重定向。
     *
     * 不能用 `instanceFollowRedirects = true`：Android 的 HttpURLConnection 默认允许
     * `https → http` 的降级重定向，等于绕过 [checkedUrl] 的协议校验。这里每一跳都重新校验。
     */
    private fun openChecked(url: String): HttpURLConnection {
        var current = checkedUrl(url)
        var redirects = 0
        while (true) {
            val connection = (current.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json, application/xml, text/plain, */*")
            }
            val code = connection.responseCode
            if (code in 300..399 && code != HttpURLConnection.HTTP_NOT_MODIFIED) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw HttpException(tf("HTTP %s 但缺少 Location 头，已中止", code))
                }
                if (++redirects > MAX_REDIRECTS) {
                    throw HttpException(tf("重定向次数超过 %s，已中止（可能存在重定向循环）", MAX_REDIRECTS))
                }
                // URL(base, location)：location 为绝对地址时直接取，为相对地址时按 base 解析
                current = checkedUrl(URL(current, location).toString())
                continue
            }
            return connection
        }
    }

    /**
     * 读错误响应体并清洗：最多读 [MAX_ERROR_BODY_BYTES] 字节；
     * 过滤控制字符（服务端错误体里可能带终端转义序列等，原样拼进异常会显示成乱码/不可见字符）。
     */
    private fun readErrorBody(connection: HttpURLConnection): String {
        val stream = connection.errorStream ?: return ""
        val buf = ByteArray(MAX_ERROR_BODY_BYTES)
        val out = ByteArrayOutputStream()
        var total = 0
        try {
            stream.use { input ->
                while (total < buf.size) {
                    val n = input.read(buf, 0, buf.size - total)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                }
            }
        } catch (_: Throwable) {
            // 读不到错误体就只报状态码。
        }
        return out.toByteArray().toString(Charsets.UTF_8)
            .filter { it == '\n' || it == '\t' || it.code in 0x20..0x7E || it.code >= 0xA0 }
            .replace('\n', ' ')
            .trim()
            .take(180)
    }

    /** 组装可展示的 HTTP 错误文本：状态码 + 清洗过的状态短语 + 限长且去控制字符的响应体。 */
    private fun httpErrorText(connection: HttpURLConnection, code: Int): String {
        val reason = connection.responseMessage.orEmpty()
            .filter { it.code in 0x20..0x7E }
            .take(80)
        val body = readErrorBody(connection)
        val head = "HTTP $code${if (reason.isNotBlank()) " $reason" else ""}"
        return if (body.isNotBlank()) "$head | $body" else head
    }

    private suspend fun isCancelled(): Boolean =
        currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == false

    suspend fun getText(
        url: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        totalTimeoutMs: Long = DEFAULT_TOTAL_TIMEOUT_MS,
    ): String =
        String(getBytes(url, maxBytes, totalTimeoutMs), Charsets.UTF_8)

    suspend fun getBytes(
        url: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        /** 整个请求的总时限；单次读超时（30s）挡不住「慢慢滴」的响应。 */
        totalTimeoutMs: Long = DEFAULT_TOTAL_TIMEOUT_MS,
        /** 放在最后，保持 `getBytes(url) { read, total -> ... }` 的尾随 lambda 写法可用。 */
        onProgress: ((read: Long, total: Long) -> Unit)? = null,
    ): ByteArray = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        var completionHandle: kotlinx.coroutines.DisposableHandle? = null
        try {
            // 重定向交给 openChecked 逐跳处理并复检协议，不使用系统默认的自动跟随
            connection = openChecked(url)
            // cancel 时断开连接，避免阻塞的 read 一直等到超时。
            completionHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) runCatching { connection?.disconnect() }
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw HttpException(httpErrorText(connection, code))
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1L
            // 响应头先拦一道；同时避免 total 超过 Int.MAX 时 (toInt) 溢出成负数。
            if (total > maxBytes) {
                throw HttpException(tf("响应过大（%s 字节，上限 %s），已中止", total, maxBytes))
            }
            val startedAt = System.currentTimeMillis()
            val initialSize = if (total in 1..Int.MAX_VALUE.toLong()) total.toInt() else 16 * 1024
            val output = ByteArrayOutputStream(initialSize)
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                var readTotal = 0L
                var lastReportAt = 0L
                var lastReported = -1L
                while (true) {
                    // 用户取消时协程不再 active；抛专用异常，不记网络失败日志。
                    if (isCancelled()) throw DownloadCancelledException()
                    if (System.currentTimeMillis() - startedAt > totalTimeoutMs) {
                        throw HttpException(tf("请求超过总时限 %s 秒，已中止", totalTimeoutMs / 1000))
                    }
                    val read = try {
                        input.read(buffer)
                    } catch (t: Throwable) {
                        // cancel 会 disconnect 连接让阻塞的 read 立即返回，这里同样归类为取消。
                        if (isCancelled()) throw DownloadCancelledException()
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
                        throw HttpException(tf("响应超过 %s 字节上限，已中止", maxBytes))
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
     * 流式下载到文件，边读边写盘并增量计算 SHA-256 —— **不把整包放进内存**。
     *
     * 模块 zip 上限 256MB：原实现用 ByteArrayOutputStream（扩容翻倍）+ toByteArray（再复制一份），
     * 峰值内存可达两三倍包体，几十 MB 的包就可能 OOM；现在峰值只是一块 16KB 缓冲区。
     *
     * 先写 `<dest>.part`，读完整后再改名；失败或取消会把 .part 删掉，不留半成品。
     *
     * @return 下载内容的 SHA-256（小写十六进制）。
     */
    suspend fun downloadToFile(
        url: String,
        dest: File,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        totalTimeoutMs: Long = 30 * 60_000L,
        onProgress: ((read: Long, total: Long) -> Unit)? = null,
    ): String = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        var completionHandle: kotlinx.coroutines.DisposableHandle? = null
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        try {
            connection = openChecked(url)
            completionHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) runCatching { connection?.disconnect() }
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw HttpException(httpErrorText(connection, code))
            }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1L
            if (total > maxBytes) {
                throw HttpException(tf("响应过大（%s 字节，上限 %s），已中止", total, maxBytes))
            }
            val startedAt = System.currentTimeMillis()
            val digest = MessageDigest.getInstance("SHA-256")
            var readTotal = 0L
            var lastReportAt = 0L
            var lastReported = -1L
            connection.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        if (isCancelled()) throw DownloadCancelledException()
                        if (System.currentTimeMillis() - startedAt > totalTimeoutMs) {
                            throw HttpException(tf("下载超过总时限 %s 秒，已中止", totalTimeoutMs / 1000))
                        }
                        val read = try {
                            input.read(buffer)
                        } catch (t: Throwable) {
                            if (isCancelled()) throw DownloadCancelledException()
                            throw t
                        }
                        if (read < 0) {
                            if (onProgress != null && lastReported != readTotal) {
                                onProgress.invoke(readTotal, total)
                            }
                            break
                        }
                        readTotal += read
                        if (readTotal > maxBytes) {
                            throw HttpException(tf("响应超过 %s 字节上限，已中止", maxBytes))
                        }
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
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
            }
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            DiagLog.info("http", "GET $url -> ${readTotal}B -> ${dest.name} sha256=${sha.take(16)}…")
            sha
        } catch (t: DownloadCancelledException) {
            part.delete()
            throw t
        } catch (t: CancellationException) {
            part.delete()
            throw t
        } catch (t: Throwable) {
            part.delete()
            DiagLog.error("http", "GET $url 失败", t)
            throw t
        } finally {
            completionHandle?.dispose()
            connection?.disconnect()
        }
    }

    class HttpException(message: String) : Exception(message)
}
