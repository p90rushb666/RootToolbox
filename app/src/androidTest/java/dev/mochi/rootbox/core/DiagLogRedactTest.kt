package dev.mochi.rootbox.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 诊断日志脱敏的回归测试（设备端）。
 *
 * 红线：任何进入日志的文本都不能把 keybox 私钥带出去。两条规则——
 * `<PrivateKey>` 块整体替换，80 字符以上的连续 base64 一律替换。
 */
@RunWith(AndroidJUnit4::class)
class DiagLogRedactTest {

    @Test
    fun privateKeyBlockIsFullyRedacted() {
        val pemBody = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgAbCdEfGh"
        val input = "<PrivateKey format=\"pem\">$pemBody</PrivateKey>"
        val out = DiagLog.redact(input)

        assertTrue("应保留标签以便排查", out.contains("<PrivateKey"))
        assertTrue("应保留闭合标签", out.contains("</PrivateKey>"))
        assertTrue("应写入 REDACTED 标记", out.contains("[REDACTED]"))
        assertFalse("私钥正文不能残留", out.contains(pemBody))
    }

    @Test
    fun longBase64IsRedactedEvenWithoutTags() {
        val base64 = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo".repeat(4)
        assertTrue("测试数据本身要超过 80 字符", base64.length > 80)

        val out = DiagLog.redact("body=$base64 end")

        assertFalse("长 base64 不能残留", out.contains(base64))
        assertTrue(out.contains("[REDACTED]"))
        assertTrue("前后普通文本要保留", out.contains("body=") && out.contains(" end"))
    }

    @Test
    fun sha256HexAndNormalLogsSurviveUntouched() {
        val sha = "a1b2c3d4".repeat(8) // 64 字符的十六进制哈希
        val text = "sha256=$sha 编译完成 10/10 个应用"
        assertEquals(text, DiagLog.redact(text))
    }

    @Test
    fun shortBase64LikeTextIsNotTouched() {
        val short = "QWxhZGRpbjpvcGVuIHNlc2FtZQ=="
        assertEquals(short, DiagLog.redact(short))
    }

    @Test
    fun loggedEntryIsRedactedAtInsertion() {
        DiagLog.clear()
        DiagLog.info("test", "<PrivateKey>MIIEvQIBADANBgkqhkiG9w0BAQEFAASC</PrivateKey>")
        val entry = DiagLog.entries.value.lastOrNull()
        assertTrue("日志入库时应已脱敏", entry != null && entry.message.contains("[REDACTED]"))
        assertFalse("入库后不应残留私钥片段", entry!!.message.contains("MIIEvQIBADANBgkqhkiG9w0BAQEFAASC"))
        DiagLog.clear()
    }
}
