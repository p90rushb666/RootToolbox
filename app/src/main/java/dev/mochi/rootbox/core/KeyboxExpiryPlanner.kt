package dev.mochi.rootbox.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * keybox 到期提醒的纯计算部分：下一次该在什么时候提醒、还剩几天。
 * 不依赖 Android，便于单元测试。
 *
 * 规则：
 * - 可选的提前天数档位为 [ALLOWED_DAYS]，默认勾选 7 / 3 / 1 天；
 * - 每档在「到期日 − N 天」的本地时间 09:00 提醒一次，到期当天（0 天）固定提醒一次；
 * - 已提醒过的档位记在 notifiedDays 里，同一 keybox 不会重复提醒；
 * - 如果所有候选时间都已经过去但 keybox 尚未到期（例如到期当天 10:00 才开启提醒），
 *   立即补发一次「今天到期」。
 */
object KeyboxExpiryPlanner {

    const val REMINDER_HOUR = 9

    /** 设置里可选的提前天数（从大到小展示）。 */
    val ALLOWED_DAYS = listOf(30, 14, 7, 3, 1)

    /** 默认勾选 7 / 3 / 1 天。 */
    val DEFAULT_DAYS = setOf(7, 3, 1)

    data class Event(
        /** 提前天数；0 表示到期当天提醒。 */
        val daysBefore: Int,
        val triggerAt: Long,
        val expiryAt: Long,
    )

    fun normalizeDays(days: Set<Int>): Set<Int> = days.filter { it in ALLOWED_DAYS }.toSet()

    /**
     * 计算下一次应触发的提醒；keybox 已过期（[expiryAt] <= [now]）时返回 null。
     * [notifiedDays] 是本次 keybox 已经提醒过的档位，避免重复。
     */
    fun nextEvent(
        expiryAt: Long,
        days: Set<Int>,
        now: Long,
        notifiedDays: Set<Int> = emptySet(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Event? {
        if (expiryAt <= now) return null
        val expiryDate = Instant.ofEpochMilli(expiryAt).atZone(zone).toLocalDate()
        val thresholds = (normalizeDays(days) + 0).filter { it !in notifiedDays }
        if (thresholds.isEmpty()) return null
        val candidates = thresholds.map { d ->
            var trigger = expiryDate.minusDays(d.toLong())
                .atTime(REMINDER_HOUR, 0)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
            if (d == 0) {
                // 到期当天 09:00 晚于实际到期时刻时，提前到到期前 1 分钟，别错过最后提醒。
                trigger = minOf(trigger, expiryAt - 60_000L)
            }
            Event(d, trigger, expiryAt)
        }
        val upcoming = candidates.filter { it.triggerAt > now }.minByOrNull { it.triggerAt }
        if (upcoming != null) return upcoming
        // 全部时间都过了但还没到期：只补发到期当天这一档，避免无限重排。
        return if (0 !in notifiedDays) Event(0, now + 5_000L, expiryAt) else null
    }

    /** 到期日与今天的本地日历天数差：0 = 今天到期，1 = 明天，负数 = 已过期。 */
    fun daysLeft(expiryAt: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long {
        val expiryDate = Instant.ofEpochMilli(expiryAt).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return ChronoUnit.DAYS.between(today, expiryDate)
    }

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun formatDate(expiryAt: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(expiryAt).atZone(zone).toLocalDate().format(DATE)

    fun formatDateTime(at: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(at).atZone(zone)
        return "%04d-%02d-%02d %02d:%02d".format(t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute)
    }
}
