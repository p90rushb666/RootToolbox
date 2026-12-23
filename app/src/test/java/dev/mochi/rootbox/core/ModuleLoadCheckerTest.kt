package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ModuleLoadCheckerTest {

    @Before
    fun setUp() {
        I18n.overrideForTest(I18n.Lang.ZH)
    }

    @After
    fun tearDown() {
        I18n.overrideForTest(I18n.Lang.ZH)
    }

    private fun output(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("\n") { (k, v) -> "$k|$v" } + "\nCHECK_END|1"

    @Test
    fun trickyStoreRunning() {
        val status = ModuleLoadChecker.parseStatus(
            output(
                "TS_INSTALLED" to "1", "TS_CONFIG" to "0", "TS_DISABLED" to "0", "TS_REMOVE" to "0",
                "TS_UPDATE" to "0", "TS_FLAG_UPDATE" to "0", "TS_RUNNING" to "1", "TS_VERSION" to "v1.2.0",
                "OMK_INSTALLED" to "0", "OMK_DISABLED" to "0", "OMK_REMOVE" to "0",
                "OMK_UPDATE" to "0", "OMK_FLAG_UPDATE" to "0", "OMK_RUNNING" to "0", "OMK_VERSION" to "",
            ),
            1234L,
        )
        assertTrue(status.tsInstalled)
        assertTrue(status.tsEnabled)
        assertTrue(status.tsRunning)
        assertEquals("v1.2.0", status.tsVersion)
        assertFalse(status.omkInstalled)
        assertFalse(status.conflict)
        assertEquals("运行中", status.headline)
        assertTrue(status.detail.contains("Tricky Store"))
        assertEquals(1234L, status.checkedAt)
    }

    @Test
    fun bothRunningIsConflict() {
        val status = ModuleLoadChecker.parseStatus(
            output(
                "TS_INSTALLED" to "1", "TS_RUNNING" to "1", "TS_VERSION" to "1.0",
                "OMK_INSTALLED" to "1", "OMK_RUNNING" to "1", "OMK_VERSION" to "2.0",
            ),
        )
        assertTrue(status.conflict)
        assertEquals("运行冲突", status.headline)
        assertTrue(status.detail.contains("只保留一个"))
    }

    @Test
    fun omkRunningTakesOver() {
        val status = ModuleLoadChecker.parseStatus(
            output(
                "TS_INSTALLED" to "0", "TS_CONFIG" to "0", "TS_RUNNING" to "0",
                "OMK_INSTALLED" to "1", "OMK_RUNNING" to "1", "OMK_VERSION" to "2.3.1",
            ),
        )
        assertTrue(status.omkRunning)
        assertEquals("2.3.1", status.omkVersion)
        assertEquals("运行中", status.headline)
        assertTrue(status.detail.contains("Oh My Keymint"))
    }

    @Test
    fun residualConfigAndDisabledStates() {
        val residual = ModuleLoadChecker.parseStatus(
            output(
                "TS_INSTALLED" to "0", "TS_CONFIG" to "1", "TS_RUNNING" to "0",
                "OMK_INSTALLED" to "0", "OMK_RUNNING" to "0",
            ),
        )
        assertFalse(residual.tsInstalled)
        assertTrue(residual.tsResidualConfig)

        val disabled = ModuleLoadChecker.parseStatus(
            output(
                "TS_INSTALLED" to "1", "TS_DISABLED" to "1", "TS_RUNNING" to "0",
                "OMK_INSTALLED" to "0", "OMK_RUNNING" to "0",
            ),
        )
        assertFalse(disabled.tsEnabled)
        assertEquals("已禁用", disabled.headline)
    }

    @Test
    fun pendingRebootFromUpdateDirOrFlagWithCleanParsing() {
        val status = ModuleLoadChecker.parseStatus(
            output(
                "TS_INSTALLED" to "1", "TS_UPDATE" to "1", "TS_RUNNING" to "0",
                "OMK_INSTALLED" to "1", "OMK_FLAG_UPDATE" to "1", "OMK_RUNNING" to "0",
            ).replace("\n", "\r\n"),
        )
        assertTrue(status.pendingReboot)
        assertEquals(listOf("Tricky Store", "Oh My Keymint"), status.pendingModules)
        assertEquals("未运行", status.headline)
        assertNull(status.tsVersion)
    }

    @Test
    fun notInstalledHeadline() {
        val status = ModuleLoadChecker.parseStatus(
            output(
                "TS_INSTALLED" to "0", "TS_RUNNING" to "0",
                "OMK_INSTALLED" to "0", "OMK_RUNNING" to "0",
            ),
        )
        assertEquals("未安装", status.headline)
        assertFalse(status.tsResidualConfig)
    }

    @Test
    fun splitVersionHandlesBuildAndPrefix() {
        assertEquals("v1.4.6" to "299-8154d0f-release", splitModuleVersion("1.4.6 (299-8154d0f-release)"))
        assertEquals("v1.4.6" to "299-8154d0f-release", splitModuleVersion("v1.4.6 (299-8154d0f-release)"))
        assertEquals("v2.0.3" to null, splitModuleVersion("2.0.3"))
        assertEquals("v2.0.3" to null, splitModuleVersion("v2.0.3"))
        assertEquals(null to null, splitModuleVersion(null))
        assertEquals(null to null, splitModuleVersion("   "))
    }
}
