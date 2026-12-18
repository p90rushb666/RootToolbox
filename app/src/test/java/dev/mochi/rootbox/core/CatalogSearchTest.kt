package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogSearchTest {

    private fun module(
        id: String,
        name: String,
        category: String = "app",
        repo: String = "owner/$name",
        description: String? = null,
        note: String? = null,
    ) = CatalogModule(id, name, category, repo, description, note)

    @Test
    fun searchMatchesNameDescriptionRepoAndCategoryTitleIgnoringCase() {
        val index = CatalogIndex(
            version = 2,
            updatedAt = null,
            categories = listOf(
                CatalogCategory("app", "软件", 1),
                CatalogCategory("hide", "隐藏", 2),
                CatalogCategory("tee", "TEE 模拟", 3),
            ),
            modules = listOf(
                module("magisk", "Magisk", description = "经典 Root 与模块管理器"),
                module("shamiko", "Shamiko", category = "hide", repo = "LSPosed/LSPosed.github.io"),
                module("pif", "Play Integrity Fork", category = "tee", description = "修正判定，支持自定义属性"),
                module("bindhosts", "bindhosts", category = "tee", repo = "bindhosts/bindhosts"),
            ),
        )

        // 分类标题
        assertEquals(listOf("Shamiko"), index.search("隐藏").map { it.name })
        // 仓库 / 作者
        assertEquals(listOf("Shamiko"), index.search("lsposed").map { it.name })
        // 简介
        assertEquals(listOf("Play Integrity Fork"), index.search("自定义属性").map { it.name })
        // 名称，忽略大小写；分类标题含 TEE 也能命中 tee 分类
        assertEquals(setOf("Play Integrity Fork", "bindhosts"), index.search("tee").map { it.name }.toSet())
        // 空白与无结果
        assertEquals(emptyList<CatalogModule>(), index.search("   "))
        assertEquals(emptyList<CatalogModule>(), index.search("不存在的关键词"))
    }

    @Test
    fun categoryTitleFallsBackToId() {
        val index = CatalogIndex(2, null, listOf(CatalogCategory("app", "软件", 1)), emptyList())
        assertEquals("软件", index.categoryTitle("app"))
        assertEquals("legacy", index.categoryTitle("legacy"))
    }

    private fun asset(name: String, size: Long, url: String = "https://example.invalid/$name") =
        ReleaseAsset(name, size, url)

    @Test
    fun pickAssetSkipsDebugAndSpoofedVariants() {
        // KernelSU-Next：spoofed 比普通版大 2KB，旧实现会误选 spoofed
        val ksun = listOf(
            asset("KernelSU_Next_v3.4.2-spoofed_33355-release.apk", 16_293_000),
            asset("KernelSU_Next_v3.4.2_33355-release.apk", 16_291_000),
            asset("aarch64_android14-6.1_kernelsu.ko", 500_000),
        )
        assertEquals(
            "KernelSU_Next_v3.4.2_33355-release.apk",
            ModuleCatalogStore.pickAsset(ksun, primaryAbi = "arm64-v8a")?.name,
        )

        // Magisk：app-debug.apk 更大，必须选中正式版
        val magisk = listOf(
            asset("app-debug.apk", 36_166_000),
            asset("Magisk-v31.1.apk", 10_428_000),
        )
        assertEquals("Magisk-v31.1.apk", ModuleCatalogStore.pickAsset(magisk, primaryAbi = "arm64-v8a")?.name)
    }

    @Test
    fun pickAssetPrefersPrimaryAbiApkOverLargerZip() {
        val fina = listOf(
            asset("FinaSU_v2.0.6_33434-release.apk", 30_307_000),
            asset("FinaSU_v2.0.6_kernel-bundle.zip", 46_181_000),
        )
        assertEquals("FinaSU_v2.0.6_33434-release.apk", ModuleCatalogStore.pickAsset(fina, "arm64-v8a")?.name)

        val suki = listOf(
            asset("SukiSU_Nova_v3.0.0_35000-arm64-v8a-release.apk", 11_734_000),
            asset("SukiSU_Nova_v3.0.0_35000-armeabi-v7a-release.apk", 9_330_000),
            asset("lkm-aarch64-android14-6.1_kernelsu.ko", 676_000),
        )
        assertEquals(
            "SukiSU_Nova_v3.0.0_35000-arm64-v8a-release.apk",
            ModuleCatalogStore.pickAsset(suki, "arm64-v8a")?.name,
        )

        // 只有不支持的 ABI 命名时也回退到同规则里较大的 apk
        assertEquals(
            "SukiSU_Nova_v3.0.0_35000-arm64-v8a-release.apk",
            ModuleCatalogStore.pickAsset(suki, "x86")?.name,
        )
    }

    @Test
    fun pickAssetReturnsNullWhenNoUsableFile() {
        assertNull(ModuleCatalogStore.pickAsset(emptyList(), "arm64-v8a"))
        assertNull(
            ModuleCatalogStore.pickAsset(
                listOf(asset("ksud-aarch64-linux-android", 6_694_000)),
                "arm64-v8a",
            ),
        )
    }
}
