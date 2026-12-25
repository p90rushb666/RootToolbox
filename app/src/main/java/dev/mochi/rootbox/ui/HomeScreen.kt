package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.AttestationResult
import dev.mochi.rootbox.core.AttestationVerdict
import dev.mochi.rootbox.core.BackupScan
import dev.mochi.rootbox.core.CheckTone
import dev.mochi.rootbox.core.DiagLog
import dev.mochi.rootbox.core.Formats
import dev.mochi.rootbox.core.HealthReport
import dev.mochi.rootbox.core.KeyboxMeta
import dev.mochi.rootbox.core.RootInfo
import dev.mochi.rootbox.data.AppSettings
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.MochiCounterText
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glow.mochiPressGlow
import ui.feice.mochi.effect.glow.rememberMochiGlowState
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

// 与 RootToolboxApp 里的 nav.push(..., from = ...) 保持一致，用于打开式转场。
private const val SourceEnvironment = "home/environment"
private const val SourceHealth = "home/health"
private const val SourceModule = "home/module"
private const val SourceDiagnostics = "home/diagnostics"
private const val SourceAttestation = "home/attestation"
private const val SourceRkp = "home/rkp"
private const val SourceModuleUpdates = "home/module-updates"
private const val SourceModuleCatalog = "home/module-catalog"
private const val SourceDexopt = "home/dexopt"
// 编译进度卡与 grid 里的 dex2oat 卡片都跳 dex2oat 页，但 source key 必须分开，
// 否则两个 mochiNavSource 会在导航注册表里互相覆盖，导致打开式转场从错误的卡片展开。
private const val SourceDexoptStatus = "home/dexopt-status"

private const val DayMillis = 86_400_000L

@Composable
fun HomeScreen(
    state: AppState,
    settings: AppSettings,
    viewModel: AppViewModel,
    onOpenEnvironment: () -> Unit,
    onOpenModule: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenAttestation: () -> Unit,
    onOpenRkp: () -> Unit,
    onOpenModuleUpdates: () -> Unit,
    onOpenModuleCatalog: () -> Unit,
    onOpenDexopt: () -> Unit,
    onOpenDexoptStatus: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenHealth: () -> Unit,
) {
    val root = state.root
    val module = state.scan?.module
    val catalogCategoryCount = state.catalog.index.categories.size
    val catalogModuleCount = state.catalog.index.modules.size
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val listState = rememberLazyListState()
    val cardColor = MochiListDefaults.colors().container
    val cardCorner = MochiListDefaults.SectionCorner
    // 冷启动自动体检：除了 Root / 模块 / 认证 / 吊销列表外，备份状态也要一并扫一次，
    // 否则首页胶囊会一直停在「待确认」。体检报告与体检页共用同一个构建入口。
    LaunchedEffect(state.rootChecking, state.root?.granted, state.backups) {
        if (!state.rootChecking && state.root?.granted == true &&
            state.backups == null && !state.backupsLoading
        ) {
            viewModel.loadBackups()
        }
    }
    val healthReport = rememberHealthReport(state, settings)

    Box(Modifier.fillMaxSize()) {
        MochiLazyLargeTitleScaffold(
        title = T("Root 工具箱"),
        subtitle = T("Tricky Store / OMK 密钥管理"),
        actions = {
            MochiBarGroup(navId = "home.actions") {
                MochiBarGroupItem(
                    onClick = { viewModel.refreshRoot() },
                    navId = "home.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(state.rootChecking, T("重新检测")) }
                MochiBarGroupItem(
                    onClick = onOpenAbout,
                    navId = "home.about",
                    contentKey = "about",
                ) { MochiLucideIcon("info", contentDescription = T("关于")) }
            }
        },
        listState = listState,
    ) {
        // 运行环境 + 当前 keybox 有效期（H1 紧凑 Hero 卡）：渐变圆环 + 每秒倒计时 + 时间条 + 状态快照点。
        item(key = "env-card") {
            HomeEnvCard(
                root = root,
                meta = state.currentMeta,
                currentError = state.currentError,
                loading = state.rootChecking || state.scanning || state.keyboxLoading,
                attestation = state.attestation,
                backups = state.backups,
                backupsLoading = state.backupsLoading,
                reminderEnabled = settings.keyboxExpiryReminder,
                reminderNextAt = state.expiryReminderNextAt,
                onClick = onOpenEnvironment,
            )
        }

        // 编译进行中 / 有上次任务时，在首页顶部醒目展示进度，点进 dex2oat 页。
        val dexoptUi = state.dexopt
        val savedJob = dexoptUi.savedJob
        if (dexoptUi.runtime.running || savedJob != null) {
            item(key = "compile-status") {
                MochiListCard(modifier = Modifier.mochiNavSource(SourceDexoptStatus, cardCorner, cardColor)) {
                    MochiListRow(
                        title = T("dex2oat 编译"),
                        subtitle = when {
                            dexoptUi.runtime.running ->
                                dexoptUi.runtime.currentLabel?.let { tf("正在编译 %s", it) } ?: T("正在编译…")
                            savedJob?.finished == true ->
                                tf("已完成：成功 %s，失败 %s", savedJob.done.size, savedJob.failed.size)
                            else -> tf("上次未完成：剩余 %s 个应用", savedJob?.remaining()?.size ?: 0)
                        },
                        value = when {
                            dexoptUi.runtime.running -> "${dexoptUi.runtime.done + dexoptUi.runtime.failed}/${dexoptUi.runtime.total}"
                            savedJob?.finished == true -> T("完成")
                            else -> T("继续")
                        },
                        leading = { MochiLucideIcon("zap", style = MochiIconStyle.Filled) },
                        chevron = true,
                        status = {
                            if (dexoptUi.runtime.running) {
                                MochiListStatusChip(
                                    text = T("编译中"),
                                    containerColor = scheme.primaryContainer,
                                    contentColor = scheme.onPrimaryContainer,
                                )
                            } else if (savedJob?.finished == true) {
                                MochiListStatusChip(
                                    text = T("完成"),
                                    containerColor = scheme.primaryContainer,
                                    contentColor = scheme.onPrimaryContainer,
                                )
                            }
                        },
                        onClick = onOpenDexoptStatus,
                    )
                }
            }
        }

        // 其余入口改成 demo 首页那种每行两个的长方形卡片。
        item(key = "grid-1") {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    // 两种密钥模块都支持：只装 OMK 的用户也要看到「已识别」，不能显示成 Tricky Store 未安装。
                    title = when {
                        module?.installed == true && state.scan?.omk != null -> "TS + OMK"
                        module?.installed == true -> state.moduleLoad?.tsLabel ?: "Tricky Store"
        state.scan?.omk != null -> state.moduleLoad?.omkShortLabel ?: "OMK"
                        else -> T("密钥模块")
                    },
                    summary = when {
                        state.scan?.omkRunning == true -> T("OMK 接管中，备份与替换")
                        module?.installed == true -> T("模块状态、备份与替换目标")
                        state.scan?.omk != null -> T("模块状态、备份与替换目标")
                        else -> "Tricky Store / Oh My Keymint"
                    },
                    icon = "box",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceModule,
                    badge = when {
                        state.scan?.omkRunning == true -> T("OMK 接管")
                        module?.installed == true || state.scan?.omk != null -> T("已识别")
                        else -> null
                    },
                    onClick = onOpenModule,
                )
                val attestation = state.attestation
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = T("密钥检测"),
                    summary = when {
                        state.attestationRunning -> T("正在检测…")
                        attestation == null -> T("未检测，点开开始")
                        attestation.valid -> T("上次检测有效")
                        else -> T("上次检测未通过")
                    },
                    icon = "shield-check",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceAttestation,
                    badge = when {
                        state.attestationRunning -> T("检测中")
                        attestation == null -> T("未检测")
                        attestation.valid -> T("有效")
                        attestation.verdict == AttestationVerdict.UNVERIFIED -> T("未校验")
                        else -> T("无效")
                    },
                    badgeContainer = when {
                        state.attestationRunning || attestation == null -> scheme.surfaceVariant
                        attestation.valid -> scheme.primaryContainer
                        attestation.verdict == AttestationVerdict.UNVERIFIED -> scheme.surfaceVariant
                        else -> scheme.errorContainer
                    },
                    badgeContent = when {
                        state.attestationRunning || attestation == null -> scheme.onSurfaceVariant
                        attestation.valid -> scheme.onPrimaryContainer
                        attestation.verdict == AttestationVerdict.UNVERIFIED -> scheme.onSurfaceVariant
                        else -> scheme.onErrorContainer
                    },
                    onClick = onOpenAttestation,
                )
            }
        }

        item(key = "grid-rkp") {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
            title = T("Keybox自签发\n（实验性）"),
                    summary = T("使用设备 RKP 生成 keybox"),
                    icon = "file-key",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceRkp,
                    onClick = onOpenRkp,
                )
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = T("开发中......"),
                    icon = "hourglass",
                    iconContainer = scheme.surfaceVariant,
                    iconContent = scheme.onSurfaceVariant,
                )
            }
        }

        item(key = "grid-2") {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = T("模块更新"),
                    summary = when {
                        state.moduleUpdates.loading ->
                            tf("检查中 %s/%s", state.moduleUpdates.checked, state.moduleUpdates.total)
                        state.moduleUpdates.checkedAt == null -> T("未检查，点开开始")
                        state.moduleUpdates.items.any { it.hasUpdate } ->
                            tf("%s 个可更新", state.moduleUpdates.items.count { it.hasUpdate })
                        else -> T("全部已是最新")
                    },
                    icon = "cloud-download",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceModuleUpdates,
                    badge = state.moduleUpdates.items
                        .count { it.hasUpdate }
                        .takeIf { it > 0 }
                        ?.let { tf("%s 个更新", it) },
                    onClick = onOpenModuleUpdates,
                )
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = T("模块&软件下载"),
                    summary = if (catalogModuleCount > 0) {
                        tf("%s 类，%s 个软件与模块", catalogCategoryCount, catalogModuleCount)
                    } else {
                        T("浏览软件与模块")
                    },
                    icon = "download",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceModuleCatalog,
                    badge = "GitHub",
                    onClick = onOpenModuleCatalog,
                )
            }
        }

        item(key = "grid-3") {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = T("dex2oat 编译"),
                    summary = when {
                        dexoptUi.runtime.running ->
                            tf("编译中 %s/%s", dexoptUi.runtime.done, dexoptUi.runtime.total)
                        savedJob?.finished == true ->
                            tf("上次成功 %s，失败 %s", savedJob.done.size, savedJob.failed.size)
                        savedJob != null -> tf("上次未完成，剩余 %s", savedJob.remaining().size)
                        else -> T("未编译，点开开始")
                    },
                    icon = "zap",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceDexopt,
                    onClick = onOpenDexopt,
                )
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = T("诊断"),
                    summary = tf("%s 条日志", DiagLog.entries.collectAsState().value.size),
                    icon = "file-text",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceDiagnostics,
                    onClick = onOpenDiagnostics,
                )
            }
        }

            }

            // 一键体检按钮：悬浮在顶栏下方、大标题右侧的窄条两行小卡片（不占列表行）。
            // 裁剪在顶栏下沿，滚动时与标题区同速上移并淡出，不会压在顶栏按钮或列表内容上。
            val headerPx = with(LocalDensity.current) { 68.dp.toPx() }
            val capsuleClickable by remember(listState, headerPx) {
                derivedStateOf {
                    listState.firstVisibleItemIndex == 0 &&
                        listState.firstVisibleItemScrollOffset < headerPx * 0.8f
                }
            }
            val capsuleChecking = state.rootChecking || state.scanning || state.keyboxLoading || state.backupsLoading
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = MochiTitleBarDefaults.Height)
                    .height(68.dp)
                    .clipToBounds(),
            ) {
                HomeHealthCapsule(
                    report = healthReport,
                    checking = capsuleChecking,
                    enabled = capsuleClickable,
                    onClick = onOpenHealth,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 16.dp)
                        .graphicsLayer {
                            val idx = listState.firstVisibleItemIndex
                            val off = if (idx == 0) listState.firstVisibleItemScrollOffset.toFloat() else headerPx
                            // 跟标题区一起上移；到顶栏下沿被外层裁剪，末尾 20% 轻微淡出。
                            translationY = -off
                            val start = headerPx * 0.8f
                            alpha = if (idx == 0) {
                                1f - ((off - start) / (headerPx - start)).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        },
                )
            }
        }
}

@Composable
private fun HomeHealthCapsule(
    report: HealthReport,
    checking: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val cardColor = MochiListDefaults.colors().container
    val tone = when {
        checking -> scheme.outline
        report.overall == CheckTone.BAD -> StateRed
        report.overall == CheckTone.WARN || report.overall == CheckTone.UNKNOWN -> StateAmber
        else -> StateGreen
    }
    val statusText = when {
        checking -> T("体检中…")
        report.overall == CheckTone.BAD -> tf("%s 项异常", report.badCount)
        report.overall == CheckTone.WARN -> tf("%s 项注意", report.warnCount)
        report.overall == CheckTone.OK -> T("一切正常")
        else -> T("待确认")
    }
    // 窄而略长的两行小卡片：第一行「小图标 + 一键体检」，第二行状态文案（红 / 黄 / 绿）。
    Column(
        modifier = modifier
            .widthIn(min = 100.dp)
            .mochiNavSource(SourceHealth, 18.dp, cardColor)
            .clip(MochiRoundedRectangle(18.dp))
            .background(cardColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (checking) {
                MochiActivityIndicator(size = 13.dp)
            } else {
                MochiLucideIcon(
                    "stethoscope",
                    tint = tone,
                    size = 14.dp,
                )
            }
            Text(
                T("一键体检"),
                style = textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
        MochiBlurText(
            text = statusText,
            style = textStyles.footnote,
            color = if (checking) scheme.onSurfaceVariant else tone,
            maxLines = 1,
        )
    }
}

/**
 * demo 首页 `CatalogCard` 的写法：圆角容器 + 图标块 + 标题/简介，带按压形变、按压高光和
 * 打开式转场的容器来源标记。用 Row 两个一组而不是嵌套 LazyVerticalGrid，避免破坏大标题脚手架
 * 与下拉刷新。
 */
@Composable
private fun HomeGridCard(
    modifier: Modifier,
    title: String,
    summary: String? = null,
    icon: String,
    iconContainer: Color,
    iconContent: Color,
    sourceKey: String? = null,
    badge: String? = null,
    badgeContainer: Color? = null,
    badgeContent: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val corner = MochiListDefaults.SectionCorner
    val shape = remember(corner) { MochiRoundedRectangle(corner) }
    val background = MochiDefaults.groupedContainer()
    val glow = rememberMochiGlowState()
    val interaction = remember { MutableInteractionSource() }

    Column(
        modifier
            .then(if (sourceKey != null) Modifier.mochiNavSource(sourceKey, corner, background) else Modifier)
            .then(if (onClick != null) Modifier.mochiPressDeform() else Modifier)
            .background(background, shape)
            .heightIn(min = 156.dp)
            .then(
                if (onClick != null) {
                    Modifier
                        .mochiPressGlow(glow, shape)
                        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .background(iconContainer, MochiTheme.shapes.medium),
                contentAlignment = Alignment.Center,
            ) {
                MochiLucideIcon(
                    icon,
                    style = MochiIconStyle.Filled,
                    tint = iconContent,
                    modifier = Modifier.size(28.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (badge != null) {
                StatusPill(
                    text = badge,
                    containerColor = badgeContainer ?: scheme.primaryContainer,
                    contentColor = badgeContent ?: scheme.onPrimaryContainer,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = textStyles.titleMedium)
        if (!summary.isNullOrBlank()) {
            Text(
                summary,
                style = textStyles.bodySmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * 首页 Hero 卡（H1 紧凑版）+ 安全状态快照点（S3 内嵌）。
 *
 * 布局：右侧 88dp 渐变圆环（百分比数字滚动 + 剩余天数），左侧 Root 状态与 keybox 信息，
 * 底部「签发 → 到期」时间条，再下面一行状态点（SELinux / 认证 / 备份 / 下次提醒）。
 * 倒计时精确到秒；只有首次加载且还没有 keybox 数据时才显示骨架，
 * 手动刷新时保留现有内容原地更新，避免骨架与内容高度不一致导致卡片上下弹跳。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeEnvCard(
    root: RootInfo?,
    meta: KeyboxMeta?,
    currentError: String?,
    loading: Boolean,
    attestation: AttestationResult?,
    backups: BackupScan?,
    backupsLoading: Boolean,
    reminderEnabled: Boolean,
    reminderNextAt: Long?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val cardColor = MochiListDefaults.colors().container
    val cardCorner = MochiListDefaults.SectionCorner
    val granted = root?.granted == true
    val expiry = meta?.earliestExpiry
    val rkpBrand = remember(meta?.rkpManufacturer) { meta?.rkpBrand }

    // 只有还没有任何 keybox 数据时才显示骨架；刷新时继续展示旧数据，不闪现骨架。
    val showSkeleton = loading && meta == null
    // 已有数据时点刷新：不换骨架、不改高度，圆环从正上方顺时针重新填充，百分比同步计数，
    // 弧末端带发光圆点，快照点依次呼吸；刷新完成时圆环轻弹一下收尾。
    val isRefreshingData = loading && meta != null
    var refreshing by remember { mutableStateOf(false) }
    var refreshStartedAt by remember { mutableStateOf(0L) }
    LaunchedEffect(isRefreshingData) {
        if (isRefreshingData) {
            refreshStartedAt = System.currentTimeMillis()
            refreshing = true
        } else if (refreshing) {
            // 刷新极快时短促显示扫环收尾即可，不再为了动画额外等半秒。
            val elapsed = System.currentTimeMillis() - refreshStartedAt
            val remain = 220L - elapsed
            if (remain > 0L) delay(remain)
            refreshing = false
        }
    }
    // 圆环背后的柔和光晕：刷新时淡入，结束时淡出。
    val ringGlow by animateFloatAsState(
        targetValue = if (refreshing) 1f else 0f,
        animationSpec = tween(280),
        label = "env-ring-glow",
    )

    // 这张卡片只关心天/阈值/是否过期：每分钟对齐刷新一次，到期瞬间单独触发，不再每秒重组整张卡片。
    // 精确到秒的倒计时拆到 HomeExpiryCountdown 这个独立的小组件里。
    val now by produceState(System.currentTimeMillis(), expiry) {
        if (expiry == null) return@produceState
        while (true) {
            val cur = System.currentTimeMillis()
            if (cur >= expiry) {
                value = cur
                break
            }
            val untilMinute = 60_000L - (cur % 60_000L)
            delay(minOf(untilMinute, expiry - cur).coerceAtLeast(16L))
            value = System.currentTimeMillis()
        }
    }
    val remaining = if (expiry != null) expiry - now else 0L
    val expired = expiry != null && remaining <= 0L

    // 百分比基于「签发 → 到期」跨度；只在到期时间变化时重算，避免每秒重启圆环动画。
    val span = remember(expiry, meta?.earliestIssuedAt) {
        val start = meta?.earliestIssuedAt
        if (expiry != null && start != null && expiry > start) expiry - start else 30L * DayMillis
    }
    val fractionTarget = remember(expiry, span, showSkeleton, expired) {
        when {
            showSkeleton || expiry == null || expired -> 0f
            span > 0L -> ((expiry - System.currentTimeMillis()).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
    }
    val ringAnim = remember { Animatable(0f) }
    // 首次加载完成 / 手动刷新完成后再填充：圆环先归零，再从正上方（-90°）顺时针扫到目标进度；
    // 刷新进行中圆环保持原样不动，不提前重填。
    LaunchedEffect(fractionTarget, showSkeleton, refreshing, expiry) {
        if (showSkeleton || expiry == null) {
            ringAnim.snapTo(0f)
            return@LaunchedEffect
        }
        if (refreshing) return@LaunchedEffect
        ringAnim.snapTo(0f)
        ringAnim.animateTo(
            targetValue = fractionTarget,
            animationSpec = tween(
                durationMillis = 900,
                easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f),
            ),
        )
    }
    val ringFraction = ringAnim.value

    // 横向时间条独立于刷新扫环：只在到期数据变化时平滑过渡，刷新时保持原位不动。
    val timelineAnim = remember { Animatable(0f) }
    LaunchedEffect(fractionTarget, showSkeleton, expiry) {
        if (showSkeleton || expiry == null) {
            timelineAnim.snapTo(0f)
            return@LaunchedEffect
        }
        timelineAnim.animateTo(
            targetValue = fractionTarget,
            animationSpec = if (timelineAnim.value <= 0.001f) {
                tween(
                    durationMillis = 950,
                    easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f),
                )
            } else {
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 130f)
            },
        )
    }
    val timelineFraction = timelineAnim.value

    val accentTarget = when {
        expiry == null -> scheme.onSurfaceVariant.copy(alpha = 0.35f)
        expired || remaining < 7L * DayMillis -> StateRed
        remaining < 14L * DayMillis -> StateAmber
        else -> StateGreen
    }
    val accent by animateColorAsState(accentTarget, tween(420), label = "env-accent")

    val pillText = when {
        expiry == null -> T("未读取")
        expired -> T("已过期")
        remaining < 7L * DayMillis -> T("紧急")
        remaining < 14L * DayMillis -> T("临期")
        else -> T("充足")
    }
    // 刷新中：状态胶囊、设备来源、快照值都先模糊替换成占位符，刷新完成后再模糊换回最新文字。
    val pillDisplay = if (refreshing) "…" else pillText
    val pillContainerTarget = when {
        refreshing || expiry == null -> scheme.surfaceVariant
        expired || remaining < 7L * DayMillis -> StateRed.copy(alpha = 0.16f)
        remaining < 14L * DayMillis -> StateAmber.copy(alpha = 0.16f)
        else -> StateGreen.copy(alpha = 0.16f)
    }
    val pillContentTarget = when {
        refreshing || expiry == null -> scheme.onSurfaceVariant
        expired || remaining < 7L * DayMillis -> StateRed
        remaining < 14L * DayMillis -> StateAmber
        else -> StateGreen
    }
    val pillContainer by animateColorAsState(pillContainerTarget, tween(240), label = "env-pill-bg")
    val pillContent by animateColorAsState(pillContentTarget, tween(240), label = "env-pill-fg")
    val rootPillContainer = if (granted) StateGreen.copy(alpha = 0.16f) else StateRed.copy(alpha = 0.16f)
    val rootPillContent = if (granted) StateGreen else StateRed
    val rootTitle = when {
        granted -> T("Root 已授权")
        root == null -> T("Root 未检测")
        else -> T("Root 未授权")
    }
    val rootSubtitle = when {
        granted -> root?.uid ?: T("已获得 root shell")
        root == null -> T("尚未检测")
        else -> root.message ?: T("请在 Root 管理器中允许")
    }
    val keyboxLine = when {
        !granted -> T("需要 Root 权限")
        expiry == null -> currentError ?: T("未读取到当前 keybox")
        else -> null
    }
    val daysLeft = (remaining.coerceAtLeast(0L)) / DayMillis
    val ringSmall = when {
        expiry == null -> T("未读取")
        expired -> T("已过期")
        daysLeft >= 1L -> tf("剩 %s 天", daysLeft)
        else -> T("不足 1 天")
    }
    val pctTarget = (fractionTarget * 100f).roundToInt().coerceIn(0, 100)

    // ---- 安全状态快照点（S3）：数据全部来自现有状态，不额外触发检测 ----
    val selinux = root?.selinux?.trim().orEmpty()
    val selLabel = when {
        selinux.equals("Enforcing", ignoreCase = true) -> T("强制")
        selinux.equals("Permissive", ignoreCase = true) -> T("宽容")
        else -> T("未知")
    }
    val selColor = when {
        selinux.equals("Enforcing", ignoreCase = true) -> StateGreen
        selinux.equals("Permissive", ignoreCase = true) -> StateAmber
        else -> scheme.outline
    }
    val authLabel = when {
        attestation == null -> T("未检测")
        attestation.valid -> T("通过")
        attestation.verdict == AttestationVerdict.UNVERIFIED -> T("未校验")
        else -> T("未通过")
    }
    val authColor = when {
        attestation == null -> scheme.outline
        attestation.valid -> StateGreen
        attestation.verdict == AttestationVerdict.UNVERIFIED -> StateAmber
        else -> StateRed
    }
    val backupLabel = when {
        backups != null -> if (backups.entries.isEmpty()) T("未备份") else tf("%s 份", backups.entries.size)
        backupsLoading -> T("扫描中")
        else -> T("未备份")
    }
    val backupColor = when {
        backups?.entries?.isNotEmpty() == true -> StateGreen
        backups != null -> StateAmber
        else -> scheme.outline
    }
    val reminderLabel = when {
        !reminderEnabled -> T("未开启")
        reminderNextAt != null -> Formats.monthDay(reminderNextAt)
        else -> T("已开启")
    }
    val reminderColor = if (reminderEnabled) scheme.primary else scheme.outline

    MochiListCard(
        modifier = modifier
            .mochiNavSource(SourceEnvironment, cardCorner, cardColor)
            .clickable { onClick() },
        showDividers = false,
    ) {
        Crossfade(
            targetState = showSkeleton,
            animationSpec = tween(durationMillis = 220),
            label = "env-card",
        ) { skeleton ->
            if (skeleton) {
                HomeEnvSkeleton()
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .background(if (granted) StateGreen else StateRed, CircleShape),
                                )
                                MochiBlurText(
                                    text = rootTitle,
                                    style = textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                )
                                StatusPill(
                                    text = if (granted) T("可用") else T("受限"),
                                    containerColor = rootPillContainer,
                                    contentColor = rootPillContent,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                rootSubtitle,
                                style = textStyles.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    T("当前 keybox"),
                                    style = textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                )
                                StatusPill(
                                    text = pillDisplay,
                                    containerColor = pillContainer,
                                    contentColor = pillContent,
                                )
                                if (rkpBrand != null) {
                                    RkpBrandPill(
                                        brand = rkpBrand,
                                        modifier = Modifier.weight(1f, fill = false),
                                        label = if (refreshing) "…" else null,
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            if (expiry != null) {
                                // 秒级倒计时只重组它自己；用普通 Text，避免每秒十几个数字滚轮 + 模糊过渡。
                                HomeExpiryCountdown(expiry)
                            } else {
                                Text(
                                    keyboxLine.orEmpty(),
                                    style = textStyles.bodySmall,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier.size(88.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                val stroke = 9.dp.toPx()
                                val inset = stroke / 2f
                                val arcSize = Size(size.width - stroke, size.height - stroke)
                                val topLeft = Offset(inset, inset)
                                val strokeStyle = Stroke(width = stroke, cap = StrokeCap.Round)
                                val center = Offset(size.width / 2f, size.height / 2f)
                                // 刷新时圆环背后的柔和状态色光晕
                                if (ringGlow > 0.01f) {
                                    val glowRadius = size.width * 0.62f
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                accent.copy(alpha = 0.26f * ringGlow),
                                                Color.Transparent,
                                            ),
                                            center = center,
                                            radius = glowRadius,
                                        ),
                                        radius = glowRadius,
                                        center = center,
                                    )
                                }
                                drawArc(
                                    color = scheme.surfaceVariant,
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = strokeStyle,
                                )
                                val shown = ringFraction.coerceIn(0f, 1f)
                                if (expiry != null && shown > 0.004f) {
                                    drawArc(
                                        brush = Brush.linearGradient(
                                            colors = listOf(accent.copy(alpha = 0.42f), accent),
                                            start = Offset(0f, 0f),
                                            end = Offset(size.width, size.height),
                                        ),
                                        startAngle = -90f,
                                        sweepAngle = 360f * shown,
                                        useCenter = false,
                                        topLeft = topLeft,
                                        size = arcSize,
                                        style = strokeStyle,
                                    )
                                    // 弧末端发光圆点：跟着进度顺时针跑，刷新时更亮
                                    val angleRad = Math.toRadians((-90f + 360f * shown).toDouble())
                                    val radius = (size.width - stroke) / 2f
                                    val tip = Offset(
                                        center.x + radius * cos(angleRad).toFloat(),
                                        center.y + radius * sin(angleRad).toFloat(),
                                    )
                                    val haloAlpha = if (refreshing) 0.34f else 0.16f
                                    drawCircle(
                                        color = accent.copy(alpha = haloAlpha),
                                        radius = 8.dp.toPx(),
                                        center = tip,
                                    )
                                    drawCircle(
                                        color = accent,
                                        radius = 4.2.dp.toPx(),
                                        center = tip,
                                    )
                                    drawCircle(
                                        color = cardColor,
                                        radius = 1.9.dp.toPx(),
                                        center = tip,
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (expiry != null) {
                                    // 百分比始终走数字滚动 / 模糊替换，不在刷新时换成实时计数文字
                                    MochiCounterText(
                                        value = pctTarget.toLong(),
                                        format = { "$it%" },
                                        style = textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = accent,
                                    )
                                } else {
                                    Text(
                                        "—",
                                        style = textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = accent,
                                    )
                                }
                                Spacer(Modifier.height(1.dp))
                                MochiBlurText(
                                    text = if (refreshing) T("刷新中") else ringSmall,
                                    style = textStyles.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    ExpiryTimeline(
                        fraction = timelineFraction,
                        accent = accent,
                        issuedAt = meta?.earliestIssuedAt,
                        expiry = expiry,
                        showKnob = expiry != null,
                    )
                    HealthSnapshotRow(
                        selLabel = if (refreshing) "…" else selLabel,
                        selColor = selColor,
                        authLabel = if (refreshing) "…" else authLabel,
                        authColor = authColor,
                        backupLabel = if (refreshing) "…" else backupLabel,
                        backupColor = backupColor,
                        reminderLabel = if (refreshing) "…" else reminderLabel,
                        reminderColor = reminderColor,
                    )
                }
            }
        }
    }
}

/**
 * 独立的秒级倒计时文字：只有这行文字每秒重组，Hero 卡其余部分（Canvas、圆环、标题、
 * 快照点）不再随着时间每秒重组。到期后停住，不再产生定时任务。
 */
@Composable
private fun HomeExpiryCountdown(expiry: Long) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val now by produceState(System.currentTimeMillis(), expiry) {
        while (true) {
            val cur = System.currentTimeMillis()
            if (cur >= expiry) {
                value = cur
                break
            }
            delay((1_000L - (cur % 1_000L) + 16L).coerceAtLeast(16L))
            value = System.currentTimeMillis()
        }
    }
    val totalSec = ((expiry - now).coerceAtLeast(0L)) / 1000L
    Text(
        envExpiryLine(expiry, totalSec),
        style = textStyles.bodySmall.copy(fontWeight = FontWeight.SemiBold),
        color = scheme.onSurfaceVariant,
    )
}

/** 合并行「到期 2027-03-18 · 剩 88 天 06:12:33」；不足一天省略天数，过期显示「已于 … 过期」。 */
private fun envExpiryLine(expiry: Long, totalSec: Long): String {
    val date = formatDate(expiry)
    if (totalSec <= 0L) return tf("已于 %s 过期", date)
    val days = totalSec / 86_400L
    val hours = (totalSec % 86_400L) / 3_600L
    val minutes = (totalSec % 3_600L) / 60L
    val seconds = totalSec % 60L
    val clock = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    return if (days > 0L) {
        tf("到期 %s · 剩 %s 天 %s", date, days, clock)
    } else {
        tf("到期 %s · 剩 %s", date, clock)
    }
}

/** S3：内嵌在 Hero 卡底部的安全状态点行（SELinux / 认证 / 备份 / 下次提醒）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HealthSnapshotRow(
    selLabel: String,
    selColor: Color,
    authLabel: String,
    authColor: Color,
    backupLabel: String,
    backupColor: Color,
    reminderLabel: String,
    reminderColor: Color,
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SnapshotDotItem(T("SELinux"), selLabel, selColor)
        SnapshotDotItem(T("认证"), authLabel, authColor)
        SnapshotDotItem(T("备份"), backupLabel, backupColor)
        SnapshotDotItem(T("提醒"), reminderLabel, reminderColor)
    }
}

@Composable
private fun SnapshotDotItem(label: String, value: String, color: Color) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(color, CircleShape),
        )
        Text(
            label,
            style = textStyles.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
        )
        MochiBlurText(
            text = value,
            style = textStyles.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurface,
            maxLines = 1,
        )
    }
}

/** 「签发 → 到期」时间进度条：底轨 + 渐变填充 + 白色游标圆点，两端标注日期。 */
@Composable
private fun ExpiryTimeline(
    fraction: Float,
    accent: Color,
    issuedAt: Long?,
    expiry: Long?,
    showKnob: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val cardColor = MochiListDefaults.colors().container
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.surfaceVariant),
        )
        Spacer(Modifier.height(10.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(13.dp),
        ) {
            val cy = size.height / 2f
            val trackH = 6.dp.toPx()
            val radius = CornerRadius(trackH / 2f, trackH / 2f)
            drawRoundRect(
                color = scheme.surfaceVariant,
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = radius,
            )
            val p = fraction.coerceIn(0f, 1f)
            if (expiry != null && p > 0.002f) {
                val w = (size.width * p).coerceAtLeast(trackH)
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(accent.copy(alpha = 0.5f), accent),
                        startX = 0f,
                        endX = size.width,
                    ),
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(w, trackH),
                    cornerRadius = radius,
                )
            }
            if (showKnob) {
                val kx = (size.width * p).coerceIn(0f, size.width)
                val kr = 6.5.dp.toPx()
                drawCircle(color = cardColor, radius = kr, center = Offset(kx, cy))
                drawCircle(
                    color = accent,
                    radius = kr,
                    center = Offset(kx, cy),
                    style = Stroke(width = 3.5.dp.toPx()),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TimelineDateLabel(label = T("签发"), value = issuedAt?.let(::formatDate) ?: "—")
            TimelineDateLabel(label = T("到期"), value = expiry?.let(::formatDate) ?: "—")
        }
    }
}

@Composable
private fun TimelineDateLabel(label: String, value: String) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = textStyles.labelSmall, color = scheme.onSurfaceVariant)
        MochiBlurText(
            text = value,
            style = textStyles.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurface,
            maxLines = 1,
        )
    }
}

/**
 * 加载骨架：尺寸与 H1 内容一一对应（同内边距、同 88dp 圆环、同时间条与状态点行高度），
 * 这样冷启动骨架切到真实内容时卡片高度不变，不会上下弹跳。
 */
@Composable
private fun HomeEnvSkeleton() {
    val scheme = MochiTheme.colorScheme
    val pulse by rememberInfiniteTransition(label = "env-skeleton")
        .animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(820, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "env-skeleton-alpha",
        )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = MochiListDefaults.RowPadding,
                vertical = MochiListDefaults.RowVerticalPadding,
            )
            .alpha(pulse),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SkeletonBar(118.dp, 24.dp)
                Spacer(Modifier.height(4.dp))
                SkeletonBar(96.dp, 16.dp)
                Spacer(Modifier.height(11.dp))
                SkeletonBar(138.dp, 20.dp)
                Spacer(Modifier.height(5.dp))
                SkeletonBar(168.dp, 16.dp)
            }
            Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 9.dp.toPx()
                    drawArc(
                        color = scheme.surfaceVariant,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.surfaceVariant),
        )
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(MochiRoundedRectangle(3.dp))
                .background(scheme.surfaceVariant),
        )
        Spacer(Modifier.height(7.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SkeletonBar(78.dp, 14.dp)
            SkeletonBar(78.dp, 14.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkeletonBar(64.dp, 16.dp)
            SkeletonBar(50.dp, 16.dp)
            SkeletonBar(56.dp, 16.dp)
            SkeletonBar(66.dp, 16.dp)
        }
    }
}

@Composable
private fun SkeletonBar(width: Dp, height: Dp) {
    Box(
        Modifier
            .width(width)
            .height(height)
            .clip(MochiRoundedRectangle(6.dp))
            .background(MochiTheme.colorScheme.surfaceVariant),
    )
}
