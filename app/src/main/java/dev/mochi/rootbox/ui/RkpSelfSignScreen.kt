package dev.mochi.rootbox.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.Formats
import dev.mochi.rootbox.core.RkpAttempt
import dev.mochi.rootbox.core.RkpProtocol
import dev.mochi.rootbox.core.RkpRunResult
import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 设备 RKP 密钥自签发（实验性）。
 *
 * 调用随包附带的 Duck ToolBox 设备端 RKP 签发组件；页面只展示是否成功、各协议结果、
 * 可选的当前 keybox 覆盖结果与已脱敏的运行日志，完整 keybox 不直接显示。
 */
@Composable
fun RkpSelfSignScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val rkp = state.rkp
    val result = rkp.result
    val scheme = MochiTheme.colorScheme
    val context = LocalContext.current
    var showConfirm by rememberSaveable { mutableStateOf(false) }

    MochiLazyCompactTitleScaffold(
        title = T("Keybox自签发（实验性）"),
        subtitle = T("使用设备 RKP 生成 keybox"),
        navigationIcon = navigationIcon,
    ) {
        item(key = "rkp-start") {
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = MochiListDefaults.RowPadding,
                            vertical = MochiListDefaults.RowVerticalPadding,
                        ),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(MochiTheme.shapes.large)
                                .background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            MochiLucideIcon("shield-check", tint = scheme.onPrimaryContainer, size = 24.dp)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                T("设备 RKP 自签发"),
                                style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                T("仅部分设备支持，生成时需要联网；失败不会修改现有密钥库。"),
                                style = MochiTheme.textStyles.bodySmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    MochiButton(
                        onClick = { showConfirm = true },
                        style = MochiButtonStyle.Filled,
                        enabled = !rkp.running,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (rkp.running) MochiActivityIndicator(size = 16.dp)
                        Text(if (rkp.running) T("正在自签发…") else T("开始自签发"))
                    }
                }
            }
        }

        if (rkp.running) {
            item(key = "rkp-running") {
                RkpStatusCard(
                    icon = "refresh-cw",
                    title = T("正在自签发…"),
                    summary = T("正在请求设备 RKP 与 Google 签发，请稍候。"),
                    container = scheme.surfaceContainer,
                    content = scheme.onSurfaceVariant,
                    trailing = { MochiActivityIndicator(size = 22.dp) },
                )
            }
        }

        if (result != null) {
            item(key = "rkp-result") {
                RkpResultBanner(result = result)
            }

            result.install?.let { installed ->
                item(key = "rkp-install") {
                    RkpStatusCard(
                        icon = if (installed.success) "circle-check" else "circle-exclamation-point",
                        title = installed.title,
                        summary = installed.detail,
                        container = if (installed.success) {
                            scheme.primaryContainer
                        } else {
                            scheme.errorContainer
                        },
                        content = if (installed.success) {
                            scheme.onPrimaryContainer
                        } else {
                            scheme.onErrorContainer
                        },
                    )
                }
            }

            if (!result.success && result.attempts.isNotEmpty()) {
                mochiListSection(
                    key = "rkp-attempts",
                    header = T("各协议结果"),
                ) {
                    result.attempts.forEachIndexed { index, attempt ->
                        row(key = "rkp-attempt-$index") {
                            RkpAttemptRow(attempt)
                        }
                    }
                }
            }

            if (result.success) {
                val saveFooter = when {
                    !rkp.autoOverwrite -> T("未开启自动覆盖，keybox 不会写入设备；请导出或分享保存。")
                    result.install?.success == false -> T("自动覆盖未成功，请导出或分享保留这份 keybox。")
                    else -> null
                }
                mochiListSection(
                    key = "rkp-save",
                    header = T("保存 keybox"),
                    footer = saveFooter,
                ) {
                    row(key = "rkp-export") {
                        MochiListRow(
                            title = T("导出到 Download"),
                            subtitle = T("保存为 XML"),
                            leading = { MochiLucideIcon("download") },
                            onClick = { viewModel.saveRkpKeyboxToDownloads() },
                        )
                    }
                    row(key = "rkp-share") {
                        MochiListRow(
                            title = T("分享 keybox"),
                            subtitle = T("发送给其他应用"),
                            leading = { MochiLucideIcon("share") },
                            onClick = {
                                val xml = result.keyboxXml
                                if (xml.isNullOrBlank()) {
                                    showToast(T("当前没有可导出的 keybox"))
                                } else {
                                    val ok = shareXmlFile(
                                        context,
                                        xml.toByteArray(Charsets.UTF_8),
                                        "rkp-keybox-${Formats.fileStampSeconds()}.xml",
                                        T("分享 keybox"),
                                    )
                                    if (!ok) showToast(T("没有可分享的应用"))
                                }
                            },
                        )
                    }
                }
            }
        }

        mochiListSection(
            key = "rkp-protocol",
            header = T("签发协议"),
            footer = if (rkp.protocol == RkpProtocol.AUTO) {
                T("自动按 v2、v1、v1-native 依次尝试；固定选项不回退。")
            } else {
                T("只尝试所选协议，失败时不回退。")
            },
        ) {
            row(key = "rkp-protocol-chips") {
                MochiChipGroup(
                    modifier = Modifier.fillMaxWidth(),
                    wrap = true,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    RkpProtocol.entries.forEach { protocol ->
                        MochiChip(
                            label = protocolLabel(protocol),
                            selected = rkp.protocol == protocol,
                            enabled = !rkp.running,
                            onClick = { viewModel.setRkpProtocol(protocol) },
                        )
                    }
                }
            }
        }

        mochiListSection(
            key = "rkp-write",
            header = T("生成后"),
            footer = tf("当前目标：%s", state.targetPath ?: T("尚未确定")),
        ) {
            row(key = "rkp-auto-overwrite") {
                MochiListRow(
                    title = T("自动覆盖当前密钥库"),
                    subtitle = T("先备份，失败自动回滚。"),
                    leading = { MochiLucideIcon("shield-check") },
                    trailing = {
                        MochiSwitch(
                            checked = rkp.autoOverwrite,
                            onCheckedChange = { viewModel.setRkpAutoOverwrite(it) },
                            enabled = !rkp.running,
                        )
                    },
                    enabled = !rkp.running,
                )
            }
        }

        mochiListSection(
            key = "rkp-log",
            header = T("运行日志"),
            footer = T("日志不包含 keybox 或私钥内容。"),
        ) {
            row(key = "rkp-log-copy") {
                MochiListRow(
                    title = T("复制日志"),
                    leading = { MochiLucideIcon("copy") },
                    enabled = rkp.log.isNotBlank(),
                    onClick = {
                        val copied = copyPlainText(context, rkp.log)
                        showToast(if (copied) T("已复制日志") else T("复制失败"))
                    },
                )
            }
            row(key = "rkp-log-text") {
                SelectionContainer {
                    Text(
                        text = rkp.log.ifBlank {
                            T("尚无运行日志。点击“开始自签发”后，这里会实时显示进度。")
                        },
                        style = MochiTheme.textStyles.footnote.copy(fontFamily = FontFamily.Monospace),
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
                    )
                }
            }
        }

        item(key = "rkp-credits") {
            Text(
                text = T("设备 RKP 签发组件来自 Duck ToolBox（MIT）。"),
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }

    MochiDialog(
        visible = showConfirm,
        onDismissRequest = { showConfirm = false },
        title = T("确认开始自签发？"),
        message = buildString {
            append(T("仅部分设备支持，生成时需要联网。"))
            append("\n")
            append(T("确保设备的网络可以访问Google"))
            if (rkp.autoOverwrite) {
                append("\n\n")
                append(T("成功后会覆盖当前密钥库：先备份，失败自动回滚。"))
            }
        },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("开始"),
                role = MochiDialogActionRole.Primary,
                onClick = {
                    showConfirm = false
                    viewModel.runRkpSelfSign()
                },
            ),
        ),
    )
}

private fun protocolLabel(protocol: RkpProtocol): String = when (protocol) {
    RkpProtocol.AUTO -> T("自动")
    RkpProtocol.V2 -> "v2"
    RkpProtocol.V1 -> "v1"
    RkpProtocol.V1_NATIVE -> "v1-native"
}

@Composable
private fun RkpResultBanner(result: RkpRunResult) {
    val scheme = MochiTheme.colorScheme
    val summary = if (result.success) {
        tf("已通过 %s 协议生成 keybox。", result.protocol ?: "?")
    } else if (result.attempts.isNotEmpty()) {
        tf("所有协议均失败（错误码：%s）", result.errorCode ?: "all_methods_failed")
    } else {
        buildString {
            append(result.error ?: T("未知错误"))
            result.errorCode?.takeIf { it.isNotBlank() }?.let {
                append("\n")
                append(tf("错误码：%s", it))
            }
        }
    }
    RkpStatusCard(
        icon = if (result.success) "circle-check" else "circle-exclamation-point",
        title = if (result.success) T("自签发成功") else T("自签发失败"),
        summary = summary,
        container = if (result.success) scheme.primaryContainer else scheme.errorContainer,
        content = if (result.success) scheme.onPrimaryContainer else scheme.onErrorContainer,
    )
}

@Composable
private fun RkpAttemptRow(attempt: RkpAttempt) {
    MochiListRow(
        title = "RKP ${attempt.method}",
        value = if (attempt.succeeded) T("成功") else attempt.code ?: T("失败"),
        subtitle = if (attempt.succeeded) null else attempt.message,
        leading = {
            MochiLucideIcon(if (attempt.succeeded) "circle-check" else "circle-exclamation-point")
        },
    )
}

/** 顶部整块状态卡，样式对齐密钥检测页。 */
@Composable
private fun RkpStatusCard(
    icon: String,
    title: String,
    summary: String?,
    container: Color,
    content: Color,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(MochiTheme.shapes.large)
            .background(container)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MochiLucideIcon(icon, tint = content, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MochiTheme.textStyles.titleMedium, color = content)
            if (!summary.isNullOrBlank()) {
                Text(
                    summary,
                    style = MochiTheme.textStyles.bodySmall,
                    color = content.copy(alpha = 0.85f),
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        trailing?.invoke()
    }
}
