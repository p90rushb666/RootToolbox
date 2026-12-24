package dev.mochi.rootbox

import dev.mochi.rootbox.i18n.T

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import dev.mochi.rootbox.ui.AboutScreen
import dev.mochi.rootbox.ui.AppearanceScreen
import dev.mochi.rootbox.ui.BackupScreen
import dev.mochi.rootbox.ui.DexoptScreen
import dev.mochi.rootbox.ui.DiagnosticsScreen
import dev.mochi.rootbox.ui.EnvironmentScreen
import dev.mochi.rootbox.ui.HealthScreen
import dev.mochi.rootbox.ui.HomeScreen
import dev.mochi.rootbox.ui.InstallPreviewScreen
import dev.mochi.rootbox.ui.AttestationScreen
import dev.mochi.rootbox.ui.KeyboxCompareScreen
import dev.mochi.rootbox.ui.KeyboxDetailScreen
import dev.mochi.rootbox.ui.KeysScreen
import dev.mochi.rootbox.ui.ModuleScreen
import dev.mochi.rootbox.ui.ModuleCatalogScreen
import dev.mochi.rootbox.ui.ModuleCategoryScreen
import dev.mochi.rootbox.ui.ModuleDetailScreen
import dev.mochi.rootbox.ui.ModuleDownloadsScreen
import dev.mochi.rootbox.ui.ModuleUpdateScreen
import dev.mochi.rootbox.ui.OnboardingScreen
import dev.mochi.rootbox.ui.RkpSelfSignScreen
import dev.mochi.rootbox.ui.openExternalUrl
import dev.mochi.rootbox.ui.RootToolboxTheme
import dev.mochi.rootbox.ui.SettingsScreen
import dev.mochi.rootbox.ui.TargetScreen
import dev.mochi.rootbox.ui.colorSchemeMode
import dev.mochi.rootbox.ui.toMochiPaletteStyle
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.anim.mochiReduceMotion
import ui.feice.mochi.effect.content.mochiBlur
import ui.feice.mochi.effect.content.mochiBlurAlpha
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucide
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.DefaultKeyColor
import ui.feice.mochi.theme.ProvideMochiIcons
import ui.feice.mochi.theme.ThemeController

private const val RouteHome = "home"
private const val RouteEnvironment = "environment"
private const val RouteHealth = "health"
private const val RouteModule = "module"
private const val RouteTarget = "target"
private const val RouteDiagnostics = "diagnostics"
private const val RouteAbout = "about"
private const val RouteSettings = "settings"
private const val RouteAppearance = "appearance"
private const val RouteBackup = "backup"
private const val RouteAttestation = "attestation"
private const val RouteRkp = "rkp-self-sign"
private const val RouteModuleUpdates = "module-updates"
private const val RouteModuleCatalog = "module-catalog"
private const val RouteModuleCategory = "module-category"
private const val RouteModuleDetail = "module-detail"
private const val RouteModuleDownloads = "module-downloads"
private const val RouteDexopt = "dexopt"
private const val RouteKeys = "keys"
private const val RouteKeyboxDetail = "keybox-detail"
private const val RouteKeyboxCompare = "keybox-compare"
private const val RouteKeyboxCompareDevice = "keybox-compare-device"
private const val RoutePreview = "preview"

// 打开式转场（mochiNavSource）的 source key，需与 HomeScreen 卡片上的标记一致。
private const val SourceEnvironment = "home/environment"
private const val SourceHealth = "home/health"
private const val SourceModule = "home/module"
private const val SourceDiagnostics = "home/diagnostics"
private const val SourceAttestation = "home/attestation"
private const val SourceRkp = "home/rkp"
private const val SourceModuleUpdates = "home/module-updates"
private const val SourceModuleCatalog = "home/module-catalog"
private const val SourceDexopt = "home/dexopt"
private const val SourceDexoptStatus = "home/dexopt-status"

@Composable
fun RootToolboxApp(viewModel: AppViewModel, requestedTab: MutableIntState? = null) {
    val settings by viewModel.settings.collectAsState()
    val libraryDefaultKeyColor = remember { DefaultKeyColor }
    val controller = remember {
        ThemeController(
            colorSchemeMode = settings.colorSchemeMode(),
            keyColor = settings.keyColor?.let { Color(it) } ?: libraryDefaultKeyColor,
            paletteStyle = settings.paletteAlgorithm.toMochiPaletteStyle(),
        )
    }
    LaunchedEffect(
        settings.darkMode,
        settings.monet,
        settings.keyColor,
        settings.paletteAlgorithm,
    ) {
        controller.colorSchemeMode = settings.colorSchemeMode()
        controller.keyColor = settings.keyColor?.let { Color(it) } ?: libraryDefaultKeyColor
        controller.paletteStyle = settings.paletteAlgorithm.toMochiPaletteStyle()
    }

    val tabState = rememberMochiTabScaffoldState()
    // 通知等外部入口请求切标签（例如到期提醒点开进「密钥库」）；处理完把请求清掉。
    val requestedTabIndex = requestedTab?.intValue
    LaunchedEffect(requestedTabIndex) {
        if (requestedTabIndex != null && requestedTabIndex in 0..2) {
            if (tabState.selectedIndex != requestedTabIndex) tabState.select(requestedTabIndex)
            requestedTab?.intValue = -1
        }
    }
    RootToolboxTheme(settings = settings, controller = controller) {
      ProvideMochiIcons(MochiLucide.Provider) {
        val toast = rememberMochiToastState()
        val context = LocalContext.current
        val state by viewModel.state.collectAsState()

        // 欢迎页揭开 / 退出转场：与官方 demo 的 OnboardingLayer 一致。
        val reduceMotion = mochiReduceMotion()
        val onboardingScope = rememberCoroutineScope()
        val onboardingOpen = remember { Animatable(if (settings.onboardingDone) 0f else 0f) }
        var onboardingPresent by remember { mutableStateOf(!settings.onboardingDone) }
        var onboardingClosing by remember { mutableStateOf(false) }
        LaunchedEffect(settings.onboardingDone) {
            if (!settings.onboardingDone) {
                onboardingClosing = false
                if (!onboardingPresent) onboardingOpen.snapTo(0f)
                onboardingPresent = true
                if (reduceMotion) {
                    onboardingOpen.snapTo(1f)
                } else {
                    onboardingOpen.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 230f))
                }
            }
        }
        val finishOnboarding: () -> Unit = {
            if (!onboardingClosing) {
                onboardingClosing = true
                onboardingScope.launch {
                    if (reduceMotion) {
                        onboardingOpen.snapTo(0f)
                    } else {
                        onboardingOpen.animateTo(0f, spring(dampingRatio = 1f, stiffness = 240f))
                    }
                    onboardingPresent = false
                    onboardingClosing = false
                    viewModel.setOnboardingDone(true)
                }
            }
        }

        // 可选：禁止截屏 / 录屏，避免 keybox 与证书信息被截走（默认关闭，设置里开启）。
        LaunchedEffect(settings.secureScreen) {
            val activity = context as? android.app.Activity
            activity?.window?.let { window ->
                if (settings.secureScreen) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }

        LaunchedEffect(Unit) {
            // 等首帧画完再开始 Root 探测 / 模块扫描，打开时先出界面再干活。
            withFrameNanos { }
            delay(120)
            viewModel.start()
        }
        LaunchedEffect(state.message) {
            val message = state.message
            if (message != null) {
                toast.show(message)
                viewModel.consumeMessage()
            }
        }

        // 刻意不监听 ON_RESUME：按需求，切换后台再回来不重新检测 Root / 密钥，
        // 只有冷启动（viewModel.start()）或用户手动刷新才检测。

        val showToast: (String) -> Unit = { message -> toast.show(message) }
        // 返回是否成功打开：没有浏览器时 startActivity 会抛 ActivityNotFoundException，
        // 旧实现吞掉异常后调用方仍提示「已打开浏览器」，用户点了没反应也不知道为什么。
        val openBrowser: (String) -> Boolean = { url -> openExternalUrl(context, url) }

        // 官方根页标签脚手架：自动保留各标签页状态 / 滚动位置、重选回顶、底部留白，
        // 并在液态玻璃开启时只录制底栏条带作为背景采样源（关闭时不产生额外录制开销）。
        val barBehavior = remember {
            MochiTabBarDefaults.behavior(gel = 0.6f, fuseRadius = 22.dp)
        }
        val tabItems = remember {
            persistentListOf(
                MochiTabItem(
                    label = T("首页"),
                    selectedIcon = { tint -> MochiLucideIcon("house", style = MochiIconStyle.Filled, tint = tint) },
                    icon = { tint -> MochiLucideIcon("house", tint = tint) },
                ),
                MochiTabItem(
                    label = T("密钥库"),
                    selectedIcon = { tint -> MochiLucideIcon("key", style = MochiIconStyle.Filled, tint = tint) },
                    icon = { tint -> MochiLucideIcon("key", tint = tint) },
                ),
                MochiTabItem(
                    label = T("设置"),
                    selectedIcon = { tint -> MochiLucideIcon("settings", style = MochiIconStyle.Filled, tint = tint) },
                    icon = { tint -> MochiLucideIcon("settings", tint = tint) },
                ),
            )
        }

        Box(Modifier.fillMaxSize()) {
            ProvideMochiOverscroll {
                MochiTabScaffold(
                    items = tabItems,
                    modifier = Modifier.fillMaxSize(),
                    state = tabState,
                    behavior = barBehavior,
                    collapseOnScroll = false,
                ) { tab ->
                    when (tab) {
                        0 -> HomeTab(state, settings, viewModel, showToast, onOpenTab = { tabState.select(it) })
                        1 -> KeysTab(settings, state, viewModel, showToast, openBrowser)
                        else -> SettingsTab(
                            settings, state, viewModel, settings.predictiveBack, showToast,
                        )
                    }
                }
                MochiToastHost(toast)
            }
            // 首次启动引导：覆盖在主界面之上（与官方 demo 相同的揭开转场）。
            // 点「开始使用 / 关闭」时整层缩小 + 模糊 + 圆角收拢，渐进露出底下已经就绪的主界面，
            // 动画结束后才写入 onboardingDone，避免重建瞬间硬切。
            if (onboardingPresent) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = onboardingOpen.value
                            val scale = 0.92f + 0.08f * p
                            scaleX = scale
                            scaleY = scale
                            mochiBlurAlpha(p.coerceIn(0f, 1f), 24.dp * (1f - p), continuous = true)
                        }
                        .mochiBlur(continuous = true) { 24.dp * (1f - onboardingOpen.value) }
                        .graphicsLayer {
                            val p = onboardingOpen.value
                            val moving = p < 0.999f
                            clip = moving
                            if (moving) shape = MochiRoundedRectangle(((1f - p).coerceIn(0f, 1f) * 44f).dp)
                        }
                        // 转场期间挡住底下的主界面，避免穿透点击。
                        .pointerInput(Unit) {
                            awaitPointerEventScope { while (true) awaitPointerEvent() }
                        },
                ) {
                    OnboardingScreen(
                        state = state,
                        settings = settings,
                        viewModel = viewModel,
                        onDone = finishOnboarding,
                    )
                }
            }
        }
      }
    }
}

@Composable
private fun HomeTab(
    state: AppState,
    settings: dev.mochi.rootbox.data.AppSettings,
    viewModel: AppViewModel,
    showToast: (String) -> Unit,
    onOpenTab: (Int) -> Unit = {},
) {
    val nav = rememberMochiNavigator(RouteHome)
    MochiNavHost(nav, Modifier.fillMaxSize(), predictiveBack = settings.predictiveBack) { route ->
        val back: @Composable () -> Unit = { MochiBackButton(history = ::titleFor) }
        when (route) {
            RouteHome -> HomeScreen(
                state = state,
                settings = settings,
                viewModel = viewModel,
                onOpenEnvironment = { nav.push(RouteEnvironment, from = SourceEnvironment) },
                onOpenModule = { nav.push(RouteModule, from = SourceModule) },
                onOpenDiagnostics = { nav.push(RouteDiagnostics, from = SourceDiagnostics) },
                onOpenAttestation = { nav.push(RouteAttestation, from = SourceAttestation) },
                onOpenRkp = { nav.push(RouteRkp, from = SourceRkp) },
                onOpenModuleUpdates = { nav.push(RouteModuleUpdates, from = SourceModuleUpdates) },
                onOpenModuleCatalog = { nav.push(RouteModuleCatalog, from = SourceModuleCatalog) },
                onOpenDexopt = { nav.push(RouteDexopt, from = SourceDexopt) },
                onOpenDexoptStatus = { nav.push(RouteDexopt, from = SourceDexoptStatus) },
                onOpenAbout = { nav.push(RouteAbout) },
                onOpenHealth = { nav.push(RouteHealth, from = SourceHealth) },
            )

            RouteEnvironment -> EnvironmentScreen(state, viewModel, back, showToast)
            RouteHealth -> HealthScreen(
                state = state,
                settings = settings,
                viewModel = viewModel,
                navigationIcon = back,
                showToast = showToast,
                onAction = { action ->
                    when (action) {
                        dev.mochi.rootbox.core.HealthAction.ENVIRONMENT -> nav.push(RouteEnvironment)
                        dev.mochi.rootbox.core.HealthAction.MODULE -> nav.push(RouteModule)
                        dev.mochi.rootbox.core.HealthAction.BACKUP -> nav.push(RouteBackup)
                        dev.mochi.rootbox.core.HealthAction.KEYS -> onOpenTab(1)
                        dev.mochi.rootbox.core.HealthAction.ATTESTATION -> nav.push(RouteAttestation)
                        dev.mochi.rootbox.core.HealthAction.DIAGNOSTICS -> nav.push(RouteDiagnostics)
                        dev.mochi.rootbox.core.HealthAction.SETTINGS -> onOpenTab(2)
                    }
                },
            )
            RouteModule -> ModuleScreen(
                state = state,
                viewModel = viewModel,
                onOpenTargets = { nav.push(RouteTarget) },
                onOpenBackups = { nav.push(RouteBackup) },
                navigationIcon = back,
                showToast = showToast,
            )
            RouteBackup -> BackupScreen(state, viewModel, back, showToast)
            RouteAttestation -> AttestationScreen(state, settings, viewModel, back, showToast)
            RouteRkp -> RkpSelfSignScreen(state, viewModel, back, showToast)
            RouteModuleUpdates -> ModuleUpdateScreen(state, viewModel, back, showToast)
            RouteModuleCatalog -> ModuleCatalogScreen(
                state = state,
                viewModel = viewModel,
                navigationIcon = back,
                onOpenCategory = { category -> nav.push("$RouteModuleCategory:${category.id}") },
                onOpenModule = { module -> nav.push("$RouteModuleDetail:${module.id}") },
                onOpenDownloads = { nav.push(RouteModuleDownloads) },
                showToast = showToast,
            )
            RouteModuleDownloads -> ModuleDownloadsScreen(state, viewModel, back, showToast)
            RouteDexopt -> DexoptScreen(state, viewModel, back, showToast)
            RouteTarget -> TargetScreen(state, viewModel, back, showToast)
            RouteDiagnostics -> DiagnosticsScreen(state, viewModel, back, showToast)
            RouteAbout -> AboutScreen(state, viewModel, back, showToast)
            else -> {
                if (route.startsWith("$RouteModuleDetail:")) {
                    val id = route.substringAfter(":")
                    val module = state.catalog.index.modules.firstOrNull { it.id == id }
                    if (module != null) {
                        ModuleDetailScreen(
                            module = module,
                            state = state,
                            viewModel = viewModel,
                            navigationIcon = back,
                            showToast = showToast,
                        )
                    } else {
                        MochiLazyCompactTitleScaffold(
                            title = T("条目不存在"),
                            subtitle = T("模块索引可能已更新"),
                            navigationIcon = back,
                        ) {
                            item(key = "missing") {
                                MochiEmptyState(
                                    title = T("找不到这个软件或模块"),
                                    message = T("索引刷新后这个条目可能已被移除，请返回上一页重新选择。"),
                                    icon = { MochiLucideIcon("circle-exclamation-point") },
                                )
                            }
                        }
                    }
                } else if (route.startsWith("$RouteModuleCategory:")) {
                    val id = route.substringAfter(":")
                    val category = state.catalog.index.categories.firstOrNull { it.id == id }
                    if (category != null) {
                        ModuleCategoryScreen(
                            category = category,
                            state = state,
                            viewModel = viewModel,
                            navigationIcon = back,
                            onOpenModule = { module -> nav.push("$RouteModuleDetail:${module.id}") },
                            showToast = showToast,
                        )
                    } else {
                        // 索引刷新后分类可能消失：不能什么都不渲染（会得到没有返回按钮的空白页）。
                        MochiLazyCompactTitleScaffold(
                            title = T("分类不存在"),
                            subtitle = T("模块索引可能已更新"),
                            navigationIcon = back,
                        ) {
                            item(key = "missing") {
                                MochiEmptyState(
                                    title = T("该分类已不存在"),
                                    message = T("索引刷新后这个分类可能已被移除，请返回上一页重新选择。"),
                                    icon = { MochiLucideIcon("circle-exclamation-point") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeysTab(
    settings: dev.mochi.rootbox.data.AppSettings,
    state: AppState,
    viewModel: AppViewModel,
    showToast: (String) -> Unit,
    openBrowser: (String) -> Boolean,
) {
    val nav = rememberMochiNavigator(RouteKeys)
    MochiNavHost(nav, Modifier.fillMaxSize(), predictiveBack = settings.predictiveBack) { route ->
        val back: @Composable () -> Unit = { MochiBackButton(history = ::titleFor) }
        when (route) {
            RoutePreview -> InstallPreviewScreen(
                state = state,
                settings = settings,
                viewModel = viewModel,
                navigationIcon = back,
                onDone = { nav.pop() },
                showToast = showToast,
            )
            RouteAttestation -> AttestationScreen(state, settings, viewModel, back, showToast)
            else -> {
                val comparePair = route.takeIf { it.startsWith("$RouteKeyboxCompare:") }
                    ?.substringAfter("$RouteKeyboxCompare:")
                val compareDeviceUid = route.takeIf { it.startsWith("$RouteKeyboxCompareDevice:") }
                    ?.substringAfter("$RouteKeyboxCompareDevice:")
                val detailUid = route.substringAfter("$RouteKeyboxDetail:", missingDelimiterValue = "")
                val detailItem = if (detailUid.isNotEmpty()) {
                    state.allItems.firstOrNull { it.uid == detailUid }
                } else {
                    null
                }
                val pairItems = comparePair?.split("|")?.mapNotNull { uid ->
                    state.allItems.firstOrNull { it.uid == uid }
                }.orEmpty()
                val deviceCompareItem = if (compareDeviceUid != null) {
                    state.allItems.firstOrNull { it.uid == compareDeviceUid }
                } else {
                    null
                }
                if (comparePair != null && pairItems.size == 2) {
                    KeyboxCompareScreen(
                        leftItem = pairItems[0],
                        rightItem = pairItems[1],
                        leftIsDevice = false,
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = back,
                    )
                } else if (compareDeviceUid != null && deviceCompareItem != null) {
                    KeyboxCompareScreen(
                        leftItem = null,
                        rightItem = deviceCompareItem,
                        leftIsDevice = true,
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = back,
                    )
                } else if (comparePair != null || compareDeviceUid != null) {
                    MochiLazyCompactTitleScaffold(
                        title = T("密钥对比"),
                        subtitle = T("条目可能已被移除"),
                        navigationIcon = back,
                    ) {
                        item(key = "missing") {
                            MochiEmptyState(
                                title = T("找不到要对比的密钥"),
                                message = T("密钥库刷新后相关条目可能已被移除，请返回列表重新选择。"),
                                icon = { MochiLucideIcon("key") },
                            )
                        }
                    }
                } else if (detailItem != null) {
                    KeyboxDetailScreen(
                        item = detailItem,
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = back,
                        showToast = showToast,
                        openBrowser = openBrowser,
                        requireCredential = settings.requireCredential,
                        onCompareWithDevice = { nav.push("$RouteKeyboxCompareDevice:${detailItem.uid}") },
                        onOpenAttestation = { nav.push(RouteAttestation) },
                    )
                } else if (detailUid.isNotEmpty()) {
                    // 刷新后条目可能被移除：给出可返回的空态页，不能什么都不画。
                    MochiLazyCompactTitleScaffold(
                        title = T("密钥不存在"),
                        subtitle = T("列表可能已刷新"),
                        navigationIcon = back,
                    ) {
                        item(key = "missing") {
                            MochiEmptyState(
                                title = T("找不到这个密钥"),
                                message = T("密钥库刷新后该条目可能已被移除，请返回列表重新选择。"),
                                icon = { MochiLucideIcon("key") },
                            )
                        }
                    }
                } else {
                    KeysScreen(
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = null,
                        showToast = showToast,
                        openBrowser = openBrowser,
                        scrollBlur = settings.scrollBlur,
                        onOpenPreview = { nav.push(RoutePreview) },
                        onOpenDetail = { item -> nav.push("$RouteKeyboxDetail:${item.uid}") },
                        onOpenCompare = { a, b -> nav.push("$RouteKeyboxCompare:${a.uid}|${b.uid}") },
                        onOpenAttestation = { nav.push(RouteAttestation) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: dev.mochi.rootbox.data.AppSettings,
    state: AppState,
    viewModel: AppViewModel,
    predictiveBack: Boolean,
    showToast: (String) -> Unit,
) {
    val nav = rememberMochiNavigator(RouteSettings)
    MochiNavHost(nav, Modifier.fillMaxSize(), predictiveBack = predictiveBack) { route ->
        val back: @Composable () -> Unit = { MochiBackButton(history = ::titleFor) }
        when (route) {
            RouteSettings -> SettingsScreen(
                settings = settings,
                state = state,
                viewModel = viewModel,
                navigationIcon = null,
                onOpenAppearance = { nav.push(RouteAppearance) },
                onOpenTargets = { nav.push(RouteTarget) },
                onOpenAbout = { nav.push(RouteAbout) },
            )
            RouteAppearance -> AppearanceScreen(settings, viewModel, back)
            RouteTarget -> TargetScreen(state, viewModel, back, showToast)
            RouteAbout -> AboutScreen(state, viewModel, back, showToast)
        }
    }
}

private fun titleFor(route: String): String = when (route) {
    RouteHome -> T("Root 工具箱")
    RouteEnvironment -> T("运行环境")
    RouteHealth -> T("一键体检")
    RouteModule -> "Tricky Store"
    RouteTarget -> T("替换目标")
    RouteDiagnostics -> T("诊断")
    RouteAbout -> T("关于")
    RouteSettings -> T("设置")
    RouteAppearance -> T("外观与主题")
    RouteBackup -> T("备份中心")
    RouteAttestation -> T("密钥检测")
    RouteRkp -> T("Keybox自签发（实验性）")
    RouteModuleUpdates -> T("模块更新")
    RouteModuleCatalog -> T("模块&软件下载")
    RouteModuleDownloads -> T("下载管理")
    RouteDexopt -> T("dex2oat 编译")
    RouteKeys -> T("密钥库")
    RoutePreview -> T("安装预览")
    else -> when {
        route.startsWith("$RouteModuleCategory:") || route.startsWith("$RouteModuleDetail:") -> T("模块&软件下载")
        route.startsWith("$RouteKeyboxDetail:") -> T("密钥详情")
        route.startsWith("$RouteKeyboxCompare:") || route.startsWith("$RouteKeyboxCompareDevice:") -> T("密钥对比")
        else -> route
    }
}
