package dev.mochi.rootbox.core

/** 体检项的灯色。排序也按此顺序：先处理异常，再看提醒，最后是正常项。 */
enum class CheckTone(val label: String) {
    BAD("异常"),
    WARN("注意"),
    UNKNOWN("未确认"),
    OK("正常"),
}

/** 体检项上可执行的跳转动作，由界面路由到对应页面 / 标签。 */
enum class HealthAction(val label: String) {
    ENVIRONMENT("运行环境"),
    MODULE("密钥模块"),
    BACKUP("备份中心"),
    KEYS("密钥库"),
    ATTESTATION("密钥检测"),
    SETTINGS("设置"),
    DIAGNOSTICS("诊断"),
}

data class HealthCheckItem(
    val id: String,
    val title: String,
    val tone: CheckTone,
    val summary: String,
    val detail: String? = null,
    val action: HealthAction? = null,
    val actionLabel: String? = null,
)

data class HealthReport(
    val checkedAt: Long,
    val items: List<HealthCheckItem>,
) {
    val badCount: Int get() = items.count { it.tone == CheckTone.BAD }
    val warnCount: Int get() = items.count { it.tone == CheckTone.WARN }
    val okCount: Int get() = items.count { it.tone == CheckTone.OK }
    val unknownCount: Int get() = items.count { it.tone == CheckTone.UNKNOWN }

    /** 总状态：有异常 → BAD；有提醒 → WARN；全部正常 → OK；否则 UNKNOWN。 */
    val overall: CheckTone
        get() = when {
            badCount > 0 -> CheckTone.BAD
            warnCount > 0 -> CheckTone.WARN
            okCount > 0 && unknownCount == 0 -> CheckTone.OK
            else -> CheckTone.UNKNOWN
        }

    val headline: String
        get() = when (overall) {
            CheckTone.OK -> "一切正常"
            CheckTone.WARN -> "有 $warnCount 项需要注意"
            CheckTone.BAD -> "有 $badCount 项需要处理"
            CheckTone.UNKNOWN -> "部分项目尚未确认"
        }

    val summaryLine: String
        get() = buildString {
            append("异常 $badCount")
            append(" · 注意 $warnCount")
            append(" · 正常 $okCount")
            if (unknownCount > 0) append(" · 未确认 $unknownCount")
        }
}

/** 体检所需的状态快照（由界面从 AppState + 当前权限拼出，纯数据便于单测）。 */
data class HealthInput(
    val root: RootInfo?,
    val rootChecking: Boolean = false,
    val scan: TrickyStoreScan? = null,
    val currentMeta: KeyboxMeta? = null,
    val currentError: String? = null,
    val keyboxLoading: Boolean = false,
    val attestation: AttestationResult? = null,
    val attestationRunning: Boolean = false,
    val backups: BackupScan? = null,
    val backupsLoading: Boolean = false,
    val revocationAt: Long = 0L,
    val revocationCount: Int = 0,
    val reminderEnabled: Boolean = false,
    val reminderNextAt: Long? = null,
    val notificationsGranted: Boolean = true,
    val now: Long = System.currentTimeMillis(),
)

object HealthChecker {

    private const val DAY_MS = 86_400_000L

    fun build(input: HealthInput): HealthReport {
        val items = buildList {
            add(rootItem(input))
            add(selinuxItem(input))
            add(moduleItem(input))
            add(keyboxItem(input))
            add(attestationItem(input))
            add(backupItem(input))
            add(revocationItem(input))
            add(reminderItem(input))
        }
        val ordered = items.sortedBy { it.tone.ordinal }
        return HealthReport(checkedAt = input.now, items = ordered)
    }

    private fun rootItem(input: HealthInput): HealthCheckItem {
        val root = input.root
        return when {
            input.rootChecking || root == null && input.scan == null && input.currentError == null ->
                HealthCheckItem(
                    id = "root",
                    title = "Root 授权",
                    tone = CheckTone.UNKNOWN,
                    summary = if (input.rootChecking) "正在检测…" else "尚未检测",
                    action = HealthAction.ENVIRONMENT,
                )
            root == null -> HealthCheckItem(
                id = "root",
                title = "Root 授权",
                tone = CheckTone.UNKNOWN,
                summary = input.currentError ?: "尚未检测",
                action = HealthAction.ENVIRONMENT,
            )
            root.granted -> HealthCheckItem(
                id = "root",
                title = "Root 授权",
                tone = CheckTone.OK,
                summary = "已授权 · ${root.manager}",
                detail = listOfNotNull(root.uid, root.suPath).joinToString(" · ").ifBlank { null },
            )
            else -> HealthCheckItem(
                id = "root",
                title = "Root 授权",
                tone = CheckTone.BAD,
                summary = "未授权",
                detail = root.message ?: "请在 Root 管理器中允许 Root 工具箱",
                action = HealthAction.ENVIRONMENT,
                actionLabel = "去授权",
            )
        }
    }

    private fun selinuxItem(input: HealthInput): HealthCheckItem {
        val selinux = input.root?.selinux
        return when {
            input.root?.granted != true -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.UNKNOWN,
                summary = "需要 Root 才能读取",
                action = HealthAction.ENVIRONMENT,
            )
            selinux == null -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.UNKNOWN,
                summary = "未读取到状态",
                action = HealthAction.ENVIRONMENT,
            )
            selinux.equals("Enforcing", ignoreCase = true) -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.OK,
                summary = "Enforcing（强制模式）",
            )
            selinux.equals("Permissive", ignoreCase = true) -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.WARN,
                summary = "Permissive（已放宽强制模式）",
                detail = "部分检测与 Root 隐藏可能在 Permissive 下表现异常，非排障需要建议保持 Enforcing。",
            )
            else -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.UNKNOWN,
                summary = selinux,
            )
        }
    }

    private fun moduleItem(input: HealthInput): HealthCheckItem {
        val scan = input.scan
        val ts = scan?.module
        val omk = scan?.omk
        val tsInstalled = ts?.installed == true
        val omkInstalled = omk != null
        val title = "密钥模块"
        return when {
            scan == null -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = "尚未扫描模块",
                action = HealthAction.MODULE,
            )
            tsInstalled && omkInstalled -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.WARN,
                summary = if (scan.omkRunning) "Tricky Store 与 OMK 同时存在，当前由 OMK 接管" else "同时检测到 Tricky Store 与 Oh My Keymint",
                detail = "同时安装两个密钥模块容易互相冲突，建议只保留一个并重启。",
                action = HealthAction.MODULE,
                actionLabel = "查看模块",
            )
            tsInstalled -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.OK,
                summary = "Tricky Store" + (ts?.version?.let { " $it" } ?: "") + " 已安装",
                detail = if (scan.omkRunning) "OMK daemon 正在运行" else null,
                action = HealthAction.MODULE,
            )
            omkInstalled -> HealthCheckItem(
                id = "module",
                title = title,
                tone = if (scan.omkRunning) CheckTone.OK else CheckTone.WARN,
                summary = "Oh My Keymint" + (omk?.version?.let { " $it" } ?: "") +
                    if (scan.omkRunning) " · 接管中" else " · daemon 未运行",
                detail = if (scan.omkRunning) null else "OMK 已安装但 keymint daemon 没有运行，keybox 替换可能不会生效。",
                action = HealthAction.MODULE,
                actionLabel = if (scan.omkRunning) null else "查看模块",
            )
            else -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.BAD,
                summary = "未检测到 Tricky Store 或 Oh My Keymint",
                detail = "没有密钥模块时替换 keybox 不会改变系统认证结果。",
                action = HealthAction.MODULE,
                actionLabel = "去安装",
            )
        }
    }

    private fun keyboxItem(input: HealthInput): HealthCheckItem {
        val meta = input.currentMeta
        val title = "当前 keybox"
        if (input.keyboxLoading) {
            return HealthCheckItem(id = "keybox", title = title, tone = CheckTone.UNKNOWN, summary = "正在读取…")
        }
        if (input.root?.granted != true) {
            return HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = "需要 Root 才能读取当前 keybox",
                detail = input.currentError,
                action = HealthAction.ENVIRONMENT,
            )
        }
        if (meta == null) {
            return HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.BAD,
                summary = "未读取到当前 keybox",
                detail = input.currentError ?: "请确认替换目标路径下存在 keybox.xml。",
                action = HealthAction.MODULE,
                actionLabel = "检查目标",
            )
        }
        val expiry = meta.earliestExpiry
        val brand = meta.rkpBrand?.name
        if (expiry == null) {
            return HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = "已读取，但未找到到期时间",
                detail = brand?.let { "设备来源：$it" },
            )
        }
        val days = KeyboxExpiryPlanner.daysLeft(expiry, input.now)
        val date = KeyboxExpiryPlanner.formatDate(expiry)
        val sourceDetail = brand?.let { "设备来源：$it" }
        return when {
            expiry <= input.now -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.BAD,
                summary = "已于 $date 过期",
                detail = sourceDetail,
                action = HealthAction.KEYS,
                actionLabel = "去更换",
            )
            days <= 7 -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = "还剩 $days 天（$date 到期）",
                detail = listOfNotNull("即将到期，建议尽快更换新的 keybox", sourceDetail).joinToString(" · "),
                action = HealthAction.KEYS,
                actionLabel = "去更换",
            )
            days <= 14 -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = "还剩 $days 天（$date 到期）",
                detail = listOfNotNull("进入两周内，可以开始留意可用 keybox", sourceDetail).joinToString(" · "),
                action = HealthAction.KEYS,
            )
            else -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.OK,
                summary = "有效 · 还剩 $days 天（$date 到期）",
                detail = sourceDetail,
                action = HealthAction.KEYS,
            )
        }
    }

    private fun attestationItem(input: HealthInput): HealthCheckItem {
        val title = "密钥认证"
        val result = input.attestation
        if (input.attestationRunning) {
            return HealthCheckItem(id = "attestation", title = title, tone = CheckTone.UNKNOWN, summary = "正在检测…")
        }
        if (result == null) {
            return HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = "尚未检测",
                action = HealthAction.ATTESTATION,
                actionLabel = "去检测",
            )
        }
        return when (result.verdict) {
            AttestationVerdict.VALID -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = if (result.bootTone == BootTone.WARN) CheckTone.WARN else CheckTone.OK,
                summary = if (result.bootTone == BootTone.WARN) "通过，但引导加载程序未锁定" else "通过 · ${result.grade}",
                detail = if (result.bootTone == BootTone.WARN) result.bootTitle else null,
                action = HealthAction.ATTESTATION,
            )
            AttestationVerdict.UNVERIFIED -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.WARN,
                summary = "待确认：吊销状态未校验",
                detail = result.error,
                action = HealthAction.ATTESTATION,
            )
            AttestationVerdict.UNSUPPORTED -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.WARN,
                summary = "当前环境不支持密钥认证",
                detail = result.error,
                action = HealthAction.ATTESTATION,
            )
            AttestationVerdict.INVALID -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.BAD,
                summary = "未通过",
                detail = result.error ?: "到密钥检测页查看完整原因",
                action = HealthAction.ATTESTATION,
                actionLabel = "看原因",
            )
        }
    }

    private fun backupItem(input: HealthInput): HealthCheckItem {
        val title = "keybox 备份"
        val backups = input.backups
        if (input.backupsLoading) {
            return HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = "正在扫描备份…",
            )
        }
        if (input.root?.granted != true) {
            return HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = "需要 Root 才能扫描备份",
                action = HealthAction.BACKUP,
            )
        }
        if (backups == null) {
            return HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = "尚未扫描备份",
                action = HealthAction.BACKUP,
                actionLabel = "去查看",
            )
        }
        val valid = backups.entries.count { it.valid }
        return when {
            backups.entries.isEmpty() -> HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.WARN,
                summary = "还没有 keybox 备份",
                detail = "第一次替换时会自动备份原文件；现在也可以先到备份中心确认。",
                action = HealthAction.BACKUP,
                actionLabel = "去备份",
            )
            valid == 0 -> HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.WARN,
                summary = "有 ${backups.entries.size} 个备份，但都无法解析",
                detail = backups.warnings.firstOrNull(),
                action = HealthAction.BACKUP,
            )
            else -> HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.OK,
                summary = "已有 ${backups.entries.size} 个备份（$valid 个可恢复）",
                action = HealthAction.BACKUP,
            )
        }
    }

    private fun revocationItem(input: HealthInput): HealthCheckItem {
        val title = "吊销列表"
        if (input.revocationAt <= 0L) {
            return HealthCheckItem(
                id = "revocation",
                title = title,
                tone = CheckTone.WARN,
                summary = "尚未获取 Google 吊销列表",
                detail = "没获取过时，密钥认证只能给出「待确认」或者无法校验吊销状态。",
                action = HealthAction.ATTESTATION,
                actionLabel = "去获取",
            )
        }
        val age = input.now - input.revocationAt
        val at = KeyboxExpiryPlanner.formatDateTime(input.revocationAt)
        return if (age > DAY_MS) {
            val days = (age / DAY_MS).toInt().coerceAtLeast(1)
            HealthCheckItem(
                id = "revocation",
                title = title,
                tone = CheckTone.WARN,
                summary = "$days 天未更新（上次 $at）",
                detail = "超过 24 小时未更新，吊销状态可能不是最新；到密钥检测页重新获取。",
                action = HealthAction.ATTESTATION,
                actionLabel = "去更新",
            )
        } else {
            HealthCheckItem(
                id = "revocation",
                title = title,
                tone = CheckTone.OK,
                summary = "共 ${input.revocationCount} 条 · 更新于 $at",
                action = HealthAction.ATTESTATION,
            )
        }
    }

    private fun reminderItem(input: HealthInput): HealthCheckItem {
        val title = "到期提醒"
        if (!input.reminderEnabled) {
            return HealthCheckItem(
                id = "reminder",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = "未开启",
                detail = "开启后会在 keybox 到期前通过本地通知提醒。",
                action = HealthAction.SETTINGS,
                actionLabel = "去开启",
            )
        }
        if (!input.notificationsGranted) {
            return HealthCheckItem(
                id = "reminder",
                title = title,
                tone = CheckTone.WARN,
                summary = "已开启，但通知权限未授予",
                detail = "没有通知权限时提醒无法送达，到设置里开启通知权限。",
                action = HealthAction.SETTINGS,
                actionLabel = "去授权",
            )
        }
        val next = input.reminderNextAt
        if (next == null) {
            return HealthCheckItem(
                id = "reminder",
                title = title,
                tone = CheckTone.WARN,
                summary = "已开启，但暂时无法安排提醒",
                detail = "读不到当前 keybox 或 keybox 已过期；更换 keybox 后会自动重新安排。",
                action = HealthAction.SETTINGS,
            )
        }
        return HealthCheckItem(
            id = "reminder",
            title = title,
            tone = CheckTone.OK,
            summary = "下次提醒 ${KeyboxExpiryPlanner.formatDateTime(next)}",
            action = HealthAction.SETTINGS,
        )
    }

    /** 生成脱敏的文本体检报告（不含任何 keybox 私钥、证书原文或完整 SHA-256）。 */
    fun toText(report: HealthReport, environment: String? = null): String = buildString {
        appendLine("Root 工具箱 · 一键体检报告")
        appendLine("检测时间：${KeyboxExpiryPlanner.formatDateTime(report.checkedAt)}")
        appendLine("总体状态：${report.headline}（${report.summaryLine}）")
        appendLine()
        val actionable = report.items.filter { it.tone == CheckTone.BAD || it.tone == CheckTone.WARN }
        if (actionable.isNotEmpty()) {
            appendLine("【需要处理】")
            actionable.forEach { item ->
                appendLine("[${item.tone.label}] ${item.title}：${item.summary}")
                item.detail?.takeIf { it.isNotBlank() }?.lines()?.forEach { appendLine("    $it") }
                item.action?.let { appendLine("    处理入口：${item.action.label}") }
            }
            appendLine()
        }
        appendLine("【全部项目】")
        report.items.forEach { item ->
            appendLine("- [${item.tone.label}] ${item.title}：${item.summary}")
        }
        if (!environment.isNullOrBlank()) {
            appendLine()
            appendLine("【设备环境】")
            appendLine(environment.trim())
        }
    }
}
