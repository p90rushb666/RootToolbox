package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.BuildConfig
import dev.mochi.rootbox.R
import dev.mochi.rootbox.core.KeyboxExpiryPlanner
import dev.mochi.rootbox.data.AppLanguage
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.i18n.recreateForLocale
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSliderRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold

/**
 * 设置主页：按使用场景分组（外观入口 / 密钥库 / 安全与检测 / 吊销列表 / Root 与模块 / 关于）。
 * 外观的完整选项收在独立子页 [AppearanceScreen]，主页只保留当前配置摘要和入口，保持列表清爽有序。
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: (@Composable () -> Unit)?,
    onOpenAppearance: () -> Unit,
    onOpenTargets: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    var showRevocationDialog by remember { mutableStateOf(false) }
    var showCacheDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { viewModel.refreshKeyboxCacheStats() }
    // LazyListScope 的 DSL 不是 @Composable 上下文，分组标题/说明要在进入脚手架前用 context 取好。
    val context = LocalContext.current
    var notifGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) notifGranted = hasNotificationPermission(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifGranted = granted
        if (granted) {
            viewModel.setKeyboxExpiryReminder(true)
        } else {
            viewModel.showMessage(context.getString(R.string.settings_expiry_reminder_denied))
        }
    }
    val appearanceValue = remember(settings) { appearanceSummary(settings) }
    val revocationAge = remember(state.revocationAt) { revocationAgeText(context, state.revocationAt) }
    val appearanceHeader = context.getString(R.string.settings_appearance)
    val keyboxHeader = context.getString(R.string.settings_group_keybox)
    val securityHeader = context.getString(R.string.settings_group_security)
    val securityFooter = context.getString(R.string.settings_group_security_footer)
    val revocationHeader = context.getString(R.string.settings_revocation_title)
    val revocationFooter = context.getString(R.string.settings_revocation_footer)
    val rootHeader = context.getString(R.string.settings_group_root)
    val languageHeader = context.getString(R.string.settings_group_language)
    val aboutHeader = context.getString(R.string.settings_group_about)

    // 设置项搜索：按关键词（空格分隔任一词命中即可）过滤分组与行；不区分大小写，支持部分匹配。
    val q = query.trim()
    fun hit(keys: String): Boolean {
        if (q.isEmpty()) return true
        // 中英文关键词都可命中：原文与英文词条分别匹配。
        return listOf(keys, T(keys)).any { text ->
            text.split(' ').any { k -> k.isNotBlank() && (k.contains(q, ignoreCase = true) || q.contains(k, ignoreCase = true)) }
        }
    }
    val appearanceHit = hit(T("外观 主题 风格 配色 材质 顶栏 玻璃 种子"))
    val targetHit = hit(T("替换目标 写入 路径"))
    val archivedHit = hit(T("显示归档 归档 过期 吊销"))
    val greenHit = hit(T("三绿 标识 评级"))
    val keepHit = hit(T("保留 备份 清理"))
    val reminderHit = hit(T("到期提醒 提醒 通知 提前 天数"))
    val cacheHit = hit(T("离线缓存 缓存 清理"))
    val credentialHit = hit(T("设备凭据 凭据 锁屏 PIN 生物识别 校验"))
    val secureHit = hit(T("禁止截屏 截屏 录屏 截图"))
    val detailsHit = hit(T("证书链 明细 密钥检测"))
    val timeoutHit = hit(T("检测超时 超时"))
    val revocationHit = hit(T("吊销列表 吊销 Google 更新"))
    val autoRootHit = hit(T("启动时检测 自动检测 Root"))
    val accessibilityHit = hit(T("无障碍 保活 自动恢复 Root"))
    val aboutHit = hit(T("关于 版本 作者 许可 反馈 更新 欢迎页 欢迎 引导"))
    val languageHit = hit(T("语言 English 中文 language locale"))
    val keyboxGroupHit = targetHit || archivedHit || greenHit || keepHit || reminderHit || cacheHit
    val securityGroupHit = credentialHit || secureHit || detailsHit || timeoutHit
    val rootGroupHit = autoRootHit || accessibilityHit
    val anyHit = appearanceHit || keyboxGroupHit || securityGroupHit || revocationHit || rootGroupHit || languageHit || aboutHit

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.settings_title),
        subtitle = stringResource(R.string.settings_subtitle),
        navigationIcon = navigationIcon,
        searchBar = {
            MochiSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = stringResource(R.string.settings_search_placeholder),
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        if (!anyHit) {
            item(key = "search-empty") {
                MochiEmptyState(
                    title = stringResource(R.string.settings_search_empty_title),
                    message = stringResource(R.string.settings_search_empty_message),
                    icon = { MochiLucideIcon("search") },
                )
            }
        }
        // ---- 外观：单个入口行 + 当前配置摘要，完整选项在子页 ----
        if (appearanceHit) mochiListSection(key = "appearance", header = appearanceHeader) {
            row(key = "appearance-entry") {
                MochiListRow(
                    title = stringResource(R.string.settings_appearance_entry),
                    subtitle = stringResource(R.string.settings_appearance_entry_desc),
                    value = appearanceValue,
                    chevron = true,
                    onClick = onOpenAppearance,
                )
            }
        }

        // ---- 密钥库 ----
        if (keyboxGroupHit) mochiListSection(key = "keybox", header = keyboxHeader) {
            if (targetHit) row(key = "target") {
                MochiListRow(
                    title = stringResource(R.string.settings_target),
                    subtitle = stringResource(R.string.settings_target_desc),
                    value = stringResource(R.string.settings_view),
                    chevron = true,
                    onClick = onOpenTargets,
                )
            }
            if (archivedHit) row(key = "archived") {
                MochiListRow(
                    title = stringResource(R.string.settings_show_archived),
                    subtitle = stringResource(R.string.settings_show_archived_desc),
                    trailing = {
                        MochiSwitch(settings.showArchivedByDefault, { viewModel.setShowArchivedDefault(it) })
                    },
                )
            }
            if (greenHit) row(key = "green-badge") {
                MochiListRow(
                    title = stringResource(R.string.settings_green_badge),
                    subtitle = stringResource(R.string.settings_green_badge_desc),
                    trailing = { MochiSwitch(settings.showGreenBadge, { viewModel.setShowGreenBadge(it) }) },
                )
            }
            if (keepHit) row(key = "keep-backups") {
                MochiListSliderRow(
                    value = settings.keepBackups.toFloat(),
                    onValueChange = { viewModel.setKeepBackups(it.roundToInt()) },
                    valueRange = 1f..20f,
                    steps = 18,
                    title = stringResource(R.string.settings_keep_backups),
                    valueText = stringResource(R.string.settings_keep_backups_value, settings.keepBackups),
                    supportingText = stringResource(R.string.settings_keep_backups_desc),
                )
            }
            if (reminderHit) row(key = "expiry-reminder") {
                MochiListRow(
                    title = stringResource(R.string.settings_expiry_reminder),
                    subtitle = when {
                        !settings.keyboxExpiryReminder ->
                            stringResource(R.string.settings_expiry_reminder_desc)
                        state.expiryReminderNextAt != null ->
                            stringResource(
                                R.string.settings_expiry_reminder_next,
                                KeyboxExpiryPlanner.formatDateTime(state.expiryReminderNextAt),
                            )
                        state.currentMeta?.earliestExpiry != null &&
                            state.currentMeta.earliestExpiry <= System.currentTimeMillis() ->
                            stringResource(R.string.settings_expiry_reminder_expired)
                        else -> stringResource(R.string.settings_expiry_reminder_no_keybox)
                    },
                    trailing = {
                        MochiSwitch(
                            checked = settings.keyboxExpiryReminder,
                            onCheckedChange = { want ->
                                if (!want) {
                                    viewModel.setKeyboxExpiryReminder(false)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !hasNotificationPermission(context)
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.setKeyboxExpiryReminder(true)
                                }
                            },
                        )
                    },
                )
            }
            if (reminderHit) if (settings.keyboxExpiryReminder) {
                if (!notifGranted) {
                    row(key = "expiry-reminder-permission") {
                        MochiListRow(
                            title = stringResource(R.string.settings_expiry_reminder_permission_title),
                            subtitle = stringResource(R.string.settings_expiry_reminder_permission_desc),
                            destructive = true,
                            trailing = {
                                MochiButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName),
                                            )
                                        }
                                    },
                                    style = MochiButtonStyle.Tonal,
                                ) { Text(stringResource(R.string.settings_expiry_reminder_permission_grant)) }
                            },
                        )
                    }
                }
                row(key = "expiry-reminder-days") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(
                            stringResource(R.string.settings_expiry_reminder_days),
                            style = MochiTheme.textStyles.bodyLarge,
                        )
                        Spacer(Modifier.height(10.dp))
                        MochiChipGroup(
                            wrap = true,
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            KeyboxExpiryPlanner.ALLOWED_DAYS.forEach { day ->
                                MochiChip(
                                    label = stringResource(R.string.settings_expiry_reminder_day_chip, day),
                                    selected = day in settings.keyboxReminderDays,
                                    onClick = { viewModel.toggleKeyboxReminderDay(day) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.settings_expiry_reminder_days_desc),
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (cacheHit) row(key = "keybox-cache") {
                MochiListRow(
                    title = stringResource(R.string.settings_keybox_cache),
                    subtitle = stringResource(R.string.settings_keybox_cache_desc),
                    value = if (state.keyboxCacheCount > 0) {
                        stringResource(
                            R.string.settings_keybox_cache_value,
                            state.keyboxCacheCount,
                            formatBytes(state.keyboxCacheBytes),
                        )
                    } else {
                        stringResource(R.string.settings_keybox_cache_empty)
                    },
                    enabled = state.keyboxCacheCount > 0,
                    chevron = state.keyboxCacheCount > 0,
                    onClick = { if (state.keyboxCacheCount > 0) showCacheDialog = true },
                )
            }
        }

        // ---- 安全与检测 ----
        if (securityGroupHit) mochiListSection(key = "security", header = securityHeader, footer = securityFooter) {
            if (credentialHit) row(key = "credential") {
                MochiListRow(
                    title = stringResource(R.string.settings_require_credential),
                    subtitle = stringResource(R.string.settings_require_credential_desc),
                    trailing = { MochiSwitch(settings.requireCredential, { viewModel.setRequireCredential(it) }) },
                )
            }
            if (secureHit) row(key = "secure-screen") {
                MochiListRow(
                    title = stringResource(R.string.settings_secure_screen),
                    subtitle = stringResource(R.string.settings_secure_screen_desc),
                    trailing = { MochiSwitch(settings.secureScreen, { viewModel.setSecureScreen(it) }) },
                )
            }
            if (detailsHit) row(key = "details") {
                MochiListRow(
                    title = stringResource(R.string.settings_attestation_details),
                    subtitle = stringResource(R.string.settings_attestation_details_desc),
                    trailing = {
                        MochiSwitch(
                            settings.attestationShowDetails,
                            { viewModel.setAttestationShowDetails(it) },
                        )
                    },
                )
            }
            if (timeoutHit) row(key = "timeout") {
                MochiListPickerRow(
                    title = stringResource(R.string.settings_timeout),
                    options = persistentListOf(
                        stringResource(R.string.settings_timeout_5),
                        stringResource(R.string.settings_timeout_10),
                        stringResource(R.string.settings_timeout_20),
                    ),
                    selectedIndex = when (settings.attestationTimeoutSec) {
                        5 -> 0
                        20 -> 2
                        else -> 1
                    },
                    onSelect = { index ->
                        viewModel.setAttestationTimeout(
                            when (index) {
                                0 -> 5
                                2 -> 20
                                else -> 10
                            },
                        )
                    },
                )
            }
        }

        // ---- 吊销列表 ----
        if (revocationHit) mochiListSection(key = "revocation", header = revocationHeader, footer = revocationFooter) {
            row(key = "revocation-info") {
                MochiListRow(
                    title = stringResource(R.string.settings_revocation_last_update),
                    subtitle = if (state.revocationCount > 0) {
                        stringResource(R.string.settings_revocation_count, state.revocationCount)
                    } else {
                        stringResource(R.string.settings_revocation_never)
                    },
                    value = revocationAge,
                )
            }
            row(key = "revocation-update") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    MochiButton(
                        onClick = {
                            if (state.revocationUpdating) {
                                viewModel.cancelRevocationRefresh()
                            } else {
                                showRevocationDialog = true
                            }
                        },
                        style = MochiButtonStyle.Filled,
                    ) {
                        Text(
                            stringResource(
                                if (state.revocationUpdating) {
                                    R.string.settings_revocation_fetching
                                } else {
                                    R.string.settings_revocation_fetch
                                },
                            ),
                        )
                    }
                }
            }
        }

        // ---- Root 与模块 ----
        if (rootGroupHit) mochiListSection(key = "root", header = rootHeader) {
            if (autoRootHit) row(key = "auto-root") {
                MochiListRow(
                    title = stringResource(R.string.settings_auto_check_root),
                    subtitle = stringResource(R.string.settings_auto_check_root_desc),
                    trailing = { MochiSwitch(settings.autoCheckRoot, { viewModel.setAutoCheckRoot(it) }) },
                )
            }
            if (accessibilityHit) row(key = "auto-accessibility") {
                MochiListRow(
                    title = stringResource(R.string.settings_auto_accessibility),
                    subtitle = stringResource(R.string.settings_auto_accessibility_desc),
                    trailing = {
                        MochiSwitch(
                            settings.autoRestoreAccessibility,
                            { viewModel.setAutoRestoreAccessibility(it) },
                        )
                    },
                )
            }
        }

        // ---- 语言 ----
        if (languageHit) mochiListSection(key = "language", header = languageHeader) {
            row(key = "language-entry") {
                MochiListRow(
                    title = stringResource(R.string.settings_language),
                    subtitle = stringResource(R.string.settings_language_desc),
                    value = stringResource(
                        when (settings.appLanguage) {
                            AppLanguage.SYSTEM -> R.string.settings_language_system
                            AppLanguage.ZH -> R.string.settings_language_zh
                            AppLanguage.EN -> R.string.settings_language_en
                        },
                    ),
                    chevron = true,
                    onClick = { showLanguageDialog = true },
                )
            }
        }

        // ---- 关于 ----
        if (aboutHit) mochiListSection(key = "about", header = aboutHeader) {
            row(key = "welcome") {
                MochiListRow(
                    title = T("重新查看欢迎页"),
                    subtitle = T("重新播放引导：检测 su / 密钥模块 / 当前 keybox，并选择主题"),
                    leading = { MochiLucideIcon("rotate-cw") },
                    chevron = true,
                    onClick = { viewModel.setOnboardingDone(false) },
                )
            }
            row(key = "about-entry") {
                MochiListRow(
                    title = stringResource(R.string.settings_about_entry),
                    subtitle = stringResource(R.string.settings_about_entry_desc),
                    value = "v${BuildConfig.VERSION_NAME}",
                    chevron = true,
                    onClick = onOpenAbout,
                )
            }
        }
    }

    MochiDialog(
        visible = showRevocationDialog,
        onDismissRequest = { showRevocationDialog = false },
        title = stringResource(R.string.settings_revocation_dialog_title),
        message = stringResource(R.string.settings_revocation_dialog_message),
        actions = persistentListOf(
            MochiDialogAction(stringResource(R.string.settings_cancel), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = stringResource(R.string.settings_fetch),
                role = MochiDialogActionRole.Primary,
                onClick = {
                    showRevocationDialog = false
                    viewModel.refreshRevocationList()
                },
            ),
        ),
    )

    if (showCacheDialog) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showCacheDialog = false },
            title = stringResource(R.string.settings_keybox_cache_clear_title),
            message = stringResource(
                R.string.settings_keybox_cache_clear_message,
                state.keyboxCacheCount,
                formatBytes(state.keyboxCacheBytes),
            ),
            actions = persistentListOf(
                MochiDialogAction(
                    label = stringResource(R.string.settings_action_cancel),
                    role = MochiDialogActionRole.Cancel,
                ) { showCacheDialog = false },
                MochiDialogAction(
                    label = stringResource(R.string.settings_action_clear),
                    role = MochiDialogActionRole.Destructive,
                    onClick = {
                        showCacheDialog = false
                        viewModel.clearKeyboxCache()
                    },
                ),
            ),
        )
    }

    if (showLanguageDialog) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showLanguageDialog = false },
            title = stringResource(R.string.settings_language_dialog_title),
            actions = persistentListOf(
                MochiDialogAction(
                    label = stringResource(R.string.settings_cancel),
                    role = MochiDialogActionRole.Cancel,
                ) { showLanguageDialog = false },
            ),
        ) {
            AppLanguage.entries.forEach { option ->
                MochiListRow(
                    title = stringResource(
                        when (option) {
                            AppLanguage.SYSTEM -> R.string.settings_language_system
                            AppLanguage.ZH -> R.string.settings_language_zh
                            AppLanguage.EN -> R.string.settings_language_en
                        },
                    ),
                    checked = settings.appLanguage == option,
                    onClick = {
                        showLanguageDialog = false
                        if (settings.appLanguage != option) {
                            viewModel.setAppLanguage(option)
                            context.recreateForLocale()
                        }
                    },
                )
            }
        }
    }
}

/** 设置主页「外观与主题」入口右侧的当前配置摘要。 */
private fun appearanceSummary(settings: AppSettings): String = when {
    settings.appearanceStyle == AppearanceStyle.IOS -> "iOS"
    settings.nothingPalette -> "Mochi · Nothing"
    settings.monet -> T("Mochi · 壁纸取色")
    else -> {
        // 3.0 起种子色从色板任选（不再有固定命名列表）：默认仍是库的抹茶绿，其余统称自定义。
        val seedName = if (settings.keyColor == null) T("抹茶") else T("自定义")
        "Mochi · $seedName"
    }
}

private fun hasNotificationPermission(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun revocationAgeText(context: android.content.Context, at: Long): String {
    if (at <= 0L) return context.getString(R.string.revocation_never_updated)
    val diff = (System.currentTimeMillis() - at).coerceAtLeast(0L)
    return when {
        diff < 60_000L -> context.getString(R.string.revocation_just_now)
        diff < 3_600_000L -> context.getString(R.string.revocation_minutes_ago, (diff / 60_000L).toInt())
        diff < 86_400_000L -> context.getString(R.string.revocation_hours_ago, (diff / 3_600_000L).toInt())
        else -> context.getString(R.string.revocation_days_ago, (diff / 86_400_000L).toInt())
    }
}
