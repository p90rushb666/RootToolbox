package dev.mochi.rootbox.ui

import dev.mochi.rootbox.core.canPostNotifications

import dev.mochi.rootbox.i18n.tf

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.R
import dev.mochi.rootbox.core.KeyboxExpiryPlanner
import dev.mochi.rootbox.core.OnboardingLogic
import dev.mochi.rootbox.core.TrickyStoreScanner
import dev.mochi.rootbox.data.AppLanguage
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.data.DarkMode
import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.recreateForLocale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSpringState
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiPageControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.mochiBlur
import ui.feice.mochi.effect.content.mochiBlurAlpha
import ui.feice.mochi.effect.content.mochiBlurReveal
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.emphasized

private const val PageCount = 5
private val PageCorner = 32.dp
private const val EntranceCount = 4
private const val WelcomeLeadMillis = 400L

/**
 * 首次引导：参照 mochi-compose 官方 demo 的 iOS 26 式设置助理。
 * 1) APP 图标 + 手写「你好 → hello」；2) 实时检测 su、密钥模块（谁在工作）与当前 keybox 剩余时间；
 * 3) 安全替换时间轴；4) 准备就绪，可选主题（Mochi / Nothing / iOS）与到期提醒。背景跟随应用主题。
 */
@Composable
fun OnboardingScreen(
    state: AppState,
    settings: AppSettings,
    viewModel: AppViewModel,
    onDone: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val reduce = mochiReduceMotion()
    // 初始值跟随 step：语言切换会重建 Activity，step 由 rememberSaveable 恢复到原页，
    // pager 若固定从 0 开始会先从第一页滑一遍再回到当前页。
    val pager = remember { MochiSpringState(step.toFloat()) }
    val entrances = remember { List(PageCount) { List(EntranceCount) { MochiSpringState(0f) } } }
    LaunchedEffect(step, reduce) {
        if (reduce) pager.snapTo(step.toFloat()) else pager.animateTo(step.toFloat(), MochiMotionTokens.Page)
    }
    var firstWelcome by remember { mutableStateOf(true) }
    LaunchedEffect(step, reduce) {
        if (step == 0 && firstWelcome && !reduce) delay(WelcomeLeadMillis)
        if (step > 0) firstWelcome = false
        entrances[step].forEachIndexed { index, springState ->
            launch {
                if (reduce) {
                    springState.snapTo(1f)
                } else if (springState.value != 1f || springState.velocity != 0f) {
                    if (springState.value == 0f) delay(index * 70L)
                    springState.animateTo(1f, MochiMotionTokens.Pop)
                }
            }
        }
    }
    BackHandler(enabled = step > 0) { step -= 1 }

    ProvideMochiOverscroll {
        Column(
            Modifier
                .fillMaxSize()
                .background(MochiDefaults.groupedBackground())
                .systemBarsPadding(),
        ) {
            // 与顶栏同高：左侧返回（第 2 页起出现），右侧圆形关闭（最后一页隐藏）。
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    TopIcon(visible = step > 0) { MochiBackButton(onClick = { if (step > 0) step -= 1 }) }
                }
                TopIcon(visible = step < PageCount - 1) {
                    MochiBarIconButton(
                        onClick = onDone,
                        modifier = Modifier.semantics { contentDescription = T("关闭引导") },
                    ) { MochiLucideIcon("x", size = 20.dp) }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val width = constraints.maxWidth.toFloat()
                for (i in 0 until PageCount) {
                    key(i) {
                        val present by remember {
                            derivedStateOf { abs(i - pager.value) < 0.999f || abs(i - step) == 1 }
                        }
                        if (present) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val d = i - pager.value
                                        if (d >= 0f) {
                                            translationX = d * width
                                        } else {
                                            translationX = d * width * 0.28f
                                            val s = 1f + d * 0.06f
                                            scaleX = s
                                            scaleY = s
                                            mochiBlurAlpha((1f + d).coerceIn(0f, 1f), 10.dp * -d, continuous = true)
                                        }
                                    }
                                    .mochiBlur(continuous = true) {
                                        val d = i - pager.value
                                        if (d >= 0f) 12.dp * d else 10.dp * -d
                                    }
                                    .graphicsLayer {
                                        val d = i - pager.value
                                        val moving = abs(d) > 0.001f
                                        clip = moving
                                        if (moving) shape = MochiRoundedRectangle(PageCorner * (abs(d) * 6f).coerceAtMost(1f))
                                    },
                            ) {
                                val t = entrances[i]
                                when (i) {
                                    0 -> WelcomePage(t)
                                    1 -> EnvironmentIntroPage(state, viewModel, t, active = step == i)
                                    2 -> SafeSwapPage(t)
                                    3 -> ThemePage(settings, viewModel, t)
                                    else -> DonePage(
                                        settings = settings,
                                        viewModel = viewModel,
                                        t = t,
                                        active = step == i,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                MochiPageControl(
                    pageCount = PageCount,
                    position = { pager.value },
                    onPageSelect = { step = it },
                    modifier = Modifier.mochiBlurReveal({ pager.value.coerceIn(0f, 1f) }, blur = 6.dp),
                )
                if (step == 0) {
                    // 欢迎页上页码点隐藏，盖一层接住点击，避免误触翻页。
                    Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
                }
            }
            Spacer(Modifier.height(12.dp))
            MochiButton(
                onClick = { if (step < PageCount - 1) step += 1 else onDone() },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 24.dp),
                minHeight = 54.dp,
            ) {
                MochiBlurText(
                    if (step < PageCount - 1) T("继续") else T("开始使用"),
                    style = MochiTheme.textStyles.bodyLarge.emphasized(),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TopIcon(visible: Boolean, content: @Composable () -> Unit) {
    val a by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 500f), label = "top")
    Box(
        Modifier
            .graphicsLayer {
                val s = 0.8f + 0.2f * a
                scaleX = s
                scaleY = s
            }
            .mochiBlurReveal({ a }, blur = 6.dp),
    ) {
        content()
        if (!visible) Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
    }
}

/** 只错开初次启动，尺寸和位置由每个元素自己的弹簧驱动。 */
private fun Modifier.pop(t: List<MochiSpringState>, i: Int): Modifier = graphicsLayer {
    val scale = 0.82f + 0.18f * t[i].value
    scaleX = scale
    scaleY = scale
}.mochiBlurReveal({ t[i].value.coerceIn(0f, 1f) }, blur = 10.dp, rise = 18.dp)

private fun Modifier.rise(t: List<MochiSpringState>, i: Int): Modifier =
    mochiBlurReveal({ t[i].value.coerceIn(0f, 1f) }, blur = 10.dp, rise = 22.dp)

@Composable
private fun PageColumn(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

/** 内容居中的页（欢迎、完成）。 */
@Composable
private fun CenteredPage(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = content,
        )
    }
}

@Composable
private fun PageHeading(title: String, subtitle: String, t: List<MochiSpringState>) {
    val ts = MochiTheme.textStyles
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = ts.largeTitle.copy(textAlign = TextAlign.Center), modifier = Modifier.rise(t, 0))
        Spacer(Modifier.height(8.dp))
        MochiBlurText(
            subtitle,
            style = ts.bodyLarge.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            contentAlignment = Alignment.Center,
            modifier = Modifier.rise(t, 1),
        )
    }
}

// ---------- 第 1 页：欢迎（APP 图标 + 你好 → hello） ----------

@Composable
private fun WelcomePage(t: List<MochiSpringState>) {
    val ts = MochiTheme.textStyles
    var replay by remember { mutableIntStateOf(0) }
    val haptic = remember { MutableInteractionSource() }
    CenteredPage {
        Image(
            painter = painterResource(R.drawable.logo),
            contentDescription = T("Root 工具箱"),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(208.dp)
                .pop(t, 0)
                .clickable(interactionSource = haptic, indication = null) { replay += 1 },
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clickable(interactionSource = haptic, indication = null) { replay += 1 },
            contentAlignment = Alignment.Center,
        ) {
            HandwrittenGreeting(
                color = MochiTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().height(96.dp),
                replayKey = replay,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(T("欢迎使用 Root 工具箱"), style = ts.titleLarge.emphasized(), modifier = Modifier.rise(t, 2))
        Spacer(Modifier.height(8.dp))
        Text(
            T("Tricky Store / OMK keybox 管理。\n先看一眼运行环境。"),
            style = ts.bodyLarge.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rise(t, 3),
        )
    }
}

// ---------- 第 2 页：实时检测 su / 密钥模块 / 当前 keybox ----------

@Composable
private fun EnvironmentIntroPage(
    state: AppState,
    viewModel: AppViewModel,
    t: List<MochiSpringState>,
    active: Boolean,
) {
    val ts = MochiTheme.textStyles
    val scheme = MochiTheme.colorScheme

    // 进入本页时主动跑一次检测（不依赖「启动时检测」开关）；只在本页真正展示时触发，且只自动触发一次。
    var autoTried by remember { mutableStateOf(false) }
    LaunchedEffect(active, state.rootChecking, state.scanning) {
        if (!active || autoTried) return@LaunchedEffect
        if (!state.rootChecking && !state.scanning) {
            autoTried = true
            if (state.root == null) viewModel.refreshRoot()
        }
    }

    val scan = state.scan
    val root = state.root
    val granted = root?.granted == true
    val detecting = state.rootChecking || state.scanning || state.keyboxLoading ||
        (granted && scan == null)
    val tsInstalled = scan?.module?.installed == true
    val omk = scan?.omk
    val omkInstalled = omk != null
    val omkRunning = scan?.omkRunning == true
    val moduleState = OnboardingLogic.moduleState(tsInstalled, omkInstalled, omkRunning)
    val ambiguous = granted && scan != null && moduleState.needsChoice

    // 自动替换目标由 AppViewModel.scanModule 统一决定：用户没手动指定（savedTarget == null）时
    // 每次扫描都跟随 scan.defaultTarget（与 OnboardingLogic.moduleState 同一套判断），
    // 两者并存且 OMK 未运行时保持默认并只在这里让用户手动选。
    // 这里不能再调 selectTarget(autoTarget)：那会把自动结果写成 savedTarget 变成「手动指定」，
    // 之后模块切换不再跟随，还会把用户在下方胶囊里手动选的另一条路径立刻弹回。

    // 当前 keybox 剩余时间按秒刷新。
    val expiry = state.currentMeta?.earliestExpiry
    val now by produceState(System.currentTimeMillis(), expiry, active) {
        if (!active || expiry == null) return@produceState
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }

    val rootValue = when {
        state.rootChecking || (root == null && scan == null) -> T("检测中…")
        granted -> T("已授权")
        root == null -> T("未检测")
        else -> T("未授权")
    }
    val rootSubtitle = when {
        state.rootChecking -> T("正在请求 su 授权…")
        granted -> listOfNotNull(root?.uid, root?.suPath).joinToString(" · ").ifBlank { T("已获得 root shell") }
        root == null -> T("尚未检测")
        else -> root.message ?: T("请在 Root 管理器中允许")
    }

    val moduleValue: String
    val moduleSubtitle: String
    val moduleBad = !detecting && granted && scan != null && (
        ambiguous || (!tsInstalled && !omkInstalled)
        )
    when {
        state.rootChecking || state.scanning || (root == null && scan == null) -> {
            moduleValue = T("检测中…")
            moduleSubtitle = T("正在扫描 Tricky Store / Oh My Keymint…")
        }
        !granted -> {
            moduleValue = T("等待 Root")
            moduleSubtitle = T("需要 Root 才能识别密钥模块与运行状态")
        }
        scan == null -> {
            moduleValue = T("未检测")
            moduleSubtitle = T("尚未扫描密钥模块")
        }
        omkInstalled && omkRunning -> {
            moduleValue = T("OMK 接管中")
            moduleSubtitle = tf("Oh My Keymint%s 正在运行并接管密钥服务，已自动写入它的 keybox.xml", omk?.version?.let { " $it" } ?: "")
        }
        ambiguous -> {
            moduleValue = T("无法确认")
            moduleSubtitle = T("同时安装了 Tricky Store 与 Oh My Keymint，OMK daemon 未运行，无法确认当前由谁接管")
        }
        tsInstalled && !omkInstalled -> {
            moduleValue = T("TS 工作中")
            moduleSubtitle = tf("Tricky Store%s 已安装，已自动写入它的 keybox.xml", scan.module?.version?.let { " $it" } ?: "")
        }
        omkInstalled -> {
            moduleValue = T("OMK 已安装")
            moduleSubtitle = tf("Oh My Keymint%s 已安装但 daemon 未运行（重启后生效），已自动写入它的 keybox.xml", omk?.version?.let { " $it" } ?: "")
        }
        else -> {
            moduleValue = T("未检测到")
            moduleSubtitle = T("未发现 Tricky Store 或 Oh My Keymint，替换 keybox 可能不会生效")
        }
    }

    val keyboxValue: String
    val keyboxSubtitle: String
    val keyboxBad: Boolean
    when {
        state.rootChecking || state.keyboxLoading || (granted && scan == null) -> {
            keyboxValue = T("检测中…")
            keyboxSubtitle = T("正在读取当前设备的 keybox.xml…")
            keyboxBad = false
        }
        !granted -> {
            keyboxValue = T("未读取")
            keyboxSubtitle = T("需要 Root 权限才能读取当前 keybox")
            keyboxBad = false
        }
        state.currentMeta == null -> {
            keyboxValue = T("未读取")
            keyboxSubtitle = state.currentError ?: T("未读取到当前 keybox.xml")
            keyboxBad = true
        }
        expiry == null -> {
            keyboxValue = T("未知")
            keyboxSubtitle = T("已读取，但未找到到期时间")
            keyboxBad = false
        }
        expiry <= now -> {
            keyboxValue = T("已过期")
            keyboxSubtitle = tf("已于 %s 过期，建议尽快更换", KeyboxExpiryPlanner.formatDate(expiry))
            keyboxBad = true
        }
        else -> {
            keyboxValue = OnboardingLogic.remainingText(expiry, now)
            val brand = state.currentMeta?.rkpBrand?.name
            keyboxSubtitle = tf("到期 %s", KeyboxExpiryPlanner.formatDate(expiry)) + (brand?.let { tf(" · 设备来源 %s", it) } ?: "")
            keyboxBad = false
        }
    }

    PageColumn {
        PageHeading(T("先看清运行环境"), T("直接检测 su、密钥模块与当前 keybox。"), t)
        if (detecting) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp).rise(t, 1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                MochiActivityIndicator(size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text(T("正在检测 su、密钥模块与当前 keybox…"), style = ts.footnote, color = scheme.onSurfaceVariant)
            }
        }
        Column(Modifier.fillMaxWidth().pop(t, 2)) {
            MochiListSection(
                animateHeight = false,
                footer = T("替换目标：") + targetLabel(state.targetPath),
            ) {
                MochiListRow(
                    title = T("su / Root 授权"),
                    subtitle = rootSubtitle,
                    value = rootValue,
                    leading = { MochiLucideIcon("terminal") },
                    destructive = !granted && !detecting && root != null,
                )
                MochiListRow(
                    title = T("密钥模块"),
                    subtitle = moduleSubtitle,
                    value = moduleValue,
                    leading = { MochiLucideIcon("box") },
                    destructive = moduleBad,
                )
                if (ambiguous) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
                    ) {
                        Text(
                            T("无法确认当前由谁接管，请选择要写入的替换目标："),
                            style = ts.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(8.dp))
                        MochiChipGroup(
                            wrap = true,
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            MochiChip(
                                label = T("写入 Tricky Store"),
                                selected = state.targetPath == TrickyStoreScanner.TS_TARGET,
                                onClick = { viewModel.selectTarget(TrickyStoreScanner.TS_TARGET) },
                            )
                            MochiChip(
                                label = T("写入 Oh My Keymint"),
                                selected = state.targetPath == TrickyStoreScanner.OMK_TARGET,
                                onClick = { viewModel.selectTarget(TrickyStoreScanner.OMK_TARGET) },
                            )
                        }
                    }
                }
                MochiListRow(
                    title = T("当前 keybox"),
                    subtitle = keyboxSubtitle,
                    value = keyboxValue,
                    leading = { MochiLucideIcon("key") },
                    destructive = keyboxBad,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        MochiButton(
            onClick = { viewModel.refreshRoot() },
            style = MochiButtonStyle.Tonal,
            enabled = !detecting,
            modifier = Modifier.rise(t, 3),
        ) {
            if (detecting) {
                MochiActivityIndicator(size = 16.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(if (detecting) T("正在检测…") else T("重新检测"))
        }
        if (!detecting && root != null && !granted) {
            Spacer(Modifier.height(8.dp))
            Text(
                T("请在 Root 管理器中允许 Root 工具箱，再点上方「重新检测」。"),
                style = ts.footnote.copy(textAlign = TextAlign.Center),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

private fun targetLabel(path: String?): String = when (path) {
    TrickyStoreScanner.TS_TARGET -> tf("Tricky Store（%s）", TrickyStoreScanner.TS_TARGET)
    TrickyStoreScanner.OMK_TARGET -> tf("Oh My Keymint（%s）", TrickyStoreScanner.OMK_TARGET)
    null -> T("尚未确定")
    else -> path
}

// ---------- 第 3 页：安全替换 keybox（时间轴） ----------

private data class SwapStep(val icon: String, val title: String, val detail: String)

private val swapSteps: List<SwapStep>
    get() = listOf(
    SwapStep("search", T("挑选新 keybox"), T("在线索引、收藏、排序筛选，还能逐项对比")),
    SwapStep("download", T("下载并校验"), T("校验 SHA-256、证书链与 RKP 字段，不通过不允许写入")),
    SwapStep("archive", T("自动备份原文件"), T("写入前先留 .bak 备份，替换失败自动回滚")),
    SwapStep("shield-check", T("替换并验证"), T("原子替换后回读校验，并自动跑一次密钥认证")),
)

@Composable
private fun SafeSwapPage(t: List<MochiSpringState>) {
    val ts = MochiTheme.textStyles
    val scheme = MochiTheme.colorScheme
    val cardColor = MochiListDefaults.colors().container
    PageColumn {
        PageHeading(T("安全替换 keybox"), T("每一步都为失败留好退路。"), t)
        Column(
            Modifier.fillMaxWidth().pop(t, 2),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            swapSteps.forEachIndexed { index, step ->
                val last = index == swapSteps.lastIndex
                Row(
                    Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        Modifier.width(40.dp).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(if (last) scheme.primary else scheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            MochiLucideIcon(
                                step.icon,
                                tint = if (last) scheme.onPrimary else scheme.onPrimaryContainer,
                                size = 19.dp,
                            )
                        }
                        if (!last) {
                            Box(
                                Modifier
                                    .width(2.dp)
                                    .weight(1f)
                                    .padding(vertical = 4.dp)
                                    .clip(CircleShape)
                                    .background(scheme.primary.copy(alpha = 0.28f)),
                            )
                        }
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(bottom = if (last) 0.dp else 14.dp)
                            .clip(MochiRoundedRectangle(20.dp))
                            .background(if (last) scheme.primaryContainer else cardColor)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                    ) {
                        Text(
                            step.title,
                            style = ts.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (last) scheme.onPrimaryContainer else scheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            step.detail,
                            style = ts.footnote,
                            color = if (last) {
                                scheme.onPrimaryContainer.copy(alpha = 0.85f)
                            } else {
                                scheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            T("全部在应用内完成；任何写入前都会先确认。"),
            style = ts.bodyMedium.copy(textAlign = TextAlign.Center),
            color = scheme.onSurfaceVariant,
            modifier = Modifier.rise(t, 3),
        )
    }
}

// ---------- 第 4 页：主题与语言（独立外观页，可继续加更多选项） ----------

@Composable
private fun ThemePage(
    settings: AppSettings,
    viewModel: AppViewModel,
    t: List<MochiSpringState>,
) {
    val ts = MochiTheme.textStyles
    val scheme = MochiTheme.colorScheme
    val context = LocalContext.current
    PageColumn {
        PageHeading(
            title = T("主题与语言"),
            subtitle = T("挑一个顺眼的风格，界面语言也可以在这里改。"),
            t = t,
        )
        Column(Modifier.fillMaxWidth().pop(t, 2)) {
            Text(
                T("主题风格"),
                style = ts.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
            ThemePicker(settings, viewModel)
            Spacer(Modifier.height(10.dp))
            MochiListSection(animateHeight = false) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    Text(T("明暗模式"), style = ts.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                    MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
                        DarkMode.entries.forEach { mode ->
                            MochiChip(
                                label = when (mode) {
                                    DarkMode.SYSTEM -> T("跟随系统")
                                    DarkMode.LIGHT -> T("浅色")
                                    DarkMode.DARK -> T("深色")
                                },
                                selected = settings.darkMode == mode,
                                onClick = { viewModel.setDarkMode(mode) },
                            )
                        }
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    Text(T("界面语言"), style = ts.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        T("跟随系统时仅英文系统使用英文，其余语言回退中文。"),
                        style = ts.footnote,
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            MochiChip(
                                label = when (lang) {
                                    AppLanguage.SYSTEM -> T("跟随系统")
                                    AppLanguage.ZH -> T("简体中文")
                                    AppLanguage.EN -> T("English")
                                },
                                selected = settings.appLanguage == lang,
                                onClick = {
                                    if (settings.appLanguage != lang) {
                                        viewModel.setAppLanguage(lang)
                                        context.recreateForLocale()
                                    }
                                },
                            )
                        }
                    }
                }
                // 只有 Mochi 取色才受壁纸 / 种子色影响；iOS 与 Nothing 是固定色板，不显示壁纸取色。
                if (settings.isMochiPalette) {
                    MochiListRow(
                        title = T("壁纸取色"),
                        subtitle = T("用系统壁纸自动生成配色"),
                        leading = { MochiLucideIcon("palette") },
                        trailing = { MochiSwitch(settings.monet, { viewModel.setMonet(it) }) },
                    )
                }
                MochiListRow(
                    title = T("液态玻璃"),
                    subtitle = T("部分旧设备可能导致闪退，慎用"),
                    leading = { MochiLucideIcon("droplet") },
                    trailing = { MochiSwitch(settings.liquidGlass, { viewModel.setLiquidGlass(it) }) },
                )
                MochiListRow(
                    title = T("列表滚动动态模糊"),
                    subtitle = T("滑动密钥库时的运动模糊") + "\n" + T("部分旧设备可能导致闪退，慎用"),
                    leading = { MochiLucideIcon("wind") },
                    trailing = { MochiSwitch(settings.scrollBlur, { viewModel.setScrollBlur(it) }) },
                )
            }
        }
    }
}

// ---------- 第 5 页：准备就绪（到期提醒） ----------

@Composable
private fun DonePage(
    settings: AppSettings,
    viewModel: AppViewModel,
    t: List<MochiSpringState>,
    active: Boolean,
) {
    val ring = remember { Animatable(0f) }
    val tick = remember { Animatable(0f) }
    val pop = remember { Animatable(0.7f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        ring.snapTo(0f)
        tick.snapTo(0f)
        pop.snapTo(0.7f)
        delay(220)
        launch { pop.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 260f)) }
        ring.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        tick.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
    }
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val path = remember { Path() }
            val part = remember { Path() }
            val measure = remember { PathMeasure() }
            Canvas(
                Modifier
                    .size(92.dp)
                    .graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                        alpha = (ring.value * 3f).coerceIn(0f, 1f)
                    },
            ) {
                val stroke = 5.dp.toPx()
                val r = size.minDimension / 2f - stroke / 2f
                drawCircle(cs.primary.copy(alpha = tick.value), r)
                drawArc(
                    cs.primary,
                    -90f,
                    360f * ring.value,
                    false,
                    Offset(stroke / 2f, stroke / 2f),
                    Size(r * 2f, r * 2f),
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
                if (tick.value > 0f) {
                    path.reset()
                    path.moveTo(size.width * 0.3f, size.height * 0.52f)
                    path.lineTo(size.width * 0.44f, size.height * 0.66f)
                    path.lineTo(size.width * 0.71f, size.height * 0.37f)
                    measure.setPath(path, false)
                    part.reset()
                    measure.getSegment(0f, measure.length * tick.value, part, true)
                    drawPath(part, cs.onPrimary, style = Stroke(stroke * 1.3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(T("准备就绪"), style = ts.largeTitle, modifier = Modifier.rise(t, 1))
            Spacer(Modifier.height(6.dp))
            MochiBlurText(
                onboardingSummary(settings),
                style = ts.bodyLarge.emphasized().copy(textAlign = TextAlign.Center),
                color = cs.primary,
                contentAlignment = Alignment.Center,
                modifier = Modifier.rise(t, 2),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                T("这些设置随时可以在「设置」里修改。"),
                style = ts.bodyMedium.copy(textAlign = TextAlign.Center),
                color = cs.onSurfaceVariant,
                modifier = Modifier.rise(t, 3),
            )
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().pop(t, 3)) {
                DoneReminderRow(settings, viewModel)
            }
        }
    }
}

private enum class OnboardTheme(val label: String) {
    MOCHI("Mochi"),
    NOTHING("Nothing"),
    IOS("iOS"),
}

@Composable
private fun ThemePicker(settings: AppSettings, viewModel: AppViewModel) {
    val cs = MochiTheme.colorScheme
    val selected = when {
        settings.appearanceStyle == AppearanceStyle.IOS -> OnboardTheme.IOS
        settings.nothingPalette -> OnboardTheme.NOTHING
        else -> OnboardTheme.MOCHI
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OnboardTheme.entries.forEach { theme ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                ThemePreviewCard(theme, selected = theme == selected) { applyOnboardTheme(viewModel, theme) }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (theme == selected) {
                        MochiLucideIcon("circle-check", tint = cs.primary, size = 14.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        theme.label,
                        style = MochiTheme.textStyles.bodyMedium.emphasized(),
                        color = if (theme == selected) cs.primary else cs.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(theme: OnboardTheme, selected: Boolean, onClick: () -> Unit) {
    val cs = MochiTheme.colorScheme
    val shape = MochiRoundedRectangle(18.dp)
    val (bg, card, bar, line, accent) = when (theme) {
        OnboardTheme.MOCHI -> PreviewPalette(
            bg = Color(0xFFF2F0F9),
            card = Color.White,
            bar = Color(0xFFD9D5EA),
            line = Color(0xFFD6D2E3),
            accent = Color(0xFF4D628F),
        )
        OnboardTheme.NOTHING -> PreviewPalette(
            bg = Color(0xFF101010),
            card = Color(0xFF242424),
            bar = Color(0xFF373737),
            line = Color(0xFF5C5C5C),
            accent = Color(0xFFD71920),
        )
        OnboardTheme.IOS -> PreviewPalette(
            bg = Color(0xFFF2F2F7),
            card = Color.White,
            bar = Color(0xFFD1D1D6),
            line = Color(0xFFC7C7CC),
            accent = Color(0xFF007AFF),
        )
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.95f)
            .clip(shape)
            .background(if (selected) cs.primary.copy(alpha = 0.10f) else Color.Transparent)
            .border(if (selected) 2.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant.copy(alpha = 0.5f), shape)
            .padding(4.dp)
            .clickable(onClick = onClick),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(MochiRoundedRectangle(14.dp))
                .background(bg)
                .padding(9.dp),
        ) {
            Box(Modifier.fillMaxWidth(0.48f).height(5.dp).clip(CircleShape).background(bar))
            Spacer(Modifier.height(7.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(MochiRoundedRectangle(9.dp))
                    .background(card)
                    .padding(7.dp),
            ) {
                Box(Modifier.fillMaxWidth(0.68f).height(4.dp).clip(CircleShape).background(line))
                Spacer(Modifier.height(5.dp))
                Box(Modifier.fillMaxWidth(0.42f).height(4.dp).clip(CircleShape).background(line.copy(alpha = 0.55f)))
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(13.dp).clip(CircleShape).background(accent.copy(alpha = 0.85f)))
            }
            Spacer(Modifier.height(7.dp))
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .fillMaxWidth(0.55f)
                    .height(13.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        }
    }
}

private data class PreviewPalette(
    val bg: Color,
    val card: Color,
    val bar: Color,
    val line: Color,
    val accent: Color,
)

private fun applyOnboardTheme(viewModel: AppViewModel, theme: OnboardTheme) {
    when (theme) {
        OnboardTheme.MOCHI -> {
            viewModel.setAppearanceStyle(AppearanceStyle.MOCHI)
            viewModel.setNothingPalette(false)
        }
        OnboardTheme.NOTHING -> {
            viewModel.setAppearanceStyle(AppearanceStyle.MOCHI)
            viewModel.setNothingPalette(true)
        }
        OnboardTheme.IOS -> viewModel.setAppearanceStyle(AppearanceStyle.IOS)
    }
}

@Composable
private fun DoneReminderRow(settings: AppSettings, viewModel: AppViewModel) {
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok ->
        if (ok) {
            viewModel.setKeyboxExpiryReminder(true)
        } else {
            viewModel.showMessage(T("未授予通知权限，到期提醒未开启"))
        }
    }
    MochiListSection(animateHeight = false) {
        MochiListRow(
            title = T("到期提醒"),
            subtitle = T("当前 keybox 临期时本地通知，可在设置中调整提前天数"),
            leading = { MochiLucideIcon("bell") },
            trailing = {
                MochiSwitch(
                    checked = settings.keyboxExpiryReminder,
                    onCheckedChange = { want ->
                        if (!want) {
                            viewModel.setKeyboxExpiryReminder(false)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !canPostNotifications(context)
                        ) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.setKeyboxExpiryReminder(true)
                        }
                    },
                )
            },
        )
    }
}

private fun onboardingSummary(settings: AppSettings): String {
    val shade = when (settings.darkMode) {
        DarkMode.SYSTEM -> T("跟随系统")
        DarkMode.LIGHT -> T("浅色")
        DarkMode.DARK -> T("深色")
    }
    return when {
        settings.appearanceStyle == AppearanceStyle.IOS -> tf("iOS，%s", shade)
        settings.nothingPalette -> tf("Nothing，%s", shade)
        else -> {
            val palette = if (settings.monet) T("壁纸取色") else T("自选主题色")
            tf("Mochi，%s，%s", palette, shade)
        }
    }
}
