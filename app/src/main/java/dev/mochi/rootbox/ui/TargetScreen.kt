package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.TrickyStoreScanner
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListIconTile
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 替换目标：只保留 Tricky Store / Oh My Keymint 两个固定路径。
 * 未手动指定时随当前运行的模块自动选择；页内可手动改选另一个。
 */
@Composable
fun TargetScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val active = state.targetPath
    val load = state.moduleLoad
    val tsName = load?.tsLabel ?: "Tricky Store"
    val omkName = load?.omkShortLabel ?: "OMK"
    val warning = when {
        load == null -> null
        load.bothEnabled -> T("两个家族同时启用时，请停用其中一个并重启设备。")
        load.tsRunningWhileDisabled || load.omkRunningWhileDisabled -> load.detail
        else -> null
    }

    MochiLazyCompactTitleScaffold(
        title = T("替换目标"),
        subtitle = T("自动跟随当前密钥模块"),
        navigationIcon = navigationIcon,
    ) {
        if (warning != null) {
            mochiListSection(key = "target-warning") {
                row(key = "warning") {
                    MochiListRow(
                        title = T("注意"),
                        subtitle = warning,
                        leading = {
                            MochiLucideIcon(
                                if (load?.bothEnabled == true) "triangle-exclamation-point" else "rotate-cw",
                                tint = if (load?.bothEnabled == true) scheme.error else scheme.tertiary,
                                size = 18.dp,
                            )
                        },
                    )
                }
            }
        }
        mochiListSection(
            key = "targets",
            header = T("写入位置"),
            footer = T("仅支持这两个路径；默认按正在运行的模块自动选择，写入前自动备份。"),
        ) {
            row(key = "tricky-store") {
                val selected = active == TrickyStoreScanner.TS_TARGET
                val installed = load?.tsInstalled ?: (state.scan?.module?.installed == true)
                val running = load?.tsRunning == true
                MochiListRow(
                    title = tsName,
                    subtitle = TrickyStoreScanner.TS_TARGET,
                    value = when {
                        running -> T("运行中")
                        !installed -> T("未安装")
                        else -> T("已安装")
                    },
                    leading = {
                        MochiListIconTile(
                            containerColor = if (selected) scheme.primaryContainer else scheme.surfaceVariant,
                            contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            size = 36.dp,
                        ) { MochiLucideIcon("box", size = 18.dp) }
                    },
                    leadingStyle = MochiListLeadingStyle.Tile,
                    leadingSize = 36.dp,
                    checked = selected,
                    onClick = {
                        viewModel.selectTarget(TrickyStoreScanner.TS_TARGET)
                        showToast(tf("已切换到 %s", tsName))
                    },
                )
            }
            row(key = "oh-my-keymint") {
                val selected = active == TrickyStoreScanner.OMK_TARGET
                val installed = load?.omkInstalled ?: (state.scan?.omk != null)
                val running = load?.omkRunning == true
                MochiListRow(
                    title = omkName,
                    subtitle = TrickyStoreScanner.OMK_TARGET,
                    value = when {
                        running -> T("运行中")
                        !installed -> T("未安装")
                        else -> T("已安装")
                    },
                    leading = {
                        MochiListIconTile(
                            containerColor = if (selected) scheme.primaryContainer else scheme.surfaceVariant,
                            contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            size = 36.dp,
                        ) { MochiLucideIcon("shield-check", size = 18.dp) }
                    },
                    leadingStyle = MochiListLeadingStyle.Tile,
                    leadingSize = 36.dp,
                    checked = selected,
                    onClick = {
                        viewModel.selectTarget(TrickyStoreScanner.OMK_TARGET)
                        showToast(tf("已切换到 %s", omkName))
                    },
                )
            }
        }
    }
}
