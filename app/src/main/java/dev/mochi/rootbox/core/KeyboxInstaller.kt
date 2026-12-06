package dev.mochi.rootbox.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class InstallProgress(val phase: String, val fraction: Float)

data class InstallResult(
    val success: Boolean,
    val title: String,
    val detail: String,
    val target: String,
    val backupPath: String?,
    val sha256: String?,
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
     * - **Oh My Keymint**：`/data/adb/omk/omkdata` 指向 `/data/misc/keystore/omk`，
     *   属主是 **keystore 用户**，目录 770、文件 600；它的 keymint daemon 以 keystore 身份读取，
     *   如果按 root 写，daemon 会因权限被拒而继续用旧 keybox。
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

    suspend fun install(
        target: String,
        bytes: ByteArray,
        onProgress: suspend (InstallProgress) -> Unit,
    ): InstallResult {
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

        if (exists) {
            onProgress(InstallProgress("备份原文件", 0.25f))
            val stamp = synchronized(stampFormat) { stampFormat.format(Date()) }
            val backup = "$target.bak.$stamp"
            val originalHash = contentHash(target)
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
            restore(backupPath, target)
            return InstallResult(
                success = false,
                title = "写入失败",
                detail = "写入临时文件失败：${write.brief()}\n${restoreNote(backupPath)}",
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
            restore(backupPath, target)
            return InstallResult(
                success = false,
                title = "替换失败",
                detail = "mv/chmod 失败：${move.brief()}\n${restoreNote(backupPath)}",
                target = target,
                backupPath = backupPath,
                sha256 = meta.sha256,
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
            restore(backupPath, target)
            val reason = when {
                shaKnown -> "SHA-256 不一致（设备 $remoteHash / 本地 ${meta.sha256}）"
                size != null -> "字节数不一致（设备 ${size}B / 本地 ${bytes.size}B）"
                else -> "设备既没有 sha256sum 也读不到文件大小，无法确认写入结果"
            }
            DiagLog.error("install", "校验失败：$reason")
            return InstallResult(
                success = false,
                title = "校验失败，已回滚",
                detail = "$reason。\n${restoreNote(backupPath)}",
                target = target,
                backupPath = backupPath,
                sha256 = meta.sha256,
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

    private suspend fun restore(backupPath: String?, target: String) {
        if (backupPath == null) return
        // cp -p 保留属主与权限，但不保留 SELinux 标签；回滚后必须 restorecon，
        // 否则 keystore / keymint daemon 可能因上下文错误拒绝读取回滚后的文件。
        val result = Shell.su(
            "cp -p ${shQuote(backupPath)} ${shQuote(target)} && " +
                "{ restorecon ${shQuote(target)} 2>/dev/null || true; } && echo OK",
        )
        if (result.out.contains("OK")) {
            DiagLog.warn("install", "已从备份回滚 $target")
        } else {
            DiagLog.error("install", "回滚失败 ${result.brief()}")
        }
    }

    private fun restoreNote(backupPath: String?): String =
        if (backupPath == null) "原文件不存在，无需回滚。" else "已尝试从 $backupPath 回滚，原备份保留。"
}
