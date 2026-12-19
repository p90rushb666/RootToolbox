package dev.mochi.rootbox.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyListScope
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.KeyboxDetailState
import dev.mochi.rootbox.core.KeyboxCertInfo
import dev.mochi.rootbox.core.KeyboxCertRole
import dev.mochi.rootbox.core.KeyboxDetail
import dev.mochi.rootbox.core.KeyboxMeta
import dev.mochi.rootbox.core.RkpProvisioningInfo
import dev.mochi.rootbox.core.RkpBrandCatalog
import dev.mochi.rootbox.data.KeyboxItem
import dev.mochi.rootbox.data.KeyboxStatus
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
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
 * 密钥详情页：文件元信息 + 证书链树 + RKP 预配信息，替代旧版的一页文字弹窗。
 *
 * 数据来源：
 * - 索引自带字段（来源 / 状态 / 三绿 / 更新时间 / 到期 / 特征 / SHA-256）；
 * - 下载 keybox.xml 后由 [dev.mochi.rootbox.core.KeyboxInspector] 解析的证书链与 RKP 扩展。
 *   没有直链的来源（kowx712 需人机验证）只展示索引字段与品牌，并给出浏览器下载入口。
 */
@Composable
fun KeyboxDetailScreen(
    item: KeyboxItem,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    onOpenPreview: () -> Unit,
    showToast: (String) -> Unit,
    openBrowser: (String) -> Boolean,
    showGreenBadge: Boolean = true,
) {
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    val detailState = state.keyboxDetails[item.uid]
    val ready = detailState as? KeyboxDetailState.Ready
    val detail = ready?.detail
    val meta = detail?.meta
    val rkp = detail?.rkp
    // 品牌优先用证书里解析出的厂商（可能比索引更全），没有再用索引补查结果。
    val brand = remember(rkp, item.rkpBrand) {
        RkpBrandCatalog.resolve(rkp?.manufacturer) ?: item.rkpBrand
    }
    val sha256 = item.sha256 ?: meta?.sha256

    LaunchedEffect(item.uid) { viewModel.loadKeyboxDetail(item) }

    // 证书展开状态放在详情页层级（LazyListScope 的 row 内容才是 @Composable，局部 remember 会丢）：
    // 默认展开链里的叶证书，其余收起；点击行可切换。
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

    // 生成预览后自动跳到安装预览页（和密钥库列表页同一套逻辑）。
    var previewOpened by remember { mutableStateOf(false) }
    LaunchedEffect(state.preview) {
        if (state.preview != null && !previewOpened) {
            previewOpened = true
            onOpenPreview()
        } else if (state.preview == null) {
            previewOpened = false
        }
    }

    // 到期倒计时 / 时间轴按秒刷新。
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1_000)
            value = System.currentTimeMillis()
        }
    }

    val copyText: (String, String) -> Unit = { text, label ->
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("RootToolbox", text))
        showToast("已复制$label")
    }

    val exportXml: (String) -> Boolean = { xml ->
        runCatching {
            val dir = File(context.filesDir, "keybox-exports").apply { mkdirs() }
            val safeName = item.name.substringAfterLast('/')
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "keybox.xml" }
                .let { if (it.endsWith(".xml", true)) it else "$it.xml" }
            val file = File(dir, safeName)
            file.writeText(xml)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(intent, "导出 keybox.xml").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }

    val detailLoading = detailState is KeyboxDetailState.Loading
    val previewing = state.previewLoading || state.install?.running == true

    MochiLazyCompactTitleScaffold(
        title = item.name,
        subtitle = buildString {
            append(item.sourceTitle)
            brand?.let { append(" · ").append(it.name) }
        },
        navigationIcon = navigationIcon,
        actions = {
            ui.feice.mochi.basic.MochiBarIconButton(
                onClick = {
                    if (detailLoading) {
                        showToast("正在解析，请稍候")
                    } else {
                        viewModel.loadKeyboxDetail(item, force = true)
                    }
                },
                navId = "keybox.detail.refresh",
                contentKey = "refresh",
            ) { BarRefreshGlyph(detailLoading, "重新读取证书链") }
        },
    ) {
        // ---- 头部：名称、状态、三绿、品牌、到期进度、主操作 ----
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
                    if (item.detail.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            item.detail,
                            style = MochiTheme.textStyles.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    item.expiresAt?.let { expiresAt ->
                        Spacer(Modifier.height(14.dp))
                        ExpiryGauge(expiresAt = expiresAt, nowMs = nowMs)
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val primaryLabel = when {
                            item.downloadUrl == null -> "浏览器打开下载"
                            previewing -> "正在准备预览…"
                            else -> "预览安装"
                        }
                        MochiButton(
                            onClick = {
                                if (item.downloadUrl != null) {
                                    viewModel.prepareInstall(item)
                                } else if (openBrowser(item.sourcePageUrl)) {
                                    showToast("已打开浏览器，通过验证后请手动下载")
                                } else {
                                    showToast("没有可打开链接的应用")
                                }
                            },
                            style = MochiButtonStyle.Filled,
                            enabled = !previewing,
                            modifier = Modifier.weight(1f),
                        ) { Text(primaryLabel) }
                        MochiButton(
                            onClick = { sha256?.let { copyText(it, " SHA-256") } },
                            style = MochiButtonStyle.Tonal,
                            enabled = sha256 != null,
                            modifier = Modifier.weight(1f),
                        ) { Text("复制 SHA-256") }
                    }
                }
            }
        }

        // ---- 文件信息 ----
        mochiListSection(
            key = "file",
            header = "文件信息",
            footer = "只在确认预览后才写入设备；原文件会先备份。",
        ) {
            row(key = "source") {
                MochiListRow(
                    title = "来源",
                    subtitle = item.sourceTitle,
                )
            }
            row(key = "updated") {
                MochiListRow(
                    title = "更新时间",
                    subtitle = relativeTime(item.updatedAt),
                    value = formatDateTime(item.updatedAt),
                )
            }
            row(key = "expiry") {
                MochiListRow(
                    title = "最早到期",
                    subtitle = expirySummary(item.expiresAt, nowMs),
                    value = item.expiresAt?.let { formatDate(it) } ?: "未知",
                )
            }
            row(key = "green") {
                MochiListRow(
                    title = "三绿评级",
                    subtitle = item.greenDetail ?: "来源未提供评级",
                )
            }
            row(key = "size") {
                MochiListRow(
                    title = "文件大小",
                    subtitle = item.name,
                    value = formatBytes(item.sizeBytes ?: meta?.size?.toLong()),
                )
            }
            row(key = "sha") {
                MochiListRow(
                    title = "SHA-256（点击复制完整值）",
                    subtitle = sha256 ?: if (item.downloadUrl == null) {
                        "该来源未提供文件哈希"
                    } else {
                        "索引未提供，解析完成后可得"
                    },
                    onClick = sha256?.let { { copyText(it, " SHA-256") } },
                )
            }
            row(key = "report") {
                MochiListRow(
                    title = "复制详情报告",
                    subtitle = if (detail != null) {
                        "含文件信息、证书链与 RKP 字段的纯文本"
                    } else {
                        "证书链解析完成后可用"
                    },
                    value = "复制",
                    chevron = true,
                    enabled = detail != null,
                    onClick = {
                        val current = detail
                        if (current != null) {
                            copyText(buildKeyboxReport(item, current), "详情报告")
                        }
                    },
                )
            }
            row(key = "export") {
                MochiListRow(
                    title = "导出 keybox.xml",
                    subtitle = when {
                        ready?.xml != null -> "通过系统分享导出；文件含私钥，请勿外传"
                        detailLoading -> "正在下载原文…"
                        item.downloadUrl == null -> "该来源需在浏览器中手动下载"
                        detailState is KeyboxDetailState.Error -> "原文下载失败，可先点右上角重试"
                        else -> "解析完成后可用"
                    },
                    value = "导出",
                    chevron = true,
                    enabled = ready?.xml != null,
                    onClick = {
                        val xml = ready?.xml
                        if (xml != null && !exportXml(xml)) {
                            showToast("没有可接收文件的应用")
                        }
                    },
                )
            }
        }

        // ---- 证书链解析状态 ----
        when (detailState) {
            is KeyboxDetailState.Loading -> item(key = "cert-loading") {
                MochiListCard {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MochiActivityIndicator(size = 30.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "正在下载并解析证书链…",
                            style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "读取每张证书的主题、签发者、有效期与 RKP 扩展字段",
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            is KeyboxDetailState.Error -> item(key = "cert-error") {
                MochiListCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            "证书链解析失败",
                            style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            detailState.message,
                            style = MochiTheme.textStyles.bodyMedium,
                            color = scheme.error,
                        )
                        Spacer(Modifier.height(12.dp))
                        MochiButton(
                            onClick = { viewModel.loadKeyboxDetail(item, force = true) },
                            style = MochiButtonStyle.Tonal,
                        ) { Text("重试") }
                    }
                }
            }

            is KeyboxDetailState.Unavailable -> item(key = "cert-unavailable") {
                MochiListCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            "应用内无法读取证书链",
                            style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "该来源的下载接口需要浏览器人机验证，应用无法直接取得 keybox.xml 原文；" +
                                "证书链与 RKP 完整字段请在浏览器下载后用本地导入查看。",
                            style = MochiTheme.textStyles.bodyMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }

            null -> Unit
            is KeyboxDetailState.Ready -> Unit
        }

        if (detail != null) {
            CertificateChainSections(detail = detail, expandedCerts = expandedCerts)

            // ---- RKP 预配信息 ----
            if (rkp != null) {
                RkpSection(
                    rkp = rkp,
                    brandName = brand?.name,
                    onCopy = { text, label -> copyText(text, label) },
                )
            }
        } else if (item.rkpBrand != null) {
            mochiListSection(
                key = "rkp-brand-only",
                header = "RKP 设备来源",
                footer = "厂商来自来源站点的 RKP 元数据；证书链需下载原文后查看。",
            ) {
                row(key = "brand") {
                    MochiListRow(
                        title = "设备来源",
                        subtitle = "原始厂商：${item.rkpBrand.manufacturer}",
                        titleTrailing = { RkpBrandPill(brand = item.rkpBrand) },
                    )
                }
            }
        }
    }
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

private fun LazyListScope.RkpSection(
    rkp: RkpProvisioningInfo,
    brandName: String?,
    onCopy: (String, String) -> Unit,
) {
    mochiListSection(
        key = "rkp",
        header = "RKP 设备来源",
        footer = "来自证书 Provisioning Information 扩展（OID ${dev.mochi.rootbox.core.RkpExtension.OID}），" +
            "由 Google RKP 签发服务写入。map 未版本化，未知字段会被忽略。",
    ) {
        row(key = "manufacturer") {
            MochiListRow(
                title = "设备来源",
                subtitle = "原始厂商：${rkp.manufacturer ?: "未记录"}",
                titleTrailing = brandName?.let { name ->
                    {
                        RkpBrandPill(
                            brand = RkpBrandCatalog.resolve(rkp.manufacturer)
                                ?: dev.mochi.rootbox.core.RkpBrand(name, RkpBrandCatalog.FALLBACK_COLOR, "raw", name),
                        )
                    }
                },
            )
        }
        rkp.certificatesIssued?.let { count ->
            row(key = "issued") {
                MochiListRow(
                    title = "近 30 天签发证书数",
                    subtitle = "Google 统计的近似值，异常偏高可能意味着密钥被批量提取",
                    value = "约 $count 张",
                )
            }
        }
        rkp.attestedEntityLabel?.let { label ->
            row(key = "entity") {
                MochiListRow(
                    title = "认证对象",
                    subtitle = "芯片厂商背书的被认证实体",
                    value = label,
                )
            }
        }
        rkp.vbStateLabel?.let { label ->
            row(key = "vb") {
                MochiListRow(
                    title = "启动校验状态",
                    subtitle = "预配时上报的 Verified Boot 状态；orange 表示 Bootloader 已解锁",
                    value = vbStateShort(rkp.vbState) ?: label,
                    leading = {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(vbStateColor(rkp.vbState, MochiTheme.colorScheme.error)),
                        )
                    },
                )
            }
        }
        rkp.patchLevelText?.let { patch ->
            row(key = "patch") {
                MochiListRow(
                    title = "系统补丁级别",
                    subtitle = "设备预配时上报的安全补丁日期（YYYYMMDD）",
                    value = patch,
                )
            }
        }
        rkp.isLostDevice?.let { lost ->
            row(key = "lost") {
                MochiListRow(
                    title = "设备上报丢失",
                    subtitle = "证书是否为已标记丢失的设备签发",
                    value = if (lost) "是" else "否",
                    destructive = lost,
                )
            }
        }

        val device = rkp.deviceInfo
        if (device != null) {
            device.deviceType?.let { type ->
                row(key = "device-type") {
                    MochiListRow(
                        title = "设备类型",
                        subtitle = "签发服务记录的设备形态",
                        value = deviceTypeLabel(type),
                    )
                }
            }
            val parts = device.fingerprintParts
            if (parts != null) {
                parts.brand?.let { brand ->
                    row(key = "device-brand") {
                        MochiListRow(title = "设备品牌", value = brand)
                    }
                }
                (parts.product ?: parts.device)?.let { code ->
                    row(key = "device-code") {
                        MochiListRow(
                            title = "设备代号",
                            subtitle = parts.device?.takeIf { it != code }?.let { "device：$it" },
                            value = code,
                        )
                    }
                }
                parts.androidVersion?.let { version ->
                    row(key = "device-android") {
                        MochiListRow(
                            title = "Android 版本",
                            subtitle = listOfNotNull(parts.buildId, parts.buildType).joinToString(" · ").ifBlank { null },
                            value = version,
                        )
                    }
                }
            }
            device.fingerprint?.let { fingerprint ->
                row(key = "device-fingerprint") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            "系统指纹（Build.FINGERPRINT）",
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            fingerprint,
                            style = MochiTheme.textStyles.footnote.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }
            }
            device.vbmetaDigest?.let { digest ->
                row(key = "device-vbmeta") {
                    MochiListRow(
                        title = "vbmeta 摘要（点击复制）",
                        subtitle = digest,
                        onClick = { onCopy(digest, " vbmeta 摘要") },
                    )
                }
            }
            val approvals = listOfNotNull(
                device.approvalStatus?.let { "审批状态：${approvalLabel(it)}" },
                device.buildApprovalStatus?.let { "构建审批：${approvalLabel(it)}" },
            )
            if (approvals.isNotEmpty()) {
                row(key = "device-approval") {
                    MochiListRow(
                        title = "签发服务审批",
                        subtitle = "map[5] 为 Google 签发服务附加的设备信息",
                        value = device.approvalStatus?.let(::approvalLabel)
                            ?: device.buildApprovalStatus?.let(::approvalLabel),
                    )
                }
            }
        }
    }
}

private fun approvalLabel(raw: String): String = when (raw.uppercase(Locale.US)) {
    "APPROVED" -> "APPROVED（已批准）"
    "NOT_APPROVED" -> "NOT_APPROVED（未批准）"
    else -> raw
}

private fun deviceTypeLabel(raw: String): String = when (raw.uppercase(Locale.US)) {
    "PHONE" -> "手机（PHONE）"
    "TABLET" -> "平板（TABLET）"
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
    appendLine("状态：${item.statusLabel}；三绿：${item.green.name}")
    appendLine("更新：${fmtDateTime(item.updatedAt)}；到期：${fmtDate(item.expiresAt ?: meta.earliestExpiry)}")
    appendLine("大小：${item.sizeBytes ?: meta.size.toLong()} 字节")
    appendLine("SHA-256：${item.sha256 ?: meta.sha256}")
    if (item.detail.isNotBlank()) appendLine("特征：${item.detail}")
    val rkp = detail.rkp
    if (rkp != null) {
        appendLine()
        appendLine("[RKP 预配信息]")
        rkp.manufacturer?.let { appendLine("厂商：$it") }
        rkp.certificatesIssued?.let { appendLine("近 30 天签发证书数（约）：$it") }
        rkp.attestedEntityLabel?.let { appendLine("认证对象：$it") }
        rkp.vbStateLabel?.let { appendLine("Verified Boot：$it") }
        rkp.patchLevelText?.let { appendLine("系统补丁级别：$it") }
        rkp.isLostDevice?.let { appendLine("设备上报丢失：${if (it) "是" else "否"}") }
        rkp.deviceInfo?.let { device ->
            device.deviceType?.let { appendLine("设备类型：$it") }
            device.fingerprint?.let { appendLine("系统指纹：$it") }
            device.vbmetaDigest?.let { appendLine("vbmeta 摘要：$it") }
            device.approvalStatus?.let { appendLine("审批状态：$it") }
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
