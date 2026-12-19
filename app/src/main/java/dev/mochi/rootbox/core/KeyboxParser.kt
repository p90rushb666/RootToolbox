package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class KeyboxMeta(
    val valid: Boolean,
    val keyboxCount: Int,
    val deviceId: String?,
    val algorithm: String?,
    val declaredCertificates: Int?,
    val certificateCount: Int,
    val earliestExpiry: Long?,
    /** 与 [earliestExpiry] 同一张证书的 notBefore，用来自算「剩余有效期百分比」。 */
    val earliestIssuedAt: Long? = null,
    val sha256: String,
    val size: Int,
    /** RKP 证书 provisioning 扩展 map[3] 的厂商名（如 Xiaomi / OnePlus / nubia）；非 RKP 为 null。 */
    val rkpManufacturer: String? = null,
    val error: String? = null,
) {
    /** 厂商名对应的英文品牌与固定 Logo 色（未知厂商也返回清理后的英文原值与兜底色）。 */
    val rkpBrand: RkpBrand? get() = RkpBrandCatalog.resolve(rkpManufacturer)

    fun expiryText(): String = earliestExpiry?.let { formatDate(it) } ?: T("未知")

    companion object {
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun formatDate(epochMillis: Long): String = synchronized(dateFormat) {
            dateFormat.format(Date(epochMillis))
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** Parses keybox.xml and validates the pieces Tricky Store actually needs. */
object KeyboxParser {

    fun parse(bytes: ByteArray): KeyboxMeta {
        val sha = KeyboxMeta.sha256Hex(bytes)
        var keyboxCount = 0
        var deviceId: String? = null
        var algorithm: String? = null
        var declaredCerts: Int? = null
        var privateKeys = 0
        var certificates = 0
        val validityCandidates = mutableListOf<CertValidity>()
        var sawRootTag = false
        var currentTag: String? = null
        val certificateBuffer = StringBuilder()
        val privateKeyBuffer = StringBuilder()
        // 当前 <Key> 块里的私钥与第一张证书：用来验证二者是否配对。
        var currentPrivateKey: String? = null
        var currentCertificate: String? = null
        var pairChecked = 0
        var pairMismatch = false

        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            // 不处理 DOCTYPE：keybox.xml 不需要 DTD，禁用后可以避免外部实体（XXE）类攻击，
            // 也避免恶意文件用实体展开把内存撑爆。个别实现不支持该 feature，忽略即可。
            runCatching {
                parser.setFeature("http://xmlpull.org/v1/doc/features.html#process-docdecl", false)
            }
            parser.setInput(ByteArrayInputStream(bytes), null)
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name
                        when (parser.name) {
                            "AndroidAttestation" -> sawRootTag = true
                            "Keybox" -> {
                                keyboxCount++
                                if (deviceId == null) deviceId = parser.getAttributeValue(null, "DeviceID")
                            }
                            "Key" -> {
                                if (algorithm == null) algorithm = parser.getAttributeValue(null, "algorithm")
                                currentPrivateKey = null
                                currentCertificate = null
                            }
                            "NumberOfCertificates" -> {
                                if (declaredCerts == null) {
                                    declaredCerts = parser.nextText().trim().toIntOrNull()
                                    currentTag = null
                                }
                            }
                            "Certificate" -> certificateBuffer.setLength(0)
                            "PrivateKey" -> privateKeyBuffer.setLength(0)
                        }
                    }

                    XmlPullParser.TEXT -> {
                        when (currentTag) {
                            "Certificate" -> certificateBuffer.append(parser.text)
                            "PrivateKey" -> privateKeyBuffer.append(parser.text)
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        when (parser.name) {
                            "Certificate" -> {
                                certificates++
                                val text = certificateBuffer.toString()
                                parseCertificate(text)?.let { validityCandidates += it }
                                if (currentCertificate == null) currentCertificate = text
                            }
                            "PrivateKey" -> {
                                if (privateKeyBuffer.isNotBlank()) {
                                    privateKeys++
                                    currentPrivateKey = privateKeyBuffer.toString()
                                }
                            }
                            "Key" -> {
                                val key = currentPrivateKey
                                val cert = currentCertificate
                                if (key != null && cert != null) {
                                    // null = 无法判定（例如加密私钥），不当作失败。
                                    when (privateKeyMatchesCertificate(key, cert)) {
                                        true -> pairChecked++
                                        false -> pairMismatch = true
                                        null -> Unit
                                    }
                                }
                                currentPrivateKey = null
                                currentCertificate = null
                            }
                        }
                        currentTag = null
                    }
                }
                event = parser.next()
            }
        } catch (t: Throwable) {
            DiagLog.error("keybox", "XML 解析失败", t)
            return KeyboxMeta(
                valid = false,
                keyboxCount = 0,
                deviceId = null,
                algorithm = null,
                declaredCertificates = null,
                certificateCount = 0,
                earliestExpiry = null,
                rkpManufacturer = null,
                sha256 = sha,
                size = bytes.size,
                error = tf("XML 解析失败：%s: %s", t.javaClass.simpleName, t.message),
            )
        }

        val error = when {
            !sawRootTag -> T("缺少 <AndroidAttestation> 根标签")
            keyboxCount == 0 -> T("没有 <Keybox> 节点")
            privateKeys == 0 -> T("没有可用的 <PrivateKey>")
            certificates == 0 -> T("没有可用的 <Certificate>")
            pairMismatch -> T("私钥与证书不匹配：写入后 Tricky Store 无法使用这份 keybox")
            else -> null
        }

        if (pairChecked > 0) {
            DiagLog.info("keybox", "私钥/证书配对校验通过 $pairChecked 组")
        }

        // 同一张证书的签发/到期时间一起取：百分比 = 剩余时间 / 该证书自身总有效期。
        val earliest = validityCandidates.minByOrNull { it.expiresAt }
        // 链中任意一张证书带 RKP provisioning 扩展即可；通常就是叶证书。
        val rkpManufacturer = validityCandidates.firstNotNullOfOrNull { it.manufacturer }
        return KeyboxMeta(
            valid = error == null,
            keyboxCount = keyboxCount,
            deviceId = deviceId,
            algorithm = algorithm,
            declaredCertificates = declaredCerts,
            certificateCount = certificates,
            earliestExpiry = earliest?.expiresAt,
            earliestIssuedAt = earliest?.issuedAt,
            sha256 = sha,
            size = bytes.size,
            rkpManufacturer = rkpManufacturer,
            error = error,
        )
    }

    /**
     * keybox.xml 里的 <Certificate> 常见两种写法：完整 PEM（带 BEGIN/END 头）和裸 base64（没有头），
     * 还可能被 XML 换行、缩进切开。只认 PEM 会解析失败，导致「最早到期」偶尔显示未知，所以这里
     * 统一去掉空白后按 base64 解码，再交给 X509 解析；失败才返回 null。
     */
    /**
     * 判断某段私钥是否真的签得出该证书的公钥。
     *
     * 做法不是「从私钥推导公钥」（EC 的标准 API 拿不到），而是用私钥签一段固定数据、
     * 再用证书公钥验签：验得通就说明配对，纯密码学证明，不需要引入 BouncyCastle。
     *
     * @return true 配对 / false 不配对 / null 无法判定（例如加密私钥、未知算法）。
     */
    internal fun privateKeyMatchesCertificate(privateKeyPem: String, certificatePem: String): Boolean? {
        val keyDer = privateKeyDer(privateKeyPem) ?: return null
        val certDer = pemBody(certificatePem, "CERTIFICATE") ?: return null
        val privateKey = runCatching {
            val spec = java.security.spec.PKCS8EncodedKeySpec(keyDer)
            runCatching { java.security.KeyFactory.getInstance("EC").generatePrivate(spec) }
                .recoverCatching { java.security.KeyFactory.getInstance("RSA").generatePrivate(spec) }
                .getOrNull()
        }.getOrNull() ?: return null

        val cert = runCatching {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        }.getOrNull() ?: return null

        // 公私钥算法类别不同（如 EC 私钥配 RSA 证书）一定是「不配对」，不能返回 null 当「无法判定」放行。
        val keyAlg = privateKey.algorithm.uppercase(Locale.US)
        val certAlg = cert.publicKey.algorithm.uppercase(Locale.US)
        val sameFamily = when {
            (keyAlg == "EC" || keyAlg == "ECDSA") && (certAlg == "EC" || certAlg == "ECDSA") -> true
            keyAlg == "RSA" && certAlg == "RSA" -> true
            else -> false
        }
        if (!sameFamily) return false

        // 摘要算法按曲线位长选（P-256→SHA-256、P-384→SHA-384、P-521→SHA-512）。
        // 注意：ECDSA 允许摘要短于曲线（SHA-256 配 P-384 验签并不「必然失败」），
        // 这里只是与常见工具链保持一致；旧注释把技术细节说错了。
        val signatureAlgorithm = when (keyAlg) {
            "EC", "ECDSA" -> {
                val bits = runCatching {
                    (privateKey as? java.security.interfaces.ECPrivateKey)?.params?.curve?.field?.fieldSize
                }.getOrNull()
                when {
                    bits == null || bits <= 256 -> "SHA256withECDSA"
                    bits <= 384 -> "SHA384withECDSA"
                    else -> "SHA512withECDSA"
                }
            }
            "RSA" -> "SHA256withRSA"
            else -> return null
        }
        return try {
            val probe = "rootbox-keybox-pairing-probe".toByteArray()
            val signer = java.security.Signature.getInstance(signatureAlgorithm)
            signer.initSign(privateKey)
            signer.update(probe)
            val signature = signer.sign()
            val verifier = java.security.Signature.getInstance(signatureAlgorithm)
            verifier.initVerify(cert.publicKey)
            verifier.update(probe)
            verifier.verify(signature)
        } catch (t: Throwable) {
            // 同类算法下签名 / 验签抛异常通常意味着密钥不配对（曲线号不同、密钥长度不同等），
            // 不再把它当「无法判定」放行；否则不配对的 keybox 会被判成有效。
            DiagLog.warn("keybox", "私钥/证书配对验签异常：${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /**
     * 取私钥 DER：支持 PKCS#8（`BEGIN PRIVATE KEY`）与 SEC1（`BEGIN EC PRIVATE KEY`）。
     * 旧实现只认 marker "PRIVATEKEY"：SEC1 的 `BEGIN EC PRIVATE KEY` 头没被剥掉，
     * 头里字母混进 base64 解码出垃圾，配对校验永远拿不到私钥而跳过。
     */
    private fun privateKeyDer(pem: String): ByteArray? {
        val compact = pem.filterNot { it.isWhitespace() }
        val isSec1 = compact.contains("BEGINECPRIVATEKEY")
        val marker = if (isSec1) "ECPRIVATEKEY" else "PRIVATEKEY"
        val wrapped = compact.contains("BEGIN$marker") && compact.contains("END$marker")
        val body = if (wrapped) {
            compact.substringAfter("BEGIN$marker").substringBefore("END$marker")
        } else {
            compact
        }.filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        if (body.length < 32) return null
        val der = runCatching { java.util.Base64.getDecoder().decode(body) }.getOrNull() ?: return null
        return if (isSec1) wrapSec1AsPkcs8(der) else der
    }

    /**
     * SEC1 ECPrivateKey 不能直接交给 PKCS8EncodedKeySpec：按 RFC 5958 包成
     * `SEQUENCE { INTEGER 0, SEQUENCE { id-ecPublicKey OID, curve OID }, OCTET STRING(sec1) }`。
     * 曲线 OID 从 SEC1 的 [0] parameters 里取；缺曲线参数时返回 null（无法判定）。
     */
    internal fun wrapSec1AsPkcs8(sec1: ByteArray): ByteArray? {
        if (sec1.size < 8 || (sec1[0].toInt() and 0xFF) != 0x30) return null
        val (seqLen, seqOffset) = derLength(sec1, 1) ?: return null
        val seqEnd = seqOffset + seqLen
        if (seqEnd > sec1.size) return null
        var pos = seqOffset
        var oidTlv: ByteArray? = null
        val innerBody = java.io.ByteArrayOutputStream()
        while (pos < seqEnd) {
            val tag = sec1[pos].toInt() and 0xFF
            val (len, contentStart) = derLength(sec1, pos + 1) ?: return null
            val contentEnd = contentStart + len
            if (contentEnd > seqEnd) return null
            if (tag == 0xA0) {
                // parameters [0] EXPLICIT ECParameters：内容应是一个 OID TLV。
                // 曲线 OID 归 AlgorithmIdentifier 携带；按 OpenSSL 的惯例把它从内层 SEC1 里移除，
                // 这样包出来的 PKCS#8 与 `openssl pkcs8 -topk8` 输出逐字节一致。
                val inner = sec1.copyOfRange(contentStart, contentEnd)
                if (inner.isNotEmpty() && (inner[0].toInt() and 0xFF) == 0x06) oidTlv = inner
            } else {
                innerBody.write(sec1, pos, contentEnd - pos)
            }
            pos = contentEnd
        }
        val curveOid = oidTlv ?: return null
        val ecPublicKeyOid = byteArrayOf(0x06, 0x07, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x02, 0x01)
        val algorithm = derTlv(0x30, ecPublicKeyOid + curveOid)
        val version = byteArrayOf(0x02, 0x01, 0x00)
        val innerSec1 = derTlv(0x30, innerBody.toByteArray())
        val octet = derTlv(0x04, innerSec1)
        return derTlv(0x30, version + algorithm + octet)
    }

    /** 读取 DER 长度字段：返回 (内容长度, 内容起始偏移)。 */
    private fun derLength(data: ByteArray, offset: Int): Pair<Int, Int>? {
        if (offset >= data.size) return null
        val first = data[offset].toInt() and 0xFF
        if (first < 0x80) return first to offset + 1
        val count = first and 0x7F
        if (count == 0 || count > 4 || offset + 1 + count > data.size) return null
        var len = 0L
        for (i in 0 until count) {
            len = (len shl 8) or (data[offset + 1 + i].toInt() and 0xFF).toLong()
        }
        if (len < 0 || len > Int.MAX_VALUE) return null
        return len.toInt() to (offset + 1 + count)
    }

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val len = content.size
        val header = when {
            len < 0x80 -> byteArrayOf(tag.toByte(), len.toByte())
            len < 0x100 -> byteArrayOf(tag.toByte(), 0x81.toByte(), len.toByte())
            else -> byteArrayOf(tag.toByte(), 0x82.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte())
        }
        return header + content
    }

    /** 去掉 PEM 头尾与空白后按 base64 解码；解不出来返回 null。 */
    private fun pemBody(text: String, marker: String): ByteArray? {
        val compact = text.filterNot { it.isWhitespace() }
        val body = if (compact.contains("BEGIN$marker")) {
            compact.substringAfter("BEGIN$marker").substringBefore("END$marker")
        } else {
            compact
        }.filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        if (body.length < 32) return null
        return runCatching { java.util.Base64.getDecoder().decode(body) }.getOrNull()
    }

    private data class CertValidity(
        val issuedAt: Long,
        val expiresAt: Long,
        val manufacturer: String?,
    )

    private fun parseCertificate(pem: String): CertValidity? = try {
        val compact = pem.filterNot { it.isWhitespace() }
        val body = if (compact.contains("BEGINCERTIFICATE")) {
            compact.substringAfter("BEGINCERTIFICATE").substringBefore("ENDCERTIFICATE")
        } else {
            compact
        }.filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        if (body.length < 64) {
            null
        } else {
            val der = java.util.Base64.getDecoder().decode(body)
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            CertValidity(
                issuedAt = certificate.notBefore.time,
                expiresAt = certificate.notAfter.time,
                manufacturer = RkpExtension.manufacturerOf(certificate),
            )
        }
    } catch (_: Throwable) {
        null
    }
}
