package dev.mochi.rootbox.core

import android.content.Context
import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class RkpProtocol(val wire: String) {
    AUTO("auto"),
    V2("v2"),
    V1("v1"),
    V1_NATIVE("v1-native"),
    ;

    companion object {
        fun fromWire(value: String?): RkpProtocol? {
            val normalized = value?.trim()?.lowercase(Locale.US) ?: return null
            return entries.firstOrNull { it.wire == normalized }
        }
    }
}

data class RkpAttempt(
    val method: String,
    val code: String? = null,
    val message: String? = null,
) {
    val succeeded: Boolean get() = code == null && message == null
}

data class RkpInstallResult(
    val success: Boolean,
    val title: String,
    val detail: String,
    val target: String? = null,
    val backupPath: String? = null,
)

data class RkpRunResult(
    val success: Boolean,
    val keyboxXml: String? = null,
    val protocol: String? = null,
    val attempts: List<RkpAttempt> = emptyList(),
    val error: String? = null,
    val errorCode: String? = null,
    val install: RkpInstallResult? = null,
    val completedAt: Long = System.currentTimeMillis(),
    val log: String = "",
)

data class RkpUi(
    val protocol: RkpProtocol = RkpProtocol.AUTO,
    val running: Boolean = false,
    val autoOverwrite: Boolean = false,
    val result: RkpRunResult? = null,
    val log: String = "",
)

/**
 * 调用随包附带的 Duck ToolBox 设备 RKP 签发组件。
 *
 * 设备证书私钥只存在于设备 RKP 服务内，Duck 用设备生成的 CSR 向 Google 换取证书；本类只负责
 * 准备运行时、调用、解析、清理输出，以及可选的 keybox 自动覆盖。标准输出可能含 keybox 与私钥，
 * 因此全程按敏感输出处理，不写进日志。
 */
object RkpSelfSign {

    private const val ROOT_DIR = "/data/adb/rootbox-rkp"
    private const val DATA_DIR = "$ROOT_DIR/data"
    private const val VAR_DIR = "$DATA_DIR/var"
    private const val DUCK_BIN = "$ROOT_DIR/bin/duckd"
    private const val DUCK_ASSET = "duck/duckd"
    private const val RESULT_JSON = "$ROOT_DIR/result.json"
    private const val RESULT_ERR = "$ROOT_DIR/result.err"
    private const val MODULE_PROP = "id=rootbox_rkp\nname=Root Toolbox RKP Helper\nversion=v1\nversionCode=1\nauthor=Root Toolbox\ndescription=Bundled Duck RKP helper\n"
    private const val DUCK_SHA256 = "e1b2e02c03ca2fce6a543e1fc43ef8cbb3812d45b3b0571209508ed23fa200e7"
    private const val RUN_TIMEOUT_MS = 180_000L
    private const val WAIT_LOG_INTERVAL_MS = 5_000L
    private val rcRegex = Regex("__ROOTBOX_RKP_RC__=(-?\\d+)")
    private val attemptRegex = Regex(
        """(?:^|[;\s])(v2|v1-native|v1)\s+\[([a-z0-9_]+)]:\s*(.*?)(?=\s*;\s*(?:v2|v1-native|v1)\s+\[|\s*$)""",
        RegexOption.DOT_MATCHES_ALL,
    )

    suspend fun sign(
        context: Context,
        protocol: RkpProtocol,
        autoOverwrite: Boolean = false,
        installTarget: String? = null,
        onLog: (String) -> Unit = {},
    ): RkpRunResult {
        val started = System.currentTimeMillis()
        val log = RkpLog(onLog)
        log.add("Root Toolbox · RKP self-sign")
        log.add("time: ${Instant.ofEpochMilli(started)}")
        log.add("requested protocol: ${protocol.wire}")
        log.status("running")
        lateinit var result: RkpRunResult
        try {
            log.add("prepare runtime...")
            val prepareFailure = prepareRuntime(context)
            if (prepareFailure != null) {
                result = failure(prepareFailure, "prepare_failed", started)
            } else {
                log.add("runtime ready")
                cleanup()
                result = invoke(protocol, started, log)
            }
        } catch (cancelled: CancellationException) {
            log.add("cancelled")
            throw cancelled
        } catch (t: Throwable) {
            log.add("unexpected error: ${t.javaClass.simpleName}")
            result = failure(
                tf("自签发发生异常：%s", t.message ?: t.javaClass.simpleName),
                "unexpected_error",
                started,
            )
        } finally {
            log.add("cleanup...")
            withContext(NonCancellable) { cleanup() }
        }

        var finalResult = result
        if (autoOverwrite && finalResult.success) {
            log.add("auto overwrite...")
            finalResult = applyAutoOverwrite(finalResult, installTarget)
        }
        log.status("finished")
        resultLogLines(finalResult).forEach(log::add)
        log.add("done")
        return finalResult.copy(log = log.text())
    }

    /** 供单测使用：Duck 的 `all_methods_failed` 只把逐协议明细拼在 message 里。 */
    fun parseAttemptsFromMessage(message: String): List<RkpAttempt> =
        attemptRegex.findAll(message).map { match ->
            RkpAttempt(
                method = match.groupValues[1],
                code = match.groupValues[2],
                message = match.groupValues[3].trim(),
            )
        }.toList()

    private suspend fun prepareRuntime(context: Context): String? {
        val setup = Shell.su(
            "id; mkdir -p '$ROOT_DIR/bin' '$ROOT_DIR/data' && chmod 755 '$ROOT_DIR' '$ROOT_DIR/bin' '$ROOT_DIR/data'",
            30_000,
        )
        val hasRoot = setup.out.lineSequence().any { it.trimStart().startsWith("uid=0") }
        if (!hasRoot) return T("需要 Root 权限，无法调用设备 RKP 服务。")
        if (!setup.ok || setup.truncated) {
            return tf("无法准备自签发环境：%s", shellIssue(setup))
        }

        val propWrite = Shell.suWrite("$ROOT_DIR/module.prop", MODULE_PROP.toByteArray(Charsets.UTF_8), 10_000)
        if (!propWrite.ok || propWrite.truncated) {
            return tf("无法准备自签发环境：%s", shellIssue(propWrite))
        }

        val sha = Shell.su("sha256sum '$DUCK_BIN' 2>/dev/null", 10_000, sensitive = true)
        val currentSha = if (sha.ok && !sha.timedOut && !sha.truncated) sha.firstWord() else ""
        if (currentSha != DUCK_SHA256) {
            val asset = runCatching {
                context.assets.open(DUCK_ASSET).use { it.readBytes() }
            }.getOrNull() ?: return T("安装包缺少 Duck RKP 组件，无法自签发。")
            val written = Shell.suWrite(DUCK_BIN, asset, 60_000)
            if (!written.ok || written.truncated) {
                return tf("无法准备自签发环境：%s", shellIssue(written))
            }
            val chmod = Shell.su("chmod 700 '$DUCK_BIN'", 10_000)
            if (!chmod.ok || chmod.truncated) {
                return tf("无法准备自签发环境：%s", shellIssue(chmod))
            }
            val verify = Shell.su("sha256sum '$DUCK_BIN'", 10_000, sensitive = true)
            if (!verify.ok || verify.truncated || verify.firstWord() != DUCK_SHA256) {
                return T("Duck RKP 组件校验失败，已停止自签发。")
            }
        }
        return null
    }

    private suspend fun invoke(
        protocol: RkpProtocol,
        started: Long,
        log: RkpLog,
    ): RkpRunResult = coroutineScope {
        val script = """
            rm -rf '$VAR_DIR' '$RESULT_JSON' '$RESULT_ERR'
            DUCK_TOOLBOX_ROOT='$ROOT_DIR' DUCK_TOOLBOX_DATA_ROOT='$DATA_DIR' '$DUCK_BIN' rkp-device provision --acknowledge-limitations --protocol '${protocol.wire}' >'$RESULT_JSON' 2>'$RESULT_ERR'
            printf '__ROOTBOX_RKP_RC__=%s\n' "${'$'}?"
            exit 0
        """.trimIndent()
        log.add("invoke duckd (protocol=${protocol.wire}, timeout=${RUN_TIMEOUT_MS / 1000}s)...")
        val waiter = launch {
            var waited = 0L
            while (isActive) {
                delay(WAIT_LOG_INTERVAL_MS)
                waited += WAIT_LOG_INTERVAL_MS
                log.add("waiting for device RKP service... ${waited / 1000}s")
            }
        }
        val exec = try {
            Shell.su(script, RUN_TIMEOUT_MS, sensitive = true)
        } finally {
            waiter.cancel()
        }
        log.add("duckd finished (exit=${exec.code}${if (exec.timedOut) ", timed out" else ""})")
        if (exec.timedOut) {
            return@coroutineScope failure(T("自签发超时，设备 RKP 服务可能无响应。"), "timeout", started)
        }
        if (exec.truncated || !exec.ok) {
            return@coroutineScope failure(tf("无法运行 Duck RKP 组件：%s", shellIssue(exec)), "invoke_failed", started)
        }

        val rc = rcRegex.find(exec.out)?.groupValues?.get(1)?.toIntOrNull()
            ?: return@coroutineScope failure(T("无法读取自签发进程的退出状态。"), "invoke_failed", started)
        log.add("reading result...")
        val json = Shell.su("cat '$RESULT_JSON'", 15_000, sensitive = true)
        if (json.ok && !json.timedOut && !json.truncated && json.out.isNotBlank()) {
            parseEnvelope(json.out, started)?.let { return@coroutineScope it }
        }
        val stderr = readStderr()
        val detail = if (stderr.isBlank()) T("没有错误输出") else stderr
        return@coroutineScope failure(
            tf("Duck RKP 组件未返回有效结果（退出码 %d）：%s", rc, detail),
            "invalid_output",
            started,
        )
    }

    private suspend fun readStderr(): String {
        val err = Shell.su("cat '$RESULT_ERR'", 10_000, sensitive = true)
        if (!err.ok || err.timedOut || err.truncated) return ""
        return err.out.trim().takeLast(1_500)
    }

    private fun parseEnvelope(raw: String, started: Long): RkpRunResult? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (!root.has("ok")) return null
        if (root.optBoolean("ok", false)) {
            val data = root.optJSONObject("data")
            val xml = data?.optNullableString("keybox_xml")
            val protocol = data?.optNullableString("csr_protocol")
            val attempts = parseAttemptArray(data?.optJSONArray("attempts"))
            if (xml.isNullOrBlank()) {
                return RkpRunResult(
                    success = false,
                    protocol = protocol,
                    attempts = attempts,
                    error = T("设备返回了空的 keybox。"),
                    errorCode = "empty_keybox",
                    completedAt = started,
                )
            }
            return RkpRunResult(
                success = true,
                keyboxXml = xml,
                protocol = protocol,
                attempts = attempts,
                completedAt = started,
            )
        }

        val error = root.optJSONObject("error")
        val code = error?.optNullableString("code")
        val message = error?.optNullableString("message") ?: T("未知错误")
        val attempts = if (code == "all_methods_failed") parseAttemptsFromMessage(message) else emptyList()
        return failure(message, code, started).copy(attempts = attempts)
    }

    private fun parseAttemptArray(array: JSONArray?): List<RkpAttempt> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val method = item.optNullableString("method") ?: continue
                val error = item.optJSONObject("error")
                add(
                    RkpAttempt(
                        method = method,
                        code = error?.optNullableString("code"),
                        message = error?.optNullableString("message"),
                    ),
                )
            }
        }
    }

    private suspend fun applyAutoOverwrite(result: RkpRunResult, target: String?): RkpRunResult {
        val xml = result.keyboxXml.orEmpty()
        if (xml.isBlank()) {
            return result.copy(
                install = RkpInstallResult(
                    success = false,
                    title = T("无法自动覆盖"),
                    detail = T("设备返回的 keybox 为空，未修改设备文件。"),
                ),
            )
        }
        if (target.isNullOrBlank()) {
            return result.copy(
                install = RkpInstallResult(
                    success = false,
                    title = T("无法自动覆盖"),
                    detail = T("尚未确定 keybox 路径，请先重新检测 Root 环境"),
                ),
            )
        }
        val installed = KeyboxInstaller.install(target, xml.toByteArray(Charsets.UTF_8)) { }
        DiagLog.info(
            "rkp",
            "auto overwrite ${if (installed.success) "ok" else "failed"} target=${installed.target}" +
                " backup=${installed.backupPath ?: "-"}",
        )
        return result.copy(
            install = RkpInstallResult(
                success = installed.success,
                title = installed.title,
                detail = installed.detail,
                target = installed.target,
                backupPath = installed.backupPath,
            ),
        )
    }

    private suspend fun cleanup() {
        Shell.su("rm -rf '$VAR_DIR' '$RESULT_JSON' '$RESULT_ERR'", 15_000, sensitive = true)
    }

    /** 日志只使用结果里的元数据；keyboxXml 永远不进入日志。 */
    internal fun resultLogLines(result: RkpRunResult): List<String> = buildList {
        if (result.success) {
            add("result: OK")
            add("csr protocol: ${result.protocol ?: "?"}")
        } else {
            add("result: FAILED")
            if (!result.errorCode.isNullOrBlank()) add("error code: ${result.errorCode}")
            if (!result.error.isNullOrBlank()) add("error: ${result.error}")
        }
        if (result.attempts.isNotEmpty()) {
            add("attempts:")
            result.attempts.forEach { attempt ->
                if (attempt.succeeded) {
                    add("- ${attempt.method}: OK")
                } else {
                    add("- ${attempt.method} [${attempt.code ?: "?"}]: ${attempt.message ?: "?"}")
                }
            }
        }
        result.install?.let { install ->
            add("auto overwrite: ${if (install.success) "OK" else "FAILED"}")
            if (!install.target.isNullOrBlank()) add("target: ${install.target}")
            add("install title: ${install.title}")
            add("install detail: ${install.detail}")
            if (!install.backupPath.isNullOrBlank()) add("backup: ${install.backupPath}")
        }
        if (result.success) add("keybox and private key data omitted")
    }

    private fun failure(message: String, code: String?, started: Long): RkpRunResult =
        RkpRunResult(
            success = false,
            error = message,
            errorCode = code,
            completedAt = started,
        )

    private fun shellIssue(result: ShellResult): String {
        if (result.timedOut) return T("命令超时")
        return result.err.trim().lineSequence().lastOrNull { it.isNotBlank() }?.take(300)
            ?: "exit=${result.code}"
    }

    private fun ShellResult.firstWord(): String =
        out.trim().lineSequence().firstOrNull { it.isNotBlank() }
            ?.trim()?.substringBefore(' ')?.lowercase(Locale.US).orEmpty()

    private fun JSONObject.optNullableString(name: String): String? {
        if (!has(name) || isNull(name)) return null
        return optString(name).takeIf { it.isNotBlank() }
    }
}

/** 每次追加即把完整日志交给界面，运行中也持续刷新。 */
private class RkpLog(private val onUpdate: (String) -> Unit) {
    private val lines = mutableListOf<String>()
    private var statusIndex = -1

    @Synchronized
    fun add(line: String) {
        lines += line
        emit()
    }

    @Synchronized
    fun status(value: String) {
        val line = "status: $value"
        if (statusIndex < 0) {
            statusIndex = lines.size
            lines += line
        } else {
            lines[statusIndex] = line
        }
        emit()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    private fun emit() {
        val snapshot = lines.joinToString("\n")
        runCatching { onUpdate(snapshot) }
    }
}
