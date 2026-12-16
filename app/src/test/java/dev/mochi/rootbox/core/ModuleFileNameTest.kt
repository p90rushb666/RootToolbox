package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v2.8.0 回归测试：模块下载文件名用 `@` 分隔，id 前缀重叠（magisk / magisk-alpha 等 5 对）
 * 不会再互相命中取错文件；旧格式 `-` 命名在传了 knownIds 时也能正确排除。
 */
class ModuleFileNameTest {

    private fun dl(name: String) = DownloadedModule(name, "/tmp/$name", 1, 0)

    @Test
    fun updateSafeFileNameUsesAtSeparator() {
        assertEquals("magisk@27.0.zip", ModuleDownloadStore.safeFileName("magisk", "27.0"))
        assertEquals("magisk-alpha@1.2.zip", ModuleDownloadStore.safeFileName("magisk-alpha", "1.2"))
    }

    @Test
    fun forModuleDoesNotMatchOverlappingPrefix() {
        val files = listOf(dl("magisk-alpha@1.2.zip"))
        assertNull(ModuleDownloadStore.forModule(files, "magisk"))
        assertNotNull(ModuleDownloadStore.forModule(files, "magisk-alpha"))
    }

    @Test
    fun forModuleLegacyNamesDisambiguatedByKnownIds() {
        val files = listOf(dl("magisk-alpha-1.2.zip"))
        // 旧格式名：没传 knownIds 时沿用旧逻辑；传了就排除属于更长 id 的文件
        assertNull(ModuleDownloadStore.forModule(files, "magisk", listOf("magisk", "magisk-alpha")))
        assertNotNull(ModuleDownloadStore.forModule(files, "magisk-alpha", listOf("magisk", "magisk-alpha")))
    }

    @Test
    fun catalogFindInPrefersNewFormatAndHandlesLegacy() {
        val files = listOf(
            CatalogDownload("magisk-alpha@1.2.zip", "/x/magisk-alpha@1.2.zip", 1, 0),
        )
        assertNull(CatalogDownloadStore.findIn(files, "magisk"))
        assertNotNull(CatalogDownloadStore.findIn(files, "magisk-alpha"))

        val legacy = listOf(CatalogDownload("magisk-alpha-1.2.zip", "/x/magisk-alpha-1.2.zip", 1, 0))
        assertNull(CatalogDownloadStore.findIn(legacy, "magisk", listOf("magisk", "magisk-alpha")))
        assertNotNull(CatalogDownloadStore.findIn(legacy, "magisk-alpha", listOf("magisk", "magisk-alpha")))
    }

    @Test
    fun catalogFileNameUsesAtSeparator() {
        assertEquals("magisk@v27.0.zip", CatalogDownloadStore.fileName("magisk", "v27.0", "magisk.zip"))
        assertEquals("tricky-store@1.0.apk", CatalogDownloadStore.fileName("tricky-store", "1.0", "app.apk"))
    }
}
