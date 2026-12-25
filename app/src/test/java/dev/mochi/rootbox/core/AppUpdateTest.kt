package dev.mochi.rootbox.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateTest {

    @Test
    fun newerVersionDetectionUsesNumericSemver() {
        assertTrue(AppUpdateChecker.isNewer("3.0.0", "v3.0.1"))
        assertTrue(AppUpdateChecker.isNewer("3.0.0", "3.1.0"))
        assertTrue(AppUpdateChecker.isNewer("3.0.0", "4.0.0"))
        assertTrue(AppUpdateChecker.isNewer("3.0.0", "3.0.0-beta.2") == false)
        assertFalse(AppUpdateChecker.isNewer("3.0.0", "3.0.0"))
        assertFalse(AppUpdateChecker.isNewer("3.0.0", "2.9.1"))
        // 当前是预发布 / 开发版：线上正式版同号仍视为更新，线上更旧则不提示。
        assertTrue(AppUpdateChecker.isNewer("3.0.0-rc1", "3.0.0"))
        assertFalse(AppUpdateChecker.isNewer("3.1.0", "3.0.0"))
        // 解析不了的版本号不误报。
        assertFalse(AppUpdateChecker.isNewer("dev", "3.1.0"))
        assertFalse(AppUpdateChecker.isNewer("3.0.0", ""))
    }

    @Test
    fun friendlyErrorExplainsRateLimitAndTimeout() {
        assertTrue(AppUpdateChecker.friendlyError(RuntimeException("HTTP 403 rate limit exceeded")).contains("限流"))
        assertTrue(AppUpdateChecker.friendlyError(RuntimeException("request timed out")).contains("超时"))
        assertTrue(AppUpdateChecker.friendlyError(RuntimeException("boom")).contains("boom"))
    }

    @Test
    fun startupUpdateOnlyPromptsForNewerRelease() {
        fun release(version: String) = AppRelease(
            version = version.removePrefix("v"),
            tag = "v${version.removePrefix("v")}",
            name = null,
            notes = null,
            htmlUrl = "https://example.invalid/release",
            publishedAt = null,
            prerelease = false,
        )

        val newer = release("v3.2.0")
        assertSame(newer, AppUpdateChecker.startupUpdate("3.1.1", newer))
        assertNull(AppUpdateChecker.startupUpdate("3.2.0", newer))
        assertNull(AppUpdateChecker.startupUpdate("3.3.0", newer))
        assertNull(AppUpdateChecker.startupUpdate("3.1.1", release("dev")))
        assertNull(AppUpdateChecker.startupUpdate("dev", newer))
        assertNull(AppUpdateChecker.startupUpdate("3.1.1", null))
    }

    @Test
    fun displayNotesStripsHtmlAndMarkdownForDialog() {
        val raw = """
            <!-- hidden -->
            <p align="center"><img src="https://example.invalid/icon.png" width="140" /></p>
            ## Root Toolbox v3.1.0
            - **新增功能**：支持 [查看说明](https://example.invalid) 与 `auto`
            > 提示
        """.trimIndent()
        val clean = AppUpdateChecker.displayNotes(raw)
        assertFalse(clean.contains("<p"))
        assertFalse(clean.contains("<img"))
        assertFalse(clean.contains("<!--"))
        assertFalse(clean.contains("**"))
        assertFalse(clean.contains("##"))
        assertFalse(clean.contains("```"))
        assertTrue(clean.contains("Root Toolbox v3.1.0"))
        assertTrue(clean.contains("• 新增功能：支持 查看说明 与 auto"))
        assertTrue(clean.contains("提示"))
        assertTrue(AppUpdateChecker.displayNotes("x".repeat(2000)).length <= 1801)
    }
}
