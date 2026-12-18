package dev.mochi.rootbox.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.CatalogUi
import dev.mochi.rootbox.DownloadProgress
import dev.mochi.rootbox.core.CatalogCategory
import dev.mochi.rootbox.core.CatalogDownload
import dev.mochi.rootbox.core.CatalogDownloadStore
import dev.mochi.rootbox.core.CatalogModule
import dev.mochi.rootbox.core.ModuleRelease
import dev.mochi.rootbox.core.openCatalogFile
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 模块下载（一级）：顶部搜索 + 清爽的分类列表。
 * 索引自动用内置 / 缓存副本填充，联网刷新只查过期仓库并把进度收成一条细进度条。
 */
@Composable
fun ModuleCatalogScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    onOpenCategory: (CatalogCategory) -> Unit,
    onOpenDownloads: () -> Unit,
    showToast: (String) -> Unit,
) {
    LaunchedEffect(Unit) { viewModel.loadCatalog() }
    val ui = state.catalog
    val scheme = MochiTheme.colorScheme
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    val allModules = ui.index.modules
    val allIds = remember(allModules) { allModules.map { it.id } }
    val results = remember(ui.index, query) {
        if (query.isBlank()) emptyList() else ui.index.search(query)
    }

    val openFile: (CatalogDownload) -> Unit = { file ->
        if (!openCatalogFile(context, file.path)) {
            showToast("没有可打开该文件的应用")
        }
    }

    MochiLazyCompactTitleScaffold(
        title = "模块&软件下载",
        subtitle = when {
            ui.loadingIndex -> "正在加载索引…"
            ui.loadingReleases -> "正在查询版本 ${ui.releaseChecked}/${ui.releaseTotal}"
            else -> "${allModules.size} 个软件与模块"
        },
        navigationIcon = navigationIcon,
        actions = {
            MochiBarGroup(navId = "catalog.actions") {
                MochiBarGroupItem(
                    onClick = { viewModel.loadCatalog(force = true) },
                    navId = "catalog.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(ui.loadingIndex || ui.loadingReleases, "刷新模块索引") }
                MochiBarGroupItem(
                    onClick = onOpenDownloads,
                    navId = "catalog.downloads",
                    contentKey = "downloads",
                ) { MochiLucideIcon("folder-open", contentDescription = "下载管理") }
            }
        },
    ) {
        item(key = "search") {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            ) {
                MochiSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "搜索软件、模块、仓库或分类",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (ui.loadingReleases) {
            item(key = "release-progress") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MochiProgressRing(
                            progress = if (ui.releaseTotal > 0) {
                                ui.releaseChecked.toFloat() / ui.releaseTotal.toFloat()
                            } else {
                                null
                            },
                            size = 18.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "查询版本 ${ui.releaseChecked}/${ui.releaseTotal}",
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (ui.releaseTotal > 0) {
                        Spacer(Modifier.height(6.dp))
                        MochiProgressBar(ui.releaseChecked.toFloat() / ui.releaseTotal.toFloat())
                    }
                }
            }
        }

        if (ui.error != null) {
            mochiListSection(key = "error") {
                row(key = "error-row") {
                    MochiListRow(
                        title = "提示",
                        subtitle = ui.error,
                        destructive = true,
                        leading = { MochiLucideIcon("circle-exclamation-point") },
                    )
                }
            }
        }

        if (query.isNotBlank()) {
            if (results.isEmpty()) {
                item(key = "search-empty") {
                    MochiEmptyState(
                        title = "没有匹配的结果",
                        message = "可搜索名称、简介、仓库或分类，例如「magisk」「隐藏」「TEE」。",
                        icon = { MochiLucideIcon("search") },
                    )
                }
            } else {
                mochiListSection(key = "search-results", header = "搜索结果 · ${results.size}") {
                    results.forEach { module ->
                        row(key = "search-${module.id}") {
                            CatalogModuleRow(
                                module = module,
                                release = ui.releases[module.repo],
                                progress = ui.downloading[module.id],
                                file = CatalogDownloadStore.findIn(ui.files, module.id, allIds),
                                badge = ui.index.categoryTitle(module.category),
                                onDownload = { viewModel.downloadCatalogModule(module) },
                                onCancel = { viewModel.cancelCatalogDownload(module.id) },
                                onOpen = openFile,
                            )
                        }
                    }
                }
            }
        } else {
            mochiListSection(
                key = "categories",
                header = "分类",
                footer = "索引来自项目仓库，离线时使用内置副本；版本查询缓存 6 小时。",
            ) {
                if (!ui.indexReady) {
                    row(key = "index-loading") {
                        MochiEmptyState(
                            title = "正在加载索引",
                            message = "马上就好，分类与搜索会在索引就绪后出现。",
                            icon = { MochiLucideIcon("download") },
                        )
                    }
                } else {
                    ui.index.grouped().forEach { (category, modules) ->
                        row(key = "cat-${category.id}") {
                            MochiListRow(
                                title = category.title,
                                subtitle = "${modules.size} 个",
                                chevron = true,
                                leading = { MochiLucideIcon(categoryIcon(category.id)) },
                                onClick = { onOpenCategory(category) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 模块下载（二级）：某个分类下的模块列表，顶部可搜索，行内直接显示简介、版本与下载按钮。 */
@Composable
fun ModuleCategoryScreen(
    category: CatalogCategory,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val ui = state.catalog
    val context = LocalContext.current
    var query by rememberSaveable(category.id) { mutableStateOf("") }
    val allModules = ui.index.grouped().firstOrNull { it.first.id == category.id }?.second.orEmpty()
    val modules = remember(allModules, query) {
        if (query.isBlank()) allModules else allModules.filter { it.matches(query) }
    }
    val allIds = remember(ui.index.modules) { ui.index.modules.map { it.id } }

    val openFile: (CatalogDownload) -> Unit = { file ->
        if (!openCatalogFile(context, file.path)) {
            showToast("没有可打开该文件的应用")
        }
    }

    MochiLazyCompactTitleScaffold(
        title = category.title,
        subtitle = when {
            ui.loadingReleases -> "正在查询版本 ${ui.releaseChecked}/${ui.releaseTotal}"
            query.isNotBlank() -> "找到 ${modules.size} / ${allModules.size} 个"
            else -> "${allModules.size} 个"
        },
        navigationIcon = navigationIcon,
    ) {
        if (allModules.isNotEmpty()) {
            item(key = "search") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                ) {
                    MochiSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = "在「${category.title}」中搜索",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        when {
            allModules.isEmpty() -> item(key = "empty") {
                MochiEmptyState(
                    title = "该分类暂无模块",
                    message = "模块索引可能已更新，返回刷新后再试。",
                    icon = { MochiLucideIcon("box") },
                )
            }

            modules.isEmpty() -> item(key = "search-empty") {
                MochiEmptyState(
                    title = "没有匹配的模块",
                    message = "换个关键词试试，可搜索名称、简介或仓库。",
                    icon = { MochiLucideIcon("search") },
                )
            }

            else -> mochiListSection(key = "modules") {
                modules.forEach { module ->
                    row(key = module.id) {
                        CatalogModuleRow(
                            module = module,
                            release = ui.releases[module.repo],
                            progress = ui.downloading[module.id],
                            file = CatalogDownloadStore.findIn(ui.files, module.id, allIds),
                            onDownload = { viewModel.downloadCatalogModule(module) },
                            onCancel = { viewModel.cancelCatalogDownload(module.id) },
                            onOpen = openFile,
                        )
                    }
                }
            }
        }
    }
}

/** 单个模块行：名称 / 简介 / 元信息在左，下载・打开・取消按钮在最右。 */
@Composable
private fun CatalogModuleRow(
    module: CatalogModule,
    release: ModuleRelease?,
    progress: DownloadProgress?,
    file: CatalogDownload?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpen: (CatalogDownload) -> Unit,
    badge: String? = null,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val version = release?.tag?.takeIf { it.isNotBlank() }
    // 元信息行只放版本 / 大小 / 日期，保持一行放得下（过长的仓库路径交给搜索匹配，不在列表里挤占空间）。
    // 注意：mochi Text 在 Ellipsis 且真正触发省略时会整行画不出来，这里统一用 Clip，不加 Ellipsis。
    val meta = buildList {
        version?.let(::add)
        release?.asset?.let { add(formatBytes(it.size)) }
        release?.publishedAt?.take(10)?.takeIf { it.length == 10 }?.let(::add)
    }.ifEmpty { listOf(module.repo) }.joinToString(" · ")

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        module.name,
                        style = textStyles.bodyMedium,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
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
                    if (badge != null) {
                        Spacer(Modifier.width(6.dp))
                        StatusPill(
                            text = badge,
                            containerColor = scheme.secondaryContainer,
                            contentColor = scheme.onSecondaryContainer,
                            compact = true,
                        )
                    }
                }
                if (module.description != null) {
                    Text(
                        module.description,
                        style = textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    meta,
                    style = textStyles.labelSmall,
                    color = scheme.outline,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (release?.error != null && progress == null && file == null) {
                    Text(
                        release.error,
                        style = textStyles.footnote,
                        color = scheme.error,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            Spacer(Modifier.width(10.dp))
            when {
                progress != null -> MochiButton(onClick = onCancel, style = MochiButtonStyle.Tonal) {
                    Text("取消")
                }
                file != null -> MochiButton(
                    onClick = { onOpen(file) },
                    style = MochiButtonStyle.Tonal,
                ) { Text("打开") }
                else -> MochiButton(
                    onClick = onDownload,
                    style = MochiButtonStyle.Filled,
                    enabled = release?.ok == true,
                ) { Text(if (release?.ok == true) "下载" else "…") }
            }
        }

        if (progress != null) {
            DownloadBlock(progress)
        }
    }
}

@Composable
private fun DownloadBlock(progress: DownloadProgress) {
    val animated by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0f, 1f),
        animationSpec = tween(180),
        label = "catalog-download",
    )
    Column(Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MochiProgressRing(
                progress = if (progress.total > 0) animated else null,
                size = 22.dp,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (progress.total > 0) {
                    "${formatBytes(progress.read)} / ${formatBytes(progress.total)}，${(animated * 100).toInt()}%"
                } else {
                    "${formatBytes(progress.read)} 已下载"
                },
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        if (progress.total > 0) {
            Spacer(Modifier.height(6.dp))
            MochiProgressBar(animated)
        }
    }
}

/** 下载管理：列出 app 私有目录里的安装包，可打开 / 删除 / 一键清空。 */
@Composable
fun ModuleDownloadsScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    LaunchedEffect(Unit) { viewModel.refreshCatalogFiles() }
    val ui: CatalogUi = state.catalog
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme

    var pendingDelete by remember { mutableStateOf<CatalogDownload?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    MochiLazyCompactTitleScaffold(
        title = "下载管理",
        subtitle = "${ui.files.size} 个文件，共 ${formatBytes(ui.files.sumOf { it.size })}",
        navigationIcon = navigationIcon,
    ) {
        mochiListSection(
            key = "files",
            header = "已下载",
            footer = "文件保存在应用私有目录，卸载应用会一起删除；「打开」会以 content:// 临时授权给系统安装器或文件查看器。",
        ) {
            if (ui.files.isEmpty()) {
                row(key = "empty") {
                    MochiEmptyState(
                        title = "还没有下载文件",
                        message = "去「模块&软件下载」页挑一个软件或模块试试",
                        icon = { MochiLucideIcon("download") },
                    )
                }
            }
            ui.files.forEach { file ->
                row(key = file.path) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(file.name, style = MochiTheme.textStyles.bodyMedium)
                        Text(
                            "${formatBytes(file.size)}，${formatDateTime(file.modifiedAt)}",
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            if (file.sha256 != null) {
                                "SHA-256 ${file.sha256.take(16)}…"
                            } else {
                                "SHA-256 未知（该文件下载于旧版本）"
                            },
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.outline,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Row(
                            Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MochiButton(
                                onClick = {
                                    if (!openCatalogFile(context, file.path)) {
                                        showToast("没有可打开该文件的应用")
                                    }
                                },
                                style = MochiButtonStyle.Tonal,
                            ) { Text("打开") }
                            MochiButton(
                                onClick = { pendingDelete = file },
                                style = MochiButtonStyle.Tonal,
                            ) { Text("删除") }
                        }
                    }
                }
            }
        }

        if (ui.files.isNotEmpty()) {
            mochiListSection(key = "clear") {
                row(key = "clear-action") {
                    MochiListRow(
                        title = "清空全部下载",
                        destructive = true,
                        onClick = { confirmClear = true },
                    )
                }
            }
        }
    }

    MochiDialog(
        visible = pendingDelete != null,
        onDismissRequest = { pendingDelete = null },
        title = "删除这个文件？",
        message = pendingDelete?.let { "${it.name}\n${formatBytes(it.size)}\n\n删除后需要重新下载。" },
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = "删除",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    val file = pendingDelete
                    pendingDelete = null
                    if (file != null) viewModel.deleteCatalogFile(file)
                },
            ),
        ),
    )

    MochiDialog(
        visible = confirmClear,
        onDismissRequest = { confirmClear = false },
        title = "清空全部下载？",
        message = "将删除 ${ui.files.size} 个文件，共 ${formatBytes(ui.files.sumOf { it.size })}。删除后需要重新下载。",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = "清空",
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmClear = false
                    viewModel.clearCatalogFiles()
                },
            ),
        ),
    )
}

private fun categoryIcon(id: String): String = when (id) {
    "app", "root" -> "layout-grid"
    "zygisk" -> "git-branch"
    "lsposed" -> "box"
    "hide" -> "lock"
    "meta" -> "layers"
    "tee" -> "shield-check"
    "ad" -> "ban"
    else -> "layout-grid"
}
