package dev.mochi.rootbox.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.R
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.data.DarkMode
import dev.mochi.rootbox.data.PaletteAlgorithm
import dev.mochi.rootbox.data.TopBarStyle
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.picker.MochiSeedPalette
import ui.feice.mochi.theme.DefaultKeyColor

/**
 * 外观与主题子页：对齐 demo 的「外观 / 配色 / 材质 / 顶栏」分组。
 * 设置主页只留入口，完整选项集中在这里，避免设置列表过长。
 */
@Composable
fun AppearanceScreen(
    settings: AppSettings,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
) {
    // LazyListScope 的 DSL 不是 @Composable 上下文，分组标题/说明要在进入脚手架前用 context 取好。
    val context = LocalContext.current
    val appearanceHeader = context.getString(R.string.settings_appearance)
    val appearanceFooter = context.getString(
        when {
            settings.appearanceStyle == AppearanceStyle.IOS -> R.string.settings_appearance_footer_ios
            settings.monet -> R.string.settings_appearance_footer_monet
            else -> R.string.settings_appearance_footer_seed
        },
    )
    val colorsHeader = context.getString(R.string.settings_colors)
    val seedHeader = context.getString(R.string.settings_seed_palette)
    val seedFooter = context.getString(R.string.settings_seed_palette_footer)
    val materialsHeader = context.getString(R.string.settings_materials)
    val materialsFooter = context.getString(R.string.settings_materials_footer)
    val topbarHeader = context.getString(R.string.settings_topbar)
    val topbarFooter = context.getString(R.string.settings_topbar_footer)

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.appearance_title),
        subtitle = stringResource(R.string.appearance_subtitle),
        navigationIcon = navigationIcon,
    ) {
        // ---- 外观：风格、Nothing 配色、衬线标题、预测性返回（对齐 demo Appearance 分组） ----
        mochiListSection(key = "appearance", header = appearanceHeader, footer = appearanceFooter) {
            row(key = "style") {
                MochiListPickerRow(
                    title = stringResource(R.string.settings_style),
                    options = persistentListOf("Mochi", "iOS"),
                    selectedIndex = if (settings.appearanceStyle == AppearanceStyle.IOS) 1 else 0,
                    onSelect = { index ->
                        viewModel.setAppearanceStyle(
                            if (index == 1) AppearanceStyle.IOS else AppearanceStyle.MOCHI,
                        )
                    },
                )
            }
            if (settings.appearanceStyle == AppearanceStyle.MOCHI) {
                row(key = "nothing") {
                    MochiListRow(
                        title = stringResource(R.string.settings_nothing_palette),
                        subtitle = stringResource(R.string.settings_nothing_palette_desc),
                        trailing = { MochiSwitch(settings.nothingPalette, { viewModel.setNothingPalette(it) }) },
                    )
                }
            }
            row(key = "serif") {
                MochiListRow(
                    title = stringResource(R.string.settings_serif_titles),
                    subtitle = stringResource(R.string.settings_serif_titles_desc),
                    trailing = { MochiSwitch(settings.serifTitles, { viewModel.setSerifTitles(it) }) },
                )
            }
            row(key = "predictive") {
                MochiListRow(
                    title = stringResource(R.string.settings_predictive_back),
                    subtitle = stringResource(R.string.settings_predictive_back_desc),
                    trailing = { MochiSwitch(settings.predictiveBack, { viewModel.setPredictiveBack(it) }) },
                )
            }
            row(key = "power-saver") {
                MochiListRow(
                    title = stringResource(R.string.settings_power_saver),
                    subtitle = stringResource(R.string.settings_power_saver_desc),
                    trailing = { MochiSwitch(settings.powerSaver, { viewModel.setPowerSaver(it) }) },
                )
            }
            row(key = "reduce-motion") {
                MochiListRow(
                    title = stringResource(R.string.settings_reduce_motion),
                    subtitle = stringResource(R.string.settings_reduce_motion_desc),
                    trailing = { MochiSwitch(settings.reduceMotion, { viewModel.setReduceMotion(it) }) },
                )
            }
        }

        // ---- 配色：明暗模式常驻；壁纸取色与取色算法只对 Mochi 且非 Nothing 生效 ----
        mochiListSection(key = "colors", header = colorsHeader) {
            row(key = "mode") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    MochiSegmentedControl(
                        selectedIndex = when (settings.darkMode) {
                            DarkMode.SYSTEM -> 0
                            DarkMode.LIGHT -> 1
                            DarkMode.DARK -> 2
                        },
                        onSelect = { index ->
                            viewModel.setDarkMode(
                                when (index) {
                                    1 -> DarkMode.LIGHT
                                    2 -> DarkMode.DARK
                                    else -> DarkMode.SYSTEM
                                },
                            )
                        },
                        items = persistentListOf(
                            stringResource(R.string.settings_dark_system),
                            stringResource(R.string.settings_dark_light),
                            stringResource(R.string.settings_dark_dark),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (settings.appearanceStyle == AppearanceStyle.MOCHI && !settings.nothingPalette) {
                row(key = "monet") {
                    MochiListRow(
                        title = stringResource(R.string.settings_monet),
                        subtitle = stringResource(R.string.settings_monet_desc),
                        trailing = { MochiSwitch(settings.monet, { viewModel.setMonet(it) }) },
                    )
                }
                row(key = "palette") {
                    MochiListPickerRow(
                        title = stringResource(R.string.settings_palette_algorithm),
                        options = persistentListOf(
                            stringResource(R.string.settings_palette_tonal),
                            stringResource(R.string.settings_palette_expressive),
                            stringResource(R.string.settings_palette_vibrant),
                            stringResource(R.string.settings_palette_neutral),
                        ),
                        selectedIndex = settings.paletteAlgorithm.ordinal,
                        onSelect = { index ->
                            viewModel.setPaletteAlgorithm(PaletteAlgorithm.entries[index])
                        },
                    )
                }
            }
        }

        // ---- 主题色：种子色板独立一组（与 demo Seed 分组一致） ----
        if (settings.appearanceStyle == AppearanceStyle.MOCHI && !settings.nothingPalette) {
            mochiListSection(key = "seed", header = seedHeader, footer = seedFooter) {
                row(key = "seeds") {
                    val selectedSeed = if (settings.monet) {
                        null
                    } else {
                        settings.keyColor?.let { Color(it) } ?: DefaultKeyColor
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        MochiSeedPalette(
                            selected = selectedSeed,
                            onSelect = { seed ->
                                viewModel.selectSeedColor(seed.toArgb().toLong() and 0xFFFFFFFFL)
                            },
                            style = settings.paletteAlgorithm.toMochiPaletteStyle(),
                        )
                    }
                }
                if (!settings.monet && settings.keyColor != null) {
                    row(key = "reset-color") {
                        MochiListRow(
                            title = stringResource(R.string.settings_reset_seed),
                            onClick = { viewModel.resetKeyColor() },
                        )
                    }
                }
            }
        }

        // ---- 材质：液态玻璃与玻璃光学（强制 GLSL 对照开关已去掉，默认关闭；省电流畅模式下强制关闭） ----
        mochiListSection(key = "materials", header = materialsHeader, footer = materialsFooter) {
            val glassActive = settings.liquidGlass && !settings.powerSaver
            row(key = "liquid-glass") {
                MochiListRow(
                    title = stringResource(R.string.settings_liquid_glass),
                    subtitle = if (settings.powerSaver) {
                        stringResource(R.string.settings_glass_disabled_power_saver)
                    } else {
                        stringResource(R.string.settings_liquid_glass_desc)
                    },
                    trailing = {
                        MochiSwitch(
                            checked = glassActive,
                            onCheckedChange = { viewModel.setLiquidGlass(it) },
                            enabled = !settings.powerSaver,
                        )
                    },
                )
            }
            if (glassActive) {
                row(key = "glass-optics") {
                    MochiListPickerRow(
                        title = stringResource(R.string.settings_glass_optics),
                        options = persistentListOf(
                            stringResource(R.string.settings_glass_refract),
                            stringResource(R.string.settings_glass_frosted),
                        ),
                        selectedIndex = if (settings.frostedGlass) 1 else 0,
                        onSelect = { index -> viewModel.setFrostedGlass(index == 1) },
                    )
                }
                if (Build.VERSION.SDK_INT in 29..32) {
                    row(key = "legacy-full-glass") {
                        MochiListRow(
                            title = stringResource(R.string.settings_legacy_full_glass),
                            subtitle = stringResource(R.string.settings_legacy_full_glass_desc),
                            trailing = {
                                MochiSwitch(
                                    settings.legacyFullLiquidGlass,
                                    { viewModel.setLegacyFullLiquidGlass(it) },
                                )
                            },
                        )
                    }
                }
            }
        }

        // ---- 顶栏：滚动边缘样式（省电流畅模式固定实色渐隐，不做模糊采样） ----
        mochiListSection(key = "topbar", header = topbarHeader, footer = topbarFooter) {
            if (settings.powerSaver) {
                row(key = "topbar-saver") {
                    MochiListRow(
                        title = stringResource(R.string.settings_topbar_style),
                        value = stringResource(R.string.settings_topbar_power_saver),
                    )
                }
            } else {
                row(key = "topbar") {
                    MochiListPickerRow(
                        title = stringResource(R.string.settings_topbar_style),
                        options = persistentListOf(
                            stringResource(R.string.settings_topbar_gradient_blur),
                            stringResource(R.string.settings_topbar_frosted),
                            stringResource(R.string.settings_topbar_solid_fade),
                            stringResource(R.string.settings_topbar_translucent_fade),
                        ),
                        selectedIndex = settings.topBarStyle.ordinal,
                        onSelect = { index -> viewModel.setTopBarStyle(TopBarStyle.entries[index]) },
                    )
                }
            }
        }
    }
}
