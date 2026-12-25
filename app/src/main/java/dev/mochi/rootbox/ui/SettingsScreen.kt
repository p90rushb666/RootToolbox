package dev.mochi.rootbox.ui

import dev.mochi.rootbox.core.canPostNotifications

import dev.mochi.rootbox.i18n.T

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import dev.mochi.rootbox.core.TrickyStoreScanner
import dev.mochi.rootbox.data.AppLanguage
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.i18n.recreateForLocale
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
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
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSliderRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 设置主页：精简为四组 —— 外观 / 密钥库 / 安全与 Root / 通用。
 * 外观完整选项在独立子页 [AppearanceScreen]；本页只保留摘要与入口。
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
    val context = LocalContext.current
    var notifGranted by remember { mutableStateOf(canPostNotifications(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) notifGranted = canPostNotifications(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val expiryDeniedMessage = stringResource(R.string.settings_expiry_reminder_denied)
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifGranted = granted
        if (granted) {
            viewModel.setKeyboxExpiryReminder(true)
        } else {
            viewModel.showMessage(expiryDeniedMessage)
        }
    }
    val appearanceValue = remember(settings) { appearanceSummary(settings) }
    val neverUpdatedLabel = stringResource(R.string.revocation_never_updated)
    val revocationAge = remember(state.revocationAt, neverUpdatedLabel) {
        relativeTime(state.revocationAt, neverLabel = neverUpdatedLabel)
    }
    val appearanceHeader = stringResource(R.string.settings_appearance)
    val keyboxHeader = stringResource(R.string.settings_group_keybox)
    val securityHeader = stringResource(R.string.settings_group_security)
    val generalHeader = stringResource(R.string.settings_group_general)

    // 设置项搜索：空格分隔任一词命中即可，中英文都可以搜。
    val q = query.trim()
    fun hit(keys: String): Boolean {
        if (q.isEmpty()) return true
        return listOf(keys, T(keys)).any { text ->
            text.split(' ').any { k -> k.isNotBlank() && (k.contains(q, ignoreCase = true) || q.contains(k, ignoreCase = true)) }
        }
    }
    val appearanceHit = hit(T("外观 主题 风格 配色 材质 顶栏 玻璃 动效 种子 圆角"))
    val targetHit = hit(T("替换目标 路径 写入"))
    val archivedHit = hit(T("归档 过期 吊销"))
    val keepHit = hit(T("保留 备份 清理"))
    val reminderHit = hit(T("到期提醒 提醒 通知 提前 天数"))
    val cacheHit = hit(T("缓存 离线"))
    val credentialHit = hit(T("设备凭据 凭据 锁屏 校验"))
    val secureHit = hit(T("禁止截屏 截屏 录屏"))
    val detailsHit = hit(T("证书链 明细 认证"))
    val timeoutHit = hit(T("检测超时 超时"))
    val revocationHit = hit(T("吊销列表 吊销 Google"))
    val autoRootHit = hit(T("启动检测 自动检测 Root"))
    val autoUpdateHit = hit(T("启动更新 启动时检查更新 检查更新 新版本 更新 升级 update release"))
    val accessibilityHit = hit(T("无障碍 保活"))
    val languageHit = hit(T("语言 English 中文 language locale"))
    val aboutHit = hit(T("关于 版本 作者 许可 反馈 欢迎页 引导"))
    val keyboxGroupHit = targetHit || archivedHit || keepHit || reminderHit || cacheHit
    val securityGroupHit = credentialHit || secureHit || detailsHit || timeoutHit || revocationHit || autoRootHit || accessibilityHit
    val generalGroupHit = languageHit || autoUpdateHit || aboutHit
    val anyHit = appearanceHit || keyboxGroupHit || securityGroupHit || generalGroupHit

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

        // ---- 外观入口 ----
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
                    value = when (state.targetPath) {
                        TrickyStoreScanner.TS_TARGET -> "Tricky Store"
                        TrickyStoreScanner.OMK_TARGET -> "Oh My Keymint"
                        else -> stringResource(R.string.settings_view)
                    },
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
                        !settings.keyboxExpiryReminder -> stringResource(R.string.settings_expiry_reminder_desc)
                        state.expiryReminderNextAt != null -> stringResource(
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
                                    !canPostNotifications(context)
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
            if (reminderHit && settings.keyboxExpiryReminder && !notifGranted) {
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
                                style = ui.feice.mochi.basic.MochiButtonStyle.Tonal,
                            ) { Text(stringResource(R.string.settings_expiry_reminder_permission_grant)) }
                        },
                    )
                }
            }
            if (reminderHit && settings.keyboxExpiryReminder) {
                row(key = "expiry-reminder-days") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
                    ) {
                        Text(
                            stringResource(R.string.settings_expiry_reminder_days),
                            style = MochiTheme.textStyles.bodyLarge,
                        )
                        Spacer(Modifier.height(10.dp))
                        MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
                            KeyboxExpiryPlanner.ALLOWED_DAYS.forEach { day ->
                                MochiChip(
                                    label = stringResource(R.string.settings_expiry_reminder_day_chip, day),
                                    selected = day in settings.keyboxReminderDays,
                                    onClick = { viewModel.toggleKeyboxReminderDay(day) },
                                )
                            }
                        }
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

        // ---- 安全与 Root ----
        if (securityGroupHit) mochiListSection(key = "security", header = securityHeader) {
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
            if (revocationHit) row(key = "revocation") {
                MochiListRow(
                    title = stringResource(R.string.settings_revocation_title),
                    subtitle = if (state.revocationCount > 0) {
                        stringResource(R.string.settings_revocation_summary, state.revocationCount, revocationAge)
                    } else {
                        stringResource(R.string.settings_revocation_never)
                    },
                    value = if (state.revocationUpdating) {
                        stringResource(R.string.settings_revocation_cancel)
                    } else {
                        stringResource(R.string.settings_revocation_update)
                    },
                    enabled = !state.revocationUpdating,
                    onClick = { showRevocationDialog = true },
                )
            }
            if (state.revocationUpdating && revocationHit) {
                row(key = "revocation-cancel") {
                    MochiListRow(
                        title = stringResource(R.string.settings_revocation_fetching),
                        destructive = true,
                        onClick = { viewModel.cancelRevocationRefresh() },
                    )
                }
            }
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

        // ---- 通用：语言 / 欢迎页 / 关于 ----
        if (generalGroupHit) mochiListSection(key = "general", header = generalHeader) {
            if (autoUpdateHit) row(key = "auto-update") {
                MochiListRow(
                    title = stringResource(R.string.settings_auto_check_update),
                    subtitle = stringResource(R.string.settings_auto_check_update_desc),
                    trailing = {
                        MochiSwitch(settings.autoCheckUpdate, { viewModel.setAutoCheckUpdate(it) })
                    },
                )
            }
            if (languageHit) row(key = "language-entry") {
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
            if (aboutHit) row(key = "welcome") {
                MochiListRow(
                    title = T("重新查看欢迎页"),
                    subtitle = T("重看引导与初始检测"),
                    chevron = true,
                    onClick = { viewModel.setOnboardingDone(false) },
                )
            }
            if (aboutHit) row(key = "about-entry") {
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
        val seedName = if (settings.keyColor == null) T("抹茶") else T("自定义")
        "Mochi · $seedName"
    }
}
