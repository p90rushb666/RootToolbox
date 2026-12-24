package dev.mochi.rootbox.ui

import dev.mochi.rootbox.core.canPostNotifications

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import dev.mochi.rootbox.core.isKeepAliveComponent
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.DexoptUi
import dev.mochi.rootbox.core.DexoptMode
import dev.mochi.rootbox.core.DexoptScope
import dev.mochi.rootbox.core.DexoptThreads
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiStepSlider
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * dex2oat 编译：选择范围（用户应用 / 全部应用）、模式（快速 / 热点 / 全量）、线程（系统档位 / 2 / 4 / 8 / 全开）。
 * 开始按钮在顶部，下方小字汇总当前设置；进度实时显示并持久化，中断后可继续。
 */
@Composable
fun DexoptScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    // 首次打开可能是系统先弹出「读取应用列表」授权：等用户允许返回页面后重新枚举，
    // 否则第一次枚举拿到的空列表 / 受限列表会一直留在界面上。
    var resumedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.loadDexoptApps(force = true) }
    // Root 就绪后，若无障碍保活被系统关闭，自动用 Root 重新开启（第一次仍由用户手动开启）。
    LaunchedEffect(state.root?.granted) {
        if (state.root?.granted == true) viewModel.autoEnableAccessibility()
    }

    // 页面每次进入 / 重新回到前台，都重新读一次系统状态：
    // 无障碍可能刚被 Root 写入、通知权限可能刚在系统设置里改过、电池白名单也可能变了。
    var permissionTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        permissionTick++
        // 回到页面时再检查一次（已开启会直接返回，幂等）。
        if (state.root?.granted == true) viewModel.autoEnableAccessibility()
    }
    // Root 自动写入系统设置后会递增这个计数，页面据此刷新「已开启 / 未开启」。
    val systemTick by viewModel.systemStateTick.collectAsState()
    LaunchedEffect(systemTick) { permissionTick++ }

    val ui = state.dexopt
    val runtime = ui.runtime
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionTick++
                // 从系统授权弹窗 / 设置页回到本页时强制重扫，允许后列表立刻刷新。
                if (resumedOnce) viewModel.loadDexoptApps(force = true) else resumedOnce = true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationGranted = remember(permissionTick) { canPostNotifications(context) }
    val batteryIgnored = remember(permissionTick) {
        (context.getSystemService(PowerManager::class.java))
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    }
    val accessibilityOn = remember(permissionTick) {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        // 系统写入的是短形式（pkg/.core.KeepAliveService），必须按组件解析而不是 contains 长形式。
        enabled.split(':').any { isKeepAliveComponent(it, context.packageName) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        permissionTick++
        if (!granted) showToast(T("没有通知权限，编译进度只能在应用内查看"))
    }

    var confirmDiscard by remember { mutableStateOf(false) }

    val scopeCount = if (ui.scope.includeSystem) ui.apps.size else ui.apps.count { !it.isSystem }

    MochiLazyCompactTitleScaffold(
        title = T("dex2oat 编译"),
        subtitle = when {
            runtime.running -> tf("编译中 %s/%s", runtime.done + runtime.failed, runtime.total)
            ui.savedJob?.remaining()?.isNotEmpty() == true -> T("有未完成任务，可继续")
            else -> T("选择参数后点顶部「开始编译」")
        },
        navigationIcon = navigationIcon,
    ) {
        // 开始编译 + 当前设置摘要（最顶部）
        item(key = "start") {
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    Box(
                        Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        MochiButton(
                            onClick = { viewModel.startDexopt() },
                            style = MochiButtonStyle.Filled,
                            enabled = !runtime.running && scopeCount > 0 && state.root?.granted == true,
                        ) {
                            Text(
                                when {
                                    state.root?.granted != true -> T("需要 Root 权限")
                                    runtime.running -> T("正在编译…")
                                    scopeCount == 0 -> T("没有可编译的应用")
                                    else -> tf("开始编译 %s 个应用", scopeCount)
                                },
                            )
                        }
                    }
                    Text(
                        tf("范围：%s（%s 个），模式：%s，线程：%s", ui.scope.label, scopeCount, ui.mode.label, ui.threads.label),
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    if (ui.loadingApps) {
                        Text(
                            T("正在读取应用列表…"),
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.outline,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    } else {
                        val hint = ui.error
                            ?: if (ui.apps.isEmpty()) {
                                T("没有读取到可编译的应用，请确认已允许读取应用列表权限后重试。")
                            } else null
                        if (hint != null) {
                            Text(
                                hint,
                                style = MochiTheme.textStyles.footnote,
                                color = if (ui.apps.isEmpty()) scheme.error else scheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (ui.apps.isEmpty()) {
                            MochiButton(
                                onClick = { viewModel.loadDexoptApps(force = true) },
                                style = MochiButtonStyle.Tonal,
                                modifier = Modifier.padding(top = 8.dp),
                            ) { Text(T("重新读取应用列表")) }
                        }
                    }
                }
            }
        }

        // 运行 / 暂停 / 完成状态卡
        DexoptStatusCard(
            ui = ui,
            onPause = { viewModel.pauseDexopt() },
            onResume = { viewModel.resumeDexopt() },
            onDiscard = { confirmDiscard = true },
        )

        mochiListSection(
            key = "scope",
            header = T("编译范围"),
            footer = T("「用户应用」仅第三方；「全部应用」含系统应用，耗时更长。"),
        ) {
            row(key = "scope-chips") {
                MochiChipGroup(
                    modifier = Modifier.fillMaxWidth(),
                    wrap = true,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    DexoptScope.entries.forEach { scope ->
                        val count = if (scope.includeSystem) ui.apps.size else ui.apps.count { !it.isSystem }
                        MochiChip(
                            label = tf("%s（%s）", scope.label, count),
                            selected = ui.scope == scope,
                            onClick = { viewModel.setDexoptScope(scope) },
                        )
                    }
                }
            }
        }

        mochiListSection(key = "mode", header = T("编译模式")) {
            row(key = "mode-slider") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    MochiStepSlider(
                        value = DexoptMode.entries.indexOf(ui.mode),
                        onValueChange = { index ->
                            DexoptMode.entries.getOrNull(index)?.let(viewModel::setDexoptMode)
                        },
                        count = DexoptMode.entries.size,
                        enabled = !runtime.running,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MochiLucideIcon(ui.mode.iconName)
                        Spacer(Modifier.width(6.dp))
                        Text(ui.mode.label, style = MochiTheme.textStyles.bodyLarge)
                    }
                    Text(
                        ui.mode.description,
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }

        mochiListSection(
            key = "threads",
            header = T("编译线程"),
            footer = T("临时 setprop dex2oat 线程数，结束后还原；部分 ROM 会忽略。"),
        ) {
            row(key = "thread-slider") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    MochiStepSlider(
                        value = DexoptThreads.entries.indexOf(ui.threads),
                        onValueChange = { index ->
                            DexoptThreads.entries.getOrNull(index)?.let(viewModel::setDexoptThreads)
                        },
                        count = DexoptThreads.entries.size,
                        enabled = !runtime.running,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MochiLucideIcon(ui.threads.iconName)
                        Spacer(Modifier.width(6.dp))
                        Text(ui.threads.label, style = MochiTheme.textStyles.bodyLarge)
                    }
                }
            }
        }

        mochiListSection(
            key = "permissions",
            header = T("权限与保活"),
            footer = T("这些权限仅降低后台被杀概率，不授予也能编译。"),
        ) {
            row(key = "notif") {
                MochiListRow(
                    title = T("通知权限"),
                    subtitle = T("前台服务需要在通知栏显示进度"),
                    value = if (notificationGranted) T("已授予") else T("未授予"),
                    destructive = !notificationGranted,
                    trailing = if (!notificationGranted) {
                        {
                            MochiButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        showToast(T("当前系统不需要单独授予通知权限"))
                                    }
                                },
                                style = MochiButtonStyle.Tonal,
                            ) { Text(T("授予")) }
                        }
                    } else null,
                )
            }
            row(key = "battery") {
                MochiListRow(
                    title = T("后台无限制"),
                    subtitle = T("加入电池优化白名单，避免编译被中断"),
                    value = if (batteryIgnored) T("已加入") else T("未加入"),
                    destructive = !batteryIgnored,
                    trailing = if (!batteryIgnored) {
                        {
                            MochiButton(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        "package:${context.packageName}".toUri(),
                                    )
                                    runCatching { context.startActivity(intent) }
                                        .onFailure { showToast(T("系统没有提供电池优化设置页")) }
                                },
                                style = MochiButtonStyle.Tonal,
                            ) { Text(T("去设置")) }
                        }
                    } else null,
                )
            }
            row(key = "accessibility") {
                MochiListRow(
                    title = T("无障碍保活"),
                    subtitle = T("只用于提升进程优先级，不读取屏幕内容"),
                    value = if (accessibilityOn) T("已开启") else T("未开启"),
                    destructive = !accessibilityOn,
                    trailing = {
                        MochiButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                }.onFailure { showToast(T("无法打开无障碍设置")) }
                            },
                            style = MochiButtonStyle.Tonal,
                        ) { Text(T("去开启")) }
                    },
                )
            }
        }

        if (ui.reports.isNotEmpty()) {
            mochiListSection(
                key = "reports",
                header = T("编译报告"),
                footer = T("记录每次编译的范围、模式、线程与成败（保留 50 次）。"),
            ) {
                // 历史数据里可能已经存在同 id 的报告（旧版本 append 不去重），
                // 这里再用下标兜底：组合 key 必须唯一，否则下滑触发组合时直接闪退。
                ui.reports.asReversed().take(10).forEachIndexed { index, report ->
                    row(key = "report-${report.id}-$index") {
                        MochiListRow(
                            title = formatDateTime(report.finishedAt),
                            subtitle = tf("成功 %s，失败 %s，%s", report.done, report.failed, threadLabel(report.threads)),
                            value = if (report.failed == 0) T("全部成功") else T("有失败"),
                            destructive = report.failed > 0,
                        )
                    }
                }
            }
        }

    }

    MochiDialog(
        visible = confirmDiscard,
        onDismissRequest = { confirmDiscard = false },
        title = T("放弃未完成的任务？"),
        message = T("已编译的应用记录会被清除，下次需要重新开始。"),
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("放弃"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmDiscard = false
                    viewModel.clearDexoptJob()
                },
            ),
        ),
    )

}

private fun LazyListScope.DexoptStatusCard(
    ui: DexoptUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDiscard: () -> Unit,
) {
    val runtime = ui.runtime
    val saved = ui.savedJob

    when {
        runtime.running -> runningItem(runtime, onPause)

        saved == null -> item {
            MochiListRow(
                title = T("尚未开始"),
                subtitle = T("选择范围、模式、线程后，点顶部「开始编译」。"),
                leading = { MochiLucideIcon("box") },
            )
        }

        saved.finished -> finishedItem(saved, onDiscard)

        else -> pausedItem(saved, onResume, onDiscard)
    }
}

private fun LazyListScope.runningItem(runtime: dev.mochi.rootbox.core.DexoptRuntime, onPause: () -> Unit) {    item {
        val scheme = MochiTheme.colorScheme
        val fraction = if (runtime.total > 0) {
            (runtime.done + runtime.failed).toFloat() / runtime.total.toFloat()
        } else 0f
        val animated by animateFloatAsState(
            targetValue = fraction.coerceIn(0f, 1f),
            animationSpec = tween(200),
            label = "dexopt-progress",
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MochiListDefaults.RowPadding,
                    vertical = MochiListDefaults.RowVerticalPadding,
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MochiProgressRing(progress = animated, size = 34.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    MochiBlurText(
                        text = runtime.currentLabel ?: T("准备中…"),
                        style = MochiTheme.textStyles.bodyLarge,
                    )
                    MochiBlurText(
                        text = tf("%s / %s，失败 %s", runtime.done + runtime.failed, runtime.total, runtime.failed),
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                    )
                }
                MochiButton(onClick = onPause, style = MochiButtonStyle.Tonal) { Text(T("暂停")) }
            }
            Spacer(Modifier.height(10.dp))
            // 分段进度：已编译用主题色、失败用错误色、剩余留轨道色，比单色条信息量大
            val total = runtime.total.coerceAtLeast(1)
            SegmentedProgress(
                done = (runtime.done.toFloat() / total).coerceIn(0f, 1f),
                failed = (runtime.failed.toFloat() / total).coerceIn(0f, 1f),
                modifier = Modifier.fillMaxWidth(),
            )
            runtime.currentPackage?.let {
                Text(
                    it,
                    style = MochiTheme.textStyles.footnote.copy(fontFamily = FontFamily.Monospace),
                    color = scheme.outline,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            // setprop 被 ROM 忽略时如实说明，不让用户以为线程数已经按设置生效。
            runtime.threadNote?.let {
                Text(
                    it,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

private fun LazyListScope.pausedItem(
    saved: dev.mochi.rootbox.core.DexoptJob,
    onResume: () -> Unit,
    onDiscard: () -> Unit,
) {
    item {
        val scheme = MochiTheme.colorScheme
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MochiListDefaults.RowPadding,
                    vertical = MochiListDefaults.RowVerticalPadding,
                ),
        ) {
            Text(T("上次任务未完成"), style = MochiTheme.textStyles.bodyLarge)
            Text(
                tf("已完成 %s / %s，剩余 %s 个应用", saved.done.size, saved.packages.size, saved.remaining().size),
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MochiButton(onClick = onResume, style = MochiButtonStyle.Filled) { Text(T("继续")) }
                MochiButton(onClick = onDiscard, style = MochiButtonStyle.Tonal) { Text(T("放弃")) }
            }
        }
    }
}

private fun LazyListScope.finishedItem(
    saved: dev.mochi.rootbox.core.DexoptJob,
    onDiscard: () -> Unit,
) {
    item {
        val scheme = MochiTheme.colorScheme
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MochiListDefaults.RowPadding,
                    vertical = MochiListDefaults.RowVerticalPadding,
                ),
        ) {
            Text(T("编译完成"), style = MochiTheme.textStyles.bodyLarge)
            Text(
                tf("成功 %s，失败 %s", saved.done.size, saved.failed.size),
                style = MochiTheme.textStyles.footnote,
                color = if (saved.failed.isEmpty()) scheme.onSurfaceVariant else scheme.error,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (saved.failed.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                MochiButton(onClick = onDiscard, style = MochiButtonStyle.Tonal) { Text(T("清除记录")) }
            }
        }
    }

    // 失败详情：展开每个失败应用的具体原因，方便排查。
    saved.failed.forEach { (pkg, error) ->
        item(key = "fail-$pkg") {
            MochiListRow(
                title = saved.labels[pkg] ?: pkg,
                subtitle = error,
                destructive = true,
                leading = { MochiLucideIcon("circle-exclamation-point") },
            )
        }
    }
}

private val DexoptMode.iconName: String
    get() = when (this) {
        DexoptMode.QUICKEN -> "zap"
        DexoptMode.SPEED_PROFILE -> "flame"
        DexoptMode.SPEED -> "gauge"
    }

private val DexoptThreads.iconName: String
    get() = when (this) {
        DexoptThreads.SYSTEM -> "settings"
        DexoptThreads.ALL -> "zap"
        else -> "sliders-horizontal"
    }

private fun threadLabel(threads: Int): String =
    DexoptThreads.entries.firstOrNull { it.value == threads }?.label ?: T("系统档位")

/**
 * 三段进度条：已编译（主题色）/ 失败（错误色）/ 剩余（轨道色）。
 * MochiProgressBar 只有单色，这里自己拼三段，能一眼看出「有多少是失败掉的」。
 */
@Composable
private fun SegmentedProgress(done: Float, failed: Float, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    val remain = (1f - done - failed).coerceAtLeast(0f)
    Row(
        modifier
            .height(8.dp)
            .clip(MochiTheme.shapes.full)
            .background(scheme.surfaceVariant),
    ) {
        if (done > 0f) Box(Modifier.weight(done).fillMaxHeight().background(scheme.primary))
        if (failed > 0f) Box(Modifier.weight(failed).fillMaxHeight().background(scheme.error))
        if (remain > 0f) Box(Modifier.weight(remain).fillMaxHeight())
    }
}
