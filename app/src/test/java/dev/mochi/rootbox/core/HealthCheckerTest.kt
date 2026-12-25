package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class HealthCheckerTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = LocalDateTime.of(2026, 12, 19, 12, 0).atZone(zone).toInstant().toEpochMilli()

    private fun root(granted: Boolean = true, selinux: String? = "Enforcing") = RootInfo(
        granted = granted,
        uid = if (granted) "uid=0(root)" else null,
        suPath = if (granted) "/system/bin/su" else null,
        manager = if (granted) "Magisk" else "未知",
        managerDetail = null,
        selinux = selinux,
        androidVersion = "Android 16 (API 36)",
        deviceModel = "Test Phone",
        message = if (granted) null else "未找到 su",
    )

    private fun module(installed: Boolean = true, version: String? = "1.3.0") =
        ModuleInfo(installed, null, null, version, null, null)

    private fun scan(ts: Boolean = true, omk: Boolean = false, omkRunning: Boolean = false) = TrickyStoreScan(
        module = module(ts),
        candidates = emptyList(),
        defaultTarget = TrickyStoreScanner.TS_TARGET,
        warnings = emptyList(),
        omk = if (omk) module(true, "2.0") else null,
        omkRunning = omkRunning,
    )

    private fun meta(expiryAt: Long?, sha: String = "abc123") = KeyboxMeta(
        valid = true,
        keyboxCount = 1,
        deviceId = "1234",
        algorithm = "ecdsa",
        declaredCertificates = 3,
        certificateCount = 3,
        earliestExpiry = expiryAt,
        sha256 = sha,
        size = 1024,
    )

    private fun attestation(verdict: AttestationVerdict = AttestationVerdict.VALID, bootTone: BootTone = BootTone.SAFE) =
        AttestationResult(
            checkedAt = now,
            grade = "谷歌远程密钥配置",
            rootKind = RootKind.GOOGLE_RKP,
            bootTitle = if (bootTone == BootTone.WARN) "已解锁" else "已锁定",
            bootTone = bootTone,
            verdict = verdict,
            error = if (verdict == AttestationVerdict.VALID) null else "证书已被 Google 吊销",
        )

    private fun healthyInput(expiryDays: Long = 30) = HealthInput(
        root = root(),
        scan = scan(),
        currentMeta = meta(LocalDateTime.of(2026, 12, 19, 12, 0).plusDays(expiryDays).atZone(zone).toInstant().toEpochMilli()),
        attestation = attestation(),
        backups = BackupScan(entries = listOf(backupEntry()), rootAvailable = true),
        revocationAt = now - 2 * 3_600_000L,
        revocationCount = 120,
        reminderEnabled = true,
        reminderNextAt = now + 86_400_000L,
        notificationsGranted = true,
        now = now,
    )

    private fun backupEntry(): BackupEntry {
        val stamp = now - 3_600_000L
        return BackupEntry(
            path = "/data/adb/tricky_store/keybox.xml.bak.20261219-110000",
            fileName = "keybox.xml.bak.20261219-110000",
            timestamp = stamp,
            timeSource = BackupTimeSource.FILENAME,
            size = 1024,
            sha256 = "def456",
            meta = meta(now + 86_400_000L),
        )
    }

    @Test
    fun healthySetupIsAllGreen() {
        val report = HealthChecker.build(healthyInput())
        assertEquals(CheckTone.OK, report.overall)
        assertEquals(0, report.badCount)
        assertEquals(0, report.warnCount)
        assertEquals(8, report.okCount)
        assertEquals("一切正常", report.headline)
    }

    @Test
    fun badItemsAreSortedFirstAndRootFailureIsReported() {
        val report = HealthChecker.build(
            healthyInput().copy(
                root = root(granted = false, selinux = null),
                currentMeta = null,
                attestation = attestation(AttestationVerdict.INVALID),
            ),
        )
        assertEquals(CheckTone.BAD, report.overall)
        assertTrue(report.badCount >= 2)
        assertEquals(CheckTone.BAD, report.items.first().tone)
        val rootItem = report.items.first { it.id == "root" }
        assertEquals(CheckTone.BAD, rootItem.tone)
        assertEquals(HealthAction.ENVIRONMENT, rootItem.action)
    }

    @Test
    fun expiringAndExpiredKeyboxUseDifferentTones() {
        val soon = HealthChecker.build(healthyInput(expiryDays = 5))
        val soonItem = soon.items.first { it.id == "keybox" }
        assertEquals(CheckTone.WARN, soonItem.tone)
        assertTrue(soonItem.summary.contains("还剩 4 天") || soonItem.summary.contains("还剩 5 天"))

        val expired = HealthChecker.build(healthyInput(expiryDays = -1))
        val expiredItem = expired.items.first { it.id == "keybox" }
        assertEquals(CheckTone.BAD, expiredItem.tone)
        assertTrue(expiredItem.summary.contains("过期"))
    }

    @Test
    fun dualModulesWarnAndMissingModuleIsBad() {
        val dual = HealthChecker.build(healthyInput().copy(scan = scan(ts = true, omk = true, omkRunning = true)))
        val dualItem = dual.items.first { it.id == "module" }
        assertEquals(CheckTone.WARN, dualItem.tone)
        assertTrue(dualItem.summary.contains("OMK"))

        val none = HealthChecker.build(healthyInput().copy(scan = scan(ts = false, omk = false)))
        assertEquals(CheckTone.BAD, none.items.first { it.id == "module" }.tone)
    }

    @Test
    fun backupScanInProgressIsNotReportedAsMissing() {
        val report = HealthChecker.build(healthyInput().copy(backups = null, backupsLoading = true))
        val item = report.items.first { it.id == "backup" }
        assertEquals(CheckTone.UNKNOWN, item.tone)
        assertEquals("正在扫描备份…", item.summary)
    }

    @Test
    fun reminderAndRevocationWarnings() {
        val noPerm = HealthChecker.build(healthyInput().copy(notificationsGranted = false))
        assertEquals(CheckTone.WARN, noPerm.items.first { it.id == "reminder" }.tone)

        val stale = HealthChecker.build(healthyInput().copy(revocationAt = now - 3 * 86_400_000L))
        val revItem = stale.items.first { it.id == "revocation" }
        assertEquals(CheckTone.WARN, revItem.tone)
        assertTrue(revItem.summary.contains("3 天未更新"))
    }

    @Test
    fun reportTextListsActionableItemsAndEnvironment() {
        val report = HealthChecker.build(healthyInput(expiryDays = 2))
        val text = HealthChecker.toText(report, "【系统】\nAndroid：16")
        assertTrue(text.contains("Root 工具箱 · 一键体检报告"))
        assertTrue(text.contains("【需要处理】"))
        assertTrue(text.contains("[注意] 当前 keybox"))
        assertTrue(text.contains("处理入口：密钥库"))
        assertTrue(text.contains("【设备环境】"))
        assertTrue(text.contains("Android：16"))
        assertTrue(!text.contains("PRIVATE KEY"))
    }

    @Test
    fun moduleLoadHealthyUsesActualVariantLabel() {
        val load = ModuleLoadStatus(
            tsInstalled = true,
            tsEnabled = true,
            tsRunning = true,
            tsVersion = "v1.0.6.1",
            tsVariant = ModuleVariant.ALWAYS_STRONG,
            tsPrimary = KeyModuleRecord(
                id = "tricky_store",
                variant = ModuleVariant.ALWAYS_STRONG,
                name = "AlwaysStrong",
                activeDirExists = true,
                activePropFound = true,
            ),
            headline = "运行中",
            detail = "AlwaysStrong 正在接管密钥服务。",
            checkedAt = now,
        )
        val item = HealthChecker.build(healthyInput().copy(moduleLoad = load)).items.first { it.id == "module" }
        assertEquals(CheckTone.OK, item.tone)
        assertTrue(item.summary.contains("AlwaysStrong"))
        assertTrue(item.summary.contains("1.0.6.1"))
    }

    @Test
    fun moduleLoadReportsConflictAndMissingInstall() {
        val conflict = ModuleLoadStatus(
            tsInstalled = true,
            tsEnabled = true,
            tsRunning = true,
            omkInstalled = true,
            omkEnabled = true,
            omkRunning = true,
            conflict = true,
            headline = "运行冲突",
            detail = "Tricky Store 与 Oh My Keymint 同时在运行，请只保留一个。",
            checkedAt = now,
        )
        val conflictItem = HealthChecker.build(healthyInput().copy(moduleLoad = conflict)).items.first { it.id == "module" }
        assertEquals(CheckTone.WARN, conflictItem.tone)
        assertTrue(conflictItem.summary.contains("运行冲突"))
        assertEquals("查看模块", conflictItem.actionLabel)

        val none = ModuleLoadStatus(
            headline = "未安装",
            detail = "未检测到 Tricky Store 或 Oh My Keymint，也无法读取当前密钥服务状态。",
            checkedAt = now,
        )
        val noneItem = HealthChecker.build(healthyInput().copy(moduleLoad = none)).items.first { it.id == "module" }
        assertEquals(CheckTone.BAD, noneItem.tone)
        assertEquals("去安装", noneItem.actionLabel)
    }
}
