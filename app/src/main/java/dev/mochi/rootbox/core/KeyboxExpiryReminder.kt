package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import dev.mochi.rootbox.MainActivity
import dev.mochi.rootbox.R
import dev.mochi.rootbox.data.SettingsStore

/**
 * 当前设备 keybox 的到期本地提醒：用 AlarmManager 在「到期日 − N 天」09:00 触发，
 * 由 [KeyboxExpiryReceiver] 发通知并安排下一档；重启 / 更新 / 时区变化由
 * [KeyboxExpiryBootReceiver] 重新安排。所有状态只保存在本机。
 */
object KeyboxExpiryReminder {

    const val CHANNEL_ID = "keybox_expiry"
    const val EXTRA_OPEN_KEYS = "open_keys_tab"
    const val EXTRA_DAYS_BEFORE = "days_before"
    const val EXTRA_FINGERPRINT = "fingerprint"
    private const val REQUEST_ALARM = 4201
    private const val NOTIFICATION_ID = 4201

    /**
     * 在读取到当前 keybox 的元信息或设置变化时调用：
     * - 关闭 / 读不到 keybox / 已过期：取消现有闹钟，返回 null；
     * - keybox 更换或续期（指纹变化）：清空已提醒档位并重新安排；
     * - 否则保留已提醒记录，安排下一档。返回下一次提醒时间用于界面展示。
     */
    fun sync(
        context: Context,
        enabled: Boolean,
        days: Set<Int>,
        meta: KeyboxMeta?,
        now: Long = System.currentTimeMillis(),
    ): Long? {
        if (!enabled) {
            cancelAlarm(context)
            return null
        }
        val expiry = meta?.earliestExpiry
        if (expiry == null || expiry <= now) {
            cancelAlarm(context)
            return null
        }
        val fingerprint = "${meta.sha256}:$expiry"
        var state = KeyboxReminderStore.load(context)
        if (state.fingerprint != fingerprint) {
            state = ReminderState(expiryAt = expiry, fingerprint = fingerprint, notifiedDays = emptySet())
            KeyboxReminderStore.save(context, state)
        }
        return scheduleNext(context, state, days, now)
    }

    /** 重启 / 更新 / 时区变化后：读取已保存的状态重新安排下一次提醒。 */
    fun rescheduleFromStore(
        context: Context,
        enabled: Boolean,
        days: Set<Int>,
        now: Long = System.currentTimeMillis(),
    ): Long? {
        if (!enabled) {
            cancelAlarm(context)
            return null
        }
        val state = KeyboxReminderStore.load(context)
        if (state.expiryAt <= now) {
            cancelAlarm(context)
            return null
        }
        return scheduleNext(context, state, days, now)
    }

    fun scheduleNext(context: Context, state: ReminderState, days: Set<Int>, now: Long): Long? {
        val event = KeyboxExpiryPlanner.nextEvent(state.expiryAt, days, now, state.notifiedDays)
        val alarm = context.getSystemService(AlarmManager::class.java)
        if (event == null) {
            alarmIntent(context, PendingIntent.FLAG_NO_CREATE)?.let { alarm?.cancel(it) }
            return null
        }
        val intent = Intent(context, KeyboxExpiryReceiver::class.java)
            .putExtra(EXTRA_DAYS_BEFORE, event.daysBefore)
            .putExtra(EXTRA_FINGERPRINT, state.fingerprint)
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // setAndAllowWhileIdle 不需要精确闹钟权限，低电耗模式下也能送达（时间可能有几分钟偏差）。
        alarm?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, event.triggerAt, pending)
        return event.triggerAt
    }

    private fun alarmIntent(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        REQUEST_ALARM,
        Intent(context, KeyboxExpiryReceiver::class.java),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun cancelAlarm(context: Context) {
        val pending = alarmIntent(context, PendingIntent.FLAG_NO_CREATE) ?: return
        context.getSystemService(AlarmManager::class.java)?.cancel(pending)
        pending.cancel()
    }

    internal fun notifyExpiry(context: Context, expiryAt: Long, now: Long = System.currentTimeMillis()) {
        if (!canPostNotifications(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)
        val daysLeft = KeyboxExpiryPlanner.daysLeft(expiryAt, now)
        val date = KeyboxExpiryPlanner.formatDate(expiryAt)
        val title = when {
            daysLeft <= 0L -> T("Keybox 今天到期")
            daysLeft == 1L -> T("Keybox 明天到期")
            else -> tf("Keybox 还有 %s 天到期", daysLeft)
        }
        val text = tf("当前 keybox 将于 %s 到期，记得及时更换新的 keybox。", date)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_KEYS, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_keybox)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            T("Keybox 到期提醒"),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = T("当前 keybox 即将到期时提醒更换")
        }
        manager.createNotificationChannel(channel)
    }
}

/** 闹钟触发：发送到期提醒，把该档位记为已提醒，然后安排下一档。 */
class KeyboxExpiryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = SettingsStore(context).load()
        if (!settings.keyboxExpiryReminder) return
        val state = KeyboxReminderStore.load(context)
        val now = System.currentTimeMillis()
        if (state.expiryAt <= now) return
        val fingerprint = intent.getStringExtra(KeyboxExpiryReminder.EXTRA_FINGERPRINT)
        if (fingerprint != null && fingerprint != state.fingerprint) {
            // 过期闹钟（keybox 已更换）：按当前状态重新安排。
            KeyboxExpiryReminder.scheduleNext(context, state, settings.keyboxReminderDays, now)
            return
        }
        val daysBefore = intent.getIntExtra(KeyboxExpiryReminder.EXTRA_DAYS_BEFORE, -1)
        if (daysBefore < 0) return
        if (daysBefore !in state.notifiedDays) {
            KeyboxExpiryReminder.notifyExpiry(context, state.expiryAt, now)
            val updated = state.copy(notifiedDays = state.notifiedDays + daysBefore)
            KeyboxReminderStore.save(context, updated)
            KeyboxExpiryReminder.scheduleNext(context, updated, settings.keyboxReminderDays, now)
        } else {
            // 这一档已经提醒过（例如上次发完通知、还没排下一档进程就被杀）：
            // 不重复通知，但要补排下一档，避免后续提醒整条链断掉。
            KeyboxExpiryReminder.scheduleNext(context, state, settings.keyboxReminderDays, now)
        }
    }
}

/** 重启 / 应用更新 / 时区变化后按已保存状态重新安排下一次提醒。 */
class KeyboxExpiryBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // 只处理清单里声明的系统广播，忽略伪造 / 空 action。
        val action = intent.action ?: return
        if (action !in ALLOWED_ACTIONS) return
        val settings = SettingsStore(context).load()
        KeyboxExpiryReminder.rescheduleFromStore(
            context,
            settings.keyboxExpiryReminder,
            settings.keyboxReminderDays,
        )
    }

    private companion object {
        val ALLOWED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
