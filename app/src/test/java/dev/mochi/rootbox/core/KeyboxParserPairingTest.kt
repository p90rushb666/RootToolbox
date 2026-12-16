package dev.mochi.rootbox.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Base64

/**
 * v2.8.0 回归测试：私钥 / 证书配对校验（KeyboxParser）。
 *
 * 夹具由 OpenSSL 生成（EC P-256，一次性测试密钥）：
 * - sec1Pem: BEGIN EC PRIVATE KEY（SEC1）—— 旧实现只剥 PKCS#8 头，这里会解不出私钥而跳过校验；
 * - pkcs8Pem: 同一把密钥的 PKCS#8 形式；
 * - certPem: 与该密钥配对的自签证书；
 * - otherCertPem: 另一把密钥的证书（不配对）。
 */
class KeyboxParserPairingTest {

    private val sec1Pem = """
-----BEGIN EC PRIVATE KEY-----
MHcCAQEEIIetOnzclg9ncblCovr/4+dNwWLfpkVB+7dO0LOcewjYoAoGCCqGSM49
AwEHoUQDQgAE5p7hiVyBfMB3dNoVyR943jG2gqvHfvvP37pVk8BRpWNRKeYtdYN8
z7J1aTU4Pxj6jfVXYkrFUdh5+RJxt7KpaQ==
-----END EC PRIVATE KEY-----
"""

    private val pkcs8Pem = """
-----BEGIN PRIVATE KEY-----
MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQgh606fNyWD2dxuUKi
+v/j503BYt+mRUH7t07Qs5x7CNihRANCAATmnuGJXIF8wHd02hXJH3jeMbaCq8d+
+8/fulWTwFGlY1Ep5i11g3zPsnVpNTg/GPqN9VdiSsVR2Hn5EnG3sqlp
-----END PRIVATE KEY-----
"""

    private val certPem = """
-----BEGIN CERTIFICATE-----
MIIBizCCATGgAwIBAgIUHZzA+CWUyuXjuTIKVVnsdsI/ScowCgYIKoZIzj0EAwIw
GzEZMBcGA1UEAwwQUm9vdFRvb2xib3ggVGVzdDAeFw0yNjEyMTYxMjI5NDVaFw0z
NjEyMTMxMjI5NDVaMBsxGTAXBgNVBAMMEFJvb3RUb29sYm94IFRlc3QwWTATBgcq
hkjOPQIBBggqhkjOPQMBBwNCAATmnuGJXIF8wHd02hXJH3jeMbaCq8d++8/fulWT
wFGlY1Ep5i11g3zPsnVpNTg/GPqN9VdiSsVR2Hn5EnG3sqlpo1MwUTAdBgNVHQ4E
FgQU9Z2GygEDXVBSfFTJhCzMS9jtBX0wHwYDVR0jBBgwFoAU9Z2GygEDXVBSfFTJ
hCzMS9jtBX0wDwYDVR0TAQH/BAUwAwEB/zAKBggqhkjOPQQDAgNIADBFAiAcf0oJ
+Q97pncAf2hkPd1yHlbXdJQ29F4rC92MN06iIQIhAPs/owVBxG+HDFwGspNnl0r6
FbT0IN/s+E8cUBPni+BT
-----END CERTIFICATE-----
"""

    private val otherCertPem = """
-----BEGIN CERTIFICATE-----
MIIBfzCCASWgAwIBAgIUJoHvtF4y1Sd+3PbYHZxkGyrGOL4wCgYIKoZIzj0EAwIw
FTETMBEGA1UEAwwKT3RoZXIgVGVzdDAeFw0yNjEyMTYxMjI5NDVaFw0zNjEyMTMx
MjI5NDVaMBUxEzARBgNVBAMMCk90aGVyIFRlc3QwWTATBgcqhkjOPQIBBggqhkjO
PQMBBwNCAAT50EFdnZpX4A8+GYanN8MfAjZmciOZX2vb/bmFzcuAxQeYQSRH7tOK
R6aIl1aVNHcsDOxqdC/j5CFDKSyaPIowo1MwUTAdBgNVHQ4EFgQUFXdd278JkPr7
qffU4bZ41d8MntcwHwYDVR0jBBgwFoAUFXdd278JkPr7qffU4bZ41d8MntcwDwYD
VR0TAQH/BAUwAwEB/zAKBggqhkjOPQQDAgNIADBFAiAKWUORU8WSgJke9h6v+zKH
EaFw9cr1EEcEzUDZ0RRxqQIhAOcP/GGi0rRao+NkmWrd670cIm5tLq5klKWJWshP
4pSm
-----END CERTIFICATE-----
"""

    private fun pemToDer(pem: String): ByteArray {
        val body = pem.lines().filterNot { it.startsWith("-----") }.joinToString("")
        return Base64.getDecoder().decode(body)
    }

    @Test
    fun sec1WrappingMatchesOpensslPkcs8() {
        val wrapped = KeyboxParser.wrapSec1AsPkcs8(pemToDer(sec1Pem))
        assertArrayEquals(pemToDer(pkcs8Pem), wrapped)
    }

    @Test
    fun sec1KeyMatchesItsCertificate() {
        assertEquals(true, KeyboxParser.privateKeyMatchesCertificate(sec1Pem, certPem))
    }

    @Test
    fun pkcs8KeyMatchesItsCertificate() {
        assertEquals(true, KeyboxParser.privateKeyMatchesCertificate(pkcs8Pem, certPem))
    }

    @Test
    fun mismatchedCertificateIsRejected() {
        assertEquals(false, KeyboxParser.privateKeyMatchesCertificate(sec1Pem, otherCertPem))
        assertEquals(false, KeyboxParser.privateKeyMatchesCertificate(pkcs8Pem, otherCertPem))
    }
}
