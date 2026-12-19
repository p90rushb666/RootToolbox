package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import java.security.MessageDigest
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

/** 目标路径当前的真实状态；Unknown 表示检查命令本身失败，调用方不能把它当「不存在」。 */
private sealed interface TargetState {
    data object Missing : TargetState
    data object Regular : TargetState
    data class Symlink(val resolved: String) : TargetState
    data class Unknown(val reason: String) : TargetState
}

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
        if (path.isBlank()) return T("路径为空")
        if (!path.startsWith("/")) return T("必须是绝对路径")
        if (path.any { it == '\n' || it == '\r' || it == '\u0000' }) return T("路径包含控制字符")
        val segments = path.split('/')
        // 绝对路径 split 后首个元素为空串；其余段不能为空（连续 / 或结尾 /）
        if (segments.drop(1).any { it.isEmpty() }) return T("路径不能包含空的目录段（连续 / 或结尾 /）")
        if (segments.any { it == ".." || it == "." }) return T("路径不能包含 .. 或 . 段")
        val inAllowedRoot = path.startsWith("/data/adb/") || path.startsWith("/data/misc/keystore/omk/")
        if (!inAllowedRoot) return T("只允许 /data/adb/ 或 /data/misc/keystore/omk/ 下的文件")
        if (segments.last() != "keybox.xml") return T("文件名必须是 keybox.xml")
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
                title = T("目标路径不合法"),
                detail = tf("%s。未对设备做任何修改。", error),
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
                title = T("密钥文件无效"),
                detail = tf("%s。未对设备做任何修改。", meta.error),
                target = target,
                backupPath = null,
                sha256 = meta.sha256,
            )
        }

        val requestedTarget = target

        // 目标本身是符号链接时不能直接 `mv -f temp target`：那会把链接节点替换成普通文件，
        // 回滚也恢复不了链接。这里沿链接解析出真实文件，后续所有操作都落在真实路径上 ——
        // 链接继续指向它，内容被更新；真实路径同样受白名单约束。
        var actual = target
        var linkedTo: String? = null
        var exists = false
        var linkGuard = 0
        while (true) {
            when (val state = inspectTarget(actual)) {
                is TargetState.Regular -> {
                    exists = true
                    break
                }
                is TargetState.Missing -> {
                    exists = false
                    break
                }
                is TargetState.Symlink -> {
                    val err = targetPathError(state.resolved)
                    if (err != null) {
                        return InstallResult(
                            success = false,
                            title = T("目标符号链接不可写"),
                            detail = tf("符号链接 %s 指向 %s：%s。未对设备做任何修改。", actual, state.resolved, err),
                            target = requestedTarget,
                            backupPath = null,
                            sha256 = meta.sha256,
                        )
                    }
                    if (++linkGuard > 5) {
                        return InstallResult(
                            success = false,
                            title = T("目标符号链接层级过深"),
                            detail = tf("沿着 %s 解析符号链接超过 5 层，已中止。未对设备做任何修改。", requestedTarget),
                            target = requestedTarget,
                            backupPath = null,
                            sha256 = meta.sha256,
                        )
                    }
                    if (linkedTo == null) linkedTo = state.resolved
                    DiagLog.info("install", "目标 $actual 是符号链接，解析为 ${state.resolved}")
                    actual = state.resolved
                }
                is TargetState.Unknown -> {
                    return InstallResult(
                        success = false,
                        title = T("无法确认目标状态"),
                        detail = tf("检查 %s 失败：%s。未对设备做任何修改。", actual, state.reason),
                        target = requestedTarget,
                        backupPath = null,
                        sha256 = meta.sha256,
                    )
                }
            }
        }

        onProgress(InstallProgress(T("检查 Root 权限"), 0.05f))
        val rootCheck = Shell.su("id")
        if (!rootCheck.ok || rootCheck.truncated || !rootCheck.out.contains("uid=0")) {
            return InstallResult(
                success = false,
                title = T("Root 权限不可用"),
                detail = tf("无法以 root 执行写入：%s", rootCheck.brief()),
                target = requestedTarget,
                backupPath = null,
                sha256 = meta.sha256,
            )
        }

        val dir = actual.substringBeforeLast('/')
        val profile = profileFor(actual)
        onProgress(InstallProgress(T("准备目标目录"), 0.10f))
        // 目录已存在时不要改权限：OMK 的目录是 keystore:keystore 770，
        // 按 Tricky Store 的 700 改会把 keystore 用户挡在门外。
        val prepare = Shell.su(
            "[ -d ${shQuote(dir)} ] || { mkdir -p ${shQuote(dir)} && chmod ${profile.dirMode} ${shQuote(dir)}; } && echo OK",
        )
        if (!prepare.ok || prepare.truncated || !prepare.out.contains("OK")) {
            return InstallResult(
                success = false,
                title = T("目标目录不可写"),
                detail = tf("mkdir/chmod 失败：%s", prepare.brief()),
                target = requestedTarget,
                backupPath = null,
                sha256 = meta.sha256,
            )
        }

        var backupPath: String? = null
        var originalHash: String? = null

        if (exists) {
            onProgress(InstallProgress(T("备份原文件"), 0.25f))
            val stamp = synchronized(stampFormat) { stampFormat.format(Date()) }
            // 同一秒内多次操作会撞名：已存在同名备份时追加 -1 / -2 …
            val backup = uniqueBackupPath(actual, stamp)
            if (backup == null) {
                DiagLog.error("install", "无法生成唯一备份文件名：$actual.bak.$stamp")
                return InstallResult(
                    success = false,
                    title = T("准备备份失败"),
                    detail = tf("无法为 %s 生成唯一的备份文件名。原文件未改动。", actual),
                    target = requestedTarget,
                    backupPath = null,
                    sha256 = meta.sha256,
                )
            }
            originalHash = contentHash(actual)
            val backupResult = Shell.su("cp -p ${shQuote(actual)} ${shQuote(backup)} && echo OK")
            val backupHash = contentHash(backup)
            // 只比大小会放过「大小恰好相同的损坏备份」（磁盘写满等场景），这里比内容摘要。
            if (!backupResult.ok || backupResult.truncated || !backupResult.out.contains("OK") ||
                originalHash == null || backupHash == null || !backupHash.equals(originalHash, ignoreCase = true)
            ) {
                // 失败时清掉写了一半 / 校验不一致的 .bak 残件，别把坏备份留在备份中心。
                Shell.su("rm -f ${shQuote(backup)}")
                DiagLog.error("install", "备份失败 ${backupResult.brief()} original=$originalHash backup=$backupHash")
                return InstallResult(
                    success = false,
                    title = T("备份失败，已中止"),
                    detail = tf("无法创建或校验备份 %s（原 %s / 备份 %s）。原文件未改动。\n%s", backup, originalHash?.take(12) ?: "?", backupHash?.take(12) ?: "?", backupResult.brief()),
                    target = requestedTarget,
                    backupPath = null,
                    sha256 = meta.sha256,
                )
            }
            backupPath = backup
            DiagLog.info("install", "备份完成 -> $backup")
        } else {
            DiagLog.warn("install", "目标不存在，将新建 $actual")
        }

        val temp = "$actual.tmp"
        onProgress(InstallProgress(T("写入新密钥"), 0.55f))
        val write = Shell.suWrite(temp, bytes)
        if (!write.ok) {
            // 失败也要清掉半成品：临时文件里是**未写完的私钥片段**，
            // 留在 OMK 的 770 目录里对同组进程可读，不能不管。
            Shell.su("rm -f ${shQuote(temp)}")
            // 只写坏了临时文件，目标文件根本没被碰过 —— 不需要（也不应宣称）回滚。
            return InstallResult(
                success = false,
                title = T("写入失败"),
                detail = tf("写入临时文件失败：%s\n原文件未改动。", write.brief()),
                target = requestedTarget,
                backupPath = backupPath,
                sha256 = meta.sha256,
            )
        }

        onProgress(InstallProgress(T("替换目标文件"), 0.80f))
        val move = Shell.su(
            "chmod ${profile.fileMode} ${shQuote(temp)} && chown ${profile.owner} ${shQuote(temp)} && " +
                "mv -f ${shQuote(temp)} ${shQuote(actual)} && " +
                "{ restorecon ${shQuote(actual)} 2>/dev/null || true; } && echo OK",
        )
        if (!move.ok || move.truncated || !move.out.contains("OK")) {
            Shell.su("rm -f ${shQuote(temp)}")
            val rollback = rollback(backupPath, actual, originalHash)
            return InstallResult(
                success = false,
                title = failureTitle(T("替换失败"), rollback),
                detail = tf("mv/chmod 失败：%s\n%s", move.brief(), rollbackNote(rollback, backupPath)),
                target = requestedTarget,
                backupPath = backupPath,
                sha256 = meta.sha256,
                rollback = rollback,
            )
        }

        onProgress(InstallProgress(T("校验写入结果"), 0.92f))
        // 校验必须有结论：sha256sum 优先，没有则用 md5sum（同样做真实比对），再不行才用字节数兜底。
        // 三条都失败时按「校验失败」回滚，绝不在无校验的情况下报成功。
        val hashOut = Shell.su(
            "sha256sum ${shQuote(actual)} 2>/dev/null || md5sum ${shQuote(actual)} 2>/dev/null || echo NOHASH",
            sensitive = true,
        )
        val hashUnreliable = !hashOut.ok || hashOut.timedOut || hashOut.truncated
        val remoteHash = if (hashUnreliable) {
            ""
        } else {
            hashOut.out.trim().lineSequence().firstOrNull()
                ?.split(Regex("\\s+"))?.firstOrNull().orEmpty()
        }
        val shaKnown = remoteHash.length == 64
        val shaMatches = shaKnown && remoteHash.equals(meta.sha256, ignoreCase = true)
        val md5Known = remoteHash.length == 32
        val localMd5 = if (md5Known) md5Hex(bytes) else null
        val md5Matches = md5Known && localMd5 != null && remoteHash.equals(localMd5, ignoreCase = true)

        // `wc -c < file` 比 `stat` 更普及；两者任一拿到字节数即可。
        val sizeOut = Shell.su(
            "wc -c < ${shQuote(actual)} 2>/dev/null || stat -c %s ${shQuote(actual)} 2>/dev/null",
            sensitive = true,
        )
        val size = if (!sizeOut.ok || sizeOut.timedOut || sizeOut.truncated) {
            null
        } else {
            sizeOut.out.lineSequence().mapNotNull { it.trim().toLongOrNull() }.firstOrNull()
        }
        val sizeMatches = size == bytes.size.toLong()

        val verified = when {
            hashUnreliable -> false
            shaKnown -> shaMatches
            md5Known -> md5Matches
            else -> size != null && sizeMatches
        }
        if (!verified) {
            val rollback = rollback(backupPath, actual, originalHash)
            val reason = when {
                hashUnreliable -> tf("读取设备校验值失败：%s", hashOut.brief())
                shaKnown && !shaMatches -> tf("SHA-256 不一致（设备 %s / 本地 %s）", remoteHash, meta.sha256)
                md5Known && !md5Matches -> tf("MD5 不一致（设备 %s / 本地 %s）", remoteHash, localMd5 ?: "?")
                size != null -> tf("字节数不一致（设备 %sB / 本地 %sB）", size, bytes.size)
                else -> T("设备既没有 sha256sum 也读不到文件大小，无法确认写入结果")
            }
            DiagLog.error("install", "校验失败：$reason")
            return InstallResult(
                success = false,
                title = failureTitle(T("校验失败"), rollback),
                detail = tf("%s。\n%s", reason, rollbackNote(rollback, backupPath)),
                target = requestedTarget,
                backupPath = backupPath,
                sha256 = meta.sha256,
                rollback = rollback,
            )
        }
        if (!shaKnown) {
            // 只有 md5 / 字节数能对上：这次写入是「弱校验」通过的，记下来方便排查。
            DiagLog.warn(
                "install",
                if (md5Known) {
                    tf("设备无 sha256sum，仅以 MD5 校验通过（%sB）", bytes.size)
                } else {
                    tf("设备无 sha256sum/md5sum，仅以字节数校验通过（%sB）", bytes.size)
                },
            )
        }

        onProgress(InstallProgress(T("完成"), 1f))
        DiagLog.info("install", "替换成功 $actual sha256=${meta.sha256} backup=${backupPath ?: "-"}${linkedTo?.let { " link=$linkedTo" } ?: ""}")
        return InstallResult(
            success = true,
            title = tf("已替换 %s 的 keybox", profile.label),
            detail = buildString {
                appendLine(tf("目标：%s", requestedTarget))
                if (linkedTo != null) {
                    appendLine(tf("符号链接：%s → %s（保留链接，写入其指向的文件）", requestedTarget, linkedTo))
                }
                appendLine(tf("模块：%s", profile.label))
                appendLine(tf("设备 ID：%s", meta.deviceId ?: T("未声明")))
                appendLine(tf("证书：%s 张 · 最早到期 %s", meta.certificateCount, meta.expiryText()))
                appendLine(tf("SHA-256：%s…", meta.sha256.take(16)))
                appendLine(if (backupPath != null) tf("备份：%s", backupPath) else T("备份：原文件不存在，无备份"))
                if (profile.needsRestart) {
                    append(tf("注意：%s 在 daemon 启动时加载 keybox，重启设备后才会生效。", profile.label))
                }
            },
            target = requestedTarget,
            backupPath = backupPath,
            sha256 = meta.sha256,
        )
    }

    /**
     * 取文件内容摘要用于「备份是否与原件一致」的判断。
     * 只比大小挡不住「大小恰好相同的损坏备份」，这里用与写入环节同级的摘要校验。
     * 输出被截断 / 超时 / 失败时返回 null（视同「拿不到摘要」）。
     */
    private suspend fun contentHash(path: String): String? {
        val r = Shell.su(
            "sha256sum ${shQuote(path)} 2>/dev/null || md5sum ${shQuote(path)} 2>/dev/null",
            sensitive = true,
        )
        if (!r.ok || r.truncated) return null
        return r.out.trim().lineSequence()
            .firstOrNull()
            ?.split(Regex("\\s+"))
            ?.firstOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    /** 判断路径当前状态；命令失败 / 超时 / 截断返回 [TargetState.Unknown]，绝不当「不存在」。 */
    private suspend fun inspectTarget(path: String): TargetState {
        val r = Shell.su(
            "if [ -L ${shQuote(path)} ]; then printf 'LINK:%s\\n' \"\$(readlink -f ${shQuote(path)})\"; " +
                "elif [ -f ${shQuote(path)} ]; then echo FILE; else echo MISSING; fi",
        )
        if (!r.ok || r.truncated) return TargetState.Unknown(r.brief())
        val out = r.out.trim().lineSequence().firstOrNull().orEmpty()
        return when {
            out == "FILE" -> TargetState.Regular
            out == "MISSING" -> TargetState.Missing
            out.startsWith("LINK:") -> {
                val resolved = out.removePrefix("LINK:").trim()
                if (resolved.startsWith("/")) TargetState.Symlink(resolved) else TargetState.Unknown(T("无法解析符号链接目标"))
            }
            else -> TargetState.Unknown(tf("无法识别的结果：%s", out.take(80)))
        }
    }

    /** 路径是否存在；命令失败 / 截断返回 null（未知），调用方不能把它当成「不存在」。 */
    private suspend fun pathExists(path: String): Boolean? {
        val r = Shell.su("[ -e ${shQuote(path)} ] && echo YES || echo NO")
        if (!r.ok || r.truncated) return null
        return when {
            r.out.contains("YES") -> true
            r.out.contains("NO") -> false
            else -> null
        }
    }

    /** 已存在同名备份时追加 `-1` / `-2` …，避免同一秒两次操作互相覆盖。 */
    private suspend fun uniqueBackupPath(target: String, stamp: String): String? {
        val base = "$target.bak.$stamp"
        val prefix = "$base-"
        val r = Shell.su(
            "b=${shQuote(base)}; i=1; " +
                "while [ -e \"\$b\" ]; do b=${shQuote(prefix)}\"\$i\"; i=\$((i+1)); done; " +
                "printf '%s\\n' \"\$b\"",
        )
        if (!r.ok || r.truncated) return null
        val out = r.out.trim().lineSequence().firstOrNull().orEmpty()
        return out.takeIf { it.startsWith(base) }
    }

    /**
     * 失败后把目标恢复到替换前状态，并**如实**返回结果（不能只写日志）。
     *
     * - 有备份：cp -p 回写 + restorecon，再回读摘要与 [originalHash] 比对，一致才算 RESTORED；
     * - 无备份（原文件本不存在）：删除可能写入的新文件，确认已不存在才算 REMOVED；
     * - 任何一步拿不到确认 → FAILED，调用方必须告诉用户「目标状态未知」。
     */
    private suspend fun rollback(backupPath: String?, target: String, originalHash: String?): RollbackStatus {
        if (backupPath == null) {
            val existsNow = pathExists(target)
            if (existsNow == null) {
                DiagLog.error("install", "无备份可回滚，且无法确认 $target 是否存在")
                return RollbackStatus.FAILED
            }
            if (!existsNow) return RollbackStatus.NOT_NEEDED
            Shell.su("rm -f ${shQuote(target)}")
            val still = pathExists(target)
            if (still == false) {
                DiagLog.warn("install", "无备份可回滚：已删除新创建的 $target")
                return RollbackStatus.REMOVED
            }
            DiagLog.error("install", "无备份可回滚，且无法删除或确认已删除 $target")
            return RollbackStatus.FAILED
        }
        // cp -p 保留属主与权限，但不保留 SELinux 标签；回滚后必须 restorecon，
        // 否则 keystore / keymint daemon 可能因上下文错误拒绝读取回滚后的文件。
        val result = Shell.su(
            "cp -p ${shQuote(backupPath)} ${shQuote(target)} && " +
                "{ restorecon ${shQuote(target)} 2>/dev/null || true; } && echo OK",
        )
        if (!result.ok || result.truncated || !result.out.contains("OK")) {
            DiagLog.error("install", "回滚失败 ${result.brief()}")
            return RollbackStatus.FAILED
        }
        // 不能只信 cp 的退出码：回读摘要必须与替换前一致，否则目标仍可能不是原内容。
        val after = contentHash(target)
        if (originalHash == null || after == null || !originalHash.equals(after, ignoreCase = true)) {
            DiagLog.error("install", "回滚后校验不一致 expected=$originalHash actual=$after")
            return RollbackStatus.FAILED
        }
        DiagLog.warn("install", "已从备份回滚 $target")
        return RollbackStatus.RESTORED
    }

    /** 失败标题：按回滚的真实结果措辞，绝不把「回滚失败」说成「已回滚」。 */
    private fun failureTitle(base: String, status: RollbackStatus): String = when (status) {
        RollbackStatus.RESTORED -> tf("%s，已回滚", base)
        RollbackStatus.REMOVED -> tf("%s，已清理新文件", base)
        RollbackStatus.FAILED -> tf("%s，回滚失败，目标状态未知", base)
        RollbackStatus.NOT_NEEDED -> base
    }

    private fun rollbackNote(status: RollbackStatus, backupPath: String?): String = when (status) {
        RollbackStatus.RESTORED ->
            tf("已从 %s 回滚并回读校验，文件恢复为替换前的内容；原备份保留。", backupPath)
        RollbackStatus.REMOVED ->
            T("原文件本不存在，已删除写入的新文件。")
        RollbackStatus.FAILED ->
            tf("回滚失败：目标文件当前状态未知。原备份仍在 %s，请手动检查或从备份恢复。", backupPath ?: T("（无备份）"))
        RollbackStatus.NOT_NEEDED ->
            T("原文件未改动。")
    }
}
