package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.BuildConfig
import dev.mochi.rootbox.R
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun AboutScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    val update = state.appUpdate
    var showUpdateDialog by remember { mutableStateOf(false) }

    // 直接放透明底原图 PNG（drawable/logo.png，已抠掉白底与封闭空洞），不再通过 PackageManager
    // 读系统应用图标；大图直接摊在页面背景上，不套卡片、不加阴影，深色主题下也干净。
    fun open(url: String) {
        if (!openExternalUrl(context, url)) showToast(T("没有可打开链接的应用"))
    }

    // 每次检查完成给一个轻提示；有新版本时自动弹出更新日志。
    LaunchedEffect(update.checkedAt) {
        val checkedAt = update.checkedAt ?: return@LaunchedEffect
        if (checkedAt > 0L) {
            when {
                update.error != null -> showToast(T("检查更新失败"))
                update.hasUpdate -> {
                    showToast(tf("发现新版本 v%s", update.release?.version.orEmpty()))
                    showUpdateDialog = true
                }
                else -> showToast(T("已是最新版本"))
            }
        }
    }

    MochiLazyCompactTitleScaffold(
        title = T("关于"),
        navigationIcon = navigationIcon,
    ) {
        item(key = "hero") {
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo),
                        contentDescription = T("Root 工具箱 logo"),
                        modifier = Modifier.size(232.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(T("Root 工具箱"), style = MochiTheme.textStyles.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    // 与首页副标题保持一致：Tricky Store / OMK keybox 管理。
                    Text(
                        tf("Tricky Store / OMK keybox 管理 · 版本 v%s", BuildConfig.VERSION_NAME),
                        style = MochiTheme.textStyles.bodyMedium.copy(textAlign = TextAlign.Center),
                        color = scheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MochiButton(
                            onClick = { viewModel.checkAppUpdate() },
                            style = MochiButtonStyle.Tonal,
                            enabled = !update.loading,
                        ) {
                            if (update.loading) {
                                MochiActivityIndicator(size = 16.dp)
                            } else {
                                MochiLucideIcon("rotate-cw", size = 16.dp)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (update.loading) T("检查中…") else T("检查更新"))
                        }
                        if (!update.loading && update.hasUpdate && update.release != null) {
                            MochiButton(
                                onClick = { showUpdateDialog = true },
                                style = MochiButtonStyle.Filled,
                            ) { Text(T("查看更新")) }
                        }
                    }
                    if (!update.loading && update.checkedAt != null) {
                        Spacer(Modifier.height(8.dp))
                        val (message, color) = when {
                            update.error != null -> update.error to scheme.error
                            update.hasUpdate -> tf("发现新版本 v%s", update.release?.version.orEmpty()) to scheme.primary
                            else -> T("已是最新版本") to scheme.onSurfaceVariant
                        }
                        MochiBlurText(
                            text = message,
                            style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                            color = color,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }

        mochiListSection(key = "about", header = T("关于")) {
            row(key = "author") {
                MochiListRow(T("作者"), value = "Zyn")
            }
            row(key = "version") {
                MochiListRow(T("版本"), value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            }
            row(key = "package") {
                MochiListRow(T("包名"), value = BuildConfig.APPLICATION_ID)
            }
            row(key = "project") {
                MochiListRow(
                    title = T("项目地址"),
                    subtitle = "https://github.com/p90rushb666/RootToolbox",
                    value = T("打开"),
                    chevron = true,
                    onClick = { open("https://github.com/p90rushb666/RootToolbox") },
                )
            }
            row(key = "feedback") {
                MochiListRow(
                    title = T("问题反馈"),
                    subtitle = T("在 GitHub Issues 反馈（诊断页可复制反馈模板）"),
                    value = T("打开"),
                    chevron = true,
                    onClick = { open("https://github.com/p90rushb666/RootToolbox/issues") },
                )
            }
        }

        mochiListSection(
            key = "thanks",
            header = T("鸣谢"),
            footer = T("界面基于 mochi-compose；检测参考 KeyAttestation；RKP 签发来自 Duck ToolBox；许可见各项目仓库。"),
        ) {
            row(key = "keyattestation") {
                MochiListRow(
                    title = "KeyAttestation",
                    subtitle = T("密钥认证的参考实现（Apache-2.0）"),
                    leading = { MochiLucideIcon("shield-check") },
                    chevron = true,
                    onClick = { open("https://github.com/vvb2060/KeyAttestation") },
                )
            }
            row(key = "mochi") {
                MochiListRow(
                    title = "mochi-compose",
                    subtitle = T("iOS 风格的 Compose 主题与组件库（Apache-2.0）"),
                    leading = { MochiLucideIcon("palette") },
                    chevron = true,
                    onClick = { open("https://github.com/feice11/mochi-compose") },
                )
            }
            row(key = "duck-toolbox") {
                MochiListRow(
                    title = "Duck ToolBox",
                    subtitle = T("设备 RKP 签发组件（MIT）"),
                    leading = { MochiLucideIcon("file-key") },
                    chevron = true,
                    onClick = { open("https://github.com/eltavine/Duck-ToolBox") },
                )
            }
        }
    }

    if (showUpdateDialog) {
        val release = update.release
        if (release != null) {
            val notes = release.notes?.trim().orEmpty().ifBlank { T("本次更新包含体验优化与问题修复。") }
            MochiDialog(
                visible = true,
                onDismissRequest = { showUpdateDialog = false },
                title = tf("发现新版本 v%s", release.version),
                message = buildString {
                    if (release.publishedAt != null) {
                        appendLine(tf("发布时间：%s", release.publishedAt.take(10)))
                        appendLine()
                    }
                    append(notes.take(1800))
                },
                actions = persistentListOf(
                    MochiDialogAction(T("稍后"), MochiDialogActionRole.Cancel) { showUpdateDialog = false },
                    MochiDialogAction(
                        label = T("前往下载"),
                        role = MochiDialogActionRole.Primary,
                        onClick = {
                            showUpdateDialog = false
                            open(release.htmlUrl)
                        },
                    ),
                ),
            )
        }
    }
}
