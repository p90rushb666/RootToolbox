package dev.mochi.rootbox.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v2.7.1 回归测试：模块版本比较。
 *
 * 语义：数字主干按段数值比较；预发布后缀低于同号正式版；
 * 解析不了返回 null（UI 显示「无法判断」）—— 不再退回字典序冒充结论。
 */
@RunWith(AndroidJUnit4::class)
class VersionCompareTest {

    private fun cmp(a: String, b: String) = ModuleUpdateChecker.compareVersions(a, b)

    @Test
    fun numericCoreComparesNumerically() {
        assertEquals(1, cmp("1.10.0", "1.9.0"))   // 数值比较，不是字典序（"1.10" < "1.9"）
        assertEquals(1, cmp("2.5", "2.4"))
        assertEquals(0, cmp("1.2", "1.2.0"))      // 缺段补 0
        assertEquals(1, cmp("2.0.0.1", "2.0.0"))
    }

    @Test
    fun prereleaseIsOlderThanRelease() {
        assertEquals(-1, cmp("2.0.0-rc1", "2.0.0"))
        assertEquals(1, cmp("2.0.0", "2.0.0-rc1"))
        assertEquals(-1, cmp("2.0.0-beta", "2.0.0-rc1"))
        assertEquals(-1, cmp("2.0.0-alpha.1", "2.0.0-alpha.2"))
    }

    @Test
    fun unparseableVersionsReturnNullInsteadOfGuessing() {
        assertNull(cmp("nightly", "1.0.0"))
        assertNull(cmp("1.0.0", "stable"))
        assertNull(cmp("abc-1.0", "1.0"))
    }

    @Test
    fun verdictUsesVersionCodeWhenBothPresent() {
        val module = InstalledModule(
            id = "demo", name = "Demo", version = "9.9.9", versionCode = 5L,
            updateJson = "https://example.com/u.json", propPath = "/x/module.prop",
        )
        // versionCode 相同 -> 无更新，不被 9.9.9 vs 1.0.0 的 version 字符串误导
        assertEquals(
            ModuleUpdateChecker.Verdict.NO_UPDATE,
            ModuleUpdateChecker.verdictOf(module, "1.0.0", 5L),
        )
        assertEquals(
            ModuleUpdateChecker.Verdict.UPDATE,
            ModuleUpdateChecker.verdictOf(module, "1.0.0", 6L),
        )
    }

    @Test
    fun verdictReportsUndecidableWhenUnparseable() {
        val module = InstalledModule(
            id = "demo2", name = "Demo2", version = "nightly", versionCode = null,
            updateJson = "https://example.com/u.json", propPath = "/x/module.prop",
        )
        assertEquals(
            ModuleUpdateChecker.Verdict.UNKNOWN,
            ModuleUpdateChecker.verdictOf(module, "1.0.0", null),
        )
    }
}
