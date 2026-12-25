package dev.mochi.rootbox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.core.HealthChecker
import dev.mochi.rootbox.core.HealthInput
import dev.mochi.rootbox.core.HealthReport
import dev.mochi.rootbox.core.canPostNotifications
import dev.mochi.rootbox.data.AppSettings

/**
 * 体检报告的单一构建入口：首页状态胶囊与「一键体检」页共用同一份输入映射，
 * 避免两处字段或默认值不一致导致结论不同。
 */
@Composable
fun rememberHealthReport(
    state: AppState,
    settings: AppSettings,
    refreshKey: Any? = null,
): HealthReport {
    val context = LocalContext.current
    val notifGranted = remember(refreshKey) { canPostNotifications(context) }
    return remember(
        state.root, state.rootChecking, state.scan, state.moduleLoad, state.currentMeta, state.currentError,
        state.keyboxLoading, state.attestation, state.attestationRunning, state.backups,
        state.backupsLoading, state.revocationAt, state.revocationCount, state.expiryReminderNextAt,
        settings.keyboxExpiryReminder, notifGranted, refreshKey,
    ) {
        HealthChecker.build(
            HealthInput(
                root = state.root,
                rootChecking = state.rootChecking,
                scan = state.scan,
                moduleLoad = state.moduleLoad,
                currentMeta = state.currentMeta,
                currentError = state.currentError,
                keyboxLoading = state.keyboxLoading,
                attestation = state.attestation,
                attestationRunning = state.attestationRunning,
                backups = state.backups,
                backupsLoading = state.backupsLoading,
                revocationAt = state.revocationAt,
                revocationCount = state.revocationCount,
                reminderEnabled = settings.keyboxExpiryReminder,
                reminderNextAt = state.expiryReminderNextAt,
                notificationsGranted = notifGranted,
                now = System.currentTimeMillis(),
            ),
        )
    }
}
