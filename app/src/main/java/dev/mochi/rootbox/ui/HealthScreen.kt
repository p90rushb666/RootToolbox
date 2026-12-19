package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.core.CheckTone
import dev.mochi.rootbox.core.DeviceEnvironmentCollector
import dev.mochi.rootbox.core.HealthAction
import dev.mochi.rootbox.core.HealthChecker
import dev.mochi.rootbox.core.HealthCheckItem
import dev.mochi.rootbox.core.HealthInput
import dev.mochi.rootbox.core.HealthReport
import dev.mochi.rootbox.core.KeyboxExpiryPlanner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

private val HealthGreen = Color(0xFF239A68)
private val HealthAmber = Color(0xFFCE912B)
private val HealthRed = Color(0xFFD65050)

/**
 * 一键体检：把 Root、SELinux、密钥模块、当前 keybox、密钥认证、备份、吊销列表与到期提醒
 * 汇总成一页健康灯与待办建议；每条可直接跳到对应页面处理，报告可复制 / 分享（已脱敏）。
 */
@Composable
fun HealthScreen(
    state: AppState,
    settings: AppSettings,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    onAction: (HealthAction) -> Unit,
    showToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    val scope = rememberCoroutineScope()
    var refreshTick by remember { mutableIntStateOf(0) }
    var manualRefreshing by remember { mutableStateOf(false) }
    var manualWaitAttestation by remember { mutableStateOf(false) }
    var envText by remember { mutableStateOf<String?>(null) }
    val notifGranted = remember(refreshTick) { hasHealthNotificationPermission(context) }

    // 进入体检页时自动扫描一次备份：冷启动后还没打开过备份中心，不能一直停在「尚未扫描」。
    LaunchedEffect(state.rootChecking, state.root?.granted, state.backups) {
        if (!state.rootChecking && state.root?.granted == true &&
            state.backups == null && !state.backupsLoading
        ) {
            viewModel.loadBackups()
        }
    }

    LaunchedEffect(refreshTick) {
        envText = DeviceEnvironmentCollector.collect(
            context = context,
            root = state.root,
            scan = state.scan,
            targetPath = state.targetPath,
            meta = state.currentMeta,
            backupCount = state.backups?.entries?.size,
        ).toText()
    }

    val report = remember(
        state.root, state.rootChecking, state.scan, state.currentMeta, state.currentError,
        state.keyboxLoading, state.attestation, state.attestationRunning, state.backups,
        state.backupsLoading, state.revocationAt, state.revocationCount, state.expiryReminderNextAt,
        settings.keyboxExpiryReminder, notifGranted, refreshTick,
    ) {
        HealthChecker.build(
            HealthInput(
                root = state.root,
                rootChecking = state.rootChecking,
                scan = state.scan,
                currentMeta = state.currentMeta,
                currentError = state.currentError,
                keyboxLoading = state.keyboxLoading,
                attestation = state.attestation,
                attestationRunning = state.attestationRunning,
                backups = state.backups,
                backupsLoading = state.backupsLoading,
                revocationAt = state.revocationAt,
                revocationCount = state.revocationCount,
                reminderEnabled = settings.keyboxExpiryReminder,
                reminderNextAt = state.expiryReminderNextAt,
                notificationsGranted = notifGranted,
                now = System.currentTimeMillis(),
            ),
        )
    }
    val reportText = remember(report, envText) { HealthChecker.toText(report, envText) }
    // 进度提示只跟随本轮体检能确定结束的状态：认证检测在无网络环境可能很久才超时，
    // 首次进入不拿它当阻塞条件；手动重新体检时只等本轮新发起的认证，并设最长等待上限。
    val busy = manualRefreshing || state.rootChecking || state.scanning || state.keyboxLoading ||
        state.backupsLoading || envText == null
    val progressParts = buildList {
        if (state.rootChecking || state.scanning || state.keyboxLoading) add(T("Root 与密钥模块"))
        if (manualRefreshing && manualWaitAttestation && state.attestationRunning) add(T("密钥认证"))
        if (state.backupsLoading) add(T("keybox 备份"))
        if (envText == null) add(T("设备环境"))
    }
    val progressText = if (progressParts.isEmpty()) {
        T("正在汇总结果…")
    } else {
        tf("正在检查%s…", progressParts.joinToString(T("、")))
    }

    fun copyReport() {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("RootToolbox", reportText))
        showToast(T("已复制体检报告"))
    }

    fun shareReport() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, T("Root 工具箱体检报告"))
            putExtra(Intent.EXTRA_TEXT, reportText)
        }
        val ok = runCatching {
            context.startActivity(Intent.createChooser(intent, T("分享体检报告")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (!ok) showToast(T("没有可分享的应用"))
    }

    MochiLazyCompactTitleScaffold(
        title = T("一键体检"),
        subtitle = tf("检测于 %s", KeyboxExpiryPlanner.formatDateTime(report.checkedAt)),
        navigationIcon = navigationIcon,
        actions = {
            MochiBarGroup(navId = "health.actions") {
                MochiBarGroupItem(
                    onClick = { copyReport() },
                    navId = "health.copy",
                    contentKey = "copy",
                ) { MochiLucideIcon("copy", contentDescription = T("复制体检报告")) }
                MochiBarGroupItem(
                    onClick = {
                        if (!manualRefreshing) {
                            // 重新跑一遍环境与认证：Root/模块重新检测，认证结果与吊销列表同时刷新。
                            val startedAt = System.currentTimeMillis()
                            val attestWasIdle = !viewModel.state.value.attestationRunning
                            manualRefreshing = true
                            manualWaitAttestation = attestWasIdle
                            viewModel.refreshRoot()
                            viewModel.runAttestation()
                            if (state.root?.granted == true) viewModel.loadBackups()
                            refreshTick += 1
                            scope.launch {
                                // 进度提示至少停留一小会儿，避免秒完成时一闪而过；
                                // 用 ViewModel 的实时状态判断结束，而不是当前组合捕获的旧 state。
                                delay(700)
                                while (true) {
                                    val s = viewModel.state.value
                                    val localBusy = s.rootChecking || s.scanning || s.keyboxLoading || s.backupsLoading
                                    val attestBusy = manualWaitAttestation && s.attestationRunning &&
                                        System.currentTimeMillis() - startedAt < 8_000L
                                    if (!localBusy && !attestBusy) break
                                    delay(150)
                                }
                                delay(250)
                                manualRefreshing = false
                                manualWaitAttestation = false
                            }
                        }
                    },
                    navId = "health.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(busy, T("重新体检")) }
            }
        },
    ) {
        if (busy) {
            item(key = "progress") {
                MochiListCard {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MochiActivityIndicator(size = 24.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (manualRefreshing) T("正在重新体检…") else T("正在体检…"),
                                style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                progressText,
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "summary") {
            val toneColor = toneColor(report.overall)
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(MochiTheme.shapes.large)
                            .background(toneColor.copy(alpha = 0.14f))
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(toneColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            MochiLucideIcon(toneIcon(report.overall), tint = toneColor, size = 22.dp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                report.headline,
                                style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = toneColor,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                report.summaryLine,
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MochiButton(
                            onClick = { copyReport() },
                            style = MochiButtonStyle.Tonal,
                            modifier = Modifier.weight(1f),
                        ) { Text(T("复制报告")) }
                        MochiButton(
                            onClick = { shareReport() },
                            style = MochiButtonStyle.Tonal,
                            modifier = Modifier.weight(1f),
                        ) { Text(T("分享报告")) }
                    }
                }
            }
        }

        val actionable = report.items.filter { it.tone == CheckTone.BAD || it.tone == CheckTone.WARN }
        val others = report.items.filter { it.tone == CheckTone.UNKNOWN || it.tone == CheckTone.OK }

        if (actionable.isEmpty()) {
            item(key = "all-clear") {
                MochiListCard {
                    MochiListRow(
                        title = T("没有需要处理的项"),
                        subtitle = T("下面仍可查看未确认或已就绪的检查项。"),
                        leading = { MochiLucideIcon("shield-check", tint = HealthGreen) },
                    )
                }
            }
        } else {
            mochiListSection(key = "actionable", header = tf("需要处理（%s）", actionable.size)) {
                actionable.forEach { item ->
                    row(key = item.id) { healthRow(item, onAction) }
                }
            }
        }

        if (others.isNotEmpty()) {
            mochiListSection(key = "others", header = tf("其他检查（%s）", others.size)) {
                others.forEach { item ->
                    row(key = item.id) { healthRow(item, onAction) }
                }
            }
        }
    }
}

@Composable
private fun healthRow(item: HealthCheckItem, onAction: (HealthAction) -> Unit) {
    val tone = item.tone
    val color = toneColor(tone)
    MochiListRow(
        title = item.title,
        subtitle = buildString {
            append(item.summary)
            item.detail?.takeIf { it.isNotBlank() }?.let { append("\n").append(it) }
            item.action?.let { action ->
                append("\n")
                append(if (item.actionLabel != null) tf("%s · 前往%s", item.actionLabel, action.label) else tf("点按前往%s", action.label))
            }
        },
        leading = {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color),
            )
        },
        value = tone.label,
        destructive = tone == CheckTone.BAD,
        chevron = item.action != null,
        onClick = { item.action?.let(onAction) },
    )
}

private fun toneColor(tone: CheckTone): Color = when (tone) {
    CheckTone.OK -> HealthGreen
    CheckTone.WARN -> HealthAmber
    CheckTone.BAD -> HealthRed
    CheckTone.UNKNOWN -> Color(0xFF8A8F98)
}

private fun toneIcon(tone: CheckTone): String = when (tone) {
    CheckTone.OK -> "shield-check"
    CheckTone.WARN -> "triangle-exclamation-point"
    CheckTone.BAD -> "circle-exclamation-point"
    CheckTone.UNKNOWN -> "info"
}

private fun hasHealthNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
