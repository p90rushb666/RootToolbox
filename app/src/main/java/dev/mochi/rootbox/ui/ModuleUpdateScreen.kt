package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.DownloadProgress
import dev.mochi.rootbox.core.DownloadedModule
import dev.mochi.rootbox.core.ModuleDownloadStore
import dev.mochi.rootbox.core.ModuleUpdateItem
import dev.mochi.rootbox.core.moduleFileUri
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 模块更新检查：手动扫描 module.prop 的 updateJson，对照 GitHub Release 提示新版本，
 * 下载到 app 私有目录；下载完成后可打开或删除安装包。不提供刷写入口。
 */
@Composable
fun ModuleUpdateScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    // 只刷新本地临时文件列表；不触发模块扫描，也不联网。
    LaunchedEffect(Unit) { viewModel.refreshDownloadedFiles() }

    // 不自动检查：只有用户点「检查更新」才会扫描与联网。
    val ui = state.moduleUpdates
    val scheme = MochiTheme.colorScheme
    val context = LocalContext.current

    var pendingFile by remember { mutableStateOf<DownloadedModule?>(null) }
    var pendingDelete by remember { mutableStateOf<DownloadedModule?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    fun openFile(file: DownloadedModule) {
        val uri = moduleFileUri(context, file)
        if (uri == null) {
            showToast(T("文件不存在或已被删除"))
            return
        }
        fun intentFor(mime: String) = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intentFor("application/zip")) }
            .onFailure { first ->
                if (first is ActivityNotFoundException) {
                    runCatching { context.startActivity(intentFor("*/*")) }
                        .onFailure { showToast(T("没有可打开该安装包的应用")) }
                } else {
                    showToast(tf("打开失败：%s", first.message))
                }
            }
    }

    MochiLazyCompactTitleScaffold(
        title = T("模块更新"),
        subtitle = when {
            ui.loading && ui.total > 0 -> tf("正在检查 %s/%s", ui.checked, ui.total)
            ui.loading -> T("正在扫描模块…")
            ui.checkedAt == null -> T("点下方按钮手动检查")
            else -> tf("%s 个模块，检查于 %s", ui.items.size, formatDateTime(ui.checkedAt))
        },
        navigationIcon = navigationIcon,
    ) {
        mochiListSection(
            key = "check",
            header = T("更新检查"),
            footer = T("不自动联网；点「检查更新」才扫描模块。"),
        ) {
            row(key = "refresh") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    MochiButton(
                        onClick = { viewModel.loadModuleUpdates() },
                        style = MochiButtonStyle.Filled,
                        enabled = !ui.loading,
                    ) { Text(if (ui.loading) T("检查中…") else T("检查更新")) }
                }
            }
            if (ui.loading) {
                row(key = "check-progress") {
                    CheckProgress(checked = ui.checked, total = ui.total)
                }
            }
            if (ui.error != null) {
                row(key = "error") {
                    MochiListRow(
                        title = T("检查失败"),
                        subtitle = ui.error,
                        destructive = true,
                        leading = { MochiLucideIcon("circle-exclamation-point") },
                    )
                }
            }
        }

        mochiListSection(
            key = "modules",
            header = tf("已安装模块（%s）", ui.items.size),
            footer = T("有更新的在前；下载进度显示在各自行内。"),
        ) {
            if (ui.items.isEmpty() && !ui.loading) {
                row(key = "empty") {
                    MochiEmptyState(
                        title = if (ui.error != null) T("无法列出模块") else T("尚未检查"),
                        message = if (ui.error != null) {
                            T("获得 Root 权限后点「检查更新」扫描模块目录。")
                        } else {
                            T("本页不会自动联网，点「检查更新」开始。")
                        },
                        icon = { MochiLucideIcon("refresh-cw") },
                    )
                }
            }
            ui.items.forEach { item ->
                row(key = "module-${item.module.id}") {
                    // 不再整块 mochiBlur：只有 MochiListRow 的 value（版本号）用组件库的
                    // ListBlurText 做模糊替换，标题、标签、按钮、进度保持清晰。
                    Column(Modifier.fillMaxWidth()) {
                        ModuleUpdateRow(item, checking = ui.loading)

                        val progress = ui.downloading[item.module.id]
                        if (progress != null) {
                            DownloadProgressRow(progress, scheme.onSurfaceVariant) {
                                viewModel.cancelModuleDownload(item.module.id)
                            }
                        } else if (!ui.loading) {
                            val downloaded = ModuleDownloadStore.forModule(
                                ui.files, item.module.id, ui.items.map { it.module.id },
                            )
                            if (downloaded != null) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    MochiButton(
                                        onClick = { openFile(downloaded) },
                                        style = MochiButtonStyle.Tonal,
                                        modifier = Modifier.weight(1f),
                                    ) { Text(T("打开")) }
                                    MochiButton(
                                        onClick = { pendingDelete = downloaded },
                                        style = MochiButtonStyle.Tonal,
                                        modifier = Modifier.weight(1f),
                                    ) { Text(T("删除")) }
                                }
                            } else if (item.canDownload) {
                                MochiButton(
                                    onClick = { viewModel.downloadModuleUpdate(item) },
                                    style = MochiButtonStyle.Tonal,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                ) { Text(if (item.hasUpdate) T("下载新版本") else T("下载当前版本")) }
                            }
                        }
                    }
                }
            }
        }

        mochiListSection(
            key = "files",
            header = tf("临时下载文件（%s）", ui.files.size),
            footer = T("文件仅存私有目录，不写入 /data/adb；删除不可恢复。"),
        ) {
            if (ui.files.isEmpty()) {
                row(key = "no-files") {
                    MochiEmptyState(
                        title = T("没有临时文件"),
                        message = T("下载完成的模块 zip 会出现在这里"),
                        icon = { MochiLucideIcon("archive") },
                    )
                }
            }
            ui.files.forEach { file ->
                row(key = "file-${file.path}") {
                    MochiListRow(
                        title = file.name,
                        subtitle = buildString {
                            append(formatBytes(file.size)).append(T("，")).append(formatDateTime(file.modifiedAt))
                            append(T("，SHA-256 "))
                            append(file.sha256?.take(16)?.plus("…") ?: T("未知"))
                        },
                        value = T("管理"),
                        chevron = true,
                        onClick = { pendingFile = file },
                    )
                }
            }
            if (ui.files.isNotEmpty()) {
                row(key = "clear") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
                    ) {
                        MochiButton(
                            onClick = { confirmClear = true },
                            style = MochiButtonStyle.Tonal,
                        ) { Text(T("一键清空临时文件")) }
                    }
                }
            }
        }
    }

    // 临时文件管理：只有打开与删除，没有任何刷写入口。
    MochiDialog(
        visible = pendingFile != null,
        onDismissRequest = { pendingFile = null },
        title = T("已下载的安装包"),
        message = pendingFile?.let { file ->
            buildString {
                appendLine(file.name)
                appendLine(tf("%s，%s", formatBytes(file.size), formatDateTime(file.modifiedAt)))
                appendLine()
                appendLine(tf("SHA-256：%s", file.sha256 ?: T("未知（该文件下载于旧版本）")))
                appendLine(tf("路径：%s", file.path))
                appendLine()
                append(T("注意：模块 zip 没有签名可验证，来源是否可信请自行判断。"))
            }
        },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("删除"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    val file = pendingFile
                    pendingFile = null
                    if (file != null) pendingDelete = file
                },
            ),
            MochiDialogAction(
                label = T("打开"),
                role = MochiDialogActionRole.Primary,
                onClick = {
                    val file = pendingFile
                    pendingFile = null
                    if (file != null) openFile(file)
                },
            ),
        ),
    )

    // 删除二次确认
    MochiDialog(
        visible = pendingDelete != null,
        onDismissRequest = { pendingDelete = null },
        title = T("删除临时文件？"),
        message = pendingDelete?.let { file ->
            tf("永久删除安装包：\n%s\n\n不可撤销，不影响已安装模块。", file.path)
        },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("确认删除"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    val file = pendingDelete
                    pendingDelete = null
                    if (file != null) viewModel.deleteDownloaded(file)
                },
            ),
        ),
    )

    // 一键清空二次确认
    MochiDialog(
        visible = confirmClear,
        onDismissRequest = { confirmClear = false },
        title = T("清空全部临时文件？"),
        message = tf("删除 %s 个安装包，不可撤销；不影响已安装模块。", ui.files.size),
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("全部删除"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmClear = false
                    viewModel.clearDownloaded()
                },
            ),
        ),
    )
}

/** 进度直接画在对应模块的行里，不再单独设「下载中」板块。 */
@Composable
private fun DownloadProgressRow(
    progress: DownloadProgress,
    secondaryColor: Color,
    onCancel: () -> Unit,
) {
    // 每一块数据到达都会更新 fraction；补一个短动画，进度条是连续走的而不是一跳一跳。
    val animated by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "download-progress",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 服务器没给 Content-Length 时用 iOS 风格辐条转圈，不会假装 0%。
            if (progress.total > 0) {
                MochiProgressRing(progress = animated, size = 30.dp)
            } else {
                MochiActivityIndicator(size = 30.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(progress.name, style = MochiTheme.textStyles.bodyMedium)
                Text(
                    if (progress.total > 0) {
                        tf("%s / %s，%s%%", formatBytes(progress.read), formatBytes(progress.total), (progress.fraction * 100).toInt())
                    } else {
                        tf("%s 已下载", formatBytes(progress.read))
                    },
                    style = MochiTheme.textStyles.footnote,
                    color = secondaryColor,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (progress.total > 0) {
            MochiProgressBar(animated)
        }
        Spacer(Modifier.height(10.dp))
        MochiButton(
            onClick = onCancel,
            style = MochiButtonStyle.Tonal,
        ) { Text(T("取消下载")) }
    }
}

@Composable
private fun ModuleUpdateRow(item: ModuleUpdateItem, checking: Boolean) {
    val scheme = MochiTheme.colorScheme
    val status = when {
        checking -> T("检查中") to false
        item.module.updateJson.isNullOrBlank() -> T("无更新源") to false
        item.error != null && !item.canDownload -> T("无法检查") to true
        item.versionUndecidable -> T("无法判断") to true
        item.hasUpdate -> T("有新版本") to false
        else -> T("已是最新") to false
    }
    // 副标题是本地扫描就能确定的当前版本，检查过程中不需要变、也不该被模糊。
    val currentVersion = tf("当前 %s", item.module.version ?: T("未知"))
    // 只有这个 value 会在检查前后改变：MochiListRow 的 value 槽位走组件库的 ListBlurText，
    // 于是仅此处文字做模糊替换（和首页「已授权 → 检测中」一样），其余内容全程清晰。
    val valueText = when {
        checking -> T("检测中")
        item.module.updateJson.isNullOrBlank() -> T("无源")
        item.error != null -> T("失败")
        item.latestVersion != null -> item.latestVersion
        item.versionUndecidable -> T("无法判断")
        else -> T("最新")
    }
    MochiListRow(
        title = item.module.name,
        subtitle = currentVersion,
        value = valueText,
        destructive = status.second,
        status = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(
                    text = status.first,
                    containerColor = if (item.hasUpdate && !checking) {
                        scheme.primaryContainer
                    } else {
                        scheme.surfaceVariant
                    },
                    contentColor = if (item.hasUpdate && !checking) {
                        scheme.onPrimaryContainer
                    } else {
                        scheme.onSurfaceVariant
                    },
                    compact = true,
                )
            }
        },
    )
}

/** 检查更新时的实时进度：进度环 + 已完成/总数 + 进度条。 */
@Composable
private fun CheckProgress(checked: Int, total: Int) {
    val fraction = if (total > 0) checked.toFloat() / total.toFloat() else 0f
    val animated by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "check-progress",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = MochiListDefaults.RowPadding,
                vertical = MochiListDefaults.RowVerticalPadding,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (total > 0) {
                MochiProgressRing(progress = animated, size = 28.dp)
            } else {
                MochiActivityIndicator(size = 28.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(T("正在检查模块"), style = MochiTheme.textStyles.bodyMedium)
                Text(
                    if (total > 0) tf("已检查 %s / %s", checked, total) else T("正在读取模块列表…"),
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (total > 0) {
            Spacer(Modifier.height(10.dp))
            MochiProgressBar(animated)
        }
    }
}
