package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttestationAdviceTest {

    private fun result(
        verdict: AttestationVerdict = AttestationVerdict.VALID,
        grade: String = "谷歌远程密钥配置",
        rootKind: RootKind? = RootKind.GOOGLE_RKP,
        bootTitle: String = "已锁定",
        bootTone: BootTone = BootTone.SAFE,
        certs: List<AttestationCert> = emptyList(),
        teeStatus: String? = "正常",
        revocation: String? = "校验通过（列表更新于 2026-12-19 10:00:00，共 100 条）",
        revocationAt: Long? = 1000L,
        revocationStale: Boolean = false,
        securityLevel: Int? = 1,
        error: String? = null,
    ) = AttestationResult(
        checkedAt = 2000L,
        grade = grade,
        rootKind = rootKind,
        bootTitle = bootTitle,
        bootTone = bootTone,
        certs = certs,
        teeStatus = teeStatus,
        revocation = revocation,
        revocationAt = revocationAt,
        revocationStale = revocationStale,
        securityLevel = securityLevel,
        verdict = verdict,
        error = error,
    )

    private fun cert(vararg problems: String) = AttestationCert(
        index = 0,
        subject = "CN=Google",
        notBefore = 0L,
        notAfter = 1L,
        serial = "01",
        valid = problems.isEmpty(),
        problems = problems.toList(),
    )

    @Test
    fun validResultHasNoAdviceWhenEverythingIsHealthy() {
        val r = result()
        assertEquals("通过", AttestationAdvice.verdictLabel(r))
        assertEquals("通过 · 谷歌远程密钥配置", AttestationAdvice.summary(r))
        assertTrue(AttestationAdvice.advice(r).isEmpty())
    }

    @Test
    fun validButUnlockedBootloaderGivesWarningAdvice() {
        val r = result(bootTitle = "已解锁", bootTone = BootTone.WARN)
        val advice = AttestationAdvice.advice(r)
        assertTrue(advice.any { it.contains("引导加载程序") })
    }

    @Test
    fun revokedKeyboxAdvisesReplacement() {
        val r = result(
            verdict = AttestationVerdict.INVALID,
            grade = "谷歌远程密钥配置",
            revocation = "已吊销：KEY_COMPROMISE —— 命中终端证书，列表更新于 2026-12-19",
            error = "证书已被 Google 吊销：KEY_COMPROMISE（终端证书）。",
        )
        assertEquals("未通过", AttestationAdvice.verdictLabel(r))
        val advice = AttestationAdvice.advice(r)
        assertTrue(advice.any { it.contains("更换一条未被吊销的 keybox") })
    }

    @Test
    fun expiredCertificateAdvisesRedownload() {
        val r = result(
            verdict = AttestationVerdict.INVALID,
            certs = listOf(cert("证书已过期")),
            error = "证书链校验未通过：证书已过期。",
        )
        val advice = AttestationAdvice.advice(r)
        assertTrue(advice.any { it.contains("已过期") })
    }

    @Test
    fun nonGoogleRootAdvisesChangingRoot() {
        val r = result(
            verdict = AttestationVerdict.INVALID,
            grade = "AOSP软件认证根证书",
            rootKind = RootKind.AOSP,
            error = "根证书不是 Google 认证根，无法确认这是设备的 Google 密钥。",
        )
        val advice = AttestationAdvice.advice(r)
        assertTrue(advice.any { it.contains("Google 认证根") })
    }

    @Test
    fun softwareFallbackAdvisesCheckingTrickyStore() {
        val r = result(
            verdict = AttestationVerdict.INVALID,
            securityLevel = 0,
            error = "密钥由软件层提供（SecurityLevel = Software），不属于硬件密钥认证。",
        )
        val advice = AttestationAdvice.advice(r)
        assertTrue(advice.any { it.contains("TrickyStore") })
    }

    @Test
    fun diffReportsChangesAndHandlesMissingBaseline() {
        val before = result(
            verdict = AttestationVerdict.INVALID,
            grade = "AOSP软件认证根证书",
            rootKind = RootKind.AOSP,
            bootTitle = "已解锁",
            bootTone = BootTone.WARN,
            revocation = "已吊销：KEY_COMPROMISE",
        )
        val after = result()
        assertTrue(AttestationAdvice.diff(null, after).isEmpty())
        val diff = AttestationAdvice.diff(before, after)
        assertTrue(diff.any { it == "结论：未通过 → 通过" })
        assertTrue(diff.any { it.contains("根证书：") })
        assertTrue(diff.any { it.contains("引导加载程序：") })
        assertTrue(diff.any { it.contains("吊销状态：") })
    }

    @Test
    fun diffReportsIdenticalResults() {
        val diff = AttestationAdvice.diff(result(), result())
        assertTrue(diff.any { it.contains("其余关键项与替换前一致") })
    }
}
