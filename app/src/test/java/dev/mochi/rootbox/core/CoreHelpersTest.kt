package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * v2.8.0 回归测试：备份时间戳解析、备份目录白名单、跨模块判定、无障碍组件名比对。
 */
class CoreHelpersTest {

    @Test
    fun backupTimestampParsesSecondsAndMinutesFormats() {
        // yyyyMMdd-HHmmss（15 位）曾因长度判断写反被当作分钟格式，秒数丢失。
        val seconds = BackupStore.timestampFromName("keybox.xml.bak.20261215-123456")
        assertNotNull(seconds)
        val secondsText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(seconds!!)
        assertEquals("2026-12-15 12:34:56", secondsText)

        val minutes = BackupStore.timestampFromName("keybox.xml.bak.20261215-1234")
        assertNotNull(minutes)
        val minutesText = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(minutes!!)
        assertEquals("2026-12-15 12:34:00", minutesText)
    }

    @Test
    fun backupTimestampAcceptsCollisionSuffix() {
        val withSuffix = BackupStore.timestampFromName("keybox.xml.bak.20261215-123456-2")
        assertNotNull(withSuffix)
        val text = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(withSuffix!!)
        assertEquals("2026-12-15 12:34:56", text)
    }

    @Test
    fun backupDirectoriesRejectPathsOutsideWriteBoundary() {
        val dirs = BackupStore.directories(
            "/data/adb/not_keybox/other.txt",
            "/data/local/tmp/keybox.xml",
        )
        assertEquals(listOf("/data/adb/tricky_store", "/data/misc/keystore/omk"), dirs)
    }

    @Test
    fun backupModuleClassificationDistinguishesTsAndOmk() {
        assertEquals("OMK", BackupStore.moduleOf("/data/adb/omk/omkdata/keybox.xml"))
        assertEquals("OMK", BackupStore.moduleOf("/data/misc/keystore/omk/keybox.xml"))
        assertEquals("TS", BackupStore.moduleOf("/data/adb/tricky_store/keybox.xml"))
        assertEquals("TS", BackupStore.moduleOf("/data/adb/modules/teesimulator/keybox.xml"))
        assertNull(BackupStore.moduleOf("/data/adb/custom/keybox.xml"))
        assertEquals("Oh My Keymint", BackupStore.moduleLabel("/data/adb/omk/omkdata/keybox.xml"))
        assertEquals("Tricky Store", BackupStore.moduleLabel("/data/adb/tricky_store/keybox.xml"))
    }

    @Test
    fun keepAliveComponentAcceptsShortAndLongForms() {
        val pkg = "dev.mochi.rootbox"
        assertTrue(isKeepAliveComponent("$pkg/.core.KeepAliveService", pkg))
        assertTrue(isKeepAliveComponent("$pkg/dev.mochi.rootbox.core.KeepAliveService", pkg))
        assertFalse(isKeepAliveComponent("$pkg/.core.OtherService", pkg))
        assertFalse(isKeepAliveComponent("com.example/.core.KeepAliveService", pkg))
        assertEquals("$pkg/.core.KeepAliveService", keepAliveShortComponent(pkg))
    }
}
