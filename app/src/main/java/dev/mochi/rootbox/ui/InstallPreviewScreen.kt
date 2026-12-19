package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.GreenRating
import dev.mochi.rootbox.data.KeyboxStatus
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 阶段 A 的预览页：把即将写入的东西全部摊开给用户看，点「确认替换」之前不碰设备。
 */
@Composable
fun InstallPreviewScreen(
    state: AppState,
    settings: AppSettings,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    onDone: () -> Unit,
    showToast: (String) -> Unit,
) {
    val preview = state.preview
    var confirmVisible by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // 离开预览页（返回 / 跳转）即视为放弃：清掉内存里的字节。
    // 否则返回密钥库时预览仍留在 state 里，会被 KeysScreen 再次 push，形成返回死循环。
    DisposableEffect(Unit) {
        onDispose { viewModel.cancelPreview() }
    }

    fun reallyInstall() {
        viewModel.confirmPreview()
        onDone()
    }

    val credentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            reallyInstall()
        } else {
            showToast(T("未通过设备凭据校验，已取消写入"))
        }
    }

    fun requestInstall() {
        if (!settings.requireCredential) {
            reallyInstall()
            return
        }
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard == null || !keyguard.isDeviceSecure) {
            showToast(T("设备未设置锁屏，已跳过凭据校验"))
            reallyInstall()
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            T("确认替换 keybox.xml"),
            T("即将修改 /data/adb 下的文件"),
        )
        if (intent == null) {
            reallyInstall()
        } else {
            runCatching {
                credentialLauncher.launch(intent)
            }.onFailure {
                showToast(T("无法打开凭据校验，已取消"))
            }
        }
    }

    MochiLazyCompactTitleScaffold(
        title = T("安装预览"),
        subtitle = if (preview?.canConfirm == true) T("尚未写入，请确认后继续") else T("仅供查看"),
        navigationIcon = navigationIcon,
    ) {
        if (preview == null) {
            item(key = "empty") {
                MochiEmptyState(
                    title = T("预览已失效"),
                    message = T("返回列表重新选择一条密钥。"),
                )
            }
            return@MochiLazyCompactTitleScaffold
        }

        // 关键操作置顶：确认替换 / 仅查看放在最显眼的位置，一眼看到就能决定。
        item(key = "actions") {
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    val enabled = preview.canConfirm
                    MochiButton(
                        onClick = { confirmVisible = true },
                        style = MochiButtonStyle.Filled,
                        enabled = enabled,
                    ) {
                        Text(if (enabled) T("确认替换") else T("校验未通过，无法替换"))
                    }
                    Spacer(Modifier.height(10.dp))
                    MochiButton(
                        onClick = {
                            viewModel.cancelPreview()
                            onDone()
                            showToast(T("已取消，未修改设备"))
                        },
                        style = MochiButtonStyle.Tonal,
                    ) { Text(T("仅查看，不写入")) }
                    Spacer(Modifier.height(10.dp))
                    MochiButton(
                        onClick = { viewModel.savePreviewToDownloads() },
                        style = MochiButtonStyle.Tonal,
                    ) { Text(T("保存到 Download")) }
                    Text(
                        T("文件名 keyboxyyyyMMdd-HHmmss.xml，保存到公共 Download 目录。") +
                            T("文件包含私钥，仅建议自己备份，请勿分享给他人。"),
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    if (!enabled) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            T("请返回列表换一个来源；结构无效或哈希不一致的内容不会写入设备。"),
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        mochiListSection(
            key = "source",
            header = T("来源"),
            footer = T("默认只保存在内存、不写入 /data/adb；点上方「保存到 Download」可另存一份到公共下载目录。"),
        ) {
            row(key = "origin") {
                MochiListRow(title = T("来源"), value = preview.origin, subtitle = preview.fileName)
            }
            row(key = "size") {
                MochiListRow(T("文件大小"), value = formatBytes(preview.meta.size.toLong()))
            }
            row(key = "sha") {
                MochiListRow(
                    title = "SHA-256",
                    subtitle = preview.meta.sha256,
                    value = if (preview.expectedSha256 == null) T("来源未提供") else T("已比对"),
                )
            }
        }

        mochiListSection(key = "content", header = T("内容")) {
            row(key = "device") {
                MochiListRow("DeviceID", value = preview.meta.deviceId ?: T("未声明"))
            }
            row(key = "algo") {
                MochiListRow(T("算法"), value = preview.meta.algorithm ?: T("未声明"))
            }
            row(key = "certs") {
                MochiListRow(
                    title = T("证书"),
                    subtitle = preview.meta.declaredCertificates?.let { tf("声明 %s 张", it) },
                    value = tf("%s 张", preview.meta.certificateCount),
                )
            }
            row(key = "expiry") {
                MochiListRow(T("最早到期"), value = preview.meta.expiryText())
            }
            preview.indexItem?.let { item ->
                row(key = "index") {
                    MochiListRow(
                        title = T("索引状态"),
                        subtitle = tf("三绿：%s", greenText(item.green, item.displayGreenDetail())),
                        value = item.displayStatusLabel(),
                        destructive = item.status == KeyboxStatus.REVOKED,
                    )
                }
            }
        }

        mochiListSection(
            key = "device-now",
            header = T("写入位置与设备现状"),
            footer = T("替换前会把当前文件备份为 keybox.xml.bak.<时间戳>，失败会自动回滚。目标位于 /data/adb，写入需要 Root 权限。"),
        ) {
            row(key = "current") {
                MochiListRow(
                    title = T("当前文件"),
                    subtitle = preview.currentSha?.let { "SHA-256 ${it.take(16)}…" } ?: T("读取不到（将新建）"),
                    value = preview.currentMeta?.deviceId ?: "—",
                )
            }
            if (preview.currentMeta != null && preview.meta.valid) {
                row(key = "diff") {
                    MochiListRow(
                        title = T("差异"),
                        subtitle = buildString {
                            val currentDevice = preview.currentMeta.deviceId
                            val newDevice = preview.meta.deviceId
                            if (currentDevice != newDevice) {
                                appendLine(tf("DeviceID：%s → %s", currentDevice ?: T("未声明"), newDevice ?: T("未声明")))
                            }
                            appendLine(
                                tf("证书数：%s → %s", preview.currentMeta.certificateCount, preview.meta.certificateCount),
                            )
                            append(
                                tf("最早到期：%s → %s", preview.currentMeta.expiryText(), preview.meta.expiryText()),
                            )
                        },
                    )
                }
            }
            row(key = "path") {
                MochiListRow(title = T("完整目标路径"), subtitle = preview.targetPath)
            }
        }

        if (preview.issues.isNotEmpty() || preview.warnings.isNotEmpty()) {
            mochiListSection(key = "findings", header = T("校验提示")) {
                preview.issues.forEachIndexed { index, issue ->
                    row(key = "issue-$index") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(
                                T("无法继续"),
                                style = MochiTheme.textStyles.bodyLarge,
                                color = MochiTheme.colorScheme.error,
                            )
                            Text(
                                issue,
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
                preview.warnings.forEachIndexed { index, warning ->
                    row(key = "warn-$index") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(T("提示"), style = MochiTheme.textStyles.bodyLarge)
                            Text(
                                warning,
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    MochiDialog(
        visible = confirmVisible,
        onDismissRequest = { confirmVisible = false },
        title = T("确认替换？"),
        message = buildString {
            appendLine(T("目标路径："))
            appendLine(preview?.targetPath ?: "—")
            appendLine()
            appendLine(T("这会修改 /data/adb 下的系统级文件；应用会先备份当前文件，再写入并回读校验，失败自动回滚。"))
            if (settings.requireCredential) {
                appendLine()
                append(T("下一步需要验证设备凭据。"))
            }
        },
        actions = persistentListOf(
            MochiDialogAction(T("取消"), MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = T("确认替换"),
                role = MochiDialogActionRole.Primary,
                onClick = {
                    confirmVisible = false
                    requestInstall()
                },
            ),
        ),
    )
}

private fun greenText(rating: GreenRating, detail: String?): String = when (rating) {
    GreenRating.THREE_GREEN -> T("是（来源评级 3/3）")
    GreenRating.NOT_THREE -> tf("否（%s）", detail ?: T("来源评级不足 3/3"))
    GreenRating.UNVERIFIED -> tf("未验证（%s）", detail ?: T("来源未提供评级"))
}
