package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where the displayed timestamp came from. */
enum class BackupTimeSource { FILENAME, STAT }

/**
 * One `*.bak*` file sitting next to a keybox.xml.
 *
 * [meta] is produced by [KeyboxParser] on the backup's own bytes, so the list can show whether the
 * backup itself is still usable instead of only its name and size.
 */
data class BackupEntry(
    val path: String,
    val fileName: String,
    val timestamp: Long,
    val timeSource: BackupTimeSource,
    val size: Long,
    val sha256: String,
    val meta: KeyboxMeta?,
) {
    val valid: Boolean get() = meta?.valid == true

    /** The keybox.xml this file was created from (`…/keybox.xml.bak.<stamp>` -> `…/keybox.xml`). */
    val targetPath: String get() = path.substringBefore(".bak")
}

data class BackupScan(
    val entries: List<BackupEntry> = emptyList(),
    val directories: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val rootAvailable: Boolean = false,
)

/**
 * Reads and manages the `.bak` files that [KeyboxInstaller] leaves behind.
 *
 * Everything is done in a single `su` round trip: the script walks both candidate directories and
 * prints one `F|path|size|mtime` header plus a base64 body per file, which keeps the listing fast
 * even with dozens of backups (one process spawn instead of one per file).
 */
object BackupStore {

    private val stampSeconds = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    private val stampMinutes = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
    // 允许 `-1` / `-2` 后缀：同一秒内多次安装时 [KeyboxInstaller.uniqueBackupPath] 会追加序号。
    private val nameStamp = Regex("""\.bak\.(\d{8}-\d{4,6})(?:-\d+)?$""")

    /**
     * 目录别名：`/data/adb/omk/omkdata` 是 OMK 安装脚本建的**目录符号链接**
     * （`ln -s /data/misc/keystore/omk`），两者是同一个物理目录。
     * 按字符串去重挡不住它，同一批备份会被列两次 —— 这里统一折叠成一个。
     */
    private val dirAliases = mapOf("/data/adb/omk/omkdata" to "/data/misc/keystore/omk")

    /** Directories worth scanning: the active target's folder and the user's saved target's folder. */
    fun directories(targetPath: String?, savedTarget: String?): List<String> = buildList {
        // 同时扫 Tricky Store 与 Oh My Keymint 的目录：用户可能两个模块都装过，
        // 备份散落在两边，只看当前目标就会漏掉另一半。
        listOfNotNull(
            targetPath,
            savedTarget,
            TrickyStoreScanner.TS_TARGET,
            TrickyStoreScanner.OMK_TARGET,
        )
            // 只接受通过写入边界的 keybox.xml 路径：不再仅用 startsWith("/") 放行任意路径。
            .filter { KeyboxInstaller.targetPathError(it) == null }
            .map { it.substringBeforeLast('/', "") }
            .map { dirAliases[it] ?: it }
            .distinct()
            .forEach { add(it) }
    }.distinct()

    suspend fun scan(targetPath: String?, savedTarget: String?, rootAvailable: Boolean): BackupScan {
        val dirs = directories(targetPath, savedTarget)
        if (!rootAvailable) {
            return BackupScan(directories = dirs, warnings = listOf(T("未获得 Root 权限，无法读取备份目录")), rootAvailable = false)
        }
        // 解析每个备份都要跑一次私钥↔证书验签，几十个备份累计起来不能压在主线程上。
        return withContext(Dispatchers.IO) { scanBlocking(dirs) }
    }

    private suspend fun scanBlocking(dirs: List<String>): BackupScan {

        val script = buildString {
            dirs.forEach { dir ->
                appendLine("for f in ${shQuote(dir)}/*.bak ${shQuote(dir)}/*.bak.*; do")
                appendLine("  [ -f \"\$f\" ] || continue")
                appendLine("  printf 'F|%s|%s|%s\\n' \"\$f\" \"\$(stat -c %s \"\$f\" 2>/dev/null)\" \"\$(stat -c %Y \"\$f\" 2>/dev/null)\"")
                appendLine("  base64 \"\$f\" 2>/dev/null | tr -d '\\n'")
                appendLine("  echo")
                appendLine("done")
            }
            appendLine("echo BACKUP_SCAN_END")
        }

        // sensitive：每个备份文件都整份 base64 输出，正文含私钥；日志只记长度。
        val result = Shell.su(script, sensitive = true)
        val warnings = mutableListOf<String>()
        if (result.truncated) {
            // 触及 8MB 输出上限时 base64 行会被切断，解码出错误字节 → 备份 SHA-256 失真 →
            // 恢复时必然被「备份内容已变化」拒绝。宁可整体报错，也不要列出不可用的备份。
            DiagLog.error("backup", "扫描输出被截断（超过 8MB），已放弃解析")
            return BackupScan(
                entries = emptyList(),
                directories = dirs,
                warnings = listOf(T("备份列表输出超过 8MB 上限，结果已放弃。请先清理部分旧备份后重试。")),
                rootAvailable = true,
            )
        }
        if (!result.ok) {
            warnings += tf("读取备份目录失败：%s", result.brief())
            DiagLog.warn("backup", "扫描失败 ${result.brief()}")
        }

        val lines = result.out.lineSequence().iterator()
        val entries = mutableListOf<BackupEntry>()
        while (lines.hasNext()) {
            val line = lines.next()
            if (!line.startsWith("F|")) continue
            // 路径可能含 '|'（手填的自定义 target 目录）：size / mtime 固定在最后两段，
            // 不能按 split("|") 取固定下标 —— 从右往左解析，中间全部拼回路径。
            val parts = line.split("|")
            if (parts.size < 4) continue
            val size = parts[parts.size - 2].toLongOrNull() ?: 0L
            val statMillis = (parts[parts.size - 1].toLongOrNull() ?: 0L) * 1000L
            val path = parts.subList(1, parts.size - 2).joinToString("|")
            val body = if (lines.hasNext()) lines.next() else ""
            val bytes = runCatching { Base64.decode(body, Base64.DEFAULT) }.getOrNull()
            if (bytes == null || bytes.isEmpty()) {
                warnings += tf("无法读取 %s", path)
                continue
            }
            val fileName = path.substringAfterLast('/')
            val fromName = timestampFromName(fileName)
            // 文件名里的时间戳精度更高，但文件被复制/重命名过就不可信；偏差超过一天时以 stat 为准。
            val useName = fromName != null && statMillis > 0 && kotlin.math.abs(fromName - statMillis) <= 24 * 60 * 60 * 1000
            entries += BackupEntry(
                path = path,
                fileName = fileName,
                timestamp = when {
                    useName -> fromName!!
                    statMillis > 0 -> statMillis
                    fromName != null -> fromName
                    else -> 0L
                },
                timeSource = if (useName) BackupTimeSource.FILENAME else BackupTimeSource.STAT,
                size = if (size > 0) size else bytes.size.toLong(),
                sha256 = KeyboxMeta.sha256Hex(bytes),
                meta = KeyboxParser.parse(bytes),
            )
        }

        val sorted = entries.sortedByDescending { it.timestamp }
        DiagLog.info("backup", "扫描 ${dirs.size} 个目录，找到 ${sorted.size} 个备份")
        return BackupScan(sorted, dirs, warnings, rootAvailable = true)
    }

    /**
     * Restores [entry] onto [target].
     *
     * Deliberately routed through [KeyboxInstaller.install] instead of `cp`: the current file is
     * backed up first, the write is verified by read-back and rolled back on failure. Restoring an
     * older backup must not be the one operation that skips those guarantees.
     */
    suspend fun restore(target: String, entry: BackupEntry, onProgress: suspend (InstallProgress) -> Unit): InstallResult {
        onProgress(InstallProgress(T("读取备份文件"), 0.02f))
        // sensitive：备份内容是完整 keybox（含私钥），不能进日志。
        // 必须走 base64 二进制通道：之前用 `cat` 走 String(UTF-8)，非法 UTF-8 字节会被替换成
        // U+FFFD，再 toByteArray 时摘要就变了 —— 合法的非 UTF-8 备份会被误判「内容已变化」。
        // 与 scanBlocking 的读取方式保持一致。
        val read = Shell.su("base64 ${shQuote(entry.path)} 2>/dev/null | tr -d '\\n'", sensitive = true)
        val decoded = if (read.ok && !read.truncated && read.out.isNotBlank()) {
            runCatching { Base64.decode(read.out.trim(), Base64.DEFAULT) }.getOrNull()
        } else {
            null
        }
        if (decoded == null || decoded.isEmpty()) {
            return InstallResult(
                success = false,
                title = T("无法读取备份"),
                detail = if (read.truncated) {
                    T("备份文件过大，读取输出超过上限。")
                } else {
                    tf("读取 %s 失败：%s", entry.path, read.brief())
                },
                target = target,
                backupPath = null,
                sha256 = null,
            )
        }
        val bytes = decoded
        val actual = KeyboxMeta.sha256Hex(bytes)
        if (!actual.equals(entry.sha256, ignoreCase = true)) {
            return InstallResult(
                success = false,
                title = T("备份内容已变化"),
                detail = tf("扫描时记录的 SHA-256 与当前文件不一致（期望 %s… / 实际 %s…），已中止。", entry.sha256.take(16), actual.take(16)),
                target = target,
                backupPath = null,
                sha256 = actual,
            )
        }
        DiagLog.info("backup", "从 ${entry.path} 恢复 -> $target")
        return KeyboxInstaller.install(target, bytes, onProgress)
    }

    suspend fun delete(entries: List<BackupEntry>): Pair<Int, List<String>> {
        if (entries.isEmpty()) return 0 to emptyList()
        val script = buildString {
            entries.forEach { appendLine("rm -f ${shQuote(it.path)}") }
            appendLine("echo BACKUP_DELETE_END")
        }
        val result = Shell.su(script)
        if (!result.ok) {
            DiagLog.error("backup", "删除失败 ${result.brief()}")
            return 0 to listOf(result.brief())
        }
        val failures = mutableListOf<String>()
        // 路径可能含引号 / $ / 反引号：echo 的双引号插值会被 shell 解释，
        // 改用 printf 的 %s 参数位，路径本身再走 shQuote。
        val check = Shell.su(
            entries.joinToString("\n") { "[ -f ${shQuote(it.path)} ] && printf 'LEFT|%s\\n' ${shQuote(it.path)}" },
        )
        check.out.lineSequence().filter { it.startsWith("LEFT|") }.forEach {
            failures += tf("仍存在：%s", it.removePrefix("LEFT|"))
        }
        val removed = entries.size - failures.size
        DiagLog.info("backup", "删除 $removed/${entries.size} 个备份")
        return removed to failures
    }

    /**
     * 每个目录各保留最新的 [keep] 个备份，其余删除。返回 (removed, kept, failures)。
     *
     * 必须按目录分别计数：Tricky Store 与 OMK 的备份混在一起按时间取前 N 时，
     * keep=5 也可能把另一个模块目录的备份全部删光。
     */
    suspend fun prune(entries: List<BackupEntry>, keep: Int): Triple<Int, Int, List<String>> {
        val safeKeep = keep.coerceAtLeast(1)
        val doomed = mutableListOf<BackupEntry>()
        var kept = 0
        for ((_, list) in entries.groupBy { it.path.substringBeforeLast('/', "") }) {
            val sorted = list.sortedByDescending { it.timestamp }
            kept += minOf(safeKeep, sorted.size)
            doomed += sorted.drop(safeKeep)
        }
        if (doomed.isEmpty()) return Triple(0, kept, emptyList())
        val (removed, failures) = delete(doomed)
        return Triple(removed, kept, failures)
    }

    fun timestampFromName(fileName: String): Long? {
        val match = nameStamp.find(fileName) ?: return null
        val value = match.groupValues[1]
        // yyyyMMdd-HHmmss 是 8+1+6=15 位；yyyyMMdd-HHmm 是 8+1+4=13 位。
        // 旧实现把 13 位当「秒格式」解析，长度判断写反了。
        val format = if (value.length >= 15) stampSeconds else stampMinutes
        return runCatching { synchronized(format) { format.parse(value)?.time } }.getOrNull()
    }

    /**
     * 该 keybox 路径属于哪个模块：`"TS"` / `"OMK"` / null（其它 /data/adb 下的自定义目录）。
     * 备份自身路径（…keybox.xml.bak…）用 [BackupEntry.targetPath] 映射回 keybox.xml 再判断。
     */
    fun moduleOf(path: String?): String? = when {
        path == null -> null
        path.startsWith("/data/adb/omk/") || path.startsWith("/data/misc/keystore/omk/") -> "OMK"
        path.startsWith("/data/adb/tricky_store/") ||
            path.startsWith("/data/adb/modules/tricky_store/") ||
            path.startsWith("/data/adb/modules_update/tricky_store/") ||
            path.startsWith("/data/adb/modules/teesimulator/") -> "TS"
        else -> null
    }

    /** 模块展示名；无法归类返回 null。 */
    fun moduleLabel(path: String?): String? = when (moduleOf(path)) {
        "TS" -> "Tricky Store"
        "OMK" -> "Oh My Keymint"
        else -> null
    }

    fun formatTimestamp(entry: BackupEntry): String =
        synchronized(stampSeconds) { stampSeconds.format(Date(entry.timestamp)) }
}
