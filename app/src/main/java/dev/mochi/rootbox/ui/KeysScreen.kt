package dev.mochi.rootbox.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.KeyboxDetailState
import dev.mochi.rootbox.data.KeyboxItem
import dev.mochi.rootbox.data.KeyboxRepository
import dev.mochi.rootbox.data.KeyboxStatus
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun KeysScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: (@Composable () -> Unit)?,
    showToast: (String) -> Unit,
    openBrowser: (String) -> Boolean,
    showGreenBadge: Boolean = true,
    onOpenPreview: () -> Unit = {},
    onOpenDetail: (KeyboxItem) -> Unit = {},
) {
    LaunchedEffect(Unit) { viewModel.ensureKeysLoaded() }
    val listState = rememberLazyListState()
    val canScroll = listState.canScrollForward || listState.canScrollBackward
    val libraryRefresh: (suspend () -> Unit)? = if (canScroll) ({ viewModel.refreshKeys() }) else null

    var query by remember { mutableStateOf("") }
    // 整页只起一个秒级时钟：到期时间轴倒计时共用，避免每条各起一个计时器。
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }

    // 本地导入：选一个 xml，同样先进预览页，不直接写。
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.prepareLocalImport(uri) }

    // 本地导入生成预览后跳到预览页（只跳一次，避免重组重复 push）。
    // 只有 sourceItemUid == null 的本地导入预览需要跳转；详情页点「安装」生成的预览
    // 由详情页自己的确认弹窗处理，且 KeysScreen 会留在导航栈里继续组合，不能在这里再 push。
    var previewOpened by remember { mutableStateOf(false) }
    LaunchedEffect(state.preview) {
        val preview = state.preview
        if (preview != null && preview.sourceItemUid == null && !previewOpened) {
            previewOpened = true
            onOpenPreview()
        } else if (preview == null) {
            previewOpened = false
        }
    }

    val allItems = state.allItems
    val usableCount = allItems.count { it.usable }

    // 点击条目后先在列表行内预下载（解析完成才进入详情页）；这里记住正在等待的条目 uid。
    var pendingOpenUid by remember { mutableStateOf<String?>(null) }
    val openDetail: (KeyboxItem) -> Unit = { entry ->
        when {
            // 无直链来源（kowx712 需人机验证）：无法预下载，直接进详情页看索引信息 + 浏览器下载。
            entry.downloadUrl == null -> {
                viewModel.loadKeyboxDetail(entry)
                onOpenDetail(entry)
            }
            state.keyboxDetails[entry.uid] is KeyboxDetailState.Ready -> onOpenDetail(entry)
            else -> {
                pendingOpenUid = entry.uid
                viewModel.loadKeyboxDetail(entry)
            }
        }
    }
    LaunchedEffect(state.keyboxDetails, pendingOpenUid) {
        val uid = pendingOpenUid ?: return@LaunchedEffect
        when (state.keyboxDetails[uid]) {
            is KeyboxDetailState.Ready -> {
                pendingOpenUid = null
                state.allItems.firstOrNull { it.uid == uid }?.let(onOpenDetail)
            }
            // 失败：留在列表，行内显示「下载失败，点此重试」，点击同一行即可重试。
            is KeyboxDetailState.Error -> pendingOpenUid = null
            else -> Unit
        }
    }

    ShortContentPullRefresh(
        enabled = !canScroll,
        refreshing = state.keysLoading,
        onRefresh = { viewModel.refreshKeys() },
    ) {
    MochiLazyLargeTitleScaffold(
        title = "密钥库",
        subtitle = if (state.keysLoading) {
            if (state.keysTotal > 0) {
                "正在加载 ${state.keysReady}/${state.keysTotal} 条密钥…"
            } else {
                "正在获取密钥来源 ${state.refreshDone}/${state.refreshTotal.coerceAtLeast(1)}"
            }
        } else {
            "可用 $usableCount 条，共 ${allItems.size} 条"
        },
        navigationIcon = navigationIcon,
        actions = {
            // 组内必须用 MochiBarGroupItem：它与胶囊共用同一块栏玻璃；
            // 之前放 MochiBarIconButton 会各自再画一层玻璃，叠在一起出现重影。
            MochiBarGroup(navId = "keys.actions") {
                MochiBarGroupItem(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    navId = "keys.import",
                    contentKey = "import",
                ) { MochiLucideIcon("paperclip", contentDescription = "从本地导入 keybox.xml") }
                MochiBarGroupItem(
                    // 加载中保持 enabled：禁用态会让进度环变淡；loadKeys 本身会忽略重入。
                    onClick = { if (!state.keysLoading) viewModel.loadKeys() },
                    navId = "keys.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(state.keysLoading, "刷新密钥库") }
            }
        },
        searchBar = {
            MochiSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索文件名、品牌、SHA-256 或特征",
                modifier = Modifier.fillMaxWidth(),
            )
        },
        onRefresh = libraryRefresh,
        listState = listState,
    ) {
        item(key = "mode") {
            MochiSegmentedControl(
                selectedIndex = if (state.showArchived) 1 else 0,
                onSelect = { index ->
                    val wantArchived = index == 1
                    if (wantArchived != state.showArchived) viewModel.toggleArchived()
                },
                items = persistentListOf("可用", "全部"),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val hasFailure = state.sources.any { it.error != null }
        if (hasFailure && !state.keysLoading) {
            item(key = "retry") {
                MochiListCard {
                    MochiListButton(
                        text = "重新拉取失败的来源",
                        onClick = { viewModel.loadKeys() },
                    )
                }
            }
        }

        // 首次加载（冷启动后第一次进密钥库）整块显示加载动画，等列表与全部机型来源都就绪再揭晓；
        // 之后的刷新保留旧列表，新数据全部就绪后由 ViewModel 一次性替换。
        if (!state.keysLoadedOnce) {
            item(key = "loading") {
                MochiListCard {
                    val total = state.keysTotal
                    val ready = state.keysReady.coerceAtMost(total)
                    val progressText = if (total > 0) {
                        "已加载完成 $ready / $total"
                    } else {
                        "正在获取密钥来源 ${state.refreshDone}/${state.refreshTotal.coerceAtLeast(1)}"
                    }
                    val hint = if (total > 0) "正在解析机型来源，全部就绪后显示密钥" else "正在拉取密钥列表…"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MochiActivityIndicator(size = 32.dp)
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = progressText,
                            style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = hint,
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        val install = state.install
        if (install != null) {
            item(key = "install") {
                MochiListCard {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                    ) {
                        Text(install.name, style = MochiTheme.textStyles.bodyLarge)
                        Spacer(Modifier.height(4.dp))
                        Text(install.phase, style = MochiTheme.textStyles.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        MochiProgressBar(install.fraction)
                        val result = install.result
                        if (result != null) {
                            Spacer(Modifier.height(14.dp))
                            Text(result.title, style = MochiTheme.textStyles.bodyLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                result.detail,
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!install.running) {
                            Spacer(Modifier.height(14.dp))
                            MochiButton(
                                onClick = { viewModel.dismissInstall() },
                                style = MochiButtonStyle.Tonal,
                            ) { Text("关闭") }
                        }
                    }
                }
            }
        }

        state.sources.forEach { source ->
            val q = query.trim()
            val visibleRows = allItems
                .filter { it.sourceId == source.sourceId }
                .filter { state.showArchived || it.usable }
                .filter {
                    q.isBlank() ||
                        it.name.contains(q, ignoreCase = true) ||
                        it.uid.contains(q, ignoreCase = true) ||
                        it.sha256.orEmpty().contains(q, ignoreCase = true) ||
                        it.rkpBrand?.name.orEmpty().contains(q, ignoreCase = true) ||
                        it.detail.contains(q, ignoreCase = true)
                }
                .sortedWith(compareByDescending<KeyboxItem> { it.usable }.thenByDescending { it.updatedAt ?: 0L })

            mochiListSection(
                key = "source-${source.sourceId}",
                header = "${source.sourceTitle}（${visibleRows.size}）",
                footer = when (source.sourceId) {
                    KeyboxRepository.KOWX712_ID -> "该来源的下载接口需要 Cloudflare 人机验证，点条目在详情页可跳转浏览器下载。"
                    else -> "点条目先看预览，确认后才写入；替换前会自动备份原文件。"
                },
            ) {
                if (source.error != null) {
                    row(key = "error") {
                        MochiListRow(
                            title = "拉取失败",
                            subtitle = source.error,
                            destructive = true,
                            leading = { MochiLucideIcon("circle-exclamation-point") },
                        )
                    }
                } else if (visibleRows.isEmpty()) {
                    row(key = "empty") {
                        MochiEmptyState(
                            title = when {
                                q.isNotBlank() -> "没有匹配的密钥"
                                state.showArchived -> "暂无条目"
                                else -> "没有可用密钥"
                            },
                            message = when {
                                q.isNotBlank() -> "换个关键词试试，或清除搜索"
                                state.showArchived -> "该来源这次没有返回任何条目"
                                else -> "切到「全部」可以看到已过期与已吊销的归档"
                            },
                            icon = { MochiLucideIcon("key") },
                            action = {
                                if (q.isNotBlank()) {
                                    MochiButton(
                                        onClick = { query = "" },
                                        style = MochiButtonStyle.Tonal,
                                    ) { Text("清除搜索") }
                                } else {
                                    MochiButton(
                                        onClick = { viewModel.loadKeys() },
                                        style = MochiButtonStyle.Tonal,
                                    ) { Text("重新拉取") }
                                }
                            },
                        )
                    }
                } else {
                    rows(visibleRows, key = { it.uid }) { entry ->
                        // 颜色必须在 Composable 上下文里先算好：drawWithContent 的 lambda 不是 @Composable
                        val barColor = statusBarColor(entry)
                        val brand = entry.rkpBrand
                        val brandTrailing: (@Composable () -> Unit)? = if (brand != null) {
                            { RkpBrandPill(brand = brand, compact = true) }
                        } else {
                            null
                        }
                        val detailState = state.keyboxDetails[entry.uid]
                        Column(Modifier.fillMaxWidth()) {
                            MochiListRow(
                                title = entry.name,
                                subtitle = subtitleOf(entry),
                                modifier = Modifier.drawWithContent {
                                    drawContent()
                                    // 左缘 3dp 状态色条：比彩色胶囊安静，也更容易一眼扫读
                                    drawRect(
                                        color = barColor,
                                        size = Size(3.dp.toPx(), size.height),
                                    )
                                },
                                leading = { MochiLucideIcon("key") },
                                titleTrailing = brandTrailing,
                                status = {
                                    // 预下载加载动画放在 Strong / 三绿 胶囊上方；失败时同一位置显示重试提示。
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        when (detailState) {
                                            is KeyboxDetailState.Loading -> {
                                                MochiActivityIndicator(size = 16.dp)
                                            }
                                            is KeyboxDetailState.Error -> {
                                                Text(
                                                    text = "下载失败，点此重试",
                                                    style = MochiTheme.textStyles.labelSmall,
                                                    color = MochiTheme.colorScheme.error,
                                                    maxLines = 1,
                                                )
                                            }
                                            else -> Unit
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (showGreenBadge) GreenChip(entry.green)
                                            StatusChip(entry)
                                        }
                                    }
                                },
                                onClick = { openDetail(entry) },
                            )
                            entry.expiresAt?.let { expiry ->
                                ExpiryGauge(
                                    expiresAt = expiry,
                                    nowMs = nowMs,
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .padding(bottom = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

    }
    }
}

private fun subtitleOf(item: KeyboxItem): String {
    val updated = item.updatedAt?.let { "${formatDateTime(it)} 更新" } ?: "更新时间未知"
    val expires = item.expiresAt?.let { "${formatDate(it)} 到期" }
    return if (expires != null) "$updated，$expires" else updated
}

/** 状态色条颜色：吊销/过期用错误色，可用用主题色，未知用描边色。 */
@Composable
private fun statusBarColor(item: KeyboxItem): Color {
    val scheme = MochiTheme.colorScheme
    return when (item.status) {
        KeyboxStatus.REVOKED -> scheme.error
        KeyboxStatus.EXPIRED -> scheme.error.copy(alpha = 0.65f)
        KeyboxStatus.USABLE -> scheme.primary
        else -> scheme.outline.copy(alpha = 0.45f)
    }
}
