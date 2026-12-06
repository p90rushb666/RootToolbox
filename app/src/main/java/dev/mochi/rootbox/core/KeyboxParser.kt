package dev.mochi.rootbox.core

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
    val sha256: String,
    val size: Int,
    val error: String? = null,
) {
    fun expiryText(): String = earliestExpiry?.let { formatDate(it) } ?: "未知"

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
        val expiryCandidates = mutableListOf<Long>()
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
                                parseCertificate(text)?.let { expiryCandidates += it }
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
                sha256 = sha,
                size = bytes.size,
                error = "XML 解析失败：${t.javaClass.simpleName}: ${t.message}",
            )
        }

        val error = when {
            !sawRootTag -> "缺少 <AndroidAttestation> 根标签"
            keyboxCount == 0 -> "没有 <Keybox> 节点"
            privateKeys == 0 -> "没有可用的 <PrivateKey>"
            certificates == 0 -> "没有可用的 <Certificate>"
            pairMismatch -> "私钥与证书不匹配：写入后 Tricky Store 无法使用这份 keybox"
            else -> null
        }

        if (pairChecked > 0) {
            DiagLog.info("keybox", "私钥/证书配对校验通过 $pairChecked 组")
        }

        return KeyboxMeta(
            valid = error == null,
            keyboxCount = keyboxCount,
            deviceId = deviceId,
            algorithm = algorithm,
            declaredCertificates = declaredCerts,
            certificateCount = certificates,
            earliestExpiry = expiryCandidates.minOrNull(),
            sha256 = sha,
            size = bytes.size,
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
    private fun privateKeyMatchesCertificate(privateKeyPem: String, certificatePem: String): Boolean? {
        val keyDer = pemBody(privateKeyPem, "PRIVATEKEY") ?: return null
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

        // 摘要算法必须跟着曲线位长走：P-384 / P-521 用 SHA-256 签名会导致长度不匹配、
        // 验签直接失败，把合法的 keybox 误判成「私钥与证书不配对」。
        val signatureAlgorithm = when (privateKey.algorithm.uppercase(Locale.US)) {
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
        return runCatching {
            val probe = "rootbox-keybox-pairing-probe".toByteArray()
            val signer = java.security.Signature.getInstance(signatureAlgorithm)
            signer.initSign(privateKey)
            signer.update(probe)
            val signature = signer.sign()
            val verifier = java.security.Signature.getInstance(signatureAlgorithm)
            verifier.initVerify(cert.publicKey)
            verifier.update(probe)
            verifier.verify(signature)
        }.getOrNull()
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
        return runCatching { android.util.Base64.decode(body, android.util.Base64.DEFAULT) }.getOrNull()
    }

    private fun parseCertificate(pem: String): Long? = try {
        val compact = pem.filterNot { it.isWhitespace() }
        val body = if (compact.contains("BEGINCERTIFICATE")) {
            compact.substringAfter("BEGINCERTIFICATE").substringBefore("ENDCERTIFICATE")
        } else {
            compact
        }.filter { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
        if (body.length < 64) {
            null
        } else {
            val der = android.util.Base64.decode(body, android.util.Base64.DEFAULT)
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            certificate.notAfter.time
        }
    } catch (_: Throwable) {
        null
    }
}
