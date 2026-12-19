package dev.mochi.rootbox.core

import android.content.Context
import androidx.core.content.edit

/** 到期提醒的持久化状态（仅本机；与 keybox 本身无关的调度信息）。 */
data class ReminderState(
    val expiryAt: Long = 0L,
    /** keybox 摘要 + 到期时间；更换或续期后指纹变化，已提醒档位重置。 */
    val fingerprint: String = "",
    val notifiedDays: Set<Int> = emptySet(),
)

object KeyboxReminderStore {

    private const val PREFS = "root_toolbox_keybox_reminder"
    private const val KEY_EXPIRY = "expiry_at"
    private const val KEY_FINGERPRINT = "fingerprint"
    private const val KEY_NOTIFIED = "notified_days"

    fun load(context: Context): ReminderState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val days = prefs.getString(KEY_NOTIFIED, null)
            .orEmpty()
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()
        return ReminderState(
            expiryAt = prefs.getLong(KEY_EXPIRY, 0L),
            fingerprint = prefs.getString(KEY_FINGERPRINT, "").orEmpty(),
            notifiedDays = days,
        )
    }

    fun save(context: Context, state: ReminderState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putLong(KEY_EXPIRY, state.expiryAt)
            putString(KEY_FINGERPRINT, state.fingerprint)
            putString(KEY_NOTIFIED, state.notifiedDays.sorted().joinToString(","))
        }
    }
}
