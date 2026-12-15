package dev.mochi.rootbox.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class InstallProgress(val phase: String, val fraction: Float)

/** 写入失败后「回滚」实际把目标恢复到了什么状态 —— 不能只凭「已尝试回滚」就宣称成功。 */
enum class RollbackStatus {
    /** 没有需要恢复的改动（原文件未动，或目标本来就不存在）。 */
    NOT_NEEDED,
    /** 已用备份恢复，并回读摘要确认与替换前一致。 */
    RESTORED,
    /** 原文件本不存在：已删除写入的新文件，回到「没有目标文件」状态。 */
    REMOVED,
    /** 回滚失败：目标文件当前状态未知。 */
    FAILED,
}

data class InstallResult(
    val success: Boolean,
    val title: String,
    val detail: String,
    val target: String,
    val backupPath: String?,
    val sha256: String?,
    /** 失败路径上的回滚结果；成功时恒为 NOT_NEEDED。 */
    val rollback: RollbackStatus = RollbackStatus.NOT_NEEDED,
)

/**
 * Replaces keybox.xml with a backup-first, verify-after write.
 *
 * Order of operations: validate locally -> create the temp file as root -> verify the backup ->
 * atomically move the temp file into place -> verify the on-device SHA-256. Any failure after the
 * backup keeps the backup and (when possible) restores the original file.
 */
object KeyboxInstaller {

    private val stampFormat = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    /**
     * 不同模块对 keybox 的属主 / 权限要求不同，写错就会「装了不生效」：
     * - **Tricky Store**：root:root，目录 700，文件 600。
     * - **Oh My Keymint**：`/data/adb/omk/omkdata` 是**目录符号链接**（OMK 的 customize.sh 里
     *   `ln -s /data/misc/keystore/omk`），keybox 本身是 `/data/misc/keystore/omk/keybox.xml` 这个普通文件；
     *   属主是 **keystore 用户**，目录 770、文件 600；它的 keymint daemon 以 keystore 身份读取，
     *   如果按 root 写，daemon 会因权限被拒而继续用旧 keybox。
     *   （所以 `mv -f temp /data/adb/omk/omkdata/keybox.xml` 会经中间目录链接解析到真实文件，不会顶掉链接。）
     */
    private data class TargetProfile(
        val label: String,
        val owner: String,
        val fileMode: String,
        val dirMode: String,
        /** keybox 是否需要重启服务/设备才被重新加载。 */
        val needsRestart: Boolean,
    )

    private fun profileFor(target: String): TargetProfile = when {
        target.startsWith("/data/adb/omk/") || target.startsWith("/data/misc/keystore/omk/") ->
            TargetProfile("Oh My Keymint", "keystore:keystore", "600", "770", needsRestart = true)
        else ->
            TargetProfile("Tricky Store", "0:0", "600", "700", needsRestart = false)
    }

    /**
     * 合法的 keybox 写入目标；返回 null 表示通过，否则返回不通过的原因。
     *
     * 规则（写入边界，UI 与 [install] 共用同一份）：
     *  - 绝对路径，无 `..` / `.` / 空段（连续 `/` 或结尾 `/`）；
     *  - 父目录在 `/data/adb/` 或 `/data/misc/keystore/omk/` 下；
     *  - 文件名**精确等于** `keybox.xml`（`endsWith` 会放行 otherkeybox.xml 这类名字）。
     *
     * 注意：`/data/adb/omk/omkdata` 是目录符号链接（指到 `/data/misc/keystore/omk`），
     * 它不是「文件级符号链接」，允许通过。
     */
    fun targetPathError(path: String): String? {
        if (path.isBlank()) return "路径为空"
        if (!path.startsWith("/")) return "必须是绝对路径"
        if (path.any { it == '\n' || it == '\r' || it == '\u0000' }) return "路径包含控制字符"
        val segments = path.split('/')
        // 绝对路径 split 后首个元素为空串；其余段不能为空（连续 / 或结尾 /）
        if (segments.drop(1).any { it.isEmpty() }) return "路径不能包含空的目录段（连续 / 或结尾 /）"
        if (segments.any { it == ".." || it == "." }) return "路径不能包含 .. 或 . 段"
        val inAllowedRoot = path.startsWith("/data/adb/") || path.startsWith("/data/misc/keystore/omk/")
        if (!inAllowedRoot) return "只允许 /data/adb/ 或 /data/misc/keystore/omk/ 下的文件"
        if (segments.last() != "keybox.xml") return "文件名必须是 keybox.xml"
        return null
    }

    suspend fun install(
        target: String,
        bytes: ByteArray,
        onProgress: suspend (InstallProgress) -> Unit,
    ): InstallResult {
        // 写入边界自校验：不依赖 UI 的 selectTarget —— BackupStore.restore 也会直接调到这里。
        targetPathError(target)?.let { error ->
            DiagLog.error("install", "拒绝写入：目标路径不合法 $target — $error")
            return InstallResult(
                success = false,
                title = "目标路径不合法",
                detail = "$error。未对设备做任何修改。",
                target = target,
                backupPath = null,
                sha256 = null,
            )
        }

        val meta = KeyboxParser.parse(bytes)
        if (!meta.valid) {
            DiagLog.error("install", "拒绝写入：${meta.error}")
            return InstallResult(
                success = false,
                title = "密钥文件无效",
                detail = "${meta.error}。未对设备做任何修改。",
                target = target,
                backupPath = null,
                sha256 = meta.sha256,
            )
        }

        onProgress(InstallProgress("检查 Root 权限", 0.05f))
        val rootCheck = Shell.su("id")
        if (!rootCheck.ok || !rootCheck.out.contains("uid=0")) {
            return InstallResult(
                success = false,
                title = "Root 权限不可用",
                detail = "无法以 root 执行写入：${rootCheck.brief()}",
                target = target,
                backupPath = null,
                sha256 = meta.sha256,
            )
        }

        val dir = target.substringBeforeLast('/')
        val profile = profileFor(target)
        onProgress(InstallProgress("准备目标目录", 0.10f))
        // 目录已存在时不要改权限：OMK 的目录是 keystore:keystore 770，
        // 按 Tricky Store 的 700 改会把 keystore 用户挡在门外。
        val prepare = Shell.su(
            "[ -d ${shQuote(dir)} ] || { mkdir -p ${shQuote(dir)} && chmod ${profile.dirMode} ${shQuote(dir)}; } && echo OK",
        )
        if (!prepare.ok || !prepare.out.contains("OK")) {
            return InstallResult(
                success = false,
                title = "目标目录不可写",
                detail = "mkdir/chmod 失败：${prepare.brief()}",
                target = target,
                backupPath = null,
                sha256 = meta.sha256,
            )
        }

        val exists = Shell.su("[ -f ${shQuote(target)} ] && echo YES || echo NO").out.contains("YES")
        var backupPath: String? = null
        var originalHash: String? = null

        if (exists) {
            onProgress(InstallProgress("备份原文件", 0.25f))
            val stamp = synchronized(stampFormat) { stampFormat.format(Date()) }
            val backup = "$target.bak.$stamp"
            originalHash = contentHash(target)
            val backupResult = Shell.su("cp -p ${shQuote(target)} ${shQuote(backup)} && echo OK")
            val backupHash = contentHash(backup)
            // 只比大小会放过「大小恰好相同的损坏备份」（磁盘写满等场景），这里比内容摘要。
            if (!backupResult.ok || !backupResult.out.contains("OK") || originalHash == null || backupHash == null || backupHash != originalHash) {
                DiagLog.error("install", "备份失败 ${backupResult.brief()} original=$originalHash backup=$backupHash")
                return InstallResult(
                    success = false,
                    title = "备份失败，已中止",
                    detail = "无法创建或校验备份 $backup（原 ${originalHash?.take(12) ?: "?"} / 备份 ${backupHash?.take(12) ?: "?"}）。原文件未改动。\n${backupResult.brief()}",
                    target = target,
                    backupPath = null,
                    sha256 = meta.sha256,
                )
            }
            backupPath = backup
            DiagLog.info("install", "备份完成 -> $backup")
        } else {
            DiagLog.warn("install", "目标不存在，将新建 $target")
        }

        val temp = "$target.tmp"
        onProgress(InstallProgress("写入新密钥", 0.55f))
        val write = Shell.suWrite(temp, bytes)
        if (!write.ok) {
            // 失败也要清掉半成品：临时文件里是**未写完的私钥片段**，
            // 留在 OMK 的 770 目录里对同组进程可读，不能不管。
            Shell.su("rm -f ${shQuote(temp)}")
            // 只写坏了临时文件，目标文件根本没被碰过 —— 不需要（也不应宣称）回滚。
            return InstallResult(
                success = false,
                title = "写入失败",
                detail = "写入临时文件失败：${write.brief()}\n原文件未改动。",
                target = target,
                backupPath = backupPath,
                sha256 = meta.sha256,
            )
        }

        onProgress(InstallProgress("替换目标文件", 0.80f))
        val move = Shell.su(
            "chmod ${profile.fileMode} ${shQuote(temp)} && chown ${profile.owner} ${shQuote(temp)} && " +
                "mv -f ${shQuote(temp)} ${shQuote(target)} && " +
                "{ restorecon ${shQuote(target)} 2>/dev/null || true; } && echo OK",
        )
        if (!move.ok || !move.out.contains("OK")) {
            Shell.su("rm -f ${shQuote(temp)}")
            val rollback = rollback(backupPath, target, originalHash)
            return InstallResult(
                success = false,
                title = failureTitle("替换失败", rollback),
                detail = "mv/chmod 失败：${move.brief()}\n${rollbackNote(rollback, backupPath)}",
                target = target,
                backupPath = backupPath,
                sha256 = meta.sha256,
                rollback = rollback,
            )
        }

        onProgress(InstallProgress("校验写入结果", 0.92f))
        // 校验必须有结论：设备没有 sha256sum 时退回 md5sum（只用于确认「读到了哈希」），
        // 再不行就用字节数兜底。三条都失败时按「校验失败」回滚，绝不在无校验的情况下报成功。
        val hashOut = Shell.su(
            "sha256sum ${shQuote(target)} 2>/dev/null || md5sum ${shQuote(target)} 2>/dev/null || echo NOHASH",
            sensitive = true,
        ).out.trim()
        val remoteHash = hashOut.lineSequence().firstOrNull()
            ?.split(Regex("\\s+"))?.firstOrNull().orEmpty()
        val shaKnown = remoteHash.length == 64
        val shaMatches = shaKnown && remoteHash.equals(meta.sha256, ignoreCase = true)

        // `wc -c < file` 比 `stat` 更普及；两者任一拿到字节数即可。
        val sizeOut = Shell.su(
            "wc -c < ${shQuote(target)} 2>/dev/null || stat -c %s ${shQuote(target)} 2>/dev/null",
            sensitive = true,
        ).out
        val size = sizeOut.lineSequence().mapNotNull { it.trim().toLongOrNull() }.firstOrNull()
        val sizeMatches = size == bytes.size.toLong()

        val verified = if (shaKnown) shaMatches else sizeMatches
        if (!verified) {
            val rollback = rollback(backupPath, target, originalHash)
            val reason = when {
                shaKnown -> "SHA-256 不一致（设备 $remoteHash / 本地 ${meta.sha256}）"
                size != null -> "字节数不一致（设备 ${size}B / 本地 ${bytes.size}B）"
                else -> "设备既没有 sha256sum 也读不到文件大小，无法确认写入结果"
            }
            DiagLog.error("install", "校验失败：$reason")
            return InstallResult(
                success = false,
                title = failureTitle("校验失败", rollback),
                detail = "$reason。\n${rollbackNote(rollback, backupPath)}",
                target = target,
                backupPath = backupPath,
                sha256 = meta.sha256,
                rollback = rollback,
            )
        }
        if (!shaKnown) {
            // 只有字节数能对上：这次写入是「弱校验」通过的，记下来方便排查。
            DiagLog.warn("install", "设备无 sha256sum/md5sum，仅以字节数校验通过（${bytes.size}B）")
        }

        onProgress(InstallProgress("完成", 1f))
        DiagLog.info("install", "替换成功 $target sha256=${meta.sha256} backup=${backupPath ?: "-"}")
        return InstallResult(
            success = true,
            title = "已替换 ${profile.label} 的 keybox",
            detail = buildString {
                appendLine("目标：$target")
                appendLine("模块：${profile.label}")
                appendLine("设备 ID：${meta.deviceId ?: "未声明"}")
                appendLine("证书：${meta.certificateCount} 张 · 最早到期 ${meta.expiryText()}")
                appendLine("SHA-256：${meta.sha256.take(16)}…")
                appendLine(if (backupPath != null) "备份：$backupPath" else "备份：原文件不存在，无备份")
                if (profile.needsRestart) {
                    append("注意：${profile.label} 在 daemon 启动时加载 keybox，重启设备后才会生效。")
                }
            },
            target = target,
            backupPath = backupPath,
            sha256 = meta.sha256,
        )
    }

    /**
     * 取文件内容摘要用于「备份是否与原件一致」的判断。
     * 只比大小挡不住「大小恰好相同的损坏备份」，这里用与写入环节同级的摘要校验。
     */
    private suspend fun contentHash(path: String): String? =
        Shell.su(
            "sha256sum ${shQuote(path)} 2>/dev/null || md5sum ${shQuote(path)} 2>/dev/null",
            sensitive = true,
        ).out.trim().lineSequence()
            .firstOrNull()
            ?.split(Regex("\\s+"))
            ?.firstOrNull()
            ?.takeIf { it.isNotBlank() }

    /**
     * 失败后把目标恢复到替换前状态，并**如实**返回结果（不能只写日志）。
     *
     * - 有备份：cp -p 回写 + restorecon，再回读摘要与 [originalHash] 比对，一致才算 RESTORED；
     * - 无备份（原文件本不存在）：删除可能写入的新文件，确认已不存在才算 REMOVED；
     * - 任何一步拿不到确认 → FAILED，调用方必须告诉用户「目标状态未知」。
     */
    private suspend fun rollback(backupPath: String?, target: String, originalHash: String?): RollbackStatus {
        if (backupPath == null) {
            val existsNow = Shell.su("[ -e ${shQuote(target)} ] && echo YES || echo NO").out.contains("YES")
            if (!existsNow) return RollbackStatus.NOT_NEEDED
            Shell.su("rm -f ${shQuote(target)}")
            val still = Shell.su("[ -e ${shQuote(target)} ] && echo YES || echo NO").out.contains("YES")
            if (!still) {
                DiagLog.warn("install", "无备份可回滚：已删除新创建的 $target")
                return RollbackStatus.REMOVED
            }
            DiagLog.error("install", "无备份可回滚，且无法删除 $target")
            return RollbackStatus.FAILED
        }
        // cp -p 保留属主与权限，但不保留 SELinux 标签；回滚后必须 restorecon，
        // 否则 keystore / keymint daemon 可能因上下文错误拒绝读取回滚后的文件。
        val result = Shell.su(
            "cp -p ${shQuote(backupPath)} ${shQuote(target)} && " +
                "{ restorecon ${shQuote(target)} 2>/dev/null || true; } && echo OK",
        )
        if (!result.ok || !result.out.contains("OK")) {
            DiagLog.error("install", "回滚失败 ${result.brief()}")
            return RollbackStatus.FAILED
        }
        // 不能只信 cp 的退出码：回读摘要必须与替换前一致，否则目标仍可能不是原内容。
        val after = contentHash(target)
        if (originalHash != null && !originalHash.equals(after, ignoreCase = true)) {
            DiagLog.error("install", "回滚后校验不一致 expected=$originalHash actual=$after")
            return RollbackStatus.FAILED
        }
        DiagLog.warn("install", "已从备份回滚 $target")
        return RollbackStatus.RESTORED
    }

    /** 失败标题：按回滚的真实结果措辞，绝不把「回滚失败」说成「已回滚」。 */
    private fun failureTitle(base: String, status: RollbackStatus): String = when (status) {
        RollbackStatus.RESTORED -> "$base，已回滚"
        RollbackStatus.REMOVED -> "$base，已清理新文件"
        RollbackStatus.FAILED -> "$base，回滚失败，目标状态未知"
        RollbackStatus.NOT_NEEDED -> base
    }

    private fun rollbackNote(status: RollbackStatus, backupPath: String?): String = when (status) {
        RollbackStatus.RESTORED ->
            "已从 $backupPath 回滚并回读校验，文件恢复为替换前的内容；原备份保留。"
        RollbackStatus.REMOVED ->
            "原文件本不存在，已删除写入的新文件。"
        RollbackStatus.FAILED ->
            "回滚失败：目标文件当前状态未知。原备份仍在 ${backupPath ?: "（无备份）"}，请手动检查或从备份恢复。"
        RollbackStatus.NOT_NEEDED ->
            "原文件未改动。"
    }
}
