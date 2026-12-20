package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class RkpBrandTest {

    private fun tlv(tag: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        require(body.size < 0x80)
        out.write(body.size)
        out.write(body)
        return out.toByteArray()
    }

    /** CBOR 只取 map[3] 文本，顺带验证其它 key 的跳过逻辑。 */
    @Test
    fun parsesManufacturerAndSkipsOtherMapValues() {
        // {1: 123, 3: "nubia", 4: "TEE", 6: false}
        val cbor = byteArrayOf(
            0xA4.toByte(),
            0x01, 0x18, 0x7B,
            0x03, 0x65, 'n'.code.toByte(), 'u'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 'a'.code.toByte(),
            0x04, 0x63, 'T'.code.toByte(), 'E'.code.toByte(), 'E'.code.toByte(),
            0x06, 0xF4.toByte(),
        )
        assertEquals("nubia", RkpExtension.parseManufacturerCbor(cbor))
    }

    /** X509 getExtensionValue 外层 OCTET STRING + 内层 OCTET STRING + CBOR。 */
    @Test
    fun unwrapsNestedOctetStringWrappers() {
        val cbor = byteArrayOf(
            0xA2.toByte(),
            0x01, 0x18, 0x7B,
            0x03, 0x66, 'X'.code.toByte(), 'i'.code.toByte(), 'a'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 'i'.code.toByte(),
        )
        val inner = tlv(0x04, cbor)
        val outer = tlv(0x04, inner)
        assertEquals("Xiaomi", RkpExtension.manufacturerFromExtensionValue(outer))
        assertEquals("Xiaomi", RkpExtension.manufacturerFromExtensionValue(inner))
    }

    @Test
    fun readsXiaomiFromRealX509CertificateExtension() {
        val stream = requireNotNull(javaClass.classLoader?.getResourceAsStream("rkp_xiaomi_cert.txt"))
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(stream) as X509Certificate
        assertEquals("Xiaomi", RkpExtension.manufacturerOf(cert))

        val brand = RkpBrandCatalog.resolve(RkpExtension.manufacturerOf(cert))
        assertEquals("Xiaomi", brand?.name)
        assertEquals(0xFFFF6900, brand?.color)
    }

    @Test
    fun resolvesKnownBrandsWithLogoColors() {
        assertEquals("Xiaomi", RkpBrandCatalog.resolve("Xiaomi Communications Co., Ltd.")?.name)
        assertEquals("OnePlus", RkpBrandCatalog.resolve("OnePlus Technology (Shenzhen) Co., Ltd.")?.name)
        assertEquals(0xFFEB0028, RkpBrandCatalog.resolve("OnePlus")?.color)
        assertEquals("Nubia", RkpBrandCatalog.resolve("nubia")?.name)
        // 与 OnePlus 红（0xFFEB0028）必须明显不同色，胶囊上才分得清
        assertEquals(0xFFC026D3, RkpBrandCatalog.resolve("nubia")?.color)
        val realme = RkpBrandCatalog.resolve("realme")
        assertEquals("Realme", realme?.name)
        assertEquals(0xFFE7AE00, realme?.color)
        assertEquals("Samsung", RkpBrandCatalog.resolve("Samsung Electronics")?.name)
        assertEquals("OPPO", RkpBrandCatalog.resolve("OPPO")?.name)
        assertEquals("vivo", RkpBrandCatalog.resolve("vivo")?.name)
        assertEquals("HONOR", RkpBrandCatalog.resolve("HONOR Device Co., Ltd.")?.name)
    }

    @Test
    fun unknownManufacturerFallsBackToRawNameAndFixedColor() {
        val brand = RkpBrandCatalog.resolve("Acme Mobile")
        assertEquals("Acme Mobile", brand?.name)
        assertEquals(RkpBrandCatalog.FALLBACK_COLOR, brand?.color)
        assertEquals("Acme Mobile", brand?.manufacturer)
        assertNull(RkpBrandCatalog.resolve(null))
        assertNull(RkpBrandCatalog.resolve("   "))
    }

    @Test
    fun invalidCborReturnsNull() {
        assertNull(RkpExtension.parseManufacturerCbor(byteArrayOf()))
        assertNull(RkpExtension.parseManufacturerCbor(byteArrayOf(0xA1.toByte(), 0x03)))
        assertNull(RkpExtension.manufacturerFromExtensionValue(null))
        assertNull(RkpExtension.manufacturerFromExtensionValue(byteArrayOf(0x30, 0x00)))
    }
}
