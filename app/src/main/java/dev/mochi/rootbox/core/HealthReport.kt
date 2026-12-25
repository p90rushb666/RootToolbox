package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

/** 体检项的灯色。排序也按此顺序：先处理异常，再看提醒，最后是正常项。 */
enum class CheckTone(private val labelZh: String) {
    BAD("异常"),
    WARN("注意"),
    UNKNOWN("未确认"),
    OK("正常");

    val label: String get() = T(labelZh)
}

/** 体检项上可执行的跳转动作，由界面路由到对应页面 / 标签。 */
enum class HealthAction(private val labelZh: String) {
    // 构造参数只存中文原文，getter 再按当前语言翻译（T() 放在这里会在类加载时求值一次）。
    ENVIRONMENT("运行环境"),
    MODULE("密钥模块"),
    BACKUP("备份中心"),
    KEYS("密钥库"),
    ATTESTATION("密钥检测"),
    SETTINGS("设置"),
    DIAGNOSTICS("诊断");

    val label: String get() = T(labelZh)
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
            CheckTone.OK -> T("一切正常")
            CheckTone.WARN -> tf("有 %s 项需要注意", warnCount)
            CheckTone.BAD -> tf("有 %s 项需要处理", badCount)
            CheckTone.UNKNOWN -> T("部分项目尚未确认")
        }

    val summaryLine: String
        get() = buildString {
            append(tf("异常 %s", badCount))
            append(tf(" · 注意 %s", warnCount))
            append(tf(" · 正常 %s", okCount))
            if (unknownCount > 0) append(tf(" · 未确认 %s", unknownCount))
        }
}

/** 体检所需的状态快照（由界面从 AppState + 当前权限拼出，纯数据便于单测）。 */
data class HealthInput(
    val root: RootInfo?,
    val rootChecking: Boolean = false,
    val scan: TrickyStoreScan? = null,
    val moduleLoad: ModuleLoadStatus? = null,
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
                    title = T("Root 授权"),
                    tone = CheckTone.UNKNOWN,
                    summary = if (input.rootChecking) T("正在检测…") else T("尚未检测"),
                    action = HealthAction.ENVIRONMENT,
                )
            root == null -> HealthCheckItem(
                id = "root",
                title = T("Root 授权"),
                tone = CheckTone.UNKNOWN,
                summary = input.currentError ?: T("尚未检测"),
                action = HealthAction.ENVIRONMENT,
            )
            root.granted -> HealthCheckItem(
                id = "root",
                title = T("Root 授权"),
                tone = CheckTone.OK,
                summary = tf("已授权 · %s", root.manager),
                detail = listOfNotNull(root.uid, root.suPath).joinToString(" · ").ifBlank { null },
            )
            else -> HealthCheckItem(
                id = "root",
                title = T("Root 授权"),
                tone = CheckTone.BAD,
                summary = T("未授权"),
                detail = root.message ?: T("请在 Root 管理器中允许 Root 工具箱"),
                action = HealthAction.ENVIRONMENT,
                actionLabel = T("去授权"),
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
                summary = T("需要 Root 才能读取"),
                action = HealthAction.ENVIRONMENT,
            )
            selinux == null -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.UNKNOWN,
                summary = T("未读取到状态"),
                action = HealthAction.ENVIRONMENT,
            )
            selinux.equals("Enforcing", ignoreCase = true) -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.OK,
                summary = T("Enforcing（强制模式）"),
            )
            selinux.equals("Permissive", ignoreCase = true) -> HealthCheckItem(
                id = "selinux",
                title = "SELinux",
                tone = CheckTone.WARN,
                summary = T("Permissive（已放宽强制模式）"),
                detail = T("部分检测与 Root 隐藏可能在 Permissive 下表现异常，非排障需要建议保持 Enforcing。"),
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
        val load = input.moduleLoad
        val ts = scan?.module
        val omk = scan?.omk
        val tsInstalled = ts?.installed == true
        val omkInstalled = omk != null
        val title = T("密钥模块")
        if (load != null) {
            val version = if (load.tsRunning) load.tsVersion else load.omkVersion
            val activeLabel = if (load.tsRunning) load.tsLabel else load.omkLabel
            val allInstalled = load.tsInstalled || load.omkInstalled
            val active = load.tsRunning || load.omkRunning
            val healthy = active && !load.conflict && !load.tsMultipleInstalled &&
                !load.tsRunningWhileDisabled && !load.omkRunningWhileDisabled &&
                !load.bothEnabled
            return when {
                load.headline == T("状态未知") -> HealthCheckItem(
                    id = "module",
                    title = title,
                    tone = CheckTone.UNKNOWN,
                    summary = load.headline,
                    detail = load.detail,
                    action = HealthAction.MODULE,
                )
                !allInstalled && !active -> HealthCheckItem(
                    id = "module",
                    title = title,
                    tone = CheckTone.BAD,
                    summary = T("未检测到 Tricky Store 或 Oh My Keymint"),
                    detail = load.detail,
                    action = HealthAction.MODULE,
                    actionLabel = T("去安装"),
                )
                active -> HealthCheckItem(
                    id = "module",
                    title = title,
                    tone = if (healthy) CheckTone.OK else CheckTone.WARN,
                    summary = activeLabel + (version?.let { " $it" } ?: "") +
                        if (healthy) T(" · 接管中") else " · " + load.headline,
                    detail = if (healthy) null else load.detail,
                    action = HealthAction.MODULE,
                    actionLabel = if (healthy) null else T("查看模块"),
                )
                else -> {
                    val (label, shownVersion) = when {
                        load.tsEnabled -> load.tsLabel to load.tsVersion
                        load.omkEnabled -> load.omkLabel to load.omkVersion
                        load.tsInstalled -> load.tsLabel to load.tsVersion
                        else -> load.omkLabel to load.omkVersion
                    }
                    HealthCheckItem(
                        id = "module",
                        title = title,
                        tone = CheckTone.WARN,
                        summary = label + (shownVersion?.let { " $it" } ?: "") + " · " + load.headline,
                        detail = load.detail,
                        action = HealthAction.MODULE,
                        actionLabel = T("查看模块"),
                    )
                }
            }
        }
        return when {
            scan == null -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = T("尚未扫描模块"),
                action = HealthAction.MODULE,
            )
            tsInstalled && omkInstalled -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.WARN,
                summary = if (scan.omkRunning) T("Tricky Store 与 OMK 同时存在，当前由 OMK 接管") else T("同时检测到 Tricky Store 与 Oh My Keymint"),
                detail = T("同时安装两个密钥模块容易互相冲突，建议只保留一个并重启。"),
                action = HealthAction.MODULE,
                actionLabel = T("查看模块"),
            )
            tsInstalled -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.OK,
                summary = "Tricky Store" + (ts?.version?.let { " $it" } ?: "") + T(" 已安装"),
                detail = if (scan.omkRunning) T("OMK daemon 正在运行") else null,
                action = HealthAction.MODULE,
            )
            omkInstalled -> HealthCheckItem(
                id = "module",
                title = title,
                tone = if (scan.omkRunning) CheckTone.OK else CheckTone.WARN,
                summary = "Oh My Keymint" + (omk?.version?.let { " $it" } ?: "") +
                    if (scan.omkRunning) T(" · 接管中") else T(" · daemon 未运行"),
                detail = if (scan.omkRunning) null else T("OMK 已安装但 keymint daemon 没有运行，keybox 替换可能不会生效。"),
                action = HealthAction.MODULE,
                actionLabel = if (scan.omkRunning) null else T("查看模块"),
            )
            else -> HealthCheckItem(
                id = "module",
                title = title,
                tone = CheckTone.BAD,
                summary = T("未检测到 Tricky Store 或 Oh My Keymint"),
                detail = T("没有密钥模块时替换 keybox 不会改变系统认证结果。"),
                action = HealthAction.MODULE,
                actionLabel = T("去安装"),
            )
        }
    }

    private fun keyboxItem(input: HealthInput): HealthCheckItem {
        val meta = input.currentMeta
        val title = T("当前 keybox")
        if (input.keyboxLoading) {
            return HealthCheckItem(id = "keybox", title = title, tone = CheckTone.UNKNOWN, summary = T("正在读取…"))
        }
        if (input.root?.granted != true) {
            return HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = T("需要 Root 才能读取当前 keybox"),
                detail = input.currentError,
                action = HealthAction.ENVIRONMENT,
            )
        }
        if (meta == null) {
            return HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.BAD,
                summary = T("未读取到当前 keybox"),
                detail = input.currentError ?: T("请确认替换目标路径下存在 keybox.xml。"),
                action = HealthAction.MODULE,
                actionLabel = T("检查目标"),
            )
        }
        val expiry = meta.earliestExpiry
        val brand = meta.rkpBrand?.name
        if (expiry == null) {
            return HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = T("已读取，但未找到到期时间"),
                detail = brand?.let { tf("设备来源：%s", it) },
            )
        }
        val days = KeyboxExpiryPlanner.daysLeft(expiry, input.now)
        val date = KeyboxExpiryPlanner.formatDate(expiry)
        val sourceDetail = brand?.let { tf("设备来源：%s", it) }
        return when {
            expiry <= input.now -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.BAD,
                summary = tf("已于 %s 过期", date),
                detail = sourceDetail,
                action = HealthAction.KEYS,
                actionLabel = T("去更换"),
            )
            days <= 7 -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = tf("还剩 %s 天（%s 到期）", days, date),
                detail = listOfNotNull(T("即将到期，建议尽快更换新的 keybox"), sourceDetail).joinToString(" · "),
                action = HealthAction.KEYS,
                actionLabel = T("去更换"),
            )
            days <= 14 -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.WARN,
                summary = tf("还剩 %s 天（%s 到期）", days, date),
                detail = listOfNotNull(T("进入两周内，可以开始留意可用 keybox"), sourceDetail).joinToString(" · "),
                action = HealthAction.KEYS,
            )
            else -> HealthCheckItem(
                id = "keybox",
                title = title,
                tone = CheckTone.OK,
                summary = tf("有效 · 还剩 %s 天（%s 到期）", days, date),
                detail = sourceDetail,
                action = HealthAction.KEYS,
            )
        }
    }

    private fun attestationItem(input: HealthInput): HealthCheckItem {
        val title = T("密钥认证")
        val result = input.attestation
        if (input.attestationRunning) {
            return HealthCheckItem(id = "attestation", title = title, tone = CheckTone.UNKNOWN, summary = T("正在检测…"))
        }
        if (result == null) {
            return HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = T("尚未检测"),
                action = HealthAction.ATTESTATION,
                actionLabel = T("去检测"),
            )
        }
        return when (result.verdict) {
            AttestationVerdict.VALID -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = if (result.bootTone == BootTone.WARN) CheckTone.WARN else CheckTone.OK,
                summary = if (result.bootTone == BootTone.WARN) T("通过，但引导加载程序未锁定") else tf("通过 · %s", result.grade),
                detail = if (result.bootTone == BootTone.WARN) result.bootTitle else null,
                action = HealthAction.ATTESTATION,
            )
            AttestationVerdict.UNVERIFIED -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.WARN,
                summary = T("待确认：吊销状态未校验"),
                detail = result.error,
                action = HealthAction.ATTESTATION,
            )
            AttestationVerdict.UNSUPPORTED -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.WARN,
                summary = T("当前环境不支持密钥认证"),
                detail = result.error,
                action = HealthAction.ATTESTATION,
            )
            AttestationVerdict.INVALID -> HealthCheckItem(
                id = "attestation",
                title = title,
                tone = CheckTone.BAD,
                summary = T("未通过"),
                detail = result.error ?: T("到密钥检测页查看完整原因"),
                action = HealthAction.ATTESTATION,
                actionLabel = T("看原因"),
            )
        }
    }

    private fun backupItem(input: HealthInput): HealthCheckItem {
        val title = T("keybox 备份")
        val backups = input.backups
        if (input.backupsLoading) {
            return HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = T("正在扫描备份…"),
            )
        }
        if (input.root?.granted != true) {
            return HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = T("需要 Root 才能扫描备份"),
                action = HealthAction.BACKUP,
            )
        }
        if (backups == null) {
            return HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = T("尚未扫描备份"),
                action = HealthAction.BACKUP,
                actionLabel = T("去查看"),
            )
        }
        val valid = backups.entries.count { it.valid }
        return when {
            backups.entries.isEmpty() -> HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.WARN,
                summary = T("还没有 keybox 备份"),
                detail = T("第一次替换时会自动备份原文件；现在也可以先到备份中心确认。"),
                action = HealthAction.BACKUP,
                actionLabel = T("去备份"),
            )
            valid == 0 -> HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.WARN,
                summary = tf("有 %s 个备份，但都无法解析", backups.entries.size),
                detail = backups.warnings.firstOrNull(),
                action = HealthAction.BACKUP,
            )
            else -> HealthCheckItem(
                id = "backup",
                title = title,
                tone = CheckTone.OK,
                summary = tf("已有 %s 个备份（%s 个可恢复）", backups.entries.size, valid),
                action = HealthAction.BACKUP,
            )
        }
    }

    private fun revocationItem(input: HealthInput): HealthCheckItem {
        val title = T("吊销列表")
        if (input.revocationAt <= 0L) {
            return HealthCheckItem(
                id = "revocation",
                title = title,
                tone = CheckTone.WARN,
                summary = T("尚未获取 Google 吊销列表"),
                detail = T("没获取过时，密钥认证只能给出「待确认」或者无法校验吊销状态。"),
                action = HealthAction.ATTESTATION,
                actionLabel = T("去获取"),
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
                summary = tf("%s 天未更新（上次 %s）", days, at),
                detail = T("超过 24 小时未更新，吊销状态可能不是最新；到密钥检测页重新获取。"),
                action = HealthAction.ATTESTATION,
                actionLabel = T("去更新"),
            )
        } else {
            HealthCheckItem(
                id = "revocation",
                title = title,
                tone = CheckTone.OK,
                summary = tf("共 %s 条 · 更新于 %s", input.revocationCount, at),
                action = HealthAction.ATTESTATION,
            )
        }
    }

    private fun reminderItem(input: HealthInput): HealthCheckItem {
        val title = T("到期提醒")
        if (!input.reminderEnabled) {
            return HealthCheckItem(
                id = "reminder",
                title = title,
                tone = CheckTone.UNKNOWN,
                summary = T("未开启"),
                detail = T("开启后会在 keybox 到期前通过本地通知提醒。"),
                action = HealthAction.SETTINGS,
                actionLabel = T("去开启"),
            )
        }
        if (!input.notificationsGranted) {
            return HealthCheckItem(
                id = "reminder",
                title = title,
                tone = CheckTone.WARN,
                summary = T("已开启，但通知权限未授予"),
                detail = T("没有通知权限时提醒无法送达，到设置里开启通知权限。"),
                action = HealthAction.SETTINGS,
                actionLabel = T("去授权"),
            )
        }
        val next = input.reminderNextAt
        if (next == null) {
            return HealthCheckItem(
                id = "reminder",
                title = title,
                tone = CheckTone.WARN,
                summary = T("已开启，但暂时无法安排提醒"),
                detail = T("读不到当前 keybox 或 keybox 已过期；更换 keybox 后会自动重新安排。"),
                action = HealthAction.SETTINGS,
            )
        }
        return HealthCheckItem(
            id = "reminder",
            title = title,
            tone = CheckTone.OK,
            summary = tf("下次提醒 %s", KeyboxExpiryPlanner.formatDateTime(next)),
            action = HealthAction.SETTINGS,
        )
    }

    /** 生成脱敏的文本体检报告（不含任何 keybox 私钥、证书原文或完整 SHA-256）。 */
    fun toText(report: HealthReport, environment: String? = null): String = buildString {
        appendLine(T("Root 工具箱 · 一键体检报告"))
        appendLine(tf("检测时间：%s", KeyboxExpiryPlanner.formatDateTime(report.checkedAt)))
        appendLine(tf("总体状态：%s（%s）", report.headline, report.summaryLine))
        appendLine()
        val actionable = report.items.filter { it.tone == CheckTone.BAD || it.tone == CheckTone.WARN }
        if (actionable.isNotEmpty()) {
            appendLine(T("【需要处理】"))
            actionable.forEach { item ->
                appendLine(tf("[%s] %s：%s", item.tone.label, item.title, item.summary))
                item.detail?.takeIf { it.isNotBlank() }?.lines()?.forEach { appendLine("    $it") }
                item.action?.let { appendLine(tf("    处理入口：%s", item.action.label)) }
            }
            appendLine()
        }
        appendLine(T("【全部项目】"))
        report.items.forEach { item ->
            appendLine(tf("- [%s] %s：%s", item.tone.label, item.title, item.summary))
        }
        if (!environment.isNullOrBlank()) {
            appendLine()
            appendLine(T("【设备环境】"))
            appendLine(environment.trim())
        }
    }
}
