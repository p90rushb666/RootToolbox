package dev.mochi.rootbox.core

import org.junit.Assert.assertFalse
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
}
