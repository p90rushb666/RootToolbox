package dev.mochi.rootbox.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * v2.7.1 回归测试：安装目标路径校验 + 备份目录别名去重。
 *
 * 红线：写入目标必须是白名单根下的**精确** keybox.xml，
 * 文件名不能靠 endsWith 蒙混（otherkeybox.xml）；OMK 的目录符号链接
 * （/data/adb/omk/omkdata -> /data/misc/keystore/omk）只能折叠一次，不能重复扫描。
 */
@RunWith(AndroidJUnit4::class)
class InstallSafetyTest {

    @Test
    fun canonicalTargetsPassValidation() {
        listOf(
            "/data/adb/tricky_store/keybox.xml",
            "/data/adb/omk/omkdata/keybox.xml",
            "/data/misc/keystore/omk/keybox.xml",
            "/data/adb/modules/teesimulator/keybox.xml",
        ).forEach { path ->
            assertNull("应通过: $path", KeyboxInstaller.targetPathError(path))
        }
    }

    @Test
    fun suffixLookalikeFilenameIsRejected() {
        // 旧实现只做 endsWith("keybox.xml")，otherkeybox.xml 也能过 —— 现在必须精确等于 keybox.xml。
        assertNotNull(KeyboxInstaller.targetPathError("/data/adb/tricky_store/otherkeybox.xml"))
        assertNotNull(KeyboxInstaller.targetPathError("/data/adb/tricky_store/mykeybox.xml"))
        assertNotNull(KeyboxInstaller.targetPathError("/data/adb/tricky_store/keybox.xml.bak"))
    }

    @Test
    fun traversalAndMalformedPathsAreRejected() {
        listOf(
            "",
            "data/adb/tricky_store/keybox.xml",          // 非绝对路径
            "/data/local/tmp/keybox.xml",                // 白名单之外
            "/system/etc/keybox.xml",
            "/data/adb/tricky_store/../secret/keybox.xml",
            "/data/adb/./keybox.xml",
            "/data/adb//keybox.xml",
            "/data/adb/tricky_store/keybox.xml/",
            "/data/adb/tricky_store/keybox.xml\n",
        ).forEach { path ->
            assertNotNull("应拒绝: $path", KeyboxInstaller.targetPathError(path))
        }
    }

    @Test
    fun backupDirectoriesFoldOmkSymlinkAlias() {
        // /data/adb/omk/omkdata 是指到 /data/misc/keystore/omk 的目录链接：
        // 两个路径同时出现时只应扫描一次，否则同一批备份会被列两遍。
        val dirs = BackupStore.directories(
            "/data/adb/omk/omkdata/keybox.xml",
            "/data/misc/keystore/omk/keybox.xml",
        )
        assertEquals(
            listOf("/data/misc/keystore/omk", "/data/adb/tricky_store"),
            dirs,
        )
    }

    @Test
    fun distinctDirectoriesAreKept() {
        val dirs = BackupStore.directories(
            "/data/adb/tricky_store/keybox.xml",
            null,
        )
        assertEquals(
            listOf("/data/adb/tricky_store", "/data/misc/keystore/omk"),
            dirs,
        )
    }
}
