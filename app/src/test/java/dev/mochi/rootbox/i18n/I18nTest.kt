package dev.mochi.rootbox.i18n

import dev.mochi.rootbox.core.CatalogCategory
import dev.mochi.rootbox.core.CatalogIndex
import dev.mochi.rootbox.core.CatalogModule
import dev.mochi.rootbox.core.DexoptThreads
import dev.mochi.rootbox.core.HealthAction
import dev.mochi.rootbox.data.AppLanguage
import dev.mochi.rootbox.data.GreenDetailKind
import dev.mochi.rootbox.data.GreenRating
import dev.mochi.rootbox.data.KeySort
import dev.mochi.rootbox.data.KeyboxItem
import dev.mochi.rootbox.data.KeyboxStatus
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nTest {

    @After
    fun tearDown() {
        I18n.overrideForTest(I18n.Lang.ZH)
    }

    @Test
    fun resolveFollowsSystemWithChineseFallback() {
        assertEquals(I18n.Lang.ZH, I18n.resolve(AppLanguage.SYSTEM, Locale.CHINA))
        assertEquals(I18n.Lang.EN, I18n.resolve(AppLanguage.SYSTEM, Locale.US))
        assertEquals(I18n.Lang.EN, I18n.resolve(AppLanguage.SYSTEM, Locale.UK))
        // 不支持的系统语言统一回退中文
        assertEquals(I18n.Lang.ZH, I18n.resolve(AppLanguage.SYSTEM, Locale.JAPAN))
        assertEquals(I18n.Lang.ZH, I18n.resolve(AppLanguage.SYSTEM, Locale.FRANCE))
        // 应用内选择优先于系统
        assertEquals(I18n.Lang.ZH, I18n.resolve(AppLanguage.ZH, Locale.US))
        assertEquals(I18n.Lang.EN, I18n.resolve(AppLanguage.EN, Locale.CHINA))
    }

    @Test
    fun englishTranslationsAndFormatting() {
        I18n.overrideForTest(I18n.Lang.EN)
        assertEquals("Settings", T("设置"))
        assertEquals("Root Toolbox", T("Root 工具箱"))
        assertEquals("Offline cache cleared: 2 files, freed 1.2 MB", tf("已清理离线缓存：%s 个文件，释放 %s", 2, "1.2 MB"))
        assertEquals("Failed: boom", tf("失败：%s", "boom"))
        assertTrue(I18nEn.translations.size > 1200)
        // 缺失词条回退中文原文，避免空白界面
        assertEquals("未收录的新文案", T("未收录的新文案"))
    }

    @Test
    fun enumLabelsFollowLanguageEveryTime() {
        // 回归：枚举成员是静态单例，构造参数里若调用 T() 只会在类加载时求值一次，
        // 之后切换语言标签不会跟着变（甚至切回中文仍显示英文）。
        assertEquals("8 线程", DexoptThreads.EIGHT.label)
        assertEquals("默认排序", KeySort.DEFAULT.label)
        assertEquals("运行环境", HealthAction.ENVIRONMENT.label)

        I18n.overrideForTest(I18n.Lang.EN)
        assertEquals("8 threads", DexoptThreads.EIGHT.label)
        assertEquals("Default", KeySort.DEFAULT.label)
        assertEquals("Runtime environment", HealthAction.ENVIRONMENT.label)

        I18n.overrideForTest(I18n.Lang.ZH)
        assertEquals("8 线程", DexoptThreads.EIGHT.label)
        assertEquals("默认排序", KeySort.DEFAULT.label)
        assertEquals("运行环境", HealthAction.ENVIRONMENT.label)
    }

    @Test
    fun chineseRemainsDefaultForTests() {
        assertEquals("设置", T("设置"))
        assertEquals("失败：boom", tf("失败：%s", "boom"))
    }

    @Test
    fun catalogDisplaysEnglishWithChineseFallbackAndSearchesBothLanguages() {
        val index = CatalogIndex(
            version = 2,
            updatedAt = null,
            categories = listOf(
                CatalogCategory("app", "软件", 1, titleEn = "Apps"),
                CatalogCategory("hide", "隐藏", 2, titleEn = "Hiding"),
                CatalogCategory("legacy", "旧分类", 3),
            ),
            modules = listOf(
                CatalogModule(
                    id = "susfs-module", name = "SUSFS 模块", category = "hide",
                    repo = "sidex15/susfs4ksu-module", description = "KernelSU 的隐藏增强服务",
                    note = null, nameEn = "SUSFS Module",
                    descriptionEn = "Hiding enhancement service for KernelSU",
                ),
                CatalogModule(
                    id = "magisk", name = "Magisk", category = "app",
                    repo = "topjohnwu/Magisk", description = "经典 Root 管理器",
                    note = null, descriptionEn = "Classic Root manager",
                ),
            ),
        )
        assertEquals("软件", index.categoryTitle("app"))
        // 中英文关键词都能搜到
        assertEquals(listOf("Magisk"), index.search("magisk").map { it.name })
        assertEquals(listOf("SUSFS 模块"), index.search("kernelSU").map { it.name })
        assertEquals(listOf("SUSFS 模块"), index.search("hiding").map { it.name })
        assertEquals(listOf("Magisk"), index.search("经典").map { it.name })

        I18n.overrideForTest(I18n.Lang.EN)
        assertEquals("Apps", index.categoryTitle("app"))
        // 英文缺失时回退中文
        assertEquals("旧分类", index.categoryTitle("legacy"))
        assertEquals("missing", index.categoryTitle("missing"))
        val sus = index.modules.first()
        assertEquals("SUSFS Module", sus.displayName())
        assertEquals("Hiding enhancement service for KernelSU", sus.displayDescription())
        val legacyModule = CatalogModule("m", "M", "legacy", "a/b", "中文简介", null)
        assertEquals("中文简介", legacyModule.displayDescription())
        assertEquals("M", legacyModule.displayName())
    }

    @Test
    fun catalogFallbackFillsEnglishFieldsFromBundledIndex() {
        val cached = CatalogIndex(
            version = 2, updatedAt = null,
            categories = listOf(CatalogCategory("hide", "隐藏", 4)),
            modules = listOf(
                CatalogModule("susfs-module", "SUSFS 模块", "hide", "sidex15/susfs4ksu-module", "中文简介", null),
            ),
        )
        val bundled = CatalogIndex(
            version = 2, updatedAt = null,
            categories = listOf(CatalogCategory("hide", "隐藏", 4, titleEn = "Hiding")),
            modules = listOf(
                CatalogModule(
                    "susfs-module", "SUSFS 模块", "hide", "sidex15/susfs4ksu-module", "中文简介", null,
                    nameEn = "SUSFS Module", descriptionEn = "Hiding enhancement service for KernelSU",
                ),
            ),
        )
        val merged = cached.withEnglishFallback(bundled)
        I18n.overrideForTest(I18n.Lang.EN)
        assertEquals("Hiding", merged.categoryTitle("hide"))
        assertEquals("SUSFS Module", merged.modules.first().displayName())
        assertEquals("Hiding enhancement service for KernelSU", merged.modules.first().displayDescription())
    }

    @Test
    fun keyboxItemDisplayFieldsFollowCurrentLanguage() {
        fun item() = KeyboxItem(
            uid = "u", sourceId = "s", sourceTitle = "evoker.qzz.io", name = "k.xml",
            updatedAt = null, expiresAt = null, status = KeyboxStatus.USABLE, statusLabel = "有效",
            green = GreenRating.THREE_GREEN, greenDetail = "来源评级为 绿 3 项、红 0 项",
            detail = "RKP，Xiaomi", downloadUrl = null, certCount = null, sizeBytes = null,
            sha256 = null, sourcePageUrl = "https://example.invalid",
            greenDetailKind = GreenDetailKind.EVOKER_COUNTS, greenGoodCount = 3, greenBadCount = 0,
        )
        val it = item()
        assertEquals("有效", it.displayStatusLabel())
        assertEquals("来源评级为 绿 3 项、红 0 项", it.displayGreenDetail())
        I18n.overrideForTest(I18n.Lang.EN)
        assertEquals("Valid", it.displayStatusLabel())
        assertEquals("Source rating: 3 green, 0 red", it.displayGreenDetail())
        val strong = it.copy(statusLabel = "Strong")
        assertEquals("Strong", strong.displayStatusLabel())
        val kowx = it.copy(greenDetailKind = GreenDetailKind.KOWX_VERDICT_ONLY)
        assertEquals("This source only provides valid/expired/revoked; no 3-green rating", kowx.displayGreenDetail())
    }
}
