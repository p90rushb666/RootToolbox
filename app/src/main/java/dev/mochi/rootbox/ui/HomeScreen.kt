package dev.mochi.rootbox.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.AttestationVerdict
import dev.mochi.rootbox.core.DiagLog
import dev.mochi.rootbox.core.RkpBrand
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.Text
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
import ui.feice.mochi.navigation.mochiNavSource
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

// 与 RootToolboxApp 里的 nav.push(..., from = ...) 保持一致，用于打开式转场。
private const val SourceEnvironment = "home/environment"
private const val SourceModule = "home/module"
private const val SourceDiagnostics = "home/diagnostics"
private const val SourceAttestation = "home/attestation"
private const val SourceModuleUpdates = "home/module-updates"
private const val SourceModuleCatalog = "home/module-catalog"
private const val SourceDexopt = "home/dexopt"
// 编译进度卡与 grid 里的 dex2oat 卡片都跳 dex2oat 页，但 source key 必须分开，
// 否则两个 mochiNavSource 会在导航注册表里互相覆盖，导致打开式转场从错误的卡片展开。
private const val SourceDexoptStatus = "home/dexopt-status"

/** 固定健康绿：不受主题配色影响；「充足」与 Root 可用状态都用它。 */
/* 「充足 / 临期 / 到期」三种状态色固定写死，不取 MochiTheme：主题换成任何配色，圆环、百分比与状态文字颜色都不变。 */
private val StateGreen = Color(0xFF239A68)
private val StateAmber = Color(0xFFCE912B)
private val StateRed = Color(0xFFD65050)
private const val DayMillis = 86_400_000L

@Composable
fun HomeScreen(
    state: AppState,
    viewModel: AppViewModel,
    onOpenEnvironment: () -> Unit,
    onOpenModule: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenAttestation: () -> Unit,
    onOpenModuleUpdates: () -> Unit,
    onOpenModuleCatalog: () -> Unit,
    onOpenDexopt: () -> Unit,
    onOpenDexoptStatus: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val root = state.root
    val module = state.scan?.module
    val catalogCategoryCount = state.catalog.index.categories.size
    val catalogModuleCount = state.catalog.index.modules.size
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val listState = rememberLazyListState()
    val canScroll = listState.canScrollForward || listState.canScrollBackward
    val libraryRefresh: (suspend () -> Unit)? = if (canScroll) ({ viewModel.refreshAll() }) else null
    val cardColor = MochiListDefaults.colors().container
    val cardCorner = MochiListDefaults.SectionCorner

    ShortContentPullRefresh(
        enabled = !canScroll,
        refreshing = state.rootChecking,
        onRefresh = { viewModel.refreshAll() },
    ) {
    MochiLazyLargeTitleScaffold(
        title = "Root 工具箱",
        subtitle = "Tricky Store / OMK keybox 管理",
        actions = {
            MochiBarGroup(navId = "home.actions") {
                MochiBarGroupItem(
                    onClick = { viewModel.refreshRoot() },
                    navId = "home.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(state.rootChecking, "重新检测") }
                MochiBarGroupItem(
                    onClick = onOpenAbout,
                    navId = "home.about",
                    contentKey = "about",
                ) { MochiLucideIcon("info", contentDescription = "关于") }
            }
        },
        onRefresh = libraryRefresh,
        listState = listState,
    ) {
        // Root 权限 + 当前 keybox 合并成一张卡片：右侧圆环显示剩余有效期百分比，左下倒计时精确到秒。
        item(key = "env-card") {
            val meta = state.currentMeta
            val expiry = meta?.earliestExpiry
            val loading = state.rootChecking || state.keyboxLoading
            val granted = root?.granted == true
            val rkpBrand = remember(meta?.rkpManufacturer) { meta?.rkpBrand }
            val now by produceState(System.currentTimeMillis(), expiry, loading) {
                if (loading || expiry == null) return@produceState
                while (true) {
                    delay(1_000)
                    value = System.currentTimeMillis()
                }
            }
            val remaining = if (expiry != null) expiry - now else 0L
            val expired = expiry != null && remaining <= 0L
            val span = if (expiry != null) {
                val start = meta?.earliestIssuedAt
                if (start != null && expiry > start) expiry - start else 30L * DayMillis
            } else 0L
            val fraction = when {
                expiry == null -> null
                expired -> 0f
                span > 0L -> (remaining.toFloat() / span.toFloat()).coerceIn(0f, 1f)
                else -> 0f
            }
            val accent = when {
                expiry == null -> scheme.onSurfaceVariant.copy(alpha = 0.35f)
                expired || remaining < 7L * DayMillis -> StateRed
                remaining < 14L * DayMillis -> StateAmber
                else -> StateGreen
            }
            val pillText = when {
                expiry == null -> "未读取"
                expired -> "已过期"
                remaining < 7L * DayMillis -> "紧急"
                remaining < 14L * DayMillis -> "临期"
                else -> "充足"
            }
            val pillContainer = when {
                expiry == null -> scheme.surfaceVariant
                expired || remaining < 7L * DayMillis -> StateRed.copy(alpha = 0.16f)
                remaining < 14L * DayMillis -> StateAmber.copy(alpha = 0.16f)
                else -> StateGreen.copy(alpha = 0.16f)
            }
            val pillContent = when {
                expiry == null -> scheme.onSurfaceVariant
                expired || remaining < 7L * DayMillis -> StateRed
                remaining < 14L * DayMillis -> StateAmber
                else -> StateGreen
            }
            val rootPillContainer = if (granted) StateGreen.copy(alpha = 0.16f) else StateRed.copy(alpha = 0.16f)
            val rootPillContent = if (granted) StateGreen else StateRed
            val rootTitle = when {
                granted -> "Root 已授权"
                root == null -> "Root 未检测"
                else -> "Root 未授权"
            }
            val rootSubtitle = when {
                granted -> root?.uid ?: "已获得 root shell"
                root == null -> "尚未检测"
                else -> root.message ?: "请在 Root 管理器中允许"
            }
            val keyboxSubtitle = when {
                loading -> ""
                !granted -> "需要 Root 权限"
                expiry == null -> state.currentError ?: "未读取到当前 keybox"
                expired -> "已于 ${formatDate(expiry)} 过期"
                else -> "到期 ${formatDate(expiry)} · 剩 ${formatCountdown(remaining)}"
            }

            MochiListCard(
                modifier = Modifier
                    .mochiNavSource(SourceEnvironment, cardCorner, cardColor)
                    .clickable { onOpenEnvironment() },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (loading) {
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
                                .weight(1f)
                                .alpha(pulse),
                        ) {
                            SkeletonBar(52.dp, 8.dp)
                            Spacer(Modifier.height(9.dp))
                            SkeletonBar(128.dp, 16.dp)
                            Spacer(Modifier.height(8.dp))
                            SkeletonBar(92.dp, 10.dp)
                            Spacer(Modifier.height(14.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(scheme.surfaceVariant),
                            )
                            Spacer(Modifier.height(12.dp))
                            SkeletonBar(78.dp, 11.dp)
                            Spacer(Modifier.height(7.dp))
                            SkeletonBar(172.dp, 10.dp)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            KeyboxExpiryRing(
                                fraction = null,
                                color = StateGreen,
                                loading = true,
                            )
                            Spacer(Modifier.height(6.dp))
                            SkeletonBar(30.dp, 8.dp)
                        }
                    } else {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "运行环境",
                                style = textStyles.labelSmall,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.72f),
                            )
                            Spacer(Modifier.height(5.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .background(
                                            if (granted) StateGreen else StateRed,
                                            CircleShape,
                                        ),
                                )
                                Text(
                                    rootTitle,
                                    style = textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                                MochiListStatusChip(
                                    text = if (granted) "可用" else "受限",
                                    containerColor = rootPillContainer,
                                    contentColor = rootPillContent,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                rootSubtitle,
                                style = textStyles.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(scheme.surfaceVariant),
                            )
                            Spacer(Modifier.height(11.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    "当前 keybox",
                                    style = textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                )
                                MochiListStatusChip(
                                    text = pillText,
                                    containerColor = pillContainer,
                                    contentColor = pillContent,
                                )
                                if (rkpBrand != null) {
                                    RkpBrandPill(
                                        brand = rkpBrand,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(
                                keyboxSubtitle,
                                style = textStyles.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            KeyboxExpiryRing(
                                fraction = fraction,
                                color = accent,
                                loading = false,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "有效期",
                                style = textStyles.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 编译进行中 / 有上次任务时，在首页顶部醒目展示进度，点进 dex2oat 页。
        val dexoptUi = state.dexopt
        val savedJob = dexoptUi.savedJob
        if (dexoptUi.runtime.running || savedJob != null) {
            item(key = "compile-status") {
                MochiListCard(modifier = Modifier.mochiNavSource(SourceDexoptStatus, cardCorner, cardColor)) {
                    MochiListRow(
                        title = "dex2oat 编译",
                        subtitle = when {
                            dexoptUi.runtime.running ->
                                dexoptUi.runtime.currentLabel?.let { "正在编译 $it" } ?: "正在编译…"
                            savedJob?.finished == true ->
                                "已完成：成功 ${savedJob.done.size}，失败 ${savedJob.failed.size}"
                            else -> "上次未完成：剩余 ${savedJob?.remaining()?.size ?: 0} 个应用"
                        },
                        value = when {
                            dexoptUi.runtime.running -> "${dexoptUi.runtime.done + dexoptUi.runtime.failed}/${dexoptUi.runtime.total}"
                            savedJob?.finished == true -> "完成"
                            else -> "继续"
                        },
                        leading = { MochiLucideIcon("zap", style = MochiIconStyle.Filled) },
                        chevron = true,
                        status = {
                            if (dexoptUi.runtime.running) {
                                MochiListStatusChip(
                                    text = "编译中",
                                    containerColor = scheme.primaryContainer,
                                    contentColor = scheme.onPrimaryContainer,
                                )
                            } else if (savedJob?.finished == true) {
                                MochiListStatusChip(
                                    text = "完成",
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
                        module?.installed == true -> "Tricky Store"
                        state.scan?.omk != null -> "Oh My Keymint"
                        else -> "密钥模块"
                    },
                    summary = when {
                        state.scan?.omkRunning == true -> "OMK 接管中，备份与替换"
                        module?.installed == true -> "模块状态、备份与替换目标"
                        state.scan?.omk != null -> "模块状态、备份与替换目标"
                        else -> "Tricky Store / Oh My Keymint"
                    },
                    icon = "box",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceModule,
                    badge = when {
                        state.scan?.omkRunning == true -> "OMK 接管"
                        module?.installed == true || state.scan?.omk != null -> "已识别"
                        else -> null
                    },
                    onClick = onOpenModule,
                )
                val attestation = state.attestation
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = "密钥检测",
                    summary = when {
                        state.attestationRunning -> "正在检测…"
                        attestation == null -> "未检测，点开开始"
                        attestation.valid -> "上次检测有效"
                        else -> "上次检测未通过"
                    },
                    icon = "shield-check",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceAttestation,
                    badge = when {
                        state.attestationRunning -> "检测中"
                        attestation == null -> "未检测"
                        attestation.valid -> "有效"
                        attestation.verdict == AttestationVerdict.UNVERIFIED -> "未校验"
                        else -> "无效"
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

        item(key = "grid-2") {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = "模块更新",
                    summary = when {
                        state.moduleUpdates.loading ->
                            "检查中 ${state.moduleUpdates.checked}/${state.moduleUpdates.total}"
                        state.moduleUpdates.checkedAt == null -> "未检查，点开开始"
                        state.moduleUpdates.items.any { it.hasUpdate } ->
                            "${state.moduleUpdates.items.count { it.hasUpdate }} 个可更新"
                        else -> "全部已是最新"
                    },
                    icon = "cloud-download",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceModuleUpdates,
                    badge = state.moduleUpdates.items
                        .count { it.hasUpdate }
                        .takeIf { it > 0 }
                        ?.let { "$it 个更新" },
                    onClick = onOpenModuleUpdates,
                )
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = "模块下载",
                    summary = if (catalogModuleCount > 0) {
                        "$catalogCategoryCount 大类，$catalogModuleCount 个模块"
                    } else {
                        "浏览模块索引"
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
                    title = "dex2oat 编译",
                    summary = when {
                        dexoptUi.runtime.running ->
                            "编译中 ${dexoptUi.runtime.done}/${dexoptUi.runtime.total}"
                        savedJob?.finished == true ->
                            "上次成功 ${savedJob.done.size}，失败 ${savedJob.failed.size}"
                        savedJob != null -> "上次未完成，剩余 ${savedJob.remaining().size}"
                        else -> "未编译，点开开始"
                    },
                    icon = "zap",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceDexopt,
                    onClick = onOpenDexopt,
                )
                HomeGridCard(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    title = "诊断",
                    summary = "${DiagLog.entries.collectAsState().value.size} 条日志",
                    icon = "file-text",
                    iconContainer = scheme.primaryContainer,
                    iconContent = scheme.onPrimaryContainer,
                    sourceKey = SourceDiagnostics,
                    onClick = onOpenDiagnostics,
                )
            }
        }

    }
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
    summary: String,
    icon: String,
    iconContainer: Color,
    iconContent: Color,
    sourceKey: String,
    badge: String? = null,
    badgeContainer: Color? = null,
    badgeContent: Color? = null,
    onClick: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val corner = MochiListDefaults.SectionCorner
    val shape = remember(corner) { MochiRoundedRectangle(corner) }
    val background = MochiDefaults.groupedContainer()
    val glow = rememberMochiGlowState()

    Column(
        modifier
            .mochiNavSource(sourceKey, corner, background)
            .mochiPressDeform()
            .background(background, shape)
            .heightIn(min = 156.dp)
            .mochiPressGlow(glow, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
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
                    modifier = Modifier.size(24.dp),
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
        Text(
            summary,
            style = textStyles.bodySmall,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * 92dp 圆环：中心只显示百分比。
 *
 * 加载中只画底轨、不提前填充；拿到到期时间后，用缓出曲线（非线性）从 0 动画到目标百分比，
 * 之后每秒倒计时只会极轻微地平滑变化。
 */
@Composable
private fun KeyboxExpiryRing(
    fraction: Float?,
    color: Color,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    val track = MochiTheme.colorScheme.surfaceVariant
    val animated = remember { Animatable(0f) }
    LaunchedEffect(fraction, loading) {
        when {
            loading -> animated.snapTo(0f)
            fraction != null -> animated.animateTo(
                targetValue = fraction.coerceIn(0f, 1f),
                animationSpec = tween(
                    durationMillis = 950,
                    easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f),
                ),
            )
            else -> animated.snapTo(0f)
        }
    }

    Box(
        modifier = modifier.size(92.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 8.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(inset, inset)
            val strokeStyle = Stroke(width = stroke, cap = StrokeCap.Round)
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = strokeStyle,
            )
            if (!loading && fraction != null) {
                val shown = animated.value.coerceIn(0f, 1f)
                if (shown > 0.004f) {
                    drawArc(
                        color = color,
                        startAngle = -90f,
                        sweepAngle = 360f * shown,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = strokeStyle,
                    )
                }
            }
        }
        if (!loading && fraction != null) {
            Text(
                text = "${(animated.value.coerceIn(0f, 1f) * 100f).roundToInt()}%",
                style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = color,
            )
        }
    }
}

/** 首页 RKP 设备来源胶囊：英文品牌名 + 固定品牌 Logo 色，不随主题变化。 */
@Composable
private fun RkpBrandPill(
    brand: RkpBrand,
    modifier: Modifier = Modifier,
) {
    val accent = Color(brand.color)
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = brand.name,
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun SkeletonBar(width: Dp, height: Dp) {
    Box(
        Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(MochiTheme.colorScheme.surfaceVariant),
    )
}

private fun formatCountdown(remainingMs: Long): String {
    val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
    val days = totalSec / 86_400L
    val hours = (totalSec % 86_400L) / 3_600L
    val minutes = (totalSec % 3_600L) / 60L
    val seconds = totalSec % 60L
    fun pad(v: Long): String = if (v < 10) "0$v" else "$v"
    return "${pad(days)} 天 ${pad(hours)}:${pad(minutes)}:${pad(seconds)}"
}
