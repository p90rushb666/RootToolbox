package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.BuildConfig
import dev.mochi.rootbox.core.CrashStore
import dev.mochi.rootbox.core.DeviceEnvironmentCollector
import dev.mochi.rootbox.core.DiagLog
import dev.mochi.rootbox.core.Formats
import dev.mochi.rootbox.core.LogEntry
import dev.mochi.rootbox.core.LogLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Composable
fun DiagnosticsScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val log by DiagLog.entries.collectAsState()
    var crashReport by remember { mutableStateOf<String?>(null) }
    var envText by remember { mutableStateOf("") }
    var levelFilter by remember { mutableIntStateOf(0) } // 0 全部 / 1 警告与错误 / 2 仅错误
    var scopeFilter by remember { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        crashReport = withContext(Dispatchers.IO) { CrashStore.read(context) }
    }
    LaunchedEffect(state.root, state.scan, state.targetPath, state.currentMeta, state.backups) {
        envText = withContext(Dispatchers.IO) {
            DeviceEnvironmentCollector.collect(
                context = context,
                root = state.root,
                scan = state.scan,
                targetPath = state.targetPath,
                meta = state.currentMeta,
                backupCount = state.backups?.entries?.size,
            ).toText()
        }
    }

    val scopes = remember(log) { log.map { it.scope }.distinct().sorted() }
    // 过滤结果按时间倒序（最新在上），只在日志或筛选条件变化时重算一次。
    val filteredLog = remember(log, levelFilter, scopeFilter) {
        log.asReversed().filter { entry ->
            val levelOk = when (levelFilter) {
                1 -> entry.level != LogLevel.INFO
                2 -> entry.level == LogLevel.ERROR
                else -> true
            }
            val scopeOk = scopeFilter == null || entry.scope == scopeFilter
            levelOk && scopeOk
        }
    }
    val visibleLog = remember(filteredLog) { filteredLog.take(200) }
    val filterLabel = buildString {
        append(
            when (levelFilter) {
                1 -> T("警告与错误")
                2 -> T("仅错误")
                else -> T("全部")
            },
        )
        scopeFilter?.let { append(" · ").append(it) }
    }

    fun copyToClipboard(text: String, label: String) {
        copyPlainText(context, text)
        showToast(label)
    }

    fun exportZip(share: Boolean) {
        if (exporting) return
        exporting = true
        scope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    val stamp = Formats.fileStampSeconds()
                    val fileName = "rootbox-diag-$stamp.zip"
                    val bytes = buildZipBytes(
                        summary = buildReport(state, log, crashReport, T("全部"), envText),
                        envText = envText,
                        crashReport = crashReport,
                    )
                    if (share) {
                        val dir = File(context.filesDir, "diagnostic-exports").apply { mkdirs() }
                        val file = File(dir, fileName)
                        file.writeBytes(bytes)
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, T("Root 工具箱诊断包"))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        withContext(Dispatchers.Main) {
                            context.startActivity(
                                Intent.createChooser(intent, T("分享诊断包")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        T("诊断包已生成，选择应用分享")
                    } else {
                        saveZipToDownloads(context, fileName, bytes)
                        tf("已保存到 Download/%s", fileName)
                    }
                }
            }.getOrNull()
            exporting = false
            showToast(ok ?: T("导出失败"))
        }
    }

    MochiLazyCompactTitleScaffold(
        title = T("诊断"),
        subtitle = T("运行环境与日志"),
        navigationIcon = navigationIcon,
        actions = {
            MochiBarGroup(navId = "diag.actions") {
                MochiBarGroupItem(
                    onClick = {
                        copyToClipboard(
                            buildReport(state, log, crashReport, filterLabel, envText),
                            tf("已复制%s日志", if (filterLabel == T("全部")) T("全部") else filterLabel),
                        )
                    },
                    navId = "diag.copy",
                    contentKey = "copy",
                ) { MochiLucideIcon("copy", contentDescription = T("复制日志")) }
                MochiBarGroupItem(
                    onClick = {
                        val errors = log.filter { it.level != LogLevel.INFO }
                        copyToClipboard(
                            buildReport(state, errors.ifEmpty { log }, crashReport, T("仅错误与警告"), envText),
                            T("已复制错误日志"),
                        )
                    },
                    navId = "diag.copyErrors",
                    contentKey = "copy-errors",
                ) { MochiLucideIcon("circle-exclamation-point", contentDescription = T("复制错误日志")) }
            }
        },
    ) {
        mochiListSection(key = "env", header = T("运行环境")) {
            row(key = "version") {
                MochiListRow(T("应用版本"), value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            }
            row(key = "android") {
                MochiListRow(T("系统"), value = state.root?.androidVersion ?: T("未知"), subtitle = state.root?.deviceModel)
            }
            row(key = "root") {
                MochiListRow(
                    title = "Root",
                    value = if (state.root?.granted == true) T("已授权") else T("未授权"),
                    subtitle = state.root?.manager?.let { "$it\n${state.root?.message ?: state.root?.uid.orEmpty()}" }
                        ?: state.root?.message,
                )
            }
            row(key = "target") {
                MochiListRow(T("替换目标"), subtitle = state.targetPath ?: T("尚未确定"))
            }
            row(key = "log-count") {
                MochiListRow(T("日志条数"), value = "${log.size}")
            }
        }

        mochiListSection(
            key = "export",
            header = T("导出与反馈"),
            footer = T("zip 内含环境摘要、全部日志与上次崩溃；日志已脱敏。"),
        ) {
            row(key = "feedback") {
                MochiListRow(
                    title = T("复制问题反馈模板"),
                    subtitle = T("问题描述占位 + 环境摘要 + 最近 80 条脱敏日志"),
                    leading = { MochiLucideIcon("clipboard-list") },
                    chevron = true,
                    onClick = {
                        copyToClipboard(buildFeedbackTemplate(state, envText, crashReport), T("已复制问题反馈模板"))
                    },
                )
            }
            row(key = "export-zip") {
                MochiListRow(
                    title = T("导出诊断包到 Download"),
                    subtitle = T("rootbox-diag-<时间>.zip"),
                    leading = { MochiLucideIcon("file-archive") },
                    chevron = true,
                    onClick = { exportZip(share = false) },
                )
            }
            row(key = "share-zip") {
                MochiListRow(
                    title = T("分享诊断包"),
                    subtitle = T("生成 zip 并通过系统分享发送"),
                    leading = { MochiLucideIcon("share") },
                    chevron = true,
                    onClick = { exportZip(share = true) },
                )
            }
        }

        mochiListSection(
            key = "actions",
            header = T("维护"),
            footer = T("日志保留内存中最近 600 条；崩溃报告另存私有目录。"),
        ) {
            row(key = "clear") {
                MochiListRow(
                    title = T("清空日志"),
                    destructive = true,
                    onClick = {
                        viewModel.clearLog()
                        showToast(T("日志已清空"))
                    },
                )
            }
            if (crashReport != null) {
                row(key = "crash-clear") {
                    MochiListRow(
                        title = T("清除上次崩溃报告"),
                        onClick = {
                            CrashStore.clear(context)
                            crashReport = null
                            showToast(T("崩溃报告已清除"))
                        },
                    )
                }
            }
        }

        if (crashReport != null) {
            mochiListSection(
                key = "crash",
                header = T("上次崩溃"),
                footer = T("导出或复制日志时会包含这段内容。"),
            ) {
                row(key = "crash-body") {
                    MochiListRow(
                        title = T("崩溃报告"),
                        subtitle = crashReport?.take(1200),
                        destructive = true,
                    )
                }
            }
        }

        mochiListSection(
            key = "logs",
            header = T("日志"),
            footer = when {
                filteredLog.size > 200 -> tf("筛选后共 %s 条，只显示最近 200 条；复制与导出仍包含全部日志。新的在最上面。", filteredLog.size)
                else -> tf("新的在最上面；当前筛选：%s（%s 条）。", filterLabel, filteredLog.size)
            },
        ) {
            row(key = "level-filter") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 默认横向滚动的 ChipGroup 会为按压放大预留负边距，上下叠放时会互相压住；
                    // 这里改为自动换行并去掉内边距，由外层 Column 统一控制间距。
                    MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
                        listOf(T("全部"), T("警告与错误"), T("仅错误")).forEachIndexed { index, label ->
                            MochiChip(
                                label = label,
                                selected = levelFilter == index,
                                onClick = { levelFilter = index },
                            )
                        }
                    }
                    if (scopes.size > 1) {
                        MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
                            MochiChip(
                                label = T("全部来源"),
                                selected = scopeFilter == null,
                                onClick = { scopeFilter = null },
                            )
                            scopes.forEach { s ->
                                MochiChip(
                                    label = s,
                                    selected = scopeFilter == s,
                                    onClick = { scopeFilter = if (scopeFilter == s) null else s },
                                )
                            }
                        }
                    }
                }
            }
            if (visibleLog.isEmpty()) {
                row(key = "empty") {
                    MochiEmptyState(
                        title = if (log.isEmpty()) T("还没有日志") else T("没有符合筛选的日志"),
                        message = if (log.isEmpty()) T("操作之后会在这里留下记录") else T("换个级别或来源筛选试试"),
                        icon = { MochiLucideIcon("file-text") },
                    )
                }
            } else {
                rows(count = visibleLog.size, key = { index -> index }) { index ->
                    val entry = visibleLog[index]
                    MochiListRow(
                        title = entry.message.replace('\n', ' ').take(120),
                        subtitle = "${DiagLog.clock(entry.time)}  ${entry.level.name}  ${entry.scope}",
                        destructive = entry.level == LogLevel.ERROR,
                    )
                }
            }
        }
    }
}

private fun saveZipToDownloads(context: Context, fileName: String, bytes: ByteArray) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error(T("无法在 Download 目录创建文件"))
    try {
        resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error(T("无法写入文件"))
        resolver.update(
            uri,
            ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
            null,
            null,
        )
    } catch (t: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw t
    }
}

private fun buildZipBytes(summary: String, envText: String, crashReport: String?): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        fun put(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("summary.txt", summary)
        put("environment.txt", envText.ifBlank { T("（环境信息尚未读取）") })
        put("logs.txt", DiagLog.dump(T("Root 工具箱全部日志")))
        if (crashReport != null) put("crash.txt", crashReport)
    }
    return out.toByteArray()
}

private fun buildFeedbackTemplate(state: AppState, envText: String, crashReport: String?): String {
    val recent = DiagLog.entries.value.takeLast(80).asReversed()
    return buildString {
        appendLine(T("【问题描述】"))
        appendLine(T("（请描述遇到的问题、复现步骤与期望结果）"))
        appendLine()
        appendLine(T("【环境】"))
        if (envText.isNotBlank()) {
            appendLine(envText)
        } else {
            appendLine(tf("应用版本：%s (%s)", BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
            appendLine(tf("系统：%s / %s", state.root?.androidVersion ?: T("未知"), state.root?.deviceModel ?: T("未知")))
            appendLine(tf("Root：%s / %s", if (state.root?.granted == true) T("已授权") else T("未授权"), state.root?.manager ?: T("未知")))
        }
        appendLine()
        appendLine(T("【最近日志（已脱敏，最新在上）】"))
        if (recent.isEmpty()) {
            appendLine(T("（无日志）"))
        } else {
            recent.forEach { appendLine(formatLogEntry(it)) }
        }
        if (crashReport != null) {
            appendLine()
            appendLine(T("【上次崩溃】"))
            appendLine(crashReport.take(4000))
        }
    }
}

private fun formatLogEntry(entry: LogEntry): String = entry.format()

private fun buildReport(
    state: AppState,
    log: List<LogEntry>,
    crashReport: String?,
    filterLabel: String = T("全部"),
    envText: String = "",
): String {
    val header = buildString {
        appendLine(T("Root 工具箱诊断报告"))
        appendLine(tf("版本：%s (%s)", BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        appendLine(tf("包名：%s", BuildConfig.APPLICATION_ID))
        appendLine(tf("系统：%s / %s", state.root?.androidVersion ?: T("未知"), state.root?.deviceModel ?: T("未知")))
        appendLine(tf("Root：%s / %s", if (state.root?.granted == true) T("已授权") else T("未授权"), state.root?.manager ?: T("未知")))
        appendLine(tf("替换目标：%s", state.targetPath ?: T("未确定")))
        appendLine(tf("模块：%s", if (state.scan?.module?.installed == true) tf("已安装 %s", state.scan?.module?.version ?: "") else T("未安装")))
        appendLine(tf("筛选：%s（%s 条）", filterLabel, log.size))
    }
    return buildString {
        appendLine(header)
        appendLine("=".repeat(48))
        if (log.isEmpty()) appendLine(T("(无日志)")) else log.forEach { appendLine(it.format()) }
        if (envText.isNotBlank()) {
            appendLine()
            appendLine(T("===== 环境摘要 ====="))
            appendLine(envText)
        }
        if (crashReport != null) {
            appendLine()
            appendLine(T("===== 上次崩溃 ====="))
            appendLine(crashReport)
        }
    }
}
