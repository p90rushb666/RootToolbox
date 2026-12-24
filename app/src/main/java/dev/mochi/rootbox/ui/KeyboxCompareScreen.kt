package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.KeyboxDetailState
import dev.mochi.rootbox.core.KeyboxDetail
import dev.mochi.rootbox.core.RkpBrand
import dev.mochi.rootbox.core.RkpBrandCatalog
import dev.mochi.rootbox.data.GreenRating
import dev.mochi.rootbox.data.KeyboxItem
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import java.util.Locale

/**
 * 两份 keybox 的差异对比页。
 *
 * 两种用法：
 * - 列表任选两条：leftIsDevice = false，左 = leftItem，右 = rightItem；
 * - 详情页「与当前设备对比」：leftIsDevice = true，左 = 设备上 /data/adb 当前 keybox，
 *   右 = rightItem（这份新密钥）。
 *
 * 两侧都解析成同一套字段逐项并排展示，不同的字段高亮并标「不同」。
 */
@Composable
fun KeyboxCompareScreen(
    leftItem: KeyboxItem?,
    rightItem: KeyboxItem,
    leftIsDevice: Boolean,
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
) {
    val scheme = MochiTheme.colorScheme

    LaunchedEffect(leftItem?.uid, rightItem.uid, leftIsDevice) {
        if (!leftIsDevice && leftItem != null) viewModel.loadKeyboxDetail(leftItem)
        viewModel.loadKeyboxDetail(rightItem)
    }

    val leftState = if (leftIsDevice) null else leftItem?.let { state.keyboxDetails[it.uid] }
    val rightState = state.keyboxDetails[rightItem.uid]
    val leftReady = leftState as? KeyboxDetailState.Ready
    val rightReady = rightState as? KeyboxDetailState.Ready
    val leftSide = when {
        leftIsDevice -> state.currentDetail?.let { detail ->
            sideOfDevice(detail, state.targetPath)
        }
        else -> if (leftItem != null && leftReady != null) sideOfEntry(leftItem, leftReady.detail) else null
    }
    val rightSide = rightReady?.let { sideOfEntry(rightItem, it.detail) }

    // 错误信息优先展示（哪一侧失败就报哪一侧）。
    val errorMessage: String? = when {
        !leftIsDevice && leftState is KeyboxDetailState.Error -> tf("左侧读取失败：%s", leftState.message)
        !leftIsDevice && leftState is KeyboxDetailState.Unavailable -> T("左侧条目没有可下载文件，无法参与对比")
        rightState is KeyboxDetailState.Error -> tf("右侧读取失败：%s", rightState.message)
        rightState is KeyboxDetailState.Unavailable -> T("右侧条目没有可下载文件，无法参与对比")
        leftIsDevice && leftSide == null && !state.keyboxLoading ->
            tf("无法读取当前设备 keybox：%s", state.currentError ?: T("需要 Root 权限，或设备上还没有 keybox.xml"))
        else -> null
    }
    val loading = leftSide == null || rightSide == null

    MochiLazyCompactTitleScaffold(
        title = T("密钥对比"),
        subtitle = if (leftIsDevice) T("左：当前设备 · 右：新密钥") else T("两份 keybox 逐项对比"),
        navigationIcon = navigationIcon,
    ) {
        if (errorMessage != null) {
            item(key = "error") {
                MochiListCard {
                    Column(
                        Modifier.fillMaxWidth().padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                    ) {
                        Text(
                            T("无法完成对比"),
                            style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(errorMessage, style = MochiTheme.textStyles.bodyMedium, color = scheme.error)
                        Spacer(Modifier.height(12.dp))
                        MochiButton(
                            onClick = {
                                if (!leftIsDevice && leftItem != null) viewModel.loadKeyboxDetail(leftItem, force = true)
                                viewModel.loadKeyboxDetail(rightItem, force = true)
                            },
                            style = MochiButtonStyle.Tonal,
                        ) { Text(T("重试")) }
                    }
                }
            }
        } else if (loading) {
            item(key = "loading") {
                MochiListCard {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MochiActivityIndicator(size = 30.dp)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            if (leftIsDevice && state.keyboxLoading) T("正在读取当前设备 keybox…") else T("正在读取两份 keybox…"),
                            style = MochiTheme.textStyles.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            T("解析证书链与 RKP 预配字段"),
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else if (leftSide != null && rightSide != null) {
            val rows = buildCompareRows(leftSide, rightSide)
            val diffCount = rows.count { it.left != it.right }

            item(key = "sides") {
                MochiListCard {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CompareSideHeader(
                                tag = T("左"),
                                side = leftSide,
                                modifier = Modifier.weight(1f),
                            )
                            CompareSideHeader(
                                tag = T("右"),
                                side = rightSide,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (diffCount == 0) T("两侧字段完全一致") else tf("共 %s 项中有 %s 项不同", rows.size, diffCount),
                            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = if (diffCount == 0) scheme.primary else scheme.tertiary,
                        )
                    }
                }
            }

            mochiListSection(
                key = "diff",
                header = T("字段对比"),
                footer = T("高亮底色表示两侧不同；左列为") +
                    (if (leftIsDevice) T("当前设备") else T("第一份密钥")) + T("，右列为") +
                    (if (leftIsDevice) T("新密钥") else T("第二份密钥")) + T("。"),
            ) {
                rows.forEach { item ->
                    row(key = item.label) {
                        val differs = item.left != item.right
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = MochiListDefaults.RowPadding,
                                    vertical = MochiListDefaults.RowVerticalPadding,
                                ),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.label,
                                    style = MochiTheme.textStyles.footnote,
                                    color = scheme.onSurfaceVariant,
                                )
                                if (differs) {
                                    Spacer(Modifier.padding(start = 6.dp))
                                    StatusPill(
                                        text = T("不同"),
                                        containerColor = scheme.tertiaryContainer,
                                        contentColor = scheme.onTertiaryContainer,
                                        compact = true,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CompareCell(item.left, differs, Modifier.weight(1f))
                                CompareCell(item.right, differs, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareSideHeader(tag: String, side: CompareSide, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(
                text = tag,
                containerColor = scheme.secondaryContainer,
                contentColor = scheme.onSecondaryContainer,
                compact = true,
            )
            Spacer(Modifier.padding(start = 6.dp))
            side.brand?.let { RkpBrandPill(brand = it, compact = true) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            side.name,
            style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            side.caption,
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant,
            maxLines = 2,
        )
    }
}

@Composable
private fun CompareCell(value: String, differs: Boolean, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Box(
        modifier
            .clip(MochiTheme.shapes.large)
            .background(
                if (differs) {
                    scheme.tertiaryContainer.copy(alpha = 0.55f)
                } else {
                    scheme.surfaceVariant.copy(alpha = 0.45f)
                },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            value,
            style = MochiTheme.textStyles.footnote.copy(
                fontWeight = if (differs) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

private data class CompareSide(
    val name: String,
    val caption: String,
    val brand: RkpBrand?,
    val deviceId: String?,
    val certCount: Int?,
    val earliestExpiry: Long?,
    val source: String?,
    val status: String?,
    val green: String?,
    val issued: String?,
    val vbState: String?,
    val patch: String?,
    val approval: String?,
)

private data class CompareItem(
    val label: String,
    val left: String,
    val right: String,
)

private fun sideOfEntry(item: KeyboxItem, detail: KeyboxDetail): CompareSide {
    val meta = detail.meta
    val rkp = detail.rkp
    return CompareSide(
        name = item.name,
        caption = item.sourceTitle,
        brand = RkpBrandCatalog.resolve(rkp?.manufacturer) ?: item.rkpBrand,
        deviceId = meta.deviceId,
        certCount = detail.certs.size.takeIf { it > 0 } ?: meta.certificateCount.takeIf { it > 0 },
        earliestExpiry = meta.earliestExpiry ?: item.expiresAt,
        source = item.sourceTitle,
        status = item.displayStatusLabel(),
        green = greenVerdictText(item.green),
        issued = rkp?.certificatesIssued?.let { tf("约 %s 张", it) },
        vbState = rkp?.vbStateLabel,
        patch = rkp?.patchLevelText,
        approval = (rkp?.deviceInfo?.approvalStatus ?: rkp?.deviceInfo?.buildApprovalStatus)?.let(::approvalCompareText),
    )
}

private fun sideOfDevice(detail: KeyboxDetail, targetPath: String?): CompareSide {
    val meta = detail.meta
    val rkp = detail.rkp
    return CompareSide(
        name = T("当前设备"),
        caption = targetPath ?: T("/data/adb 当前 keybox"),
        brand = meta.rkpBrand ?: RkpBrandCatalog.resolve(rkp?.manufacturer),
        deviceId = meta.deviceId,
        certCount = detail.certs.size.takeIf { it > 0 } ?: meta.certificateCount.takeIf { it > 0 },
        earliestExpiry = meta.earliestExpiry,
        source = T("设备上的现有文件"),
        status = T("当前使用中"),
        green = "—",
        issued = rkp?.certificatesIssued?.let { tf("约 %s 张", it) },
        vbState = rkp?.vbStateLabel,
        patch = rkp?.patchLevelText,
        approval = (rkp?.deviceInfo?.approvalStatus ?: rkp?.deviceInfo?.buildApprovalStatus)?.let(::approvalCompareText),
    )
}

private fun buildCompareRows(left: CompareSide, right: CompareSide): List<CompareItem> = listOf(
    CompareItem("DeviceID", left.deviceId ?: T("未声明"), right.deviceId ?: T("未声明")),
    CompareItem(T("证书数量"), certText(left.certCount), certText(right.certCount)),
    CompareItem(T("最早到期"), formatDate(left.earliestExpiry), formatDate(right.earliestExpiry)),
    CompareItem(T("来源"), left.source ?: "—", right.source ?: "—"),
    CompareItem(T("状态"), left.status ?: "—", right.status ?: "—"),
    CompareItem(T("能否过三绿"), left.green ?: "—", right.green ?: "—"),
    CompareItem(T("设备品牌"), left.brand?.name ?: "—", right.brand?.name ?: "—"),
    CompareItem(T("近 30 天签发次数"), left.issued ?: T("未记录"), right.issued ?: T("未记录")),
    CompareItem(T("预配时解锁状态"), left.vbState ?: T("未记录"), right.vbState ?: T("未记录")),
    CompareItem(T("补丁日期"), left.patch ?: T("未记录"), right.patch ?: T("未记录")),
    CompareItem(T("签发服务"), left.approval ?: T("未记录"), right.approval ?: T("未记录")),
)

private fun certText(count: Int?): String = if (count != null && count > 0) tf("%s 张", count) else T("未知")

private fun approvalCompareText(raw: String): String = when (raw.uppercase(Locale.US)) {
    "APPROVED" -> T("APPROVED（已批准）")
    "NOT_APPROVED" -> T("NOT_APPROVED（未批准）")
    else -> raw
}
