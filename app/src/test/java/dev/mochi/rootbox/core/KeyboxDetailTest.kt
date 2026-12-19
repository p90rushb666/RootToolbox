package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用仅含公钥证书（无任何私钥）的测试夹具验证证书链解析与 RKP 字段提取。
 * 夹具由 openssl 生成：RSA 根证书 → EC 中间证书 → 带 RKP provisioning 扩展的 EC 叶证书。
 */
class KeyboxDetailTest {

    private fun fixtureBytes(): ByteArray =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("keybox_chain_sample.txt")) {
            "测试夹具 keybox_chain_sample.txt 缺失"
        }.use { it.readBytes() }

    @Test
    fun parsesChainStructureRolesAndSignatureVerification() {
        val detail = KeyboxInspector.inspect(fixtureBytes())
        assertEquals(1, detail.chains.size)
        val chain = detail.chains.single()
        assertEquals("ecdsa", chain.keyAlgorithm)
        assertFalse(chain.hasPrivateKey)
        assertEquals(listOf(1, 2, 3), chain.certIndexes)
        assertEquals(3, detail.certs.size)

        val leaf = detail.cert(1)!!
        val intermediate = detail.cert(2)!!
        val root = detail.cert(3)!!

        assertEquals(KeyboxCertRole.LEAF, leaf.role)
        assertEquals(KeyboxCertRole.INTERMEDIATE, intermediate.role)
        assertEquals(KeyboxCertRole.ROOT, root.role)

        assertFalse(leaf.selfSigned)
        assertEquals(true, leaf.issuerVerified)
        assertFalse(intermediate.selfSigned)
        assertEquals(true, intermediate.issuerVerified)
        assertTrue(root.selfSigned)
        assertNull(root.issuerVerified)

        assertTrue(leaf.subject.contains("RootBox Test Leaf"))
        assertTrue(leaf.issuer.contains("RootBox Test Intermediate CA"))
        assertTrue(intermediate.issuer.contains("RootBox Test Root CA"))

        assertEquals(false, leaf.isCa)
        assertEquals(true, intermediate.isCa)
        assertEquals(true, root.isCa)

        assertEquals("EC P-256", leaf.publicKeyAlgorithm)
        assertEquals(256, leaf.publicKeyBits)
        assertEquals("EC P-256", intermediate.publicKeyAlgorithm)
        assertEquals("RSA 2048", root.publicKeyAlgorithm)
        assertEquals(2048, root.publicKeyBits)
        assertTrue(leaf.signatureAlgorithm.isNotBlank())

        val shaSet = detail.certs.map { it.sha256 }.toSet()
        assertEquals(3, shaSet.size)
        detail.certs.forEach { cert ->
            assertEquals(64, cert.sha256.length)
            assertTrue(cert.notAfter > cert.notBefore)
            assertTrue(cert.serialHex.isNotBlank())
        }
    }

    @Test
    fun extractsRkpProvisioningFieldsFromLeafCertificate() {
        val detail = KeyboxInspector.inspect(fixtureBytes())
        val leaf = detail.cert(1)!!
        val rkp = leaf.rkp
        assertNotNull(rkp)
        rkp!!
        assertEquals("Xiaomi", rkp.manufacturer)
        assertEquals(32, rkp.certificatesIssued)
        assertEquals(20260801, rkp.systemPatchLevel)
        assertEquals("2026-08-01", rkp.patchLevelText)
        assertEquals("orange", rkp.vbState)
        assertEquals("orange · Bootloader 已解锁", rkp.vbStateLabel)
        assertNull(rkp.attestedEntity)
        assertNull(rkp.isLostDevice)

        val device = rkp.deviceInfo
        assertNotNull(device)
        device!!
        assertEquals("APPROVED", device.approvalStatus)
        assertEquals("APPROVED", device.buildApprovalStatus)
        assertEquals("PHONE", device.deviceType)
        assertEquals(
            "a2a08ff434a4c2a0930cf7032023f2a68b1f1c19a34f374d7d13f69c4a5150a5",
            device.vbmetaDigest,
        )
        assertEquals(
            "Redmi/peridot/peridot:16/BP2A.250605.031.A3/OS3.0.305.0.WNPCNXM:user/release-keys",
            device.fingerprint,
        )
        val parts = device.fingerprintParts!!
        assertEquals("Redmi", parts.brand)
        assertEquals("peridot", parts.product)
        assertEquals("peridot", parts.device)
        assertEquals("16", parts.androidVersion)
        assertEquals("user", parts.buildType)

        // 中间证书 / 根证书没有 RKP 扩展
        assertNull(detail.cert(2)!!.rkp)
        assertNull(detail.cert(3)!!.rkp)
        // 整份文件的 RKP 信息取链中第一份
        assertEquals(rkp, detail.rkp)
    }

    @Test
    fun reportsPemCertificateIssueAfterRkpCertificateExtension() {
        // rkp_xiaomi_cert.txt 是只有公钥、只带 provisioning map[3] 的自签证书：
        // 证书本身是自签名根证书，RKP 字段只有厂商。
        val pem = requireNotNull(javaClass.classLoader?.getResourceAsStream("rkp_xiaomi_cert.txt"))
            .bufferedReader().use { it.readText() }
        val xml = buildString {
            append("<?xml version=\"1.0\"?><AndroidAttestation><NumberOfKeyboxes>1</NumberOfKeyboxes>")
            append("<Keybox DeviceID=\"test\"><Key algorithm=\"ecdsa\"><CertificateChain>")
            append("<NumberOfCertificates>1</NumberOfCertificates>")
            append("<Certificate format=\"pem\">").append(pem).append("</Certificate>")
            append("</CertificateChain></Key></Keybox></AndroidAttestation>")
        }.toByteArray()
        val detail = KeyboxInspector.inspect(xml)
        // 注意：这里没有 PrivateKey，所以 KeyboxParser.parse 在真机上是 invalid；本测试只关心证书解析。
        val cert = detail.certs.single()
        assertEquals(KeyboxCertRole.ROOT, cert.role)
        assertTrue(cert.selfSigned)
        assertEquals("Xiaomi", cert.rkp?.manufacturer)
        assertNull(cert.rkp?.vbState)
        assertNull(cert.rkp?.systemPatchLevel)
    }

    @Test
    fun garbageInputDoesNotCrash() {
        val detail = KeyboxInspector.inspect("not xml at all".toByteArray())
        assertTrue(detail.chains.isEmpty())
        assertTrue(detail.certs.isEmpty())
        assertNull(detail.rkp)
    }
}
