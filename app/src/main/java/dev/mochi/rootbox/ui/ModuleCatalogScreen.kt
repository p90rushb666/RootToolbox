package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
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
import ui.feice.mochi.basic.MochiBarIconButton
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
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/** 版本信息缓存超过 6 小时就提示用户再刷新一次（只在界面提示，不自动联网）。 */
internal const val CATALOG_STALE_MS = 6 * 60 * 60 * 1000L

/** 索引里最近一次版本刷新时间（来自各仓库缓存的 fetchedAt）；0 表示从未刷新过。 */
internal fun CatalogUi.lastCheckedAt(): Long = releases.values.maxOfOrNull { it.fetchedAt } ?: 0L

/**
 * 模块&软件下载（一级）：搜索 + 分类列表。
 * 版本信息改为手动刷新：进入页面只读本地缓存，顶部卡片明确提示「下载前先刷新一次」。
 */
@Composable
fun ModuleCatalogScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    onOpenCategory: (CatalogCategory) -> Unit,
    onOpenModule: (CatalogModule) -> Unit,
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
    val releaseLoading = ui.loadingReleases
    val refreshing = ui.loadingIndex || releaseLoading
    val lastCheckedAt = ui.lastCheckedAt()
    val refresh: () -> Unit = { viewModel.loadCatalog(force = true) }

    val openFile: (CatalogDownload) -> Unit = { file ->
        if (!openCatalogFile(context, file.path)) {
            showToast(T("没有可打开该文件的应用"))
        }
    }

    MochiLazyCompactTitleScaffold(
        title = T("模块&软件下载"),
        subtitle = when {
            releaseLoading -> tf("正在查询版本 %s/%s", ui.releaseChecked, ui.releaseTotal)
            ui.loadingIndex -> T("正在刷新索引…")
            else -> tf("%s 个软件与模块", allModules.size)
        },
        navigationIcon = navigationIcon,
        actions = {
            MochiBarGroup(navId = "catalog.actions") {
                MochiBarGroupItem(
                    onClick = refresh,
                    navId = "catalog.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(refreshing, T("刷新索引与版本信息")) }
                MochiBarGroupItem(
                    onClick = onOpenDownloads,
                    navId = "catalog.downloads",
                    contentKey = "downloads",
                ) { MochiLucideIcon("folder-open", contentDescription = T("下载管理")) }
            }
        },
    ) {
        item(key = "search") {
            Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                MochiSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = T("搜索软件、模块、仓库或分类"),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "version-hint") {
            VersionRefreshCard(
                lastCheckedAt = lastCheckedAt,
                refreshing = releaseLoading,
                enabled = !ui.loadingIndex,
                onRefresh = refresh,
            )
        }

        if (releaseLoading || ui.loadingIndex) {
            item(key = "release-progress") {
                Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    val showReleaseProgress = releaseLoading && !ui.loadingIndex
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val ringFraction = if (showReleaseProgress && ui.releaseTotal > 0) {
                            ui.releaseChecked.toFloat() / ui.releaseTotal.toFloat()
                        } else null
                        if (ringFraction != null) {
                            MochiProgressRing(progress = ringFraction, size = 18.dp)
                        } else {
                            // 不确定进度统一用 iOS 风格辐条转圈
                            MochiActivityIndicator(size = 18.dp)
                        }
                        Spacer(Modifier.width(8.dp))
                        MochiBlurText(
                            text = when {
                                releaseLoading -> tf("查询版本 %s/%s", ui.releaseChecked, ui.releaseTotal)
                                else -> T("正在后台更新索引…")
                            },
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if (showReleaseProgress && ui.releaseTotal > 0) {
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
                        title = T("提示"),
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
                        title = T("没有匹配的结果"),
                        message = T("可搜名称、简介、仓库或分类，如 magisk、TEE。"),
                        icon = { MochiLucideIcon("search") },
                    )
                }
            } else {
                mochiListSection(key = "search-results", header = tf("搜索结果 · %s", results.size)) {
                    results.forEach { module ->
                        row(key = "search-${module.id}") {
                            CatalogModuleRow(
                                module = module,
                                release = ui.releases[module.repo],
                                progress = ui.downloading[module.id],
                                file = CatalogDownloadStore.findIn(ui.files, module.id, allIds),
                                badge = ui.index.categoryTitle(module.category),
                                refreshing = refreshing,
                                onOpenDetail = { onOpenModule(module) },
                                onRefreshVersion = refresh,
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
                header = T("分类"),
                footer = T("离线使用内置索引；版本信息仅手动刷新，缓存 6 小时。"),
            ) {
                if (!ui.indexReady) {
                    row(key = "index-loading") {
                        MochiEmptyState(
                            title = T("正在加载索引"),
                            message = T("马上就好，分类与搜索会在索引就绪后出现。"),
                            icon = { MochiLucideIcon("download") },
                        )
                    }
                } else {
                    ui.index.grouped().forEach { (category, modules) ->
                        row(key = "cat-${category.id}") {
                            MochiListRow(
                                title = category.displayTitle(),
                                subtitle = tf("%s 个", modules.size),
                                chevron = true,
                                leading = { CategoryIconTile(category.id) },
                                onClick = { onOpenCategory(category) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 版本刷新提示卡：没有版本信息 / 缓存过期时提醒先刷新；刷新按钮与右上角刷新等效。
 */
@Composable
internal fun VersionRefreshCard(
    lastCheckedAt: Long,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    enabled: Boolean = true,
    staleAfterMs: Long = CATALOG_STALE_MS,
) {
    val scheme = MochiTheme.colorScheme
    val stale = lastCheckedAt > 0 && System.currentTimeMillis() - lastCheckedAt > staleAfterMs
    MochiListCard {
        Row(
            Modifier.fillMaxWidth().padding(
                horizontal = MochiListDefaults.RowPadding,
                vertical = MochiListDefaults.RowVerticalPadding,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(MochiTheme.shapes.medium)
                    .background(scheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                MochiLucideIcon("rotate-cw", size = 20.dp, tint = scheme.onPrimaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        refreshing -> T("正在刷新版本信息…")
                        lastCheckedAt <= 0L -> T("还没刷新版本信息")
                        else -> tf("版本信息更新于 %s", formatDateTime(lastCheckedAt))
                    },
                    style = MochiTheme.textStyles.bodyMedium,
                )
                Text(
                    when {
                        refreshing -> T("正在联网查询 GitHub Release，请稍候")
                        lastCheckedAt <= 0L -> T("下载前建议先手动刷新一次，获取最新版本与安装包")
                        stale -> T("缓存已超过 6 小时，下载前建议再刷新一次")
                        else -> T("下载前建议再手动刷新一次，确保拿到最新版本")
                    },
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            MochiButton(
                onClick = onRefresh,
                style = MochiButtonStyle.Tonal,
                enabled = enabled && !refreshing,
            ) { Text(if (refreshing) T("刷新中") else T("刷新")) }
        }
    }
}

/** 分类下载页：分类头卡 + 搜索 + 带字母头像的模块列表。 */
@Composable
fun ModuleCategoryScreen(
    category: CatalogCategory,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    onOpenModule: (CatalogModule) -> Unit,
    showToast: (String) -> Unit,
) {
    val ui = state.catalog
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    var query by rememberSaveable(category.id) { mutableStateOf("") }
    val allModules = ui.index.grouped().firstOrNull { it.first.id == category.id }?.second.orEmpty()
    val modules = remember(allModules, query) {
        if (query.isBlank()) allModules else allModules.filter { it.matches(query) }
    }
    val allIds = remember(ui.index.modules) { ui.index.modules.map { it.id } }
    val releaseLoading = ui.loadingReleases
    val refreshing = ui.loadingIndex || releaseLoading
    val refresh: () -> Unit = { viewModel.loadCatalog(force = true) }
    val categoryCheckedAt = remember(ui.releases, allModules) {
        allModules.mapNotNull { ui.releases[it.repo]?.fetchedAt }.maxOrNull() ?: 0L
    }
    val versionSummary = when {
        releaseLoading -> T("正在刷新版本信息…")
        ui.loadingIndex -> T("正在刷新索引…")
        categoryCheckedAt <= 0L -> T("尚未刷新版本信息，下载前建议点右上角刷新")
        else -> tf("版本信息更新于 %s", formatDateTime(categoryCheckedAt))
    }

    val openFile: (CatalogDownload) -> Unit = { file ->
        if (!openCatalogFile(context, file.path)) {
            showToast(T("没有可打开该文件的应用"))
        }
    }

    MochiLazyCompactTitleScaffold(
        title = category.displayTitle(),
        subtitle = when {
            releaseLoading -> tf("正在查询版本 %s/%s", ui.releaseChecked, ui.releaseTotal)
            ui.loadingIndex -> T("正在刷新索引…")
            query.isNotBlank() -> tf("找到 %s / %s 个", modules.size, allModules.size)
            else -> tf("%s 个软件与模块", allModules.size)
        },
        navigationIcon = navigationIcon,
        actions = {
            MochiBarIconButton(
                onClick = refresh,
                navId = "catalog.refresh",
                contentKey = "refresh",
            ) { BarRefreshGlyph(refreshing, T("刷新版本信息")) }
        },
    ) {
        item(key = "hero") {
            CategoryHeroCard(
                category = category,
                count = allModules.size,
                versionSummary = versionSummary,
                accent = scheme.secondaryContainer,
                onAccent = scheme.onSecondaryContainer,
            )
        }

        if (allModules.isNotEmpty()) {
            item(key = "search") {
                Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
                    MochiSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = tf("在「%s」中搜索", category.displayTitle()),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        when {
            allModules.isEmpty() -> item(key = "empty") {
                MochiEmptyState(
                    title = T("该分类暂无模块"),
                    message = T("模块索引可能已更新，返回刷新后再试。"),
                    icon = { MochiLucideIcon("box") },
                )
            }

            modules.isEmpty() -> item(key = "search-empty") {
                MochiEmptyState(
                    title = T("没有匹配的模块"),
                    message = T("换个关键词试试，可搜索名称、简介或仓库。"),
                    icon = { MochiLucideIcon("search") },
                )
            }

            else -> mochiListSection(key = "modules", header = if (query.isBlank()) T("全部") else T("搜索结果")) {
                modules.forEach { module ->
                    row(key = module.id) {
                        CatalogModuleRow(
                            module = module,
                            release = ui.releases[module.repo],
                            progress = ui.downloading[module.id],
                            file = CatalogDownloadStore.findIn(ui.files, module.id, allIds),
                            refreshing = refreshing,
                            onOpenDetail = { onOpenModule(module) },
                            onRefreshVersion = refresh,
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

/** 分类头卡：大图标 + 标题 + 条目数 + 版本信息状态。 */
@Composable
private fun CategoryHeroCard(
    category: CatalogCategory,
    count: Int,
    versionSummary: String,
    accent: androidx.compose.ui.graphics.Color,
    onAccent: androidx.compose.ui.graphics.Color,
) {
    val scheme = MochiTheme.colorScheme
    MochiListCard {
        Row(
            Modifier.fillMaxWidth().padding(
                horizontal = MochiListDefaults.RowPadding,
                vertical = MochiListDefaults.RowVerticalPadding,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(54.dp)
                    .clip(MochiTheme.shapes.large)
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                MochiLucideIcon(categoryIcon(category.id), size = 28.dp, tint = onAccent)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(category.displayTitle(), style = MochiTheme.textStyles.titleLarge)
                Spacer(Modifier.height(3.dp))
                Text(
                    tf("%s 个软件与模块", count),
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    versionSummary,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.outline,
                )
            }
        }
    }
}

/** 单个模块行：字母头像 + 名称 / 简介 / 元信息在左，下载・刷新・取消按钮在最右；点击行进入详情。 */
@Composable
internal fun CatalogModuleRow(
    module: CatalogModule,
    release: ModuleRelease?,
    progress: DownloadProgress?,
    file: CatalogDownload?,
    refreshing: Boolean,
    onOpenDetail: () -> Unit,
    onRefreshVersion: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpen: (CatalogDownload) -> Unit,
    badge: String? = null,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val version = release?.tag?.takeIf { it.isNotBlank() }
    // 元信息行只放版本 / 大小 / 日期，保持一行放得下（仓库路径交给详情页与搜索匹配）。
    // 注意：mochi Text 在 Ellipsis 且真正触发省略时会整行画不出来，这里统一用默认 Clip。
    val meta = buildList {
        version?.let(::add)
        release?.asset?.let { add(formatBytes(it.size)) }
        release?.publishedAt?.take(10)?.takeIf { it.length == 10 }?.let(::add)
    }.joinToString(" · ")

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
            .padding(
                horizontal = MochiListDefaults.RowPadding,
                vertical = MochiListDefaults.RowVerticalPadding,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModuleAvatar(module.displayName())
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        module.displayName(),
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
                val description = module.displayDescription()
                if (description != null) {
                    Text(
                        description,
                        style = textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                when {
                    meta.isNotBlank() -> Text(
                        meta,
                        style = textStyles.labelSmall,
                        color = scheme.outline,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    release == null -> Text(
                        T("尚未查询版本，先点刷新"),
                        style = textStyles.labelSmall,
                        color = scheme.outline,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (release?.error != null && progress == null && file == null) {
                    Text(
                        release.error,
                        style = textStyles.footnote,
                        color = scheme.error,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            Spacer(Modifier.width(10.dp))
            when {
                progress != null -> MochiButton(onClick = onCancel, style = MochiButtonStyle.Tonal) {
                    Text(T("取消"))
                }
                file != null -> MochiButton(
                    onClick = { onOpen(file) },
                    style = MochiButtonStyle.Tonal,
                ) { Text(T("打开")) }
                release?.ok == true -> MochiButton(
                    onClick = onDownload,
                    style = MochiButtonStyle.Filled,
                ) { Text(T("下载")) }
                else -> MochiButton(
                    onClick = onRefreshVersion,
                    style = MochiButtonStyle.Tonal,
                    enabled = !refreshing,
                ) { Text(if (refreshing) "…" else T("刷新")) }
            }
        }

        if (progress != null) {
            DownloadBlock(progress)
        }
    }
}

@Composable
internal fun DownloadBlock(progress: DownloadProgress) {
    val animated by animateFloatAsState(
        targetValue = progress.fraction.coerceIn(0f, 1f),
        animationSpec = tween(180),
        label = "catalog-download",
    )
    Column(Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (progress.total > 0) {
                MochiProgressRing(progress = animated, size = 22.dp)
            } else {
                MochiActivityIndicator(size = 22.dp)
            }
            Spacer(Modifier.width(10.dp))
            MochiBlurText(
                text = if (progress.total > 0) {
                    tf("%s / %s，%s%%", formatBytes(progress.read), formatBytes(progress.total), (animated * 100).toInt())
                } else {
                    tf("%s 已下载", formatBytes(progress.read))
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

/** 列表里模块的字母头像：取名称首字母放进主题色圆角块，比纯文字列表更有层次。 */
@Composable
internal fun ModuleAvatar(name: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val scheme = MochiTheme.colorScheme
    Box(
        modifier
            .size(size)
            .clip(MochiTheme.shapes.medium)
            .background(scheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.trim().take(1).uppercase(),
            style = MochiTheme.textStyles.titleMedium,
            color = scheme.onPrimaryContainer,
        )
    }
}

/** 分类图标块：统一 38dp 圆角底，用于分类列表。 */
@Composable
internal fun CategoryIconTile(id: String, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Box(
        modifier
            .size(38.dp)
            .clip(MochiTheme.shapes.medium)
            .background(scheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(categoryIcon(id), size = 20.dp, tint = scheme.onSecondaryContainer)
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
        title = T("下载管理"),
        subtitle = tf("%s 个文件，共 %s", ui.files.size, formatBytes(ui.files.sumOf { it.size })),
        navigationIcon = navigationIcon,
    ) {
        mochiListSection(
            key = "files",
            header = T("已下载"),
            footer = T("文件保存在应用私有目录，卸载应用会一起删除；「打开」会以 content:// 临时授权给系统安装器或文件查看器。"),
        ) {
            if (ui.files.isEmpty()) {
                row(key = "empty") {
                    MochiEmptyState(
                        title = T("还没有下载文件"),
                        message = T("去「模块&软件下载」页挑一个软件或模块试试"),
                        icon = { MochiLucideIcon("download") },
                    )
                }
            }
            ui.files.forEach { file ->
                row(key = file.path) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
                    ) {
                        Text(file.name, style = MochiTheme.textStyles.bodyMedium)
                        Text(
                            tf("%s，%s", formatBytes(file.size), formatDateTime(file.modifiedAt)),
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            if (file.sha256 != null) {
                                "SHA-256 ${file.sha256.take(16)}…"
                            } else {
                                T("SHA-256 未知（该文件下载于旧版本）")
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
                                        showToast(T("没有可打开该文件的应用"))
                                    }
                                },
                                style = MochiButtonStyle.Tonal,
                            ) { Text(T("打开")) }
                            MochiButton(
                                onClick = { pendingDelete = file },
                                style = MochiButtonStyle.Tonal,
                            ) { Text(T("删除")) }
                        }
                    }
                }
            }
        }

        if (ui.files.isNotEmpty()) {
            mochiListSection(key = "clear") {
                row(key = "clear-action") {
                    MochiListRow(
                        title = T("清空全部下载"),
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
        title = T("删除这个文件？"),
        message = pendingDelete?.let { tf("%s\n%s\n\n删除后需要重新下载。", it.name, formatBytes(it.size)) },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("删除"),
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
        title = T("清空全部下载？"),
        message = tf("将删除 %s 个文件，共 %s。删除后需要重新下载。", ui.files.size, formatBytes(ui.files.sumOf { it.size })),
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("清空"),
                role = MochiDialogActionRole.Destructive,
                onClick = {
                    confirmClear = false
                    viewModel.clearCatalogFiles()
                },
            ),
        ),
    )
}

internal fun categoryIcon(id: String): String = when (id) {
    "app", "root" -> "layout-grid"
    "zygisk" -> "git-branch"
    "lsposed" -> "box"
    "hide" -> "lock"
    "meta" -> "layers"
    "tee" -> "shield-check"
    "ad" -> "ban"
    else -> "layout-grid"
}
