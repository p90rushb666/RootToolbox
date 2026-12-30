package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAKey
import java.util.Locale

/** 证书在链中的角色。 */
enum class KeyboxCertRole { LEAF, INTERMEDIATE, ROOT, UNKNOWN }

/** 叶证书 Subject 的 O 属性声明的密钥安全等级。 */
enum class KeyboxSecurityLevel(val label: String) {
    TEE("TEE"),
    STRONGBOX("StrongBox"),
}

/** 单张证书的解析结果（全部来自公开证书本身，不含私钥）。 */
data class KeyboxCertInfo(
    /** 在文件里的顺序编号，从 1 开始。 */
    val index: Int,
    val subject: String,
    val issuer: String,
    val serialHex: String,
    val notBefore: Long,
    val notAfter: Long,
    val signatureAlgorithm: String,
    val publicKeyAlgorithm: String,
    /** 公钥位数（RSA 模长 / EC 曲线位长），取不到时为 null。 */
    val publicKeyBits: Int?,
    /** BasicConstraints 的 CA 标记；没有该扩展时为 null。 */
    val isCa: Boolean?,
    val selfSigned: Boolean,
    val role: KeyboxCertRole,
    /** 整张证书 DER 的 SHA-256（小写十六进制）。 */
    val sha256: String,
    /** 该证书携带的 RKP provisioning 信息；非 RKP 或没有扩展时为 null。 */
    val rkp: RkpProvisioningInfo?,
    /**
     * 用链内签发者公钥验证本证书签名的结果：
     * true 通过 / false 失败 / null 自签名或链里没找到签发者。
     */
    val issuerVerified: Boolean?,
)

/** 一个 `<Key>` 块：一把密钥及它对应的证书链。 */
data class KeyboxChainInfo(
    /** `<Key algorithm="...">` 原值，如 ecdsa / rsa。 */
    val keyAlgorithm: String?,
    /** 该块里是否有非空 `<PrivateKey>`。 */
    val hasPrivateKey: Boolean,
    /** 链内证书在 [KeyboxDetail.certs] 里的顺序编号（按文件出现顺序）。 */
    val certIndexes: List<Int>,
)

/** keybox.xml 的完整解析结果：原有摘要信息 + 证书链明细 + RKP 预配信息。 */
data class KeyboxDetail(
    val meta: KeyboxMeta,
    val chains: List<KeyboxChainInfo>,
    val certs: List<KeyboxCertInfo>,
    /** 链中第一份（通常叶证书）RKP 预配信息；都没有则为 null。 */
    val rkp: RkpProvisioningInfo?,
    /**
     * 每条 `<Key>` 证书链的第一张证书（叶证书）Subject 的 O 属性。
     * 全部一致为 TEE / StrongBox 才返回对应等级；只要有一条链没有可读叶证书、
     * O 为空或取值不一致，就返回 null，避免把未知情况猜成某个等级。
     */
    val securityLevel: KeyboxSecurityLevel?,
) {
    fun cert(index: Int): KeyboxCertInfo? = certs.firstOrNull { it.index == index }
}

/**
 * 面向详情页的 keybox.xml 深度解析。
 *
 * 与 [KeyboxParser]（只算校验结果与到期时间）分开：这里按 `<Keybox>` → `<Key>` → 证书链
 * 保留结构，解析每张证书的 Subject / Issuer / 序列号 / 有效期 / 算法 / 角色 / 签发验证，
 * 以及 RKP provisioning 扩展里的完整字段。纯只读，不接触私钥内容（只记录是否存在）。
 */
object KeyboxInspector {

    fun inspect(bytes: ByteArray): KeyboxDetail {
        val meta = KeyboxParser.parse(bytes)
        val rawChains = runCatching { parseChains(bytes) }.getOrElse { emptyList() }
        val certs = ArrayList<KeyboxCertInfo>()
        val chains = ArrayList<KeyboxChainInfo>()
        val leafOrganizations = ArrayList<String?>()
        var nextIndex = 1
        val factory = CertificateFactory.getInstance("X.509")

        for (raw in rawChains) {
            // 链内第一张证书即叶证书；解析失败也保留 null，不能跳过它而误用后面的中间证书。
            leafOrganizations += raw.certificates.firstOrNull()
                ?.let { decodeCertificate(it, factory) }
                ?.let { subjectOrganization(it.subjectX500Principal.encoded) }
            val parsed = ArrayList<Pair<X509Certificate, Int>>()
            for (pem in raw.certificates) {
                val cert = decodeCertificate(pem, factory) ?: continue
                val index = nextIndex++
                parsed += cert to index
            }
            if (parsed.isEmpty()) {
                if (raw.certificates.isEmpty()) {
                    chains += KeyboxChainInfo(raw.keyAlgorithm, raw.hasPrivateKey, emptyList())
                }
                continue
            }
            val xs = parsed.map { it.first }
            val infos = parsed.map { (cert, index) ->
                val subject = cert.subjectX500Principal
                val issuer = cert.issuerX500Principal
                val selfSigned = subject == issuer
                val issuerCert = if (selfSigned) {
                    null
                } else {
                    xs.firstOrNull { it !== cert && it.subjectX500Principal == issuer }
                }
                val verified = issuerCert?.let { candidate ->
                    runCatching {
                        cert.verify(candidate.publicKey)
                        true
                    }.getOrDefault(false)
                }
                KeyboxCertInfo(
                    index = index,
                    subject = subject.name,
                    issuer = issuer.name,
                    serialHex = formatSerial(cert),
                    notBefore = cert.notBefore.time,
                    notAfter = cert.notAfter.time,
                    signatureAlgorithm = cert.sigAlgName,
                    publicKeyAlgorithm = publicKeyLabel(cert),
                    publicKeyBits = publicKeyBits(cert),
                    isCa = runCatching { cert.basicConstraints >= 0 }.getOrNull(),
                    selfSigned = selfSigned,
                    role = roleOf(cert, xs),
                    sha256 = KeyboxMeta.sha256Hex(cert.encoded),
                    rkp = RkpExtension.provisioningInfoOf(cert),
                    issuerVerified = verified,
                )
            }
            certs += infos
            chains += KeyboxChainInfo(
                keyAlgorithm = raw.keyAlgorithm,
                hasPrivateKey = raw.hasPrivateKey,
                certIndexes = infos.map { it.index },
            )
        }

        // 选第一份带厂商名的 RKP 信息；没有厂商也至少给出第一份存在的 preivisioning 信息。
        val rkp = certs.firstNotNullOfOrNull { it.rkp?.takeIf { info -> info.manufacturer != null } }
            ?: certs.firstNotNullOfOrNull { it.rkp }
        return KeyboxDetail(
            meta = meta,
            chains = chains,
            certs = certs,
            rkp = rkp,
            securityLevel = keyboxSecurityLevelOf(leafOrganizations),
        )
    }

    private fun roleOf(cert: X509Certificate, chain: List<X509Certificate>): KeyboxCertRole {
        val subject = cert.subjectX500Principal
        val issuer = cert.issuerX500Principal
        if (subject == issuer) return KeyboxCertRole.ROOT
        // 没有任何其它证书的 issuer 指向它 → 处于链的最末端，是叶证书。
        val hasChild = chain.any { it !== cert && it.issuerX500Principal == subject }
        return if (hasChild) KeyboxCertRole.INTERMEDIATE else KeyboxCertRole.LEAF
    }

    private fun formatSerial(cert: X509Certificate): String {
        val hex = cert.serialNumber.toString(16).uppercase(Locale.US)
        return if (hex.length % 2 == 0) hex else "0$hex"
    }

    private fun publicKeyLabel(cert: X509Certificate): String = runCatching {
        val key = cert.publicKey
        val alg = key.algorithm.uppercase(Locale.US)
        when {
            alg == "EC" || alg == "ECDSA" -> {
                val bits = (key as? ECPublicKey)?.params?.order?.bitLength()
                if (bits != null) "EC P-$bits" else "EC"
            }
            alg == "RSA" -> {
                val bits = (key as? RSAKey)?.modulus?.bitLength()
                if (bits != null) "RSA $bits" else "RSA"
            }
            else -> key.algorithm
        }
    }.getOrDefault(T("未知"))

    private fun publicKeyBits(cert: X509Certificate): Int? = runCatching {
        val key = cert.publicKey
        when (key) {
            is ECPublicKey -> key.params.order.bitLength()
            is RSAKey -> key.modulus.bitLength()
            else -> null
        }
    }.getOrNull()

    private fun decodeCertificate(pem: String, factory: CertificateFactory): X509Certificate? = runCatching {
        val compact = pem.filterNot { it.isWhitespace() }
        val body = if (compact.contains("BEGINCERTIFICATE")) {
            compact.substringAfter("BEGINCERTIFICATE").substringBefore("ENDCERTIFICATE")
        } else {
            compact
        }.filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        if (body.length < 64) return null
        val der = java.util.Base64.getDecoder().decode(body)
        factory.generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }.getOrNull()

    private data class RawChain(
        val keyAlgorithm: String?,
        var hasPrivateKey: Boolean,
        val certificates: MutableList<String> = ArrayList(),
    )

    /**
     * 按文档顺序抽出每个 `<Key>` 块与块内 `<Certificate>` / `<PrivateKey>`。
     *
     * 用 JDK 自带的 DOM 解析器（而不是 android.util.Xml），既能在真机上跑，也能在 JVM
     * 单元测试里直接验证真实样本。keybox.xml 只有几 KB，DOM 开销可以忽略；同时禁用 DTD
     * 与外部实体，避免恶意文件用实体展开做 XXE 或内存放大。
     */
    private fun parseChains(bytes: ByteArray): List<RawChain> {
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        runCatching { factory.isNamespaceAware = false }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { factory.isExpandEntityReferences = false }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
        val document = builder.parse(ByteArrayInputStream(bytes))
        val keys = document.getElementsByTagName("Key")
        val chains = ArrayList<RawChain>(keys.length)
        for (i in 0 until keys.length) {
            val keyElement = keys.item(i) as? Element ?: continue
            val chain = RawChain(
                keyAlgorithm = keyElement.getAttribute("algorithm").trim().takeIf { it.isNotEmpty() },
                hasPrivateKey = false,
            )
            collectKeyContent(keyElement, chain)
            chains += chain
        }
        return chains
    }

    private fun collectKeyContent(node: Node, chain: RawChain) {
        val children = node.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i) ?: continue
            if (child.nodeType != Node.ELEMENT_NODE) continue
            when ((child as Element).tagName) {
                "Certificate" -> child.textContent?.takeIf { it.isNotBlank() }?.let { chain.certificates += it }
                "PrivateKey" -> if (!child.textContent.isNullOrBlank()) chain.hasPrivateKey = true
                else -> collectKeyContent(child, chain)
            }
        }
    }
}

/**
 * 从 X.500 Name 的 DER 编码中读取 O（organizationName，OID 2.5.4.10）。
 *
 * Android 上部分夹具证书由 openssl 生成，Subject 以 UTF8String 编码；
 * 另一些来源的 RFC 2253 会把它显示成 `O=#0c03544545` 这样的十六进制串。
 * 直接读 `X500Principal.encoded` 可以同时覆盖两种形式，不依赖 RFC 2253 的显示格式。
 */
internal fun subjectOrganization(encoded: ByteArray): String? {
    val name = derElement(encoded, 0, encoded.size) ?: return null
    if (name.tag != 0x30) return null
    var rdnPos = name.contentStart
    while (rdnPos < name.end) {
        val rdn = derElement(encoded, rdnPos, name.end) ?: return null
        if (rdn.tag == 0x31) {
            var atvPos = rdn.contentStart
            while (atvPos < rdn.end) {
                val atv = derElement(encoded, atvPos, rdn.end) ?: return null
                if (atv.tag == 0x30) {
                    val type = derElement(encoded, atv.contentStart, atv.end) ?: return null
                    val isOrganization = type.tag == 0x06 &&
                        type.end - type.contentStart == 3 &&
                        encoded[type.contentStart] == 0x55.toByte() &&
                        encoded[type.contentStart + 1] == 0x04.toByte() &&
                        encoded[type.contentStart + 2] == 0x0a.toByte()
                    if (isOrganization) {
                        val value = derElement(encoded, type.end, atv.end) ?: return null
                        return decodeDirectoryString(encoded, value)
                    }
                }
                atvPos = atv.end
            }
        }
        rdnPos = rdn.end
    }
    return null
}

/**
 * 汇总各条链叶证书的 O：所有证书都存在且取值一致时才是确定等级。
 * 空列表、缺失、未知 O 或 TEE / StrongBox 混合均返回 null。
 */
internal fun keyboxSecurityLevelOf(organizations: List<String?>): KeyboxSecurityLevel? {
    if (organizations.isEmpty()) return null
    val levels = ArrayList<KeyboxSecurityLevel>(organizations.size)
    for (organization in organizations) {
        levels += when (organization?.trim()) {
            "TEE" -> KeyboxSecurityLevel.TEE
            "StrongBox" -> KeyboxSecurityLevel.STRONGBOX
            else -> return null
        }
    }
    return levels.distinct().singleOrNull()
}

private data class DerElement(val tag: Int, val contentStart: Int, val end: Int)

private fun derElement(bytes: ByteArray, offset: Int, limit: Int = bytes.size): DerElement? {
    if (offset < 0 || offset >= limit || offset >= bytes.size) return null
    val tag = bytes[offset].toInt() and 0xff
    if (tag and 0x1f == 0x1f) return null
    if (offset + 1 >= limit || offset + 1 >= bytes.size) return null
    val firstLength = bytes[offset + 1].toInt() and 0xff
    var position = offset + 2
    val length: Int
    if (firstLength and 0x80 == 0) {
        length = firstLength
    } else {
        val count = firstLength and 0x7f
        if (count == 0 || count > 4 || position + count > limit || position + count > bytes.size) return null
        var value = 0
        repeat(count) {
            value = (value shl 8) or (bytes[position++].toInt() and 0xff)
        }
        if (value < 0) return null
        length = value
    }
    if (position + length > limit || position + length > bytes.size) return null
    return DerElement(tag, position, position + length)
}

private fun decodeDirectoryString(bytes: ByteArray, value: DerElement): String? = runCatching {
    val length = value.end - value.contentStart
    if (length <= 0) return null
    when (value.tag) {
        0x0c -> String(bytes, value.contentStart, length, Charsets.UTF_8)
        0x13, 0x16 -> String(bytes, value.contentStart, length, Charsets.US_ASCII)
        0x14 -> String(bytes, value.contentStart, length, Charsets.ISO_8859_1)
        0x1e -> String(bytes, value.contentStart, length, Charset.forName("UTF-16BE"))
        0x1c -> String(bytes, value.contentStart, length, Charset.forName("UTF-32BE"))
        else -> null
    }
}.getOrNull()
