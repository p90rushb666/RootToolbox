package dev.mochi.rootbox.ui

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.R
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.data.DarkMode
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.anim.MochiSpringState
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiPageControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.mochiBlur
import ui.feice.mochi.effect.content.mochiBlurAlpha
import ui.feice.mochi.effect.content.mochiBlurReveal
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.emphasized

private const val PageCount = 4
private val PageCorner = 32.dp
private const val EntranceCount = 4
private const val WelcomeLeadMillis = 400L

/**
 * 首次引导：参照 mochi-compose 官方 demo 的 iOS 26 式设置助理。
 * 第 1 页 APP 图标 + 手写「你好 → hello」；第 2 页运行环境与体检；第 3 页安全替换流程；
 * 第 4 页准备就绪，可顺手打开省电流畅模式 / 到期提醒。背景跟随应用主题。
 */
@Composable
fun OnboardingScreen(
    settings: AppSettings,
    viewModel: AppViewModel,
    onDone: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val reduce = mochiReduceMotion()
    val pager = remember { MochiSpringState(0f) }
    val entrances = remember { List(PageCount) { List(EntranceCount) { MochiSpringState(0f) } } }
    LaunchedEffect(step, reduce) {
        if (reduce) pager.snapTo(step.toFloat()) else pager.animateTo(step.toFloat(), MochiMotionTokens.Page)
    }
    var firstWelcome by remember { mutableStateOf(true) }
    LaunchedEffect(step, reduce) {
        if (step == 0 && firstWelcome && !reduce) delay(WelcomeLeadMillis)
        if (step > 0) firstWelcome = false
        entrances[step].forEachIndexed { index, spring ->
            launch {
                if (reduce) {
                    spring.snapTo(1f)
                } else if (spring.value != 1f || spring.velocity != 0f) {
                    if (spring.value == 0f) delay(index * 70L)
                    spring.animateTo(1f, MochiMotionTokens.Pop)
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
                        modifier = Modifier.semantics { contentDescription = "关闭引导" },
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
                                    1 -> EnvironmentIntroPage(t)
                                    2 -> SafeSwapPage(t)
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
                    if (step < PageCount - 1) "继续" else "开始使用",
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
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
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
            contentDescription = "Root 工具箱",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(168.dp)
                .pop(t, 0)
                .clickable(interactionSource = haptic, indication = null) { replay += 1 },
        )
        Spacer(Modifier.height(10.dp))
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
        Spacer(Modifier.height(14.dp))
        Text("欢迎使用 Root 工具箱", style = ts.titleLarge.emphasized(), modifier = Modifier.rise(t, 2))
        Spacer(Modifier.height(8.dp))
        Text(
            "Tricky Store / OMK keybox 管理。\n先看一眼运行环境。",
            style = ts.bodyLarge.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rise(t, 3),
        )
    }
}

// ---------- 第 2 页：运行环境与一键体检 ----------

@Composable
private fun EnvironmentIntroPage(t: List<MochiSpringState>) {
    val ts = MochiTheme.textStyles
    PageColumn {
        PageHeading("先看清运行环境", "首页自动检测，不用手动配。", t)
        Column(
            Modifier.fillMaxWidth().pop(t, 2),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MochiListSection(animateHeight = false) {
                MochiListRow(
                    title = "Root 授权",
                    subtitle = "授权状态、SELinux 与 Root 管理方式",
                    leading = { MochiLucideIcon("shield-check") },
                )
                MochiListRow(
                    title = "密钥模块",
                    subtitle = "Tricky Store / Oh My Keymint 识别与运行状态",
                    leading = { MochiLucideIcon("box") },
                )
                MochiListRow(
                    title = "当前 keybox",
                    subtitle = "设备来源、到期时间与剩余天数",
                    leading = { MochiLucideIcon("key") },
                )
            }
            MochiListSection(animateHeight = false) {
                MochiListRow(
                    title = "一键体检",
                    subtitle = "把以上状态汇总成健康灯与可操作建议",
                    leading = { MochiLucideIcon("stethoscope") },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "未授权时会说明原因；遇到异常，先到「一键体检」看该处理哪一项。",
            style = ts.bodyMedium.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rise(t, 3),
        )
    }
}

// ---------- 第 3 页：安全替换 keybox ----------

@Composable
private fun SafeSwapPage(t: List<MochiSpringState>) {
    val ts = MochiTheme.textStyles
    PageColumn {
        PageHeading("安全替换 keybox", "每一步都为失败留好退路。", t)
        Column(Modifier.fillMaxWidth().pop(t, 2)) {
            MochiListSection(animateHeight = false) {
                MochiListRow(
                    title = "挑选新 keybox",
                    subtitle = "在线索引、收藏、筛选排序，还能逐项对比",
                    leading = { StepBadge(1) },
                )
                MochiListRow(
                    title = "下载并校验",
                    subtitle = "SHA-256、证书链与 RKP 字段，不通过不允许写入",
                    leading = { StepBadge(2) },
                )
                MochiListRow(
                    title = "自动备份原文件",
                    subtitle = "写入前先留 .bak；替换失败自动回滚",
                    leading = { StepBadge(3) },
                )
                MochiListRow(
                    title = "替换并验证",
                    subtitle = "原子替换后回读校验，并自动跑一次密钥认证",
                    leading = { StepBadge(4) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "所有写入都要先经过确认；替换后可在安装卡片直接看到认证结论与建议。",
            style = ts.bodyMedium.copy(textAlign = TextAlign.Center),
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rise(t, 3),
        )
    }
}

@Composable
private fun StepBadge(index: Int) {
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(MochiTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            index.toString(),
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Bold),
            color = MochiTheme.colorScheme.onPrimaryContainer,
        )
    }
}

// ---------- 第 4 页：准备就绪 ----------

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
                .padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val path = remember { Path() }
            val part = remember { Path() }
            val measure = remember { PathMeasure() }
            Canvas(
                Modifier
                    .size(104.dp)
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
            Spacer(Modifier.height(22.dp))
            Text("准备就绪", style = ts.largeTitle, modifier = Modifier.rise(t, 1))
            Spacer(Modifier.height(8.dp))
            MochiBlurText(
                onboardingSummary(settings),
                style = ts.bodyLarge.emphasized().copy(textAlign = TextAlign.Center),
                color = cs.primary,
                contentAlignment = Alignment.Center,
                modifier = Modifier.rise(t, 2),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "这些设置随时可以在「设置」里修改。",
                style = ts.bodyMedium.copy(textAlign = TextAlign.Center),
                color = cs.onSurfaceVariant,
                modifier = Modifier.rise(t, 3),
            )
            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth().pop(t, 3)) {
                DoneQuickOptions(settings, viewModel)
            }
        }
    }
}

@Composable
private fun DoneQuickOptions(settings: AppSettings, viewModel: AppViewModel) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasOnboardingNotificationPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok ->
        granted = ok
        if (ok) {
            viewModel.setKeyboxExpiryReminder(true)
        } else {
            viewModel.showMessage("未授予通知权限，到期提醒未开启")
        }
    }
    MochiListSection(header = "顺手设置", animateHeight = false) {
        MochiListRow(
            title = "省电流畅模式",
            subtitle = "关闭液态玻璃、模糊与多余动效",
            trailing = { MochiSwitch(settings.powerSaver, { viewModel.setPowerSaver(it) }) },
        )
        MochiListRow(
            title = "到期提醒",
            subtitle = "当前 keybox 临期时本地通知",
            trailing = {
                MochiSwitch(
                    checked = settings.keyboxExpiryReminder,
                    onCheckedChange = { want ->
                        if (!want) {
                            viewModel.setKeyboxExpiryReminder(false)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasOnboardingNotificationPermission(context)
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

private fun hasOnboardingNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun onboardingSummary(settings: AppSettings): String {
    val shade = when (settings.darkMode) {
        DarkMode.SYSTEM -> "跟随系统"
        DarkMode.LIGHT -> "浅色"
        DarkMode.DARK -> "深色"
    }
    return when (settings.appearanceStyle) {
        AppearanceStyle.IOS -> "iOS，$shade"
        AppearanceStyle.MOCHI -> {
            val palette = when {
                settings.nothingPalette -> "Nothing 配色"
                settings.monet -> "壁纸取色"
                else -> "自选主题色"
            }
            "Mochi，$palette，$shade"
        }
    }
}
