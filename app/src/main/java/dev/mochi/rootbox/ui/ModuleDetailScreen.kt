package dev.mochi.rootbox.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.CatalogDownload
import dev.mochi.rootbox.core.CatalogDownloadStore
import dev.mochi.rootbox.core.CatalogModule
import dev.mochi.rootbox.core.openCatalogFile
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 模块 / 软件详情页：简介、分类标签、版本与安装包信息（仅手动刷新）、下载 / 打开 / 取消，
 * 以及 GitHub 仓库与 Releases 页面跳转。
 */
@Composable
fun ModuleDetailScreen(
    module: CatalogModule,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val ui = state.catalog
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    val release = ui.releases[module.repo]
    val progress = ui.downloading[module.id]
    val allIds = remember(ui.index.modules) { ui.index.modules.map { it.id } }
    val file = CatalogDownloadStore.findIn(ui.files, module.id, allIds)
    val categoryTitle = ui.index.categoryTitle(module.category)
    val releaseLoading = ui.loadingReleases
    val refreshing = ui.loadingIndex || releaseLoading
    val lastCheckedAt = ui.lastCheckedAt()
    val refresh: () -> Unit = { viewModel.loadCatalog(force = true) }

    val openUrl: (String) -> Unit = { url ->
        val ok = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
        if (!ok) showToast("没有可打开链接的应用")
    }
    val openFile: (CatalogDownload) -> Unit = { f ->
        if (!openCatalogFile(context, f.path)) {
            showToast("没有可打开该文件的应用")
        }
    }

    MochiLazyCompactTitleScaffold(
        title = module.name,
        subtitle = when {
            releaseLoading -> "正在查询版本 ${ui.releaseChecked}/${ui.releaseTotal}"
            ui.loadingIndex -> "正在刷新索引…"
            release?.ok == true -> "$categoryTitle · ${release.tag}"
            release != null -> "$categoryTitle · 版本查询失败"
            else -> "$categoryTitle · 尚未查询版本"
        },
        navigationIcon = navigationIcon,
        actions = {
            MochiBarIconButton(
                onClick = refresh,
                navId = "catalog.refresh",
                contentKey = "refresh",
            ) { BarRefreshGlyph(refreshing, "刷新版本信息") }
        },
    ) {
        // ---- 头部：头像、名称、分类/插件标签、仓库、简介 ----
        item(key = "hero") {
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ModuleAvatar(module.name, size = 54.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    module.name,
                                    style = MochiTheme.textStyles.titleLarge,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(6.dp))
                                StatusPill(
                                    text = categoryTitle,
                                    containerColor = scheme.secondaryContainer,
                                    contentColor = scheme.onSecondaryContainer,
                                    compact = true,
                                )
                                if (module.note != null) {
                                    Spacer(Modifier.width(6.dp))
                                    StatusPill(
                                        text = module.note,
                                        containerColor = scheme.tertiaryContainer,
                                        contentColor = scheme.onTertiaryContainer,
                                        compact = true,
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                module.repo,
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (module.description != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            module.description,
                            style = MochiTheme.textStyles.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // ---- 版本与安装包 ----
        mochiListSection(
            key = "version",
            header = "版本与安装包",
            footer = "版本信息来自 GitHub Release，只在手动刷新时查询；下载前建议先刷新一次。" +
                "文件只下载到应用私有目录，不会自动刷入 /data/adb。",
        ) {
            row(key = "tag") {
                MochiListRow(
                    title = "最新版本",
                    subtitle = when {
                        release == null -> "尚未查询，点右上角或下方行刷新"
                        release.error != null -> "版本查询失败"
                        release.tag.isBlank() -> null
                        else -> null
                    },
                    value = release?.tag?.takeIf { it.isNotBlank() } ?: "—",
                    loading = refreshing && release == null,
                )
            }
            row(key = "date") {
                MochiListRow(
                    title = "发布时间",
                    value = release?.publishedAt?.take(10)?.takeIf { it.length == 10 } ?: "—",
                )
            }
            row(key = "asset") {
                MochiListRow(
                    title = "安装包",
                    subtitle = release?.asset?.name,
                    value = release?.asset?.let { formatBytes(it.size) } ?: "—",
                )
            }
            row(key = "checked") {
                MochiListRow(
                    title = "版本信息",
                    subtitle = when {
                        releaseLoading -> "正在联网查询 GitHub Release…"
                        ui.loadingIndex -> "正在刷新索引…"
                        lastCheckedAt <= 0L -> "还没刷新过，下载前建议先刷新一次"
                        else -> "更新于 ${formatDateTime(lastCheckedAt)}"
                    },
                    value = if (refreshing) "刷新中…" else "刷新",
                    chevron = true,
                    onClick = refresh,
                )
            }
            if (release?.error != null) {
                row(key = "error") {
                    MochiListRow(
                        title = "查询失败",
                        subtitle = release.error,
                        destructive = true,
                        leading = { MochiLucideIcon("circle-exclamation-point") },
                    )
                }
            }
            row(key = "action") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    when {
                        progress != null -> {
                            DownloadBlock(progress)
                            Spacer(Modifier.height(10.dp))
                            MochiButton(
                                onClick = { viewModel.cancelCatalogDownload(module.id) },
                                style = MochiButtonStyle.Tonal,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("取消下载") }
                        }

                        file != null -> {
                            MochiButton(
                                onClick = { openFile(file) },
                                style = MochiButtonStyle.Filled,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("打开已下载文件") }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "已下载：${file.name}",
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                            if (release?.ok == true) {
                                Spacer(Modifier.height(8.dp))
                                MochiButton(
                                    onClick = { viewModel.downloadCatalogModule(module) },
                                    style = MochiButtonStyle.Tonal,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("重新下载 ${release.tag}") }
                            }
                        }

                        release?.ok == true -> {
                            MochiButton(
                                onClick = { viewModel.downloadCatalogModule(module) },
                                style = MochiButtonStyle.Filled,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("下载") }
                            release.asset?.let { asset ->
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "${asset.name} · ${formatBytes(asset.size)}",
                                    style = MochiTheme.textStyles.footnote,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }

                        else -> {
                            MochiButton(
                                onClick = refresh,
                                style = MochiButtonStyle.Tonal,
                                enabled = !refreshing,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(if (refreshing) "正在刷新版本信息…" else "刷新版本信息") }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "还没有可下载的版本信息，先刷新一次吧",
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // ---- 仓库与 Releases 跳转 ----
        mochiListSection(key = "links", header = "仓库") {
            row(key = "repo") {
                MochiListRow(
                    title = "GitHub 仓库",
                    subtitle = module.repo,
                    value = "打开",
                    chevron = true,
                    leading = { MochiLucideIcon("code-xml") },
                    onClick = { openUrl("https://github.com/${module.repo}") },
                )
            }
            row(key = "releases") {
                MochiListRow(
                    title = "Releases 页面",
                    subtitle = "github.com/${module.repo}/releases",
                    value = "打开",
                    chevron = true,
                    leading = { MochiLucideIcon("box") },
                    onClick = { openUrl("https://github.com/${module.repo}/releases") },
                )
            }
        }
    }
}
