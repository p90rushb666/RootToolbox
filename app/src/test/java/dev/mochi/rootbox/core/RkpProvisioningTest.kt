package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class RkpProvisioningTest {

    // ---- 最小 CBOR 编码器：仅测试里构造样本用 ----

    private fun cbor(value: Any?): ByteArray {
        val out = ByteArrayOutputStream()
        writeCbor(out, value)
        return out.toByteArray()
    }

    private fun writeHead(out: ByteArrayOutputStream, major: Int, value: Int) {
        when {
            value < 24 -> out.write((major shl 5) or value)
            value < 0x100 -> {
                out.write((major shl 5) or 24)
                out.write(value)
            }
            else -> {
                out.write((major shl 5) or 26)
                out.write((value ushr 24) and 0xFF)
                out.write((value ushr 16) and 0xFF)
                out.write((value ushr 8) and 0xFF)
                out.write(value and 0xFF)
            }
        }
    }

    private fun writeCbor(out: ByteArrayOutputStream, value: Any?) {
        when (value) {
            null -> out.write(0xF6)
            is Boolean -> out.write(if (value) 0xF5 else 0xF4)
            is Int -> writeHead(out, 0, value)
            is String -> {
                val bytes = value.toByteArray(Charsets.UTF_8)
                writeHead(out, 3, bytes.size)
                out.write(bytes)
            }
            is ByteArray -> {
                writeHead(out, 2, value.size)
                out.write(value)
            }
            is Map<*, *> -> {
                writeHead(out, 5, value.size)
                value.forEach { (k, v) ->
                    writeCbor(out, k)
                    writeCbor(out, v)
                }
            }
            is List<*> -> {
                writeHead(out, 4, value.size)
                value.forEach { writeCbor(out, it) }
            }
            else -> error("unsupported $value")
        }
    }

    @Test
    fun parsesOfficialSchemaFields() {
        val cbor = cbor(
            linkedMapOf(
                1 to 4,
                4 to "TEE",
                6 to true,
                7 to 20241201,
                8 to "GREEN",
            ),
        )
        val info = RkpExtension.parseProvisioningCbor(cbor)
        assertNotNull(info)
        info!!
        assertEquals(4, info.certificatesIssued)
        assertNull(info.manufacturer)
        assertEquals("TEE", info.attestedEntity)
        assertEquals("TEE 可信执行环境", info.attestedEntityLabel)
        assertEquals(true, info.isLostDevice)
        assertEquals("2024-12-01", info.patchLevelText)
        assertEquals("green", info.vbState)
        assertTrue(info.vbStateLabel!!.startsWith("green"))
    }

    @Test
    fun parsesNestedDeviceInfoAndManufacturer() {
        val digest = ByteArray(32) { it.toByte() }
        val cbor = cbor(
            linkedMapOf(
                1 to 32,
                3 to "Xiaomi",
                5 to linkedMapOf(
                    1 to "APPROVED",
                    2 to digest,
                    3 to "APPROVED",
                    4 to "Redmi/peridot/peridot:16/BP2A.250605.031.A3/OS3.0.305.0.WNPCNXM:user/release-keys",
                    6 to "PHONE",
                ),
                7 to 20260801,
                8 to "orange",
            ),
        )
        val info = RkpExtension.parseProvisioningCbor(cbor)!!
        assertEquals("Xiaomi", info.manufacturer)
        assertEquals(32, info.certificatesIssued)
        assertEquals("2026-08-01", info.patchLevelText)
        assertEquals("orange · Bootloader 已解锁", info.vbStateLabel)
        assertNull(info.attestedEntity)
        val device = info.deviceInfo
        assertNotNull(device)
        device!!
        assertEquals("APPROVED", device.approvalStatus)
        assertEquals("APPROVED", device.buildApprovalStatus)
        assertEquals("PHONE", device.deviceType)
        assertEquals(digest.joinToString("") { "%02x".format(it) }, device.vbmetaDigest)

        val parts = device.fingerprintParts
        assertNotNull(parts)
        parts!!
        assertEquals("Redmi", parts.brand)
        assertEquals("peridot", parts.product)
        assertEquals("peridot", parts.device)
        assertEquals("16", parts.androidVersion)
        assertEquals("BP2A.250605.031.A3", parts.buildId)
        assertEquals("user", parts.buildType)
    }

    @Test
    fun manufacturerOnlyMapStillWorks() {
        val cbor = cbor(linkedMapOf(3 to "nubia"))
        assertEquals("nubia", RkpExtension.parseManufacturerCbor(cbor))
        assertEquals("nubia", RkpExtension.parseProvisioningCbor(cbor)?.manufacturer)
    }

    @Test
    fun malformedOrUnknownInputsReturnNull() {
        assertNull(RkpExtension.parseProvisioningCbor(ByteArray(0)))
        // 只有未知键：视为没有 provisioning 信息
        assertNull(RkpExtension.parseProvisioningCbor(cbor(linkedMapOf(99 to "x"))))
        // map 声明 2 个键但数据截断
        assertNull(RkpExtension.parseProvisioningCbor(byteArrayOf(0xA2.toByte(), 0x01)))
        // 文本长度越界
        assertNull(RkpExtension.parseProvisioningCbor(byteArrayOf(0xA1.toByte(), 0x03, 0x7F)))
        // 顶层不是 map
        assertNull(RkpExtension.parseProvisioningCbor(cbor(listOf(1, 2, 3))))
    }

    @Test
    fun patchLevelFormattingHandlesBadValues() {
        assertEquals("2026-08-01", formatRkpPatchLevel(20260801))
        assertNull(formatRkpPatchLevel(null))
        assertNull(formatRkpPatchLevel(0))
        assertEquals("123", formatRkpPatchLevel(123))
        assertEquals("20241301", formatRkpPatchLevel(20241301))
        assertEquals("19990101", formatRkpPatchLevel(19990101))
    }

    @Test
    fun sanitizesControlCharactersAndUppercasesTokens() {
        val cbor = cbor(
            linkedMapOf(
                3 to "  Xiaomi\n Communications\tCo.,Ltd.\u0001 ",
                4 to "strong_box",
                8 to "Orange",
            ),
        )
        val info = RkpExtension.parseProvisioningCbor(cbor)!!
        assertEquals("Xiaomi Communications Co.,Ltd.", info.manufacturer)
        assertEquals("STRONG_BOX", info.attestedEntity)
        assertEquals("orange", info.vbState)
        assertEquals("StrongBox 独立安全芯片", info.attestedEntityLabel)
    }
}
