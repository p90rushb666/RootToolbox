package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.BackupEntry
import dev.mochi.rootbox.core.BackupStore
import dev.mochi.rootbox.core.BackupTimeSource
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 备份中心：把「只写不读」的 .bak 文件变成可查看、可恢复、可清理的资产。
 *
 * 恢复不会直接 cp，而是复用 KeyboxInstaller 的备份→写入→回读校验→回滚链路。
 */
@Composable
fun BackupScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { viewModel.loadBackups() }

    val backups = state.backups
    val entries = backups?.entries.orEmpty()
    val settings by viewModel.settings.collectAsState()
    val keep = settings.keepBackups

    var selected by remember { mutableStateOf<BackupEntry?>(null) }
    var lastShown by remember { mutableStateOf<BackupEntry?>(null) }
    if (selected != null) lastShown = selected

    var pendingRestore by remember { mutableStateOf<BackupEntry?>(null) }
    var pendingDelete by remember { mutableStateOf<List<BackupEntry>?>(null) }
    var pendingPrune by remember { mutableStateOf(false) }

    MochiLazyCompactTitleScaffold(
        title = T("备份中心"),
        subtitle = when {
            state.root?.granted != true -> T("需要 Root 权限")
            state.backupsLoading -> T("正在扫描备份目录…")
            backups == null -> T("尚未扫描")
            else -> tf("%s 个备份，保留最近 %s 个", entries.size, keep)
        },
        navigationIcon = navigationIcon,
        actions = {
            MochiBarIconButton(
                onClick = { viewModel.loadBackups() },
                navId = "backup.refresh",
                contentKey = "refresh",
            ) { MochiLucideIcon("rotate-cw", contentDescription = T("重新扫描备份")) }
        },
        listState = listState,
    ) {
        if (state.root?.granted != true) {
            item(key = "no-root") {
                MochiListCard {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                    ) {
                        Text(
                            T("未获得 Root 权限"),
                            style = MochiTheme.textStyles.bodyLarge,
                            color = MochiTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            T("备份文件位于 /data/adb 下，需要 root 才能列出、恢复或删除。请先在 Root 管理器中授予本应用权限，再回到这里重新扫描。"),
                            style = MochiTheme.textStyles.bodyMedium,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        val warnings = backups?.warnings.orEmpty()
        if (warnings.isNotEmpty()) {
            mochiListSection(key = "warnings", header = T("扫描提示")) {
                warnings.forEachIndexed { index, warning ->
                    row(key = "warn-$index") { MochiListRow(title = warning) }
                }
            }
        }

        if (backups != null && entries.isEmpty() && state.root?.granted == true) {
            item(key = "empty") {
                MochiEmptyState(
                    title = T("没有备份"),
                    message = T("替换 keybox.xml 时会自动在原目录留下 .bak 文件。当前扫描目录：") +
                        backups.directories.joinToString(T("、")).ifBlank { "—" },
                    icon = { MochiLucideIcon("archive") },
                )
            }
        }

        if (entries.isNotEmpty()) {
            mochiListSection(
                key = "backups",
                header = tf("备份文件（%s）", entries.size),
                footer = T("点条目查看详情；恢复会用当前文件再备份一次，然后写入并回读校验。"),
            ) {
                rows(entries, key = { it.path }) { entry ->
                    // 左滑显示操作（iOS 列表习惯）：删除在最外侧，恢复靠内。
                    // 删除只负责弹确认，不预先移除行——确认后由 refreshBackups() 让行消失。
                    MochiSwipeRow(
                        actions = persistentListOf(
                            MochiSwipeAction(
                                label = T("删除"),
                                color = MochiTheme.colorScheme.error,
                                icon = { tint -> MochiLucideIcon("trash", tint = tint) },
                                // 不要用 removesRow：它会在弹确认框之前就把整行滑出并塌陷高度，
                                // 用户点「取消」后这一行回不来（得退出重进才恢复）。
                                // 交给确认之后的 refreshBackups() 让行自然消失即可。
                                onClick = { pendingDelete = listOf(entry) },
                            ),
                            MochiSwipeAction(
                                label = T("恢复"),
                                color = MochiTheme.colorScheme.primary,
                                icon = { tint -> MochiLucideIcon("rotate-cw", tint = tint) },
                                onClick = { pendingRestore = entry },
                            ),
                        ),
                    ) {
                        MochiListRow(
                            title = entry.fileName,
                            subtitle = buildString {
                                append(formatDateTime(entry.timestamp))
                                append(T("，"))
                                append(formatBytes(entry.size))
                                if (entry.timeSource == BackupTimeSource.STAT) append(T("，时间取自文件属性"))
                                entry.meta?.let { meta ->
                                    append(tf("，%s 张证书", meta.certificateCount))
                                }
                            },
                            leading = { MochiLucideIcon("archive") },
                            status = {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (entry.valid) {
                                        MochiListStatusChip(
                                            text = T("结构有效"),
                                            containerColor = MochiTheme.colorScheme.primaryContainer,
                                            contentColor = MochiTheme.colorScheme.onPrimaryContainer,
                                        )
                                    } else {
                                        MochiListStatusChip(
                                            text = T("结构异常"),
                                            containerColor = MochiTheme.colorScheme.errorContainer,
                                            contentColor = MochiTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                }
                            },
                            chevron = true,
                            onClick = { selected = entry },
                        )
                    }
                }
            }

            item(key = "prune") {
                ui.feice.mochi.list.MochiListCard {
                    MochiListButton(
                        text = tf("批量清理：只保留最近 %s 个", keep),
                        onClick = { pendingPrune = true },
                    )
                }
            }
        }
    }

    // 详情（只读预览）
    val dialogEntry = lastShown
    MochiDialog(
        visible = selected != null,
        onDismissRequest = { selected = null },
        title = dialogEntry?.fileName.orEmpty(),
        message = dialogEntry?.let { describeBackup(it, state.targetPath) },
        actions = persistentListOf(
            MochiDialogAction(T("关闭"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("删除"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    val entry = dialogEntry
                    selected = null
                    if (entry != null) pendingDelete = listOf(entry)
                },
            ),
            MochiDialogAction(
                label = T("恢复"),
                role = MochiDialogActionRole.Primary,
                onClick = {
                    val entry = dialogEntry
                    selected = null
                    if (entry != null) pendingRestore = entry
                },
            ),
        ),
    )

    // 恢复二次确认：必须写明目标路径
    MochiDialog(
        visible = pendingRestore != null,
        onDismissRequest = { pendingRestore = null },
        title = T("从备份恢复？"),
        message = pendingRestore?.let { entry ->
            buildString {
                appendLine(T("将把下面的备份写回设备："))
                appendLine(entry.path)
                appendLine()
                appendLine(T("目标路径："))
                appendLine(state.targetPath ?: T("（未确定，无法恢复）"))
                val sourceModule = BackupStore.moduleOf(entry.targetPath)
                val targetModule = BackupStore.moduleOf(state.targetPath)
                if (sourceModule != null && targetModule != null && sourceModule != targetModule) {
                    appendLine()
                    appendLine(tf("注意：备份来自 %s，当前目标是 %s —— 这是跨模块恢复。", BackupStore.moduleLabel(entry.targetPath), BackupStore.moduleLabel(state.targetPath)))
                }
                appendLine()
                append(T("恢复前会先备份当前的 keybox.xml，写入后回读校验 SHA-256；校验失败会自动回滚。"))
            }
        },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("确认恢复"),
                role = MochiDialogActionRole.Primary,
                onClick = {
                    val entry = pendingRestore
                    pendingRestore = null
                    if (entry != null) {
                        if (state.targetPath.isNullOrBlank()) {
                            showToast(T("尚未确定替换目标"))
                        } else {
                            viewModel.restoreBackup(entry)
                        }
                    }
                },
            ),
        ),
    )

    // 删除二次确认
    MochiDialog(
        visible = pendingDelete != null,
        onDismissRequest = { pendingDelete = null },
        title = if (pendingDelete?.size == 1) T("删除这个备份？") else T("删除备份？"),
        message = pendingDelete?.let { list ->
            buildString {
                appendLine(tf("将永久删除 %s 个文件，无法撤销：", list.size))
                list.take(8).forEach { appendLine(it.path) }
                if (list.size > 8) appendLine(tf("… 其余 %s 个", list.size - 8))
            }
        },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("删除"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    val list = pendingDelete
                    pendingDelete = null
                    if (list != null) viewModel.deleteBackups(list)
                },
            ),
        ),
    )

    // 批量清理二次确认
    MochiDialog(
        visible = pendingPrune,
        onDismissRequest = { pendingPrune = false },
        title = T("批量清理备份？"),
        message = buildString {
            appendLine(tf("将按目录分别按时间倒序保留最近 %s 个备份，删除更早的备份。", keep))
            appendLine()
            appendLine(T("扫描目录："))
            backups?.directories?.forEach { appendLine(it) }
            appendLine()
            append(T("删除不可撤销。需要保留更多时可先在设置里调整「保留最近 N 个」。"))
        },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("清理"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    pendingPrune = false
                    viewModel.pruneBackups()
                },
            ),
        ),
    )
}

private fun describeBackup(entry: BackupEntry, currentTarget: String?): String = buildString {
    appendLine(tf("文件：%s", entry.path))
    appendLine(tf("时间：%s", formatDateTime(entry.timestamp)))
    appendLine(tf("大小：%s", formatBytes(entry.size)))
    appendLine(T("SHA-256："))
    appendLine(entry.sha256)
    appendLine()
    val meta = entry.meta
    if (meta == null) {
        append(T("无法解析该备份的内容。"))
    } else {
        appendLine(tf("结构：%s", if (meta.valid) T("有效") else tf("无效（%s）", meta.error ?: T("未知"))))
        appendLine(tf("DeviceID：%s", meta.deviceId ?: T("未声明")))
        appendLine(tf("算法：%s", meta.algorithm ?: T("未声明")))
        appendLine(tf("证书：%s 张", meta.certificateCount))
        appendLine(tf("最早到期：%s", meta.expiryText()))
    }
    appendLine()
    appendLine(tf("备份所属目标：%s", entry.targetPath))
    append(tf("恢复目标：由「替换目标」决定，当前为 %s", currentTarget ?: T("（未确定）")))
    val sourceModule = BackupStore.moduleOf(entry.targetPath)
    val targetModule = BackupStore.moduleOf(currentTarget)
    if (sourceModule != null && targetModule != null && sourceModule != targetModule) {
        append(tf("\n注意：备份来自 %s，当前目标是 %s —— 确认恢复后会写入当前目标。", BackupStore.moduleLabel(entry.targetPath), BackupStore.moduleLabel(currentTarget)))
    }
}
