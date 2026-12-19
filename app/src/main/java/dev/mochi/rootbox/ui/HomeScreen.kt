package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.AttestationVerdict
import dev.mochi.rootbox.core.CheckTone
import dev.mochi.rootbox.core.DiagLog
import dev.mochi.rootbox.core.HealthReport
import dev.mochi.rootbox.data.AppSettings
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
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
    settings: AppSettings,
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
    onOpenHealth: () -> Unit,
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

    ShortContentPullRefresh(
        enabled = !canScroll,
        refreshing = state.rootChecking,
        onRefresh = { viewModel.refreshAll() },
    ) {
        Box(Modifier.fillMaxSize()) {
            MochiLazyLargeTitleScaffold(
        title = T("Root 工具箱"),
        subtitle = T("Tricky Store / OMK keybox 管理"),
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
                expiry == null -> T("未读取")
                expired -> T("已过期")
                remaining < 7L * DayMillis -> T("紧急")
                remaining < 14L * DayMillis -> T("临期")
                else -> T("充足")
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
                granted -> T("Root 已授权")
                root == null -> T("Root 未检测")
                else -> T("Root 未授权")
            }
            val rootSubtitle = when {
                granted -> root?.uid ?: T("已获得 root shell")
                root == null -> T("尚未检测")
                else -> root.message ?: T("请在 Root 管理器中允许")
            }
            val keyboxSubtitle = when {
                loading -> ""
                !granted -> T("需要 Root 权限")
                expiry == null -> state.currentError ?: T("未读取到当前 keybox")
                expired -> tf("已于 %s 过期", formatDate(expiry))
                else -> tf("到期 %s · 剩 %s", formatDate(expiry), countdownText(remaining))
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
                                T("运行环境"),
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
                                    T("当前 keybox"),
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
                                T("有效期"),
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
                        module?.installed == true -> "Tricky Store"
                        state.scan?.omk != null -> "Oh My Keymint"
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
            val fadePx = with(LocalDensity.current) { 48.dp.toPx() }
            val capsuleClickable by remember(listState, fadePx) {
                derivedStateOf {
                    listState.firstVisibleItemIndex == 0 &&
                        listState.firstVisibleItemScrollOffset < fadePx * 0.6f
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
                            val off = if (idx == 0) listState.firstVisibleItemScrollOffset.toFloat() else fadePx
                            translationY = -off
                            val start = fadePx * 0.3f
                            alpha = 1f - ((off - start) / (fadePx - start)).coerceIn(0f, 1f)
                        },
                )
            }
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
            .clip(RoundedCornerShape(18.dp))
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
        Text(
            statusText,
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
