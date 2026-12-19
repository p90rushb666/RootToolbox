package dev.mochi.rootbox.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.KeyboxDetailState
import dev.mochi.rootbox.core.KeyboxCertInfo
import dev.mochi.rootbox.core.KeyboxCertRole
import dev.mochi.rootbox.core.KeyboxDetail
import dev.mochi.rootbox.core.KeyboxMeta
import dev.mochi.rootbox.core.RkpBrand
import dev.mochi.rootbox.core.RkpBrandCatalog
import dev.mochi.rootbox.core.RkpProvisioningInfo
import dev.mochi.rootbox.core.RkpExtension
import dev.mochi.rootbox.data.GreenRating
import dev.mochi.rootbox.data.InstallPreview
import dev.mochi.rootbox.data.KeyboxItem
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 密钥详情页（精简版）：只保留用户真正关心的内容。
 *
 * 顺序：概览（名称/状态/品牌/到期时间轴 + 安装·分享·保存）→ 密钥信息（三绿、到期、更新时间、
 * 来源、SHA-256）→ 预配信息（设备来源、预配时解锁状态、补丁日期、近 30 天签发次数、签发服务）
 * → 底部默认收起的「证书链与更多信息」（含复制详情报告）。
 *
 * 文件在用户点击列表条目时已经预下载并解析完成（见 KeysScreen），这里直接使用缓存字节；
 * 无直链来源（kowx712）进入本页时状态为 Unavailable，只展示索引字段并引导去浏览器下载。
 */
@Composable
fun KeyboxDetailScreen(
    item: KeyboxItem,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
    openBrowser: (String) -> Boolean,
    showGreenBadge: Boolean = true,
    requireCredential: Boolean = true,
    onCompareWithDevice: () -> Unit = {},
) {
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    val detailState = state.keyboxDetails[item.uid]
    val ready = detailState as? KeyboxDetailState.Ready
    val detail = ready?.detail
    val meta = detail?.meta
    val rkp = detail?.rkp
    // 品牌优先用证书里解析出的厂商（可能比索引更全），没有再用索引补查结果。
    val brand: RkpBrand? = remember(rkp, item.rkpBrand) {
        RkpBrandCatalog.resolve(rkp?.manufacturer) ?: item.rkpBrand
    }
    val sha256 = item.sha256 ?: meta?.sha256

    // 进入页面时通常已经就绪（点击列表时预下载完成）；直接进入（如 kowx）在这里也不会重复请求。
    LaunchedEffect(item.uid) { viewModel.loadKeyboxDetail(item) }

    // 到期倒计时按秒刷新。
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }

    // 底部「证书链与更多信息」展开状态与各证书展开状态。
    var showMore by remember(item.uid) { mutableStateOf(false) }
    val expandedCerts = remember(item.uid) { mutableStateMapOf<Int, Boolean>() }
    LaunchedEffect(detail?.certs) {
        val certs = detail?.certs ?: return@LaunchedEffect
        val hasLeaf = certs.any { it.role == KeyboxCertRole.LEAF }
        certs.forEach { cert ->
            if (expandedCerts[cert.index] == null) {
                expandedCerts[cert.index] = if (hasLeaf) {
                    cert.role == KeyboxCertRole.LEAF
                } else {
                    cert.index == certs.first().index
                }
            }
        }
    }

    val copyText: (String, String) -> Unit = { text, label ->
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("RootToolbox", text))
        showToast("已复制$label")
    }

    // ---- 分享：把原始字节以官网文件名写到私有导出目录，再通过 FileProvider 交给系统分享面板 ----
    val shareKeybox: () -> Unit = {
        val bytes = ready?.bytes
        if (bytes == null) {
            showToast("文件尚未下载完成")
        } else {
            val ok = runCatching {
                val dir = File(context.filesDir, "keybox-exports").apply { mkdirs() }
                val file = File(dir, sanitizeShareName(item.name))
                file.writeBytes(bytes)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/xml"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(
                    Intent.createChooser(intent, "分享 keybox").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
            if (!ok) showToast("没有可分享的应用")
        }
    }

    val detailLoading = detailState is KeyboxDetailState.Loading
    val previewing = state.previewLoading || state.install?.running == true

    // 详情页点「安装」生成的校验预览（只认当前条目的预览）。
    val pendingPreview = state.preview?.takeIf { it.sourceItemUid == item.uid }

    // 设备凭据校验成功后直接写入（与安装预览页同一套流程）。
    val credentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.confirmPreview()
        } else {
            showToast("未通过设备凭据校验，已取消写入")
        }
    }

    fun requestInstall() {
        if (!requireCredential) {
            viewModel.confirmPreview()
            return
        }
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard == null || !keyguard.isDeviceSecure) {
            showToast("设备未设置锁屏，已跳过凭据校验")
            viewModel.confirmPreview()
            return
        }
        @Suppress("DEPRECATION")
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            "确认替换 keybox.xml",
            "即将修改 /data/adb 下的文件",
        )
        if (intent == null) {
            viewModel.confirmPreview()
        } else {
            runCatching { credentialLauncher.launch(intent) }
                .onFailure { showToast("无法打开凭据校验，已取消") }
        }
    }

    MochiLazyCompactTitleScaffold(
        title = item.name,
        subtitle = item.sourceTitle,
        navigationIcon = navigationIcon,
        actions = {
            val isFavorite = item.favoriteKey in state.keyboxFavorites
            MochiBarGroup(navId = "keybox.detail.actions") {
                MochiBarGroupItem(
                    onClick = { viewModel.toggleKeyboxFavorite(item) },
                    navId = "keybox.detail.favorite",
                    contentKey = "favorite",
                ) {
                    MochiLucideIcon(
                        "star",
                        style = if (isFavorite) MochiIconStyle.Filled else MochiIconStyle.Outline,
                        tint = if (isFavorite) Color(0xFFF5A623) else MochiTheme.colorScheme.onSurface,
                        contentDescription = if (isFavorite) "取消收藏" else "收藏",
                    )
                }
                MochiBarGroupItem(
                    onClick = {
                        if (detailLoading) {
                            showToast("正在解析，请稍候")
                        } else {
                            viewModel.loadKeyboxDetail(item, force = true)
                        }
                    },
                    navId = "keybox.detail.refresh",
                    contentKey = "refresh",
                ) { BarRefreshGlyph(detailLoading, "重新读取") }
            }
        },
    ) {
        // ---- 概览与操作 ----
        item(key = "hero") {
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(MochiTheme.shapes.large)
                                .background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            MochiLucideIcon("key", tint = scheme.onPrimaryContainer)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.name,
                                    style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (brand != null) {
                                    Spacer(Modifier.width(8.dp))
                                    RkpBrandPill(brand = brand)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusChip(item)
                                if (showGreenBadge) GreenChip(item.green)
                            }
                        }
                    }
                    item.expiresAt?.let { expiresAt ->
                        Spacer(Modifier.height(14.dp))
                        ExpiryGauge(expiresAt = expiresAt, nowMs = nowMs)
                    }
                    Spacer(Modifier.height(16.dp))
                    if (item.downloadUrl == null) {
                        // 无直链来源：应用内无法下载，只能去浏览器完成人机验证。
                        MochiButton(
                            onClick = {
                                if (openBrowser(item.sourcePageUrl)) {
                                    showToast("已打开浏览器，通过验证后请手动下载")
                                } else {
                                    showToast("没有可打开链接的应用")
                                }
                            },
                            style = MochiButtonStyle.Filled,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("浏览器打开下载") }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MochiButton(
                                onClick = { viewModel.prepareInstallFromCache(item) },
                                style = MochiButtonStyle.Filled,
                                enabled = ready != null && !previewing,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (previewing) {
                                    MochiActivityIndicator(size = 16.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (ready == null) "待下载" else "安装")
                            }
                            MochiButton(
                                onClick = shareKeybox,
                                style = MochiButtonStyle.Tonal,
                                enabled = ready != null,
                                modifier = Modifier.weight(1f),
                            ) { Text("分享") }
                        }
                        Spacer(Modifier.height(10.dp))
                        MochiButton(
                            onClick = { viewModel.saveKeyboxToDownloads(item) },
                            style = MochiButtonStyle.Tonal,
                            enabled = ready != null,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("保存到 Download") }
                    }
                }
            }
        }

        // ---- 安装进行中 / 结果卡片（确认后写入过程与结果都留在当前页；只显示当前条目的任务）----
        val install = state.install?.takeIf { it.uid == item.uid }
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
                                color = scheme.onSurfaceVariant,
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

        // ---- 密钥信息（按用户关心的顺序）----
        mochiListSection(
            key = "key-info",
            header = "密钥信息",
        ) {
            row(key = "green") {
                MochiListRow(
                    title = "能否过三绿",
                    value = greenVerdict(item.green),
                    subtitle = item.greenDetail,
                )
            }
            row(key = "expiry") {
                MochiListRow(
                    title = "最早到期",
                    value = formatDate(item.expiresAt ?: meta?.earliestExpiry),
                    subtitle = expirySummary(item.expiresAt ?: meta?.earliestExpiry, nowMs),
                )
            }
            row(key = "updated") {
                MochiListRow(
                    title = "更新时间",
                    value = formatDateTime(item.updatedAt),
                    subtitle = relativeTime(item.updatedAt),
                )
            }
            row(key = "source") {
                MochiListRow(
                    title = "来源",
                    value = item.sourceTitle,
                )
            }
            row(key = "sha") {
                MochiListRow(
                    title = "SHA-256（点击复制）",
                    subtitle = sha256 ?: if (item.downloadUrl == null) {
                        "该来源未提供文件哈希"
                    } else {
                        "索引未提供，解析完成后可得"
                    },
                    onClick = sha256?.let { { copyText(it, " SHA-256") } },
                )
            }
        }

        // ---- 预配信息（RKP Provisioning Information 扩展）----
        if (rkp != null || brand != null || detail != null) {
            val footer = when {
                rkp != null -> "来自证书 Provisioning Information 扩展（OID ${RkpExtension.OID}），由 Google RKP 签发服务写入。"
                item.downloadUrl == null -> "设备来源来自来源站点的 RKP 元数据；完整预配字段需在浏览器下载原文后查看。"
                else -> "证书里没有找到 RKP Provisioning Information 扩展，可能是传统 Hardware keybox。"
            }
            mochiListSection(key = "rkp", header = "预配信息", footer = footer) {
                row(key = "manufacturer") {
                    MochiListRow(
                        title = "设备来源",
                        subtitle = "原始厂商：${rkp?.manufacturer ?: item.rkpBrand?.manufacturer ?: brand?.manufacturer ?: "未记录"}",
                        value = rkp?.manufacturer ?: brand?.name ?: "未识别",
                    )
                }
                if (rkp != null) {
                    row(key = "vb") {
                        MochiListRow(
                            title = "预配时解锁状态",
                            value = vbStateShort(rkp.vbState) ?: rkp.vbState ?: "未记录",
                            subtitle = "证书签发时设备上报的 Verified Boot 状态；orange 表示 Bootloader 已解锁",
                            trailing = {
                                Box(
                                    Modifier
                                        .padding(start = 8.dp)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(vbStateColor(rkp.vbState, MochiTheme.colorScheme.error)),
                                )
                            },
                        )
                    }
                    row(key = "patch") {
                        MochiListRow(
                            title = "补丁日期",
                            value = rkp.patchLevelText ?: "未记录",
                            subtitle = "设备预配时上报的系统安全补丁级别",
                        )
                    }
                    row(key = "issued") {
                        MochiListRow(
                            title = "近 30 天签发次数",
                            value = rkp.certificatesIssued?.let { "约 $it 张" } ?: "未记录",
                            subtitle = "Google 统计的近似值，异常偏高可能意味着密钥被批量提取",
                        )
                    }
                    row(key = "service") {
                        MochiListRow(
                            title = "签发服务",
                            value = (rkp.deviceInfo?.approvalStatus ?: rkp.deviceInfo?.buildApprovalStatus)
                                ?.let(::approvalLabel) ?: "未记录",
                            subtitle = "Google RKP 签发服务对本次预配的审批状态",
                        )
                    }
                }
            }
        }

        // ---- 与当前设备对比（左侧当前设备 / 右侧这份新密钥）----
        if (detail != null) {
            mochiListSection(key = "compare") {
                row(key = "compare-device") {
                    MochiListRow(
                        title = "与当前设备对比",
                        subtitle = "左侧为当前设备 keybox，右侧为这份新密钥，逐项标出差异",
                        value = "对比",
                        chevron = true,
                        leading = { MochiLucideIcon("git-compare") },
                        onClick = onCompareWithDevice,
                    )
                }
            }
        }

        // ---- 解析状态（正常流程下进入时已是 Ready，这里覆盖直接进入 / 失败重试的情况）----
        when (detailState) {
            is KeyboxDetailState.Loading -> item(key = "detail-loading") {
                MochiListCard {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MochiActivityIndicator(size = 28.dp)
                        Spacer(Modifier.height(12.dp))
                        Text("正在读取证书信息…", style = MochiTheme.textStyles.bodyMedium)
                    }
                }
            }
            is KeyboxDetailState.Error -> item(key = "detail-error") {
                MochiListCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            "读取失败",
                            style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            detailState.message,
                            style = MochiTheme.textStyles.bodyMedium,
                            color = scheme.error,
                        )
                        Spacer(Modifier.height(10.dp))
                        MochiButton(
                            onClick = { viewModel.loadKeyboxDetail(item, force = true) },
                            style = MochiButtonStyle.Tonal,
                        ) { Text("重试") }
                    }
                }
            }
            is KeyboxDetailState.Unavailable -> item(key = "detail-unavailable") {
                MochiListCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            "应用内无法读取文件与预配信息",
                            style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "该来源的下载接口需要浏览器人机验证，应用无法直接取得 keybox.xml；" +
                                "请在浏览器下载后使用本地导入。",
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
            else -> Unit
        }

        // ---- 底部：证书链与更多信息（默认收起，点击展开；报告可复制）----
        if (detail != null) {
            mochiListSection(key = "more") {
                row(key = "more-toggle") {
                    MochiListRow(
                        title = "证书链与更多信息",
                        subtitle = if (showMore) {
                            "已展开 · 共 ${detail.certs.size} 张证书"
                        } else {
                            "默认收起，点开查看证书链或复制详情报告"
                        },
                        value = if (showMore) "收起" else "展开",
                        chevron = !showMore,
                        onClick = { showMore = !showMore },
                    )
                }
                if (showMore) {
                    row(key = "copy-report") {
                        MochiListRow(
                            title = "复制详情报告",
                            subtitle = "含预配字段、证书链与哈希的纯文本",
                            value = "复制",
                            chevron = true,
                            onClick = { copyText(buildKeyboxReport(item, detail), "详情报告") },
                        )
                    }
                }
            }
            if (showMore) {
                CertificateChainSections(detail = detail, expandedCerts = expandedCerts)
            }
        }
    }

    // ---- 安装确认弹窗：显示校验结果，通过后「开始替换」；不通过只给「知道了」----
    val previewForDialog = pendingPreview
    val previewDialogVisible = previewForDialog != null
    MochiDialog(
        visible = previewDialogVisible,
        onDismissRequest = { viewModel.cancelPreview() },
        title = "确认替换 keybox.xml？",
        message = previewForDialog?.let(::previewDialogMessage),
        actions = if (previewForDialog?.canConfirm == true) {
            persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { viewModel.cancelPreview() },
                MochiDialogAction("开始替换", MochiDialogActionRole.Primary) { requestInstall() },
            )
        } else {
            persistentListOf(
                MochiDialogAction("知道了", MochiDialogActionRole.Primary) { viewModel.cancelPreview() },
            )
        },
    )
}

private fun sanitizeShareName(raw: String): String {
    val cleaned = raw.substringAfterLast('/')
        .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
        .trim()
        .trim('.')
    val base = cleaned.ifBlank { "keybox.xml" }
    return if (base.endsWith(".xml", ignoreCase = true)) base else "$base.xml"
}

private fun greenVerdict(rating: GreenRating): String = when (rating) {
    GreenRating.THREE_GREEN -> "能（三绿）"
    GreenRating.NOT_THREE -> "不能（非三绿）"
    GreenRating.UNVERIFIED -> "来源未评级"
}

/** 安装确认弹窗的说明文字：文件信息 + 校验结果 + 风险提示。 */
private fun previewDialogMessage(preview: InstallPreview): String = buildString {
    appendLine("文件：${preview.fileName}")
    appendLine("写入位置：${preview.targetPath}")
    appendLine("最早到期：${formatDate(preview.meta.earliestExpiry)}")
    appendLine()
    if (preview.issues.isNotEmpty()) {
        appendLine("校验未通过，无法写入：")
        preview.issues.forEach { appendLine("· $it") }
    } else {
        appendLine("校验通过：结构与证书解析正常，SHA-256 ${if (preview.expectedSha256.isNullOrBlank()) "来源未提供（仅做结构校验）" else "与来源索引一致"}。")
        if (preview.warnings.isNotEmpty()) {
            appendLine()
            preview.warnings.forEach { appendLine("· $it") }
        }
    }
    appendLine()
    append("替换前会自动备份现有文件，写入失败自动回滚；需要 Root 权限。")
}

private fun LazyListScope.CertificateChainSections(
    detail: KeyboxDetail,
    expandedCerts: MutableMap<Int, Boolean>,
) {
    if (detail.chains.isEmpty() || detail.certs.isEmpty()) {
        mochiListSection(key = "certs-empty", header = "证书链") {
            row(key = "empty") {
                Text(
                    "没有解析到可读的证书",
                    style = MochiTheme.textStyles.bodyMedium,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                )
            }
        }
        return
    }
    detail.chains.forEachIndexed { chainIndex, chain ->
        val chainCerts = chain.certIndexes.mapNotNull { detail.cert(it) }
        if (chainCerts.isEmpty()) return@forEachIndexed
        val algorithm = chain.keyAlgorithm?.uppercase(Locale.US)?.takeIf { it.isNotBlank() } ?: "未知算法"
        mochiListSection(
            key = "chain-$chainIndex",
            header = "证书链 ${chainIndex + 1} · $algorithm（${chainCerts.size} 张）",
            footer = if (chainIndex == detail.chains.lastIndex) {
                "点证书行可展开 / 收起完整字段；签发验证用链内上级证书公钥验签。私钥不会被解析或展示。"
            } else {
                null
            },
        ) {
            chainCerts.forEach { cert ->
                row(key = "cert-${cert.index}") {
                    val isExpanded = expandedCerts[cert.index] ?: false
                    Column(Modifier.fillMaxWidth()) {
                        MochiListRow(
                            title = "证书 #${cert.index} · ${roleLabel(cert.role)}",
                            subtitle = "有效期 ${formatDate(cert.notBefore)} → ${formatDate(cert.notAfter)}",
                            leading = {
                                MochiLucideIcon(if (cert.role == KeyboxCertRole.ROOT) "shield-check" else "file-text")
                            },
                            status = {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (cert.rkp != null) {
                                        StatusPill(
                                            text = "RKP",
                                            containerColor = MochiTheme.colorScheme.tertiaryContainer,
                                            contentColor = MochiTheme.colorScheme.onTertiaryContainer,
                                            compact = true,
                                        )
                                    }
                                    certVerifyPill(cert)
                                }
                            },
                            trailing = {
                                Text(
                                    if (isExpanded) "收起" else "展开",
                                    style = MochiTheme.textStyles.footnote,
                                    color = MochiTheme.colorScheme.primary,
                                )
                            },
                            onClick = {
                                expandedCerts[cert.index] = !isExpanded
                            },
                        )
                        if (isExpanded) {
                            CertDetailPanel(cert)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun certVerifyPill(cert: KeyboxCertInfo) {
    val scheme = MochiTheme.colorScheme
    when {
        cert.selfSigned -> StatusPill("自签名", scheme.surfaceVariant, scheme.onSurfaceVariant, compact = true)
        cert.issuerVerified == true -> StatusPill("签名有效", scheme.primaryContainer, scheme.onPrimaryContainer, compact = true)
        cert.issuerVerified == false -> StatusPill("签名无效", scheme.errorContainer, scheme.onErrorContainer, compact = true)
        else -> StatusPill("未找到签发者", scheme.surfaceVariant, scheme.onSurfaceVariant, compact = true)
    }
}

@Composable
private fun CertDetailPanel(cert: KeyboxCertInfo) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 12.dp)
            .clip(MochiTheme.shapes.large)
            .background(scheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        InfoLine("主题（Subject）", cert.subject)
        InfoLine("签发者（Issuer）", cert.issuer)
        InfoLine("序列号", cert.serialHex, mono = true)
        val days = ((cert.notAfter - cert.notBefore) / 86_400_000L).coerceAtLeast(0)
        InfoLine(
            "有效期",
            "${formatDateTime(cert.notBefore)} → ${formatDateTime(cert.notAfter)}（共 $days 天）",
        )
        InfoLine("签名算法", cert.signatureAlgorithm)
        InfoLine("公钥", cert.publicKeyAlgorithm)
        cert.publicKeyBits?.let { bits ->
            InfoLine("公钥位数", "$bits 位")
        }
        InfoLine(
            "CA 标记（BasicConstraints）",
            when (cert.isCa) {
                true -> "是（CA 证书）"
                false -> "否（终端实体证书）"
                null -> "无该扩展"
            },
        )
        InfoLine(
            "签发验证",
            when {
                cert.selfSigned -> "自签名根证书（无需上级验证）"
                cert.issuerVerified == true -> "通过：链内签发者公钥验签成功"
                cert.issuerVerified == false -> "失败：签名与链内签发者公钥不匹配"
                else -> "无法验证：链内未找到签发者证书"
            },
        )
        InfoLine("证书 SHA-256", cert.sha256, mono = true)
    }
}

@Composable
private fun InfoLine(label: String, value: String, mono: Boolean = false) {
    val scheme = MochiTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            label,
            style = MochiTheme.textStyles.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = if (mono) {
                MochiTheme.textStyles.footnote.copy(fontFamily = FontFamily.Monospace)
            } else {
                MochiTheme.textStyles.bodyMedium
            },
        )
    }
}

private fun approvalLabel(raw: String): String = when (raw.uppercase(Locale.US)) {
    "APPROVED" -> "APPROVED（已批准）"
    "NOT_APPROVED" -> "NOT_APPROVED（未批准）"
    else -> raw
}

private fun vbStateShort(raw: String?): String? = when (raw?.trim()?.lowercase(Locale.US)) {
    "green" -> "green（已锁定）"
    "yellow" -> "yellow（自签）"
    "orange" -> "orange（已解锁）"
    "red" -> "red（校验失败）"
    else -> null
}

private fun vbStateColor(raw: String?, error: Color): Color = when (raw?.lowercase(Locale.US)) {
    "green" -> Color(0xFF2E9E5B)
    "yellow" -> Color(0xFFD6A100)
    "orange" -> Color(0xFFE07B00)
    "red" -> error
    else -> Color(0xFF8A8F98)
}

private fun roleLabel(role: KeyboxCertRole): String = when (role) {
    KeyboxCertRole.LEAF -> "叶证书"
    KeyboxCertRole.INTERMEDIATE -> "中间证书"
    KeyboxCertRole.ROOT -> "根证书"
    KeyboxCertRole.UNKNOWN -> "证书"
}

private fun expirySummary(expiresAt: Long?, nowMs: Long): String {
    if (expiresAt == null || expiresAt <= 0) return "到期时间未知"
    val remaining = expiresAt - nowMs
    if (remaining <= 0) return "已过期（${formatDate(expiresAt)}）"
    val days = remaining / 86_400_000L
    val hours = (remaining % 86_400_000L) / 3_600_000L
    val minutes = (remaining % 3_600_000L) / 60_000L
    val seconds = (remaining % 60_000L) / 1_000L
    return if (days > 0) {
        "剩余 ${days}d %02d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "剩余 %02d:%02d:%02d".format(hours, minutes, seconds)
    }
}

/** 详情页「复制详情报告」的纯文本内容（脱敏：不含私钥，仅含公开信息与哈希）。 */
fun buildKeyboxReport(item: KeyboxItem, detail: KeyboxDetail): String = buildString {
    val meta: KeyboxMeta = detail.meta
    appendLine("Root 工具箱 · keybox 详情")
    appendLine("文件名：${item.name}")
    appendLine("来源：${item.sourceTitle}")
    appendLine("状态：${item.statusLabel}；三绿：${greenVerdict(item.green)}（${item.greenDetail ?: "无评级说明"}）")
    appendLine("更新：${fmtDateTime(item.updatedAt)}；到期：${fmtDate(item.expiresAt ?: meta.earliestExpiry)}")
    appendLine("SHA-256：${item.sha256 ?: meta.sha256}")
    if (item.detail.isNotBlank()) appendLine("特征：${item.detail}")
    val rkp = detail.rkp
    if (rkp != null) {
        appendLine()
        appendLine("[RKP 预配信息]")
        rkp.manufacturer?.let { appendLine("设备来源（厂商）：$it") }
        rkp.vbStateLabel?.let { appendLine("预配时解锁状态：$it") }
        rkp.patchLevelText?.let { appendLine("补丁日期：$it") }
        rkp.certificatesIssued?.let { appendLine("近 30 天签发次数（约）：$it") }
        rkp.deviceInfo?.approvalStatus?.let { appendLine("签发服务审批：$it") }
        rkp.attestedEntityLabel?.let { appendLine("认证对象：$it") }
        rkp.isLostDevice?.let { appendLine("设备上报丢失：${if (it) "是" else "否"}") }
        rkp.deviceInfo?.let { device ->
            device.deviceType?.let { appendLine("设备类型：$it") }
            device.fingerprint?.let { appendLine("系统指纹：$it") }
            device.vbmetaDigest?.let { appendLine("vbmeta 摘要：$it") }
            device.buildApprovalStatus?.let { appendLine("构建审批：$it") }
        }
    }
    appendLine()
    appendLine("[证书链]")
    detail.chains.forEachIndexed { index, chain ->
        val certs = chain.certIndexes.mapNotNull { detail.cert(it) }
        if (certs.isEmpty()) return@forEachIndexed
        appendLine("链 ${index + 1} · ${chain.keyAlgorithm?.uppercase(Locale.US) ?: "未知算法"} · ${certs.size} 张")
        certs.forEach { cert ->
            appendLine("  #${cert.index} ${roleLabel(cert.role)}")
            appendLine("    主题：${cert.subject}")
            appendLine("    签发者：${cert.issuer}")
            appendLine("    序列号：${cert.serialHex}")
            appendLine("    有效期：${fmtDateTime(cert.notBefore)} → ${fmtDateTime(cert.notAfter)}")
            appendLine("    签名算法：${cert.signatureAlgorithm}")
            appendLine("    公钥：${cert.publicKeyAlgorithm}" + (cert.publicKeyBits?.let { "（$it 位）" } ?: ""))
            appendLine(
                "    签发验证：" + when {
                    cert.selfSigned -> "自签名根证书"
                    cert.issuerVerified == true -> "通过"
                    cert.issuerVerified == false -> "失败"
                    else -> "未找到签发者"
                },
            )
            appendLine("    证书 SHA-256：${cert.sha256}")
        }
    }
}

private fun fmtDate(epoch: Long?): String =
    if (epoch == null || epoch <= 0) "未知" else synchronized(dateOnly) { dateOnly.format(Date(epoch)) }

private fun fmtDateTime(epoch: Long?): String =
    if (epoch == null || epoch <= 0) "未知" else synchronized(dateTime) { dateTime.format(Date(epoch)) }

private val dateOnly = SimpleDateFormat("yyyy-MM-dd", Locale.US)
private val dateTime = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
