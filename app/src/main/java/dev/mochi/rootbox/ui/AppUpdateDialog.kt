package dev.mochi.rootbox.ui

import androidx.compose.runtime.Composable
import dev.mochi.rootbox.core.AppRelease
import dev.mochi.rootbox.core.AppUpdateChecker
import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole

/** 应用更新弹窗：关于页手动检查与冷启动自动检查共用同一份展示逻辑。 */
@Composable
fun AppUpdateDialog(
    release: AppRelease,
    onDismiss: () -> Unit,
    onOpenRelease: (String) -> Unit,
) {
    val notes = AppUpdateChecker.displayNotes(release.notes).ifBlank { T("本次更新包含体验优化与问题修复。") }
    MochiDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = tf("发现新版本 v%s", release.version),
        message = buildString {
            if (release.publishedAt != null) {
                appendLine(tf("发布时间：%s", release.publishedAt.take(10)))
                appendLine()
            }
            append(notes)
        },
        actions = persistentListOf(
            MochiDialogAction(T("稍后"), MochiDialogActionRole.Cancel) { onDismiss() },
            MochiDialogAction(
                label = T("前往下载"),
                role = MochiDialogActionRole.Primary,
                onClick = {
                    onDismiss()
                    onOpenRelease(release.htmlUrl)
                },
            ),
        ),
    )
}
