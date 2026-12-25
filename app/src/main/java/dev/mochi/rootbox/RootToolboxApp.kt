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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import dev.mochi.rootbox.ui.AboutScreen
import dev.mochi.rootbox.ui.AppUpdateDialog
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
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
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
import ui.feice.mochi.navigation.MochiNavDisplay
import ui.feice.mochi.navigation.MochiTabScaffold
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

/** 三个标签页共用的类型化页面；route 只用于保存恢复、标题历史与稳定 contentKey。 */
private sealed interface AppPage {
    val route: String
    val source: String? get() = null

    data object Home : AppPage { override val route get() = RouteHome }
    data object Keys : AppPage { override val route get() = RouteKeys }
    data object Settings : AppPage { override val route get() = RouteSettings }
    data object Preview : AppPage { override val route get() = RoutePreview }
    data object Target : AppPage { override val route get() = RouteTarget }
    data object Backup : AppPage { override val route get() = RouteBackup }
    data object About : AppPage { override val route get() = RouteAbout }
    data object Appearance : AppPage { override val route get() = RouteAppearance }
    data object ModuleDownloads : AppPage { override val route get() = RouteModuleDownloads }

    data class Environment(override val source: String? = null) : AppPage {
        override val route get() = RouteEnvironment
    }
    data class Health(override val source: String? = null) : AppPage {
        override val route get() = RouteHealth
    }
    data class Module(override val source: String? = null) : AppPage {
        override val route get() = RouteModule
    }
    data class Diagnostics(override val source: String? = null) : AppPage {
        override val route get() = RouteDiagnostics
    }
    data class Attestation(override val source: String? = null) : AppPage {
        override val route get() = RouteAttestation
    }
    data class Rkp(override val source: String? = null) : AppPage {
        override val route get() = RouteRkp
    }
    data class ModuleUpdates(override val source: String? = null) : AppPage {
        override val route get() = RouteModuleUpdates
    }
    data class ModuleCatalog(override val source: String? = null) : AppPage {
        override val route get() = RouteModuleCatalog
    }
    data class Dexopt(override val source: String? = null) : AppPage {
        override val route get() = RouteDexopt
    }
    data class ModuleCategory(val id: String) : AppPage {
        override val route get() = "$RouteModuleCategory:$id"
    }
    data class ModuleDetail(val id: String) : AppPage {
        override val route get() = "$RouteModuleDetail:$id"
    }
    data class KeyboxDetail(val uid: String) : AppPage {
        override val route get() = "$RouteKeyboxDetail:$uid"
    }
    data class KeyboxCompare(val firstUid: String, val secondUid: String) : AppPage {
        override val route get() = "$RouteKeyboxCompare:$firstUid|$secondUid"
    }
    data class KeyboxCompareDevice(val uid: String) : AppPage {
        override val route get() = "$RouteKeyboxCompareDevice:$uid"
    }
}

/** 记住每个标签页的返回栈；进程重建后按 route 还原，无法解析的旧页面直接丢弃。 */
@Composable
private fun rememberPageStack(root: AppPage): SnapshotStateList<AppPage> = rememberSaveable(
    saver = listSaver<SnapshotStateList<AppPage>, String>(
        save = { stack -> stack.map { it.route } },
        restore = { routes ->
            val restored = routes.mapNotNull(::pageFromRoute)
            mutableStateListOf<AppPage>().also { list ->
                list.addAll(restored.ifEmpty { listOf(root) })
            }
        },
    ),
) {
    mutableStateListOf(root)
}

private fun pageFromRoute(route: String): AppPage? = when {
    route == RouteHome -> AppPage.Home
    route == RouteKeys -> AppPage.Keys
    route == RouteSettings -> AppPage.Settings
    route == RouteEnvironment -> AppPage.Environment()
    route == RouteHealth -> AppPage.Health()
    route == RouteModule -> AppPage.Module()
    route == RouteDiagnostics -> AppPage.Diagnostics()
    route == RouteAttestation -> AppPage.Attestation()
    route == RouteRkp -> AppPage.Rkp()
    route == RouteModuleUpdates -> AppPage.ModuleUpdates()
    route == RouteModuleCatalog -> AppPage.ModuleCatalog()
    route == RouteModuleDownloads -> AppPage.ModuleDownloads
    route == RouteDexopt -> AppPage.Dexopt()
    route == RoutePreview -> AppPage.Preview
    route == RouteTarget -> AppPage.Target
    route == RouteBackup -> AppPage.Backup
    route == RouteAbout -> AppPage.About
    route == RouteAppearance -> AppPage.Appearance
    route.startsWith("$RouteModuleCategory:") -> AppPage.ModuleCategory(route.substringAfter(':'))
    route.startsWith("$RouteModuleDetail:") -> AppPage.ModuleDetail(route.substringAfter(':'))
    route.startsWith("$RouteKeyboxDetail:") -> AppPage.KeyboxDetail(route.substringAfter(':'))
    route.startsWith("$RouteKeyboxCompareDevice:") ->
        AppPage.KeyboxCompareDevice(route.substringAfter(':'))
    route.startsWith("$RouteKeyboxCompare:") -> {
        val ids = route.substringAfter(':').split('|')
        if (ids.size == 2 && ids.all { it.isNotEmpty() }) AppPage.KeyboxCompare(ids[0], ids[1]) else null
    }
    else -> null
}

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
        val targetAlert = state.targetAlert
        if (targetAlert != null) {
            MochiDialog(
                visible = true,
                onDismissRequest = { viewModel.consumeTargetAlert() },
                title = when (targetAlert) {
                    TargetAlert.CONFLICT -> T("检测到两个模块家族同时在运行")
                    TargetAlert.DUAL_ENABLED -> T("两个模块家族同时启用")
                },
                message = when (targetAlert) {
                    TargetAlert.CONFLICT -> T("Tricky Store 家族与 Oh My Keymint 家族都有运行中的进程。请先确认实际在接管密钥服务的模块，再在「替换目标」中手动选择；确认前不会自动更改替换目标。")
                    TargetAlert.DUAL_ENABLED -> T("Tricky Store 与 Oh My Keymint 同时启用会争抢密钥服务。请停用或卸载其中一个并重启设备；当前只有一个家族运行时，替换目标仍按它自动选择。")
                },
                actions = persistentListOf(
                    MochiDialogAction(
                        label = T("知道了"),
                        role = MochiDialogActionRole.Primary,
                        onClick = { viewModel.consumeTargetAlert() },
                    ),
                ),
            )
        }

        // 刻意不监听 ON_RESUME：按需求，切换后台再回来不重新检测 Root / 密钥，
        // 只有冷启动（viewModel.start()）或用户手动刷新才检测。

        val showToast: (String) -> Unit = { message -> toast.show(message) }
        // 返回是否成功打开：没有浏览器时 startActivity 会抛 ActivityNotFoundException，
        // 旧实现吞掉异常后调用方仍提示「已打开浏览器」，用户点了没反应也不知道为什么。
        val openBrowser: (String) -> Boolean = { url -> openExternalUrl(context, url) }

        // 冷启动自动检查发现新版本：在全局根部弹窗，无论当前停留在哪个标签都会立即看到。
        state.startupUpdate?.let { release ->
            AppUpdateDialog(
                release = release,
                onDismiss = { viewModel.consumeStartupUpdate() },
                onOpenRelease = { url ->
                    if (!openBrowser(url)) showToast(T("没有可打开链接的应用"))
                },
            )
        }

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
    val stack = rememberPageStack(AppPage.Home)
    val push: (AppPage) -> Unit = { stack.add(it) }
    val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    MochiNavDisplay(
        backStack = stack,
        onBack = pop,
        modifier = Modifier.fillMaxSize(),
        contentKey = { it.route },
        source = { it.source },
        predictiveBack = settings.predictiveBack,
    ) { page ->
        val back: @Composable () -> Unit = { MochiBackButton(history = ::titleFor) }
        when (page) {
            AppPage.Home -> HomeScreen(
                state = state,
                settings = settings,
                viewModel = viewModel,
                onOpenEnvironment = { push(AppPage.Environment(SourceEnvironment)) },
                onOpenModule = { push(AppPage.Module(SourceModule)) },
                onOpenDiagnostics = { push(AppPage.Diagnostics(SourceDiagnostics)) },
                onOpenAttestation = { push(AppPage.Attestation(SourceAttestation)) },
                onOpenRkp = { push(AppPage.Rkp(SourceRkp)) },
                onOpenModuleUpdates = { push(AppPage.ModuleUpdates(SourceModuleUpdates)) },
                onOpenModuleCatalog = { push(AppPage.ModuleCatalog(SourceModuleCatalog)) },
                onOpenDexopt = { push(AppPage.Dexopt(SourceDexopt)) },
                onOpenDexoptStatus = { push(AppPage.Dexopt(SourceDexoptStatus)) },
                onOpenAbout = { push(AppPage.About) },
                onOpenHealth = { push(AppPage.Health(SourceHealth)) },
            )

            is AppPage.Environment -> EnvironmentScreen(state, viewModel, back, showToast)
            is AppPage.Health -> HealthScreen(
                state = state,
                settings = settings,
                viewModel = viewModel,
                navigationIcon = back,
                showToast = showToast,
                onAction = { action ->
                    when (action) {
                        dev.mochi.rootbox.core.HealthAction.ENVIRONMENT -> push(AppPage.Environment())
                        dev.mochi.rootbox.core.HealthAction.MODULE -> push(AppPage.Module())
                        dev.mochi.rootbox.core.HealthAction.BACKUP -> push(AppPage.Backup)
                        dev.mochi.rootbox.core.HealthAction.KEYS -> onOpenTab(1)
                        dev.mochi.rootbox.core.HealthAction.ATTESTATION -> push(AppPage.Attestation())
                        dev.mochi.rootbox.core.HealthAction.DIAGNOSTICS -> push(AppPage.Diagnostics())
                        dev.mochi.rootbox.core.HealthAction.SETTINGS -> onOpenTab(2)
                    }
                },
            )
            is AppPage.Module -> ModuleScreen(
                state = state,
                viewModel = viewModel,
                onOpenTargets = { push(AppPage.Target) },
                onOpenBackups = { push(AppPage.Backup) },
                navigationIcon = back,
                showToast = showToast,
            )
            is AppPage.Backup -> BackupScreen(state, viewModel, back, showToast)
            is AppPage.Attestation -> AttestationScreen(state, settings, viewModel, back, showToast)
            is AppPage.Rkp -> RkpSelfSignScreen(state, viewModel, back, showToast)
            is AppPage.ModuleUpdates -> ModuleUpdateScreen(state, viewModel, back, showToast)
            is AppPage.ModuleCatalog -> ModuleCatalogScreen(
                state = state,
                viewModel = viewModel,
                navigationIcon = back,
                onOpenCategory = { category -> push(AppPage.ModuleCategory(category.id)) },
                onOpenModule = { module -> push(AppPage.ModuleDetail(module.id)) },
                onOpenDownloads = { push(AppPage.ModuleDownloads) },
                showToast = showToast,
            )
            is AppPage.ModuleDownloads -> ModuleDownloadsScreen(state, viewModel, back, showToast)
            is AppPage.Dexopt -> DexoptScreen(state, viewModel, back, showToast)
            is AppPage.Target -> TargetScreen(state, viewModel, back, showToast)
            is AppPage.Diagnostics -> DiagnosticsScreen(state, viewModel, back, showToast)
            is AppPage.About -> AboutScreen(state, viewModel, back, showToast)
            is AppPage.ModuleDetail -> {
                val module = state.catalog.index.modules.firstOrNull { it.id == page.id }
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
            }
            is AppPage.ModuleCategory -> {
                val category = state.catalog.index.categories.firstOrNull { it.id == page.id }
                if (category != null) {
                    ModuleCategoryScreen(
                        category = category,
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = back,
                        onOpenModule = { module -> push(AppPage.ModuleDetail(module.id)) },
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
            else -> Unit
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
    val stack = rememberPageStack(AppPage.Keys)
    val push: (AppPage) -> Unit = { stack.add(it) }
    val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    MochiNavDisplay(
        backStack = stack,
        onBack = pop,
        modifier = Modifier.fillMaxSize(),
        contentKey = { it.route },
        source = { it.source },
        predictiveBack = settings.predictiveBack,
    ) { page ->
        val back: @Composable () -> Unit = { MochiBackButton(history = ::titleFor) }
        when (page) {
            is AppPage.Preview -> InstallPreviewScreen(
                state = state,
                settings = settings,
                viewModel = viewModel,
                navigationIcon = back,
                onDone = pop,
                showToast = showToast,
            )
            is AppPage.Attestation -> AttestationScreen(state, settings, viewModel, back, showToast)
            is AppPage.KeyboxCompare -> {
                val pairItems = listOf(page.firstUid, page.secondUid).mapNotNull { uid ->
                    state.allItems.firstOrNull { it.uid == uid }
                }
                if (pairItems.size == 2) {
                    KeyboxCompareScreen(
                        leftItem = pairItems[0],
                        rightItem = pairItems[1],
                        leftIsDevice = false,
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = back,
                    )
                } else {
                    MissingComparisonPage(back)
                }
            }
            is AppPage.KeyboxCompareDevice -> {
                val item = state.allItems.firstOrNull { it.uid == page.uid }
                if (item != null) {
                    KeyboxCompareScreen(
                        leftItem = null,
                        rightItem = item,
                        leftIsDevice = true,
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = back,
                    )
                } else {
                    MissingComparisonPage(back)
                }
            }
            is AppPage.KeyboxDetail -> {
                val item = state.allItems.firstOrNull { it.uid == page.uid }
                if (item != null) {
                    KeyboxDetailScreen(
                        item = item,
                        state = state,
                        viewModel = viewModel,
                        navigationIcon = back,
                        showToast = showToast,
                        openBrowser = openBrowser,
                        requireCredential = settings.requireCredential,
                        onCompareWithDevice = { push(AppPage.KeyboxCompareDevice(item.uid)) },
                        onOpenAttestation = { push(AppPage.Attestation()) },
                    )
                } else {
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
                }
            }
            else -> KeysScreen(
                state = state,
                viewModel = viewModel,
                navigationIcon = null,
                showToast = showToast,
                openBrowser = openBrowser,
                scrollBlur = settings.scrollBlur,
                onOpenPreview = { push(AppPage.Preview) },
                onOpenDetail = { item -> push(AppPage.KeyboxDetail(item.uid)) },
                onOpenCompare = { a, b -> push(AppPage.KeyboxCompare(a.uid, b.uid)) },
                onOpenAttestation = { push(AppPage.Attestation()) },
            )
        }
    }
}

@Composable
private fun MissingComparisonPage(back: @Composable () -> Unit) {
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
}

@Composable
private fun SettingsTab(
    settings: dev.mochi.rootbox.data.AppSettings,
    state: AppState,
    viewModel: AppViewModel,
    predictiveBack: Boolean,
    showToast: (String) -> Unit,
) {
    val stack = rememberPageStack(AppPage.Settings)
    val push: (AppPage) -> Unit = { stack.add(it) }
    val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    MochiNavDisplay(
        backStack = stack,
        onBack = pop,
        modifier = Modifier.fillMaxSize(),
        contentKey = { it.route },
        source = { it.source },
        predictiveBack = predictiveBack,
    ) { page ->
        val back: @Composable () -> Unit = { MochiBackButton(history = ::titleFor) }
        when (page) {
            AppPage.Settings -> SettingsScreen(
                settings = settings,
                state = state,
                viewModel = viewModel,
                navigationIcon = null,
                onOpenAppearance = { push(AppPage.Appearance) },
                onOpenTargets = { push(AppPage.Target) },
                onOpenAbout = { push(AppPage.About) },
            )
            is AppPage.Appearance -> AppearanceScreen(settings, viewModel, back)
            is AppPage.Target -> TargetScreen(state, viewModel, back, showToast)
            is AppPage.About -> AboutScreen(state, viewModel, back, showToast)
            else -> Unit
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
