package dev.mochi.rootbox.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.picker.MochiSeedPalette
import ui.feice.mochi.theme.DefaultKeyColor

/**
 * 外观与主题子页：收敛成 风格 / 配色 / 材质与动效 三组。
 */
@Composable
fun AppearanceScreen(
    settings: AppSettings,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
) {
    val styleHeader = stringResource(R.string.settings_appearance)
    val colorsHeader = stringResource(R.string.settings_colors)
    val colorsFooter = stringResource(R.string.settings_seed_palette_footer)
    val materialsHeader = stringResource(R.string.settings_materials)
    val materialsFooter = stringResource(R.string.settings_materials_footer)
    val isMochi = settings.isMochiPalette

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.appearance_title),
        subtitle = stringResource(R.string.appearance_subtitle),
        navigationIcon = navigationIcon,
    ) {
        // ---- 风格：Mochi / Nothing / iOS，明暗与标题字体 ----
        mochiListSection(key = "style", header = styleHeader) {
            row(key = "style-picker") {
                val styleIndex = when {
                    settings.appearanceStyle == AppearanceStyle.IOS -> 2
                    settings.nothingPalette -> 1
                    else -> 0
                }
                MochiListPickerRow(
                    title = stringResource(R.string.settings_style),
                    options = persistentListOf("Mochi", "Nothing", "iOS"),
                    selectedIndex = styleIndex,
                    onSelect = { index ->
                        when (index) {
                            1 -> {
                                viewModel.setAppearanceStyle(AppearanceStyle.MOCHI)
                                viewModel.setNothingPalette(true)
                            }
                            2 -> viewModel.setAppearanceStyle(AppearanceStyle.IOS)
                            else -> {
                                viewModel.setAppearanceStyle(AppearanceStyle.MOCHI)
                                viewModel.setNothingPalette(false)
                            }
                        }
                    },
                )
            }
            row(key = "mode") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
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
            row(key = "serif") {
                MochiListRow(
                    title = stringResource(R.string.settings_serif_titles),
                    subtitle = stringResource(R.string.settings_serif_titles_desc),
                    trailing = { MochiSwitch(settings.serifTitles, { viewModel.setSerifTitles(it) }) },
                )
            }
        }

        // ---- 配色：仅 Mochi（非 Nothing）生效 ----
        if (isMochi) {
            mochiListSection(key = "colors", header = colorsHeader, footer = colorsFooter) {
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
                row(key = "seeds") {
                    val selectedSeed = if (settings.monet) {
                        null
                    } else {
                        settings.keyColor?.let { Color(it) } ?: DefaultKeyColor
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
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

        // ---- 材质与动效：液态玻璃、顶栏、省电流畅、减弱动效、预测性返回 ----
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
            row(key = "scroll-blur") {
                MochiListRow(
                    title = stringResource(R.string.settings_scroll_blur),
                    subtitle = stringResource(R.string.settings_scroll_blur_desc),
                    trailing = { MochiSwitch(settings.scrollBlur, { viewModel.setScrollBlur(it) }) },
                )
            }
            row(key = "predictive") {
                MochiListRow(
                    title = stringResource(R.string.settings_predictive_back),
                    subtitle = stringResource(R.string.settings_predictive_back_desc),
                    trailing = { MochiSwitch(settings.predictiveBack, { viewModel.setPredictiveBack(it) }) },
                )
            }
        }
    }
}
