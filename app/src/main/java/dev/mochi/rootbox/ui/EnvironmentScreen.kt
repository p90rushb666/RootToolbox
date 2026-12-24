package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.DeviceEnvironment
import dev.mochi.rootbox.core.DeviceEnvironmentCollector
import dev.mochi.rootbox.core.EnvField
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListButton
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

/**
 * 设备环境：系统、安全、Root 与密钥模块、应用信息；全部只读采集，可复制脱敏摘要。
 */
@Composable
fun EnvironmentScreen(
    state: AppState,
    viewModel: AppViewModel,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val context = LocalContext.current
    var env by remember { mutableStateOf<DeviceEnvironment?>(null) }

    LaunchedEffect(state.root, state.scan, state.targetPath, state.currentMeta, state.backups) {
        env = DeviceEnvironmentCollector.collect(
            context = context,
            root = state.root,
            scan = state.scan,
            targetPath = state.targetPath,
            meta = state.currentMeta,
            backupCount = state.backups?.entries?.size,
        )
    }

    fun copySummary() {
        val text = env?.toText() ?: return
        copyPlainText(context, text)
        showToast(T("已复制环境摘要"))
    }

    MochiLazyCompactTitleScaffold(
        title = T("设备环境"),
        subtitle = T("系统、安全与密钥模块信息"),
        navigationIcon = navigationIcon,
        actions = {
            MochiBarGroup(navId = "env.actions") {
                MochiBarGroupItem(
                    onClick = { copySummary() },
                    navId = "env.copy",
                    contentKey = "copy",
                ) { MochiLucideIcon("copy", contentDescription = T("复制环境摘要")) }
            }
        },
    ) {
        val current = env
        if (current == null) {
            item(key = "loading") {
                MochiListCard {
                    MochiEmptyState(
                        title = T("正在读取设备信息…"),
                        message = T("只读取本机公开属性，不会修改任何内容。"),
                        icon = { MochiLucideIcon("smartphone") },
                    )
                }
            }
            return@MochiLazyCompactTitleScaffold
        }
        current.groups.forEach { group ->
            mochiListSection(key = "group-${group.title}", header = group.title) {
                group.fields.forEach { field ->
                    row(key = "${group.title}-${field.label}") {
                        EnvFieldRow(field)
                    }
                }
            }
        }
        if (state.root?.granted != true && !state.rootChecking) {
            item(key = "retry") {
                MochiListCard {
                    MochiListButton(
                        text = T("重新请求 Root 授权"),
                        onClick = { viewModel.refreshRoot() },
                    )
                }
            }
        }
    }
}

/** 短值走标准行；长值（指纹、ABI、路径等）用可换行的块，避免右侧被截断。 */
@Composable
private fun EnvFieldRow(field: EnvField) {
    val long = field.value.length > 22 || field.detail?.length?.let { it > 30 } == true
    if (!long) {
        MochiListRow(
            title = field.label,
            value = field.value,
            subtitle = field.detail,
        )
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = MochiListDefaults.RowPadding,
                    vertical = MochiListDefaults.RowVerticalPadding,
                ),
        ) {
            Text(field.label, style = MochiTheme.textStyles.bodyLarge)
            Spacer(Modifier.height(3.dp))
            Text(
                field.value,
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.onSurfaceVariant,
                softWrap = true,
            )
            field.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                Spacer(Modifier.height(2.dp))
                Text(
                    detail,
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    softWrap = true,
                )
            }
        }
    }
}
