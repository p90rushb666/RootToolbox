package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.KeyboxDetailState
import dev.mochi.rootbox.KeyboxSecurityState
import dev.mochi.rootbox.core.KeyboxSecurityLevel
import dev.mochi.rootbox.data.KeyboxItem
import dev.mochi.rootbox.data.KeyboxRepository
import dev.mochi.rootbox.data.KeySort
import dev.mochi.rootbox.data.KeyboxStatus
import dev.mochi.rootbox.data.keyboxComparator
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipDefaults
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.MochiBlurVisibility
import ui.feice.mochi.effect.content.MochiBlurTransitions
import ui.feice.mochi.effect.scroll.mochiVelocityBlur
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListLeadingStyle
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
    /** 快速滑动时的逐行运动模糊；默认关，打开后每行会多一层离屏 GPU 模糊。 */
    scrollBlur: Boolean = false,
    onOpenPreview: () -> Unit = {},
    onOpenDetail: (KeyboxItem) -> Unit = {},
    onOpenCompare: (KeyboxItem, KeyboxItem) -> Unit = { _, _ -> },
    onOpenAttestation: (() -> Unit)? = null,
) {
    LaunchedEffect(Unit) { viewModel.ensureKeysLoaded() }
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    // 筛选与排序（4B）：默认排序 = 收藏置顶 + 可用优先 + 最近更新在前。
    var sortMode by remember { mutableStateOf(KeySort.DEFAULT) }
    var sortExpanded by remember { mutableStateOf(false) }
    var filterFavorite by remember { mutableStateOf(false) }
    var filterRkp by remember { mutableStateOf(false) }
    // 安全等级筛选：TEE / StrongBox 互斥切换，再点一次取消。
    var securityFilter by remember { mutableStateOf<KeyboxSecurityLevel?>(null) }
    // 对比模式：在列表里勾选两条有下载来源的密钥后进入对比页。
    var compareMode by remember { mutableStateOf(false) }
    var compareSelected by remember { mutableStateOf(listOf<String>()) }

    // 整页共用一个秒级时钟。这里只持有 State、不读 value：时钟在每条下方的
    // TimedExpiryGauge 自己的重组作用域里读取，否则每秒都会重组整个页面
    // （连带筛选、排序和全部可见行）。
    val expiryClock = produceState(System.currentTimeMillis()) {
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

    val allItems = remember(state.sources) { state.sources.flatMap { it.items } }
    val usableCount = remember(allItems) { allItems.count { it.usable } }
    val favorites = state.keyboxFavorites
    val clearFiltersAndQuery: () -> Unit = {
        filterFavorite = false
        filterRkp = false
        securityFilter = null
        query = ""
    }
    val hasActiveFilters = filterFavorite || filterRkp || securityFilter != null
    val trimmedQuery = query.trim()
    // 不筛安全等级时不把后台逐条补全的 map 作为 remember key，避免每解析一条就重扫整份列表。
    val securityFilterMap = if (securityFilter == null) null else state.keyboxSecurity
    // 筛选与排序只跟数据、搜索词和筛选选项有关，缓存起来：
    // 勾选对比、展开菜单、每秒倒计时等引起的重组不再重扫、重排整份列表。
    val rowsBySource = remember(
        state.sources, state.showArchived, favorites, filterFavorite, filterRkp, securityFilter, securityFilterMap, sortMode, trimmedQuery,
    ) {
        val comparator = keyboxComparator(sortMode, favorites)
        state.sources.associate { source ->
            val visible = source.items
                .asSequence()
                .filter { state.showArchived || it.usable }
                .filter { (!filterFavorite || it.favoriteKey in favorites) && (!filterRkp || it.isRkp) }
                .filter {
                    securityFilter == null ||
                        (securityFilterMap?.get(it.favoriteKey) as? KeyboxSecurityState.Resolved)?.level == securityFilter
                }
                .filter { item ->
                    trimmedQuery.isEmpty() ||
                        item.name.contains(trimmedQuery, ignoreCase = true) ||
                        item.uid.contains(trimmedQuery, ignoreCase = true) ||
                        item.sha256.orEmpty().contains(trimmedQuery, ignoreCase = true) ||
                        item.rkpBrand?.name.orEmpty().contains(trimmedQuery, ignoreCase = true) ||
                        item.detail.contains(trimmedQuery, ignoreCase = true)
                }
                .sortedWith(comparator)
                .toList()
            source.sourceId to visible
        }
    }
    // 全局是否还有可见条目：筛选 / 搜索一个都没命中时只显示一块空态，而不是每个来源各一块。
    val anyVisible = rowsBySource.values.any { it.isNotEmpty() }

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

    MochiLazyLargeTitleScaffold(
        title = T("密钥库"),
        subtitle = if (state.keysLoading) {
            if (state.keysTotal > 0) {
                tf("加载中 %s/%s", state.keysReady, state.keysTotal)
            } else {
                tf("获取中 %s/%s", state.refreshDone, state.refreshTotal.coerceAtLeast(1))
            }
        } else {
            tf("可用 %s · 共 %s", usableCount, allItems.size)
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
                ) { MochiLucideIcon("paperclip", contentDescription = T("从本地导入 keybox.xml")) }
                MochiBarGroupItem(
                    // 加载中保持 enabled：禁用态会让进度环变淡；loadKeys 本身会忽略重入。
                    onClick = { if (!state.keysLoading) viewModel.loadKeys() },
                    navId = "keys.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(state.keysLoading, T("刷新密钥库")) }
            }
        },
        searchBar = {
            MochiSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = T("搜索文件名、品牌、SHA-256 或特征"),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        listState = listState,
    ) {
        item(key = "mode") {
            MochiSegmentedControl(
                selectedIndex = if (state.showArchived) 1 else 0,
                onSelect = { index ->
                    val wantArchived = index == 1
                    if (wantArchived != state.showArchived) viewModel.toggleArchived()
                },
                items = persistentListOf(T("可用"), T("全部")),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ---- 排序与筛选工具条：官方下拉排序按钮 + 可组合的筛选胶囊 ----
        item(key = "tools") {
            val chipColors = MochiChipDefaults.colors()
            val sortColors = if (sortMode == KeySort.DEFAULT) {
                MochiDropdownDefaults.dropdownColors(
                    buttonColor = chipColors.container,
                    buttonContentColor = chipColors.content,
                )
            } else {
                MochiDropdownDefaults.dropdownColors(
                    buttonColor = chipColors.selectedContainer,
                    buttonContentColor = chipColors.selectedContent,
                )
            }
            val sortItems = remember {
                KeySort.entries.map { MochiItem(label = it.label) }.toPersistentList()
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MochiChipGroup {
                    MochiDropdown(
                        expanded = sortExpanded,
                        onExpandedChange = { sortExpanded = it },
                        items = sortItems,
                        onItemClick = { index -> sortMode = KeySort.entries[index] },
                        selectedIndex = KeySort.entries.indexOf(sortMode),
                        colors = sortColors,
                        buttonPadding = PaddingValues(horizontal = 14.dp),
                        buttonMinHeight = MochiChipDefaults.Height,
                    ) {
                        MochiLucideIcon("arrow-up-down", size = 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = sortMode.label,
                            maxLines = 1,
                            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Medium),
                        )
                        Spacer(Modifier.width(4.dp))
                        MochiLucideIcon(
                            "chevron-down",
                            size = 14.dp,
                            modifier = Modifier.rotate(if (sortExpanded) 180f else 0f),
                        )
                    }
                    MochiChip(
                        label = if (compareMode) tf("对比 %s/2", compareSelected.size) else T("对比"),
                        selected = compareMode,
                        onClick = {
                            compareMode = !compareMode
                            compareSelected = emptyList()
                        },
                    )
                    MochiChip(
                        label = T("仅收藏"),
                        selected = filterFavorite,
                        onClick = { filterFavorite = !filterFavorite },
                    )
                    MochiChip(
                        label = T("仅 RKP"),
                        selected = filterRkp,
                        onClick = { filterRkp = !filterRkp },
                    )
                }
                // 安全等级需要单独一行，避免把排序、对比、收藏和 RKP 筛选挤出屏幕。
                MochiChipGroup {
                    MochiChip(
                        label = "TEE",
                        selected = securityFilter == KeyboxSecurityLevel.TEE,
                        onClick = {
                            securityFilter = if (securityFilter == KeyboxSecurityLevel.TEE) null else KeyboxSecurityLevel.TEE
                        },
                    )
                    MochiChip(
                        label = "StrongBox",
                        selected = securityFilter == KeyboxSecurityLevel.STRONGBOX,
                        onClick = {
                            securityFilter = if (securityFilter == KeyboxSecurityLevel.STRONGBOX) null else KeyboxSecurityLevel.STRONGBOX
                        },
                    )
                }
            }
        }

        // ---- 对比模式提示条：选满两条后可开始对比（模糊出现） ----
        if (compareMode) {
            item(key = "compare-bar") {
                MochiBlurVisibility(visible = true, modifier = Modifier.fillMaxWidth()) {
                MochiListCard {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
                    ) {
                        MochiBlurText(
                            text = tf("选择两条密钥进行对比（%s/2）", compareSelected.size),
                            style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            T("选两条有下载来源的条目，逐项对比 DeviceID、证书、到期与预配字段。"),
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MochiButton(
                                onClick = {
                                    val a = allItems.firstOrNull { it.uid == compareSelected.getOrNull(0) }
                                    val b = allItems.firstOrNull { it.uid == compareSelected.getOrNull(1) }
                                    if (a != null && b != null) {
                                        compareMode = false
                                        compareSelected = emptyList()
                                        onOpenCompare(a, b)
                                    }
                                },
                                style = MochiButtonStyle.Filled,
                                enabled = compareSelected.size == 2,
                                modifier = Modifier.weight(1f),
                            ) { Text(T("开始对比")) }
                            MochiButton(
                                onClick = {
                                    compareMode = false
                                    compareSelected = emptyList()
                                },
                                style = MochiButtonStyle.Tonal,
                                modifier = Modifier.weight(1f),
                            ) { Text(T("退出对比")) }
                        }
                    }
                }
            }
            }
        }

        val hasFailure = state.sources.any { it.error != null }
        if (hasFailure && !state.keysLoading) {
            item(key = "retry") {
                MochiListCard {
                    MochiListButton(
                        text = T("重新拉取失败的来源"),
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
                        tf("已加载完成 %s / %s", ready, total)
                    } else {
                        tf("正在获取密钥来源 %s/%s", state.refreshDone, state.refreshTotal.coerceAtLeast(1))
                    }
                    val hint = if (total > 0) T("正在解析机型来源与安全等级") else T("正在拉取密钥列表…")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MochiActivityIndicator(size = 32.dp)
                        Spacer(Modifier.height(16.dp))
                        MochiBlurText(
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
                InstallCard(
                    install = install,
                    onDismiss = { viewModel.dismissInstall() },
                    onOpenAttestation = onOpenAttestation,
                )
            }
        }

        val globallyEmpty = !anyVisible && !state.keysLoading && allItems.isNotEmpty()
        if (globallyEmpty) {
            item(key = "empty-all") {
                MochiEmptyState(
                    title = if (query.isNotBlank()) T("没有匹配的密钥") else T("没有符合条件的密钥"),
                    message = T("换个关键词或筛选条件试试"),
                    icon = { MochiLucideIcon("key") },
                    action = {
                        MochiButton(
                            onClick = clearFiltersAndQuery,
                            style = MochiButtonStyle.Tonal,
                        ) { Text(T("清除搜索与筛选")) }
                    },
                )
            }
        } else {
            state.sources.forEach { source ->
                val q = trimmedQuery
                val visibleRows = rowsBySource[source.sourceId].orEmpty()

                mochiListSection(
                    key = "source-${source.sourceId}",
                    header = tf("%s（%s）", source.sourceTitle, visibleRows.size),
                    footer = when (source.sourceId) {
                        KeyboxRepository.KOWX712_ID -> T("下载接口需人机验证；点条目可在详情页用浏览器打开。")
                        else -> T("点条目先下载校验，完成自动进详情；确认后才写入并自动备份。")
                    },
                ) {
                    if (source.error != null) {
                        row(key = "error") {
                            MochiListRow(
                                title = T("拉取失败"),
                                subtitle = source.error,
                                destructive = true,
                                leading = { MochiLucideIcon("circle-exclamation-point") },
                            )
                        }
                    } else if (visibleRows.isEmpty()) {
                        row(key = "empty") {
                            MochiEmptyState(
                                title = when {
                                    q.isNotBlank() -> T("没有匹配的密钥")
                                    hasActiveFilters -> T("没有符合条件的密钥")
                                    state.showArchived -> T("暂无条目")
                                    else -> T("没有可用密钥")
                                },
                                message = when {
                                    q.isNotBlank() -> T("换个关键词试试，或清除搜索")
                                    hasActiveFilters -> T("换个关键词或筛选条件试试")
                                    state.showArchived -> T("该来源这次没有返回任何条目")
                                    else -> T("切到「全部」可以看到已过期与已吊销的归档")
                                },
                                icon = { MochiLucideIcon("key") },
                                action = {
                                    if (q.isNotBlank() || hasActiveFilters) {
                                        MochiButton(
                                            onClick = clearFiltersAndQuery,
                                            style = MochiButtonStyle.Tonal,
                                        ) { Text(T("清除搜索与筛选")) }
                                    } else {
                                        MochiButton(
                                            onClick = { viewModel.loadKeys() },
                                            style = MochiButtonStyle.Tonal,
                                        ) { Text(T("重新拉取")) }
                                    }
                                },
                            )
                        }
                    } else {
                        rows(visibleRows, key = { it.uid }) { entry ->
                            val brand = entry.rkpBrand
                            // 两行日期格式化比组合本身还贵，按字段记住，重组时不再重复解析。
                            val subtitle = remember(entry.updatedAt, entry.expiresAt) { subtitleOf(entry) }
                            // 机型品牌胶囊与状态胶囊（Strong / 有效 / 已过期 / 已吊销）放在同一行并排对齐。
                            val titleTrailing: (@Composable () -> Unit) = {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (brand != null) RkpBrandPill(brand = brand, compact = true)
                                    StatusChip(entry)
                                }
                            }
                            val detailState = state.keyboxDetails[entry.uid]
                            val securityState = state.keyboxSecurity[entry.favoriteKey]
                            val isFavorite = entry.favoriteKey in favorites
                            val selectable = entry.downloadUrl != null
                            val checked = entry.uid in compareSelected
                            // 图标颜色跟随机型（RKP 品牌）固定品牌色，不随主题变化；非 RKP 用固定中性灰蓝。
                            val iconAccent = brand?.let { Color(it.color) } ?: Color(0xFF6C7A86)
                            val tileContainer = iconAccent.copy(alpha = 0.16f)
                            val tileContent = iconAccent
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        // 逐行 GPU 模糊（每行一层离屏 RenderEffect）是滑动时最大的绘制开销，
                                        // 默认不挂；在「外观与主题 → 材质」里打开后才恢复快速滑动的拖影。
                                        if (scrollBlur) {
                                            Modifier.mochiVelocityBlur(
                                                state = listState,
                                                maxBlur = 5.dp,
                                                deadZoneVelocity = 1200.dp,
                                                fullBlurVelocity = 4200.dp,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                MochiListRow(
                                    title = entry.name,
                                    subtitle = subtitle,
                                    leading = {
                                        // B 方案：圆形环徽章——柔机型品牌色圆底 + 细品牌色描边环 + 加粗钥匙图标
                                        Box(
                                            // 图标不会超出 38dp，圆形底和描边自己按 CircleShape 绘制，
                                            // 去掉 clip 省一层每行的裁剪图层。
                                            Modifier
                                                .size(38.dp)
                                                .background(tileContainer, CircleShape)
                                                .border(1.8.dp, tileContent.copy(alpha = 0.5f), CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            MochiLucideIcon(
                                                "key",
                                                style = MochiIconStyle.Filled,
                                                tint = tileContent,
                                                size = 19.dp,
                                            )
                                        }
                                    },
                                    leadingStyle = MochiListLeadingStyle.Tile,
                                    leadingSize = 38.dp,
                                    titleTrailing = titleTrailing,
                                    checked = compareMode && checked,
                                    enabled = !compareMode || selectable,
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
                                                        text = T("下载失败，点此重试"),
                                                        style = MochiTheme.textStyles.labelSmall,
                                                        color = MochiTheme.colorScheme.error,
                                                    )
                                                }
                                                else -> Unit
                                            }
                                            // 安全等级（仅 evoker）紧挨收藏星标左侧；对比模式没有收藏按钮，不占位。
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                if (!compareMode && entry.sourceId == KeyboxRepository.EVOKER_ID) {
                                                    when (securityState) {
                                                        KeyboxSecurityState.Loading -> {
                                                            MochiActivityIndicator(size = 14.dp)
                                                        }
                                                        is KeyboxSecurityState.Resolved -> {
                                                            KeyboxSecurityBadge(level = securityState.level)
                                                        }
                                                        null -> Unit
                                                    }
                                                }
                                                if (!compareMode) {
                                                    KeyboxStarButton(
                                                        selected = isFavorite,
                                                        onToggle = { viewModel.toggleKeyboxFavorite(entry) },
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    onClick = {
                                        if (compareMode) {
                                            if (!selectable) {
                                                showToast(T("该来源没有可下载文件，不能参与对比"))
                                            } else if (checked) {
                                                compareSelected = compareSelected - entry.uid
                                            } else if (compareSelected.size >= 2) {
                                                showToast(T("最多选择两条，先取消一条"))
                                            } else {
                                                compareSelected = compareSelected + entry.uid
                                            }
                                        } else {
                                            openDetail(entry)
                                        }
                                    },
                                )
                                entry.expiresAt?.let { expiry ->
                                    TimedExpiryGauge(
                                        expiresAt = expiry,
                                        clock = expiryClock,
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

/** 订阅整页秒级时钟的到期长条：只在自身重组作用域里读时钟，避免整页每秒重组。 */
@Composable
private fun TimedExpiryGauge(expiresAt: Long, clock: State<Long>, modifier: Modifier = Modifier) {
    ExpiryGauge(expiresAt = expiresAt, nowMs = clock.value, modifier = modifier)
}

private fun subtitleOf(item: KeyboxItem): String {
    val updated = item.updatedAt?.let { formatDateTime(it) } ?: T("更新时间未知")
    val expires = item.expiresAt?.let { tf("%s 到期", formatDate(it)) }
    return if (expires != null) "$updated\n$expires" else updated
}

@Composable
private fun KeyboxSecurityBadge(level: KeyboxSecurityLevel?) {
    val scheme = MochiTheme.colorScheme
    val container = when (level) {
        KeyboxSecurityLevel.TEE -> scheme.tertiaryContainer
        KeyboxSecurityLevel.STRONGBOX -> scheme.secondaryContainer
        null -> scheme.surfaceVariant
    }
    val content = when (level) {
        KeyboxSecurityLevel.TEE -> scheme.onTertiaryContainer
        KeyboxSecurityLevel.STRONGBOX -> scheme.onSecondaryContainer
        null -> scheme.onSurfaceVariant
    }
    StatusPill(
        text = level?.label ?: T("未识别"),
        containerColor = container,
        contentColor = content,
        compact = true,
    )
}
