package dev.mochi.rootbox.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.data.PaletteAlgorithm
import dev.mochi.rootbox.data.TopBarStyle
import ui.feice.mochi.anim.LocalMochiReduceMotion
import ui.feice.mochi.ios.IosPalette
import ui.feice.mochi.ios.LocalIosPalette
import ui.feice.mochi.ios.iosColorScheme
import ui.feice.mochi.ios.iosControlPalette
import ui.feice.mochi.nothing.nothingColorScheme
import ui.feice.mochi.nothing.nothingControlPalette
import ui.feice.mochi.theme.LocalMochiControlPalette
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassDefaults
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiGraphics
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.theme.PaletteStyle
import ui.feice.mochi.theme.ThemeController
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles
import ui.feice.mochi.theme.isDark
import ui.feice.mochi.theme.mochiGlassMaterials
import ui.feice.mochi.theme.withSerifDisplay

/** 设置里的取色算法 → mochi PaletteStyle（与官方 demo 的 Tonal / Expressive / Vibrant / Neutral 一致）。 */
fun PaletteAlgorithm.toMochiPaletteStyle(): PaletteStyle = when (this) {
    PaletteAlgorithm.TONAL -> PaletteStyle.TonalSpot
    PaletteAlgorithm.EXPRESSIVE -> PaletteStyle.Expressive
    PaletteAlgorithm.VIBRANT -> PaletteStyle.Vibrant
    PaletteAlgorithm.NEUTRAL -> PaletteStyle.Neutral
}

/** 设置里的顶栏样式 → mochi MochiTopBarStyle。 */
fun TopBarStyle.toMochiTopBarStyle(): MochiTopBarStyle = when (this) {
    TopBarStyle.GRADIENT_BLUR -> MochiTopBarStyle.GradientBlur
    TopBarStyle.FROSTED -> MochiTopBarStyle.Frosted
    TopBarStyle.SOLID_FADE -> MochiTopBarStyle.SolidFade
    TopBarStyle.TRANSLUCENT_FADE -> MochiTopBarStyle.TranslucentFade
}

/**
 * 应用唯一的外观主题入口：对齐官方 demo 的做法——始终用同一个稳定的根部 [MochiTheme] 调用点，
 * 运行时只替换 colors / textStyles / LocalMochiControlPalette / materials，不拆成多棵主题子树，
 * 保证导航栈与滚动状态在切换风格时保留。
 *
 * - 风格：Mochi（Material 取色）↔ iOS（iOS 系统语义色 + 控件配色）
 * - Mochi 下可切 Nothing 配色（中性黑白灰表面 + Nothing 红强调）
 * - 取色：ThemeController 负责种子色 / PaletteStyle / 明暗 / 壁纸取色；iOS 与 Nothing 使用固定色板
 * - 材质：液态玻璃（折射 Regular / 毛玻璃 Frosted）、Android 10–12L 旧系统完整玻璃，
 *   以及顶栏滚动边缘样式（默认渐变模糊）；强制 GLSL 对照开关已移除，始终走默认渲染路径
 */
@Composable
fun RootToolboxTheme(
    settings: AppSettings,
    controller: ThemeController,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = settings.colorSchemeMode().isDark(systemDark)

    // 低版本完整液态玻璃是 demo 同名兼容开关（仅 Android 10–12L 控件可调）。
    // 强制 GLSL 对照开关已按需求移除：Android 13+ 一律走默认渲染路径。
    LaunchedEffect(settings.legacyFullLiquidGlass) {
        MochiGraphics.legacyFullLiquidGlass = settings.legacyFullLiquidGlass
        MochiGraphics.forceGlsl = false
    }

    // 务必无条件调用 controller.colorScheme：它内部是 @Composable；
    // 把 @Composable 调用放进 when 分支时，切换风格会改变分支里的组合结构、让下方整棵内容被重建（标签/滚动状态丢）。
    val mochiColors = controller.colorScheme(dark)
    val targetColors = when (settings.appearanceStyle) {
        AppearanceStyle.IOS -> iosColorScheme(dark)
        AppearanceStyle.MOCHI -> if (settings.nothingPalette) nothingColorScheme(dark) else mochiColors
    }
    // 深浅色切换时不走 420ms 配色插值：先直接切到新明暗的完整配色，让 isDark 当帧翻转。
    // 否则 surface 颜色缓慢过渡到一半才越过 isDark 阈值，玻璃底栏的 450ms 明暗过渡又被推迟启动，
    // 看起来就是「切到深色后底栏过一会儿才变」。同明暗下换风格 / 种子色仍然保留平滑过渡。
    var lastDark by remember { mutableStateOf(dark) }
    val shadeChanged = dark != lastDark
    SideEffect { lastDark = dark }
    val colors = animateMochiColorScheme(targetColors, animate = !shadeChanged)

    val textStyles = remember(settings.serifTitles) {
        defaultTextStyles().let { if (settings.serifTitles) it.withSerifDisplay() else it }
    }

    val controlPalette = when (settings.appearanceStyle) {
        AppearanceStyle.IOS -> iosControlPalette(dark)
        AppearanceStyle.MOCHI -> if (settings.nothingPalette) nothingControlPalette(dark) else null
    }

    val effectiveTopBar = if (settings.powerSaver) TopBarStyle.SOLID_FADE else settings.topBarStyle
    val materials = remember(settings.liquidGlass, settings.frostedGlass, effectiveTopBar, settings.powerSaver) {
        val edge = MochiScrollEdge.of(effectiveTopBar.toMochiTopBarStyle())
        // 省电流畅模式强制关闭玻璃与模糊采样，只保留纯色表面。
        if (!settings.liquidGlass || settings.powerSaver) {
            MochiMaterials(scrollEdge = edge)
        } else {
            val glass = if (settings.frostedGlass) {
                MochiGlass(style = MochiGlassStyle.Frosted)
            } else {
                MochiGlassDefaults.Regular
            }
            mochiGlassMaterials(glass = glass, scrollEdge = edge)
        }
    }

    val reduceMotion = settings.reduceMotion || settings.powerSaver
    CompositionLocalProvider(
        LocalMochiControlPalette provides controlPalette,
        LocalIosPalette provides IosPalette.of(dark),
        // true 强制关闭 Mochi 组件动效；未开启时传 null，继续跟随系统动画缩放开关。
        LocalMochiReduceMotion provides if (reduceMotion) true else null,
    ) {
        MochiTheme(
            colors = colors,
            textStyles = textStyles,
            materials = materials,
            content = content,
        )
    }
}
