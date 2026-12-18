package dev.mochi.rootbox.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.R
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.AppearanceStyle
import dev.mochi.rootbox.data.DarkMode
import dev.mochi.rootbox.data.PaletteAlgorithm
import dev.mochi.rootbox.data.TopBarStyle
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSliderRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.picker.MochiSeedPalette
import ui.feice.mochi.theme.DefaultKeyColor

@Composable
fun SettingsScreen(
    settings: AppSettings,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: (@Composable () -> Unit)?,
    onOpenTargets: () -> Unit,
) {
    var showRevocationDialog by remember { mutableStateOf(false) }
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
    val materialsHeader = context.getString(R.string.settings_materials)
    val materialsFooter = context.getString(R.string.settings_materials_footer)

    MochiLazyLargeTitleScaffold(
        title = "设置",
        subtitle = "外观与行为",
        navigationIcon = navigationIcon,
    ) {
        mochiListSection(
            key = "appearance",
            header = appearanceHeader,
            footer = appearanceFooter,
        ) {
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
                        trailing = {
                            MochiSwitch(settings.nothingPalette, { viewModel.setNothingPalette(it) })
                        },
                    )
                }
            }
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
                        items = persistentListOf("跟随系统", "浅色", "深色"),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (settings.appearanceStyle == AppearanceStyle.MOCHI && !settings.nothingPalette) {
                row(key = "monet") {
                    MochiListRow(
                        title = "壁纸取色",
                        subtitle = "用系统壁纸自动生成配色",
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
            row(key = "serif") {
                MochiListRow(
                    title = stringResource(R.string.settings_serif_titles),
                    subtitle = stringResource(R.string.settings_serif_titles_desc),
                    trailing = { MochiSwitch(settings.serifTitles, { viewModel.setSerifTitles(it) }) },
                )
            }
        }

        mochiListSection(
            key = "materials",
            header = materialsHeader,
            footer = materialsFooter,
        ) {
            row(key = "liquid-glass") {
                MochiListRow(
                    title = stringResource(R.string.settings_liquid_glass),
                    subtitle = stringResource(R.string.settings_liquid_glass_desc),
                    trailing = { MochiSwitch(settings.liquidGlass, { viewModel.setLiquidGlass(it) }) },
                )
            }
            if (settings.liquidGlass) {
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
                if (Build.VERSION.SDK_INT >= 33) {
                    row(key = "force-glsl") {
                        MochiListRow(
                            title = stringResource(R.string.settings_force_glsl),
                            subtitle = stringResource(R.string.settings_force_glsl_desc),
                            trailing = { MochiSwitch(settings.forceGlsl, { viewModel.setForceGlsl(it) }) },
                        )
                    }
                }
            }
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

        mochiListSection(key = "general", header = "通用") {
            row(key = "auto-root") {
                MochiListRow(
                    title = "启动时检测",
                    subtitle = "每次重新打开 App 才检测 Root 与密钥，切换后台不检测",
                    trailing = { MochiSwitch(settings.autoCheckRoot, { viewModel.setAutoCheckRoot(it) }) },
                )
            }
            row(key = "archived") {
                MochiListRow(
                    title = "默认显示归档",
                    subtitle = "密钥库默认展示已过期与已吊销条目",
                    trailing = {
                        MochiSwitch(settings.showArchivedByDefault, { viewModel.setShowArchivedDefault(it) })
                    },
                )
            }
            row(key = "predictive") {
                MochiListRow(
                    title = "预测性返回手势",
                    subtitle = "返回时页面跟手缩放",
                    trailing = { MochiSwitch(settings.predictiveBack, { viewModel.setPredictiveBack(it) }) },
                )
            }
            row(key = "green-badge") {
                MochiListRow(
                    title = "显示三绿标识",
                    subtitle = "密钥列表里标注三绿评级",
                    trailing = { MochiSwitch(settings.showGreenBadge, { viewModel.setShowGreenBadge(it) }) },
                )
            }
        }

        mochiListSection(key = "keybox", header = "密钥") {
            row(key = "target") {
                MochiListRow(
                    title = "替换目标",
                    subtitle = "决定 keybox.xml 写入哪里",
                    value = "查看",
                    chevron = true,
                    onClick = onOpenTargets,
                )
            }
            row(key = "keep-backups") {
                MochiListSliderRow(
                    value = settings.keepBackups.toFloat(),
                    onValueChange = { viewModel.setKeepBackups(it.roundToInt()) },
                    valueRange = 1f..20f,
                    steps = 18,
                    title = "保留最近 N 个备份",
                    valueText = "${settings.keepBackups} 个",
                    supportingText = "批量清理时每个目录各保留最新的 N 个 .bak 文件",
                )
            }
        }

        mochiListSection(
            key = "revocation",
            header = "吊销列表",
            footer = "数据来自 Google 官方接口，缓存在本机。超过 24 小时会在密钥检测页提示更新；国内网络访问 Google 可能需要 VPN。",
        ) {
            row(key = "revocation-info") {
                MochiListRow(
                    title = "上次更新",
                    subtitle = if (state.revocationCount > 0) {
                        "共 ${state.revocationCount} 条"
                    } else {
                        "还没有获取过，检测时会自动尝试一次"
                    },
                    value = revocationAgeText(state.revocationAt),
                )
            }
            row(key = "revocation-update") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    MochiButton(
                        onClick = {
                            if (state.revocationUpdating) {
                                viewModel.cancelRevocationRefresh()
                            } else {
                                showRevocationDialog = true
                            }
                        },
                        style = MochiButtonStyle.Filled,
                    ) {
                        Text(
                            if (state.revocationUpdating) "获取中…（点击取消）" else "获取最新吊销列表",
                        )
                    }
                }
            }
        }

        mochiListSection(
            key = "security",
            header = "安全与检测",
            footer = "写入前校验设备凭据：每次真正落盘前验证一次锁屏 PIN / 图案 / 生物识别。禁止截屏：给窗口加 FLAG_SECURE，截屏与录屏都会变成黑屏。检测超时：个别设备 Keystore 可能卡住，超时后显示「无法检测」。",
        ) {
            row(key = "credential") {
                MochiListRow(
                    title = "写入前校验设备凭据",
                    subtitle = "使用锁屏 PIN / 图案 / 生物识别",
                    trailing = { MochiSwitch(settings.requireCredential, { viewModel.setRequireCredential(it) }) },
                )
            }
            row(key = "secure-screen") {
                MochiListRow(
                    title = "禁止截屏与录屏",
                    subtitle = "避免 keybox 与证书信息被截走",
                    trailing = { MochiSwitch(settings.secureScreen, { viewModel.setSecureScreen(it) }) },
                )
            }
            row(key = "auto-accessibility") {
                MochiListRow(
                    title = "自动恢复无障碍保活",
                    subtitle = "被系统关闭后用 Root 重新开启；关闭后只在你手动开启时生效",
                    trailing = {
                        MochiSwitch(
                            settings.autoRestoreAccessibility,
                            { viewModel.setAutoRestoreAccessibility(it) },
                        )
                    },
                )
            }
            row(key = "details") {
                MochiListRow(
                    title = "显示证书链与明细",
                    subtitle = "关闭后只显示「有效 / 无效」结论",
                    trailing = {
                        MochiSwitch(
                            settings.attestationShowDetails,
                            { viewModel.setAttestationShowDetails(it) },
                        )
                    },
                )
            }
            row(key = "timeout") {
                MochiListPickerRow(
                    title = "检测超时",
                    options = persistentListOf("5 秒", "10 秒", "20 秒"),
                    selectedIndex = when (settings.attestationTimeoutSec) {
                        5 -> 0
                        20 -> 2
                        else -> 1
                    },
                    onSelect = { index ->
                        viewModel.setAttestationTimeout(
                            when (index) {
                                0 -> 5
                                2 -> 20
                                else -> 10
                            },
                        )
                    },
                )
            }
        }

    }

    MochiDialog(
        visible = showRevocationDialog,
        onDismissRequest = { showRevocationDialog = false },
        title = "获取最新吊销列表",
        message = "需要访问 Google 服务器（android.googleapis.com/attestation/status）。\n\n" +
            "国内网络可能需要 VPN 才能成功；获取失败时会保留现有缓存，不会影响已有结论。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = "获取",
                role = MochiDialogActionRole.Primary,
                onClick = {
                    showRevocationDialog = false
                    viewModel.refreshRevocationList()
                },
            ),
        ),
    )
}

private fun revocationAgeText(at: Long): String {
    if (at <= 0L) return "从未更新"
    val diff = (System.currentTimeMillis() - at).coerceAtLeast(0L)
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
        else -> "${diff / 86_400_000L} 天前"
    }
}
