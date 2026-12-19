package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.TrickyStoreScanner
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun TargetScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    // rememberSaveable：旋转 / 进程重建后保留输入内容（remember 旋转即丢）。
    var manual by rememberSaveable(state.targetPath) { mutableStateOf(state.targetPath.orEmpty()) }
    val candidates = state.scan?.candidates.orEmpty()

    MochiLazyCompactTitleScaffold(
        title = T("替换目标"),
        subtitle = T("决定 keybox.xml 写入到哪里"),
        navigationIcon = navigationIcon,
    ) {
        mochiListSection(
            key = "candidates",
            header = T("已发现的 keybox.xml"),
            footer = T("选中后所有下载都会写入该路径。替换前会先备份原文件，校验失败会自动回滚。"),
        ) {
            if (candidates.isEmpty()) {
                row(key = "none") {
                    MochiEmptyState(
                        title = T("未发现 keybox.xml"),
                        message = T("确认 Tricky Store 已安装并已重启，或在下方手动指定路径"),
                        icon = { MochiLucideIcon("file-text") },
                    )
                }
            } else {
                rows(candidates, key = { it.path }) { candidate ->
                    val isDefault = candidate.path == TrickyStoreScanner.PRIMARY_TARGET
                    MochiListRow(
                        title = candidate.path.substringAfterLast('/'),
                        subtitle = buildString {
                            append(candidate.origin)
                            if (isDefault) append(T("，默认路径"))
                            append('\n')
                            append(candidate.path)
                        },
                        value = formatBytes(candidate.size),
                        checked = candidate.path == state.targetPath,
                        status = {
                            if (isDefault) {
                                StatusPill(
                                    T("默认"),
                                    MochiTheme.colorScheme.primaryContainer,
                                    MochiTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        },
                        onClick = {
                            viewModel.selectTarget(candidate.path)
                            showToast(tf("已切换到 %s", candidate.path))
                        },
                    )
                }
            }
        }

        mochiListSection(
            key = "manual",
            header = T("手动指定"),
            footer = T("只在自动扫描找不到时使用。路径必须是 /data/adb/ 或 /data/misc/keystore/omk/ 下的 keybox.xml。"),
        ) {
            row(key = "input") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    MochiTextField(
                        manual,
                        { manual = it },
                        placeholder = "/data/adb/tricky_store/keybox.xml",
                    )
                    Spacer(Modifier.height(12.dp))
                    MochiButton(
                        onClick = {
                            // 校验统一交给 viewModel.selectTarget（与写入边界同一份规则），
                            // 不合法时它会把原因写进 state.message 弹 toast。
                            if (viewModel.selectTarget(manual.trim())) {
                                showToast(T("已使用手动路径"))
                            }
                        },
                    ) { Text(T("使用此路径")) }
                }
            }
        }
    }
}
