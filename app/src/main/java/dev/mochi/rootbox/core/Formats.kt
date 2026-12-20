package dev.mochi.rootbox.core

import java.time.Instant
import java.time.ZoneId
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 统一日期 / 文件大小格式化。
 *
 * 之前 core、UI、ViewModel 各自维护 SimpleDateFormat("yyyy-MM-dd") / "%.1fKB" 等实现，
 * 精度、时区处理和未知值规则互不一致；这里作为唯一来源，所有页面与后台逻辑共用。
 */
object Formats {

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val MONTH_DAY = DateTimeFormatter.ofPattern("MM-dd")
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val DATE_TIME_SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val CLOCK_MILLIS = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val FILE_STAMP_SECONDS = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    private val FILE_STAMP_MINUTES = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

    fun date(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(DATE)

    /** MM-dd：首页状态快照的「下次提醒」日期。 */
    fun monthDay(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(MONTH_DAY)

    fun dateTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(DATE_TIME)

    fun dateTimeSeconds(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(DATE_TIME_SECONDS)

    /** 调试日志行首时间 HH:mm:ss.SSS。 */
    fun clockTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(CLOCK_MILLIS)

    /** 导出 / 备份文件名时间戳 yyyyMMdd-HHmmss。 */
    fun fileStampSeconds(epochMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(FILE_STAMP_SECONDS)

    /** 旧备份兼容的分钟级时间戳 yyyyMMdd-HHmm。 */
    fun fileStampMinutes(epochMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).format(FILE_STAMP_MINUTES)

    /** 解析备份文件名里的 yyyyMMdd-HHmmss / yyyyMMdd-HHmm 时间戳（按长度区分秒 / 分钟格式）。 */
    fun parseFileStamp(value: String, zone: ZoneId = ZoneId.systemDefault()): Long? = runCatching {
        val formatter = if (value.length >= 15) FILE_STAMP_SECONDS else FILE_STAMP_MINUTES
        LocalDateTime.parse(value, formatter).atZone(zone).toInstant().toEpochMilli()
    }.getOrNull()

    /** 文件大小：B / KB / MB，统一保留 1 位小数。 */
    fun byteCount(bytes: Long): String = when {
        bytes < 1024L -> "${bytes}B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
    }
}
