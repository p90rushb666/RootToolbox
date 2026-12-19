package dev.mochi.rootbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingLogicTest {

    @Test
    fun onlyTrickyStoreAutoTargetsTs() {
        val s = OnboardingLogic.moduleState(tsInstalled = true, omkInstalled = false, omkRunning = false)
        assertEquals(WorkingModule.TRICKY_STORE, s.working)
        assertEquals(TrickyStoreScanner.TS_TARGET, s.autoTarget)
        assertFalse(s.needsChoice)
    }

    @Test
    fun runningOmkAutoTargetsOmkEvenWhenBothInstalled() {
        val both = OnboardingLogic.moduleState(true, true, omkRunning = true)
        assertEquals(WorkingModule.OMK_RUNNING, both.working)
        assertEquals(TrickyStoreScanner.OMK_TARGET, both.autoTarget)
        assertFalse(both.needsChoice)

        val onlyOmk = OnboardingLogic.moduleState(false, true, omkRunning = true)
        assertEquals(TrickyStoreScanner.OMK_TARGET, onlyOmk.autoTarget)
    }

    @Test
    fun bothInstalledWithIdleOmkAsksUser() {
        val s = OnboardingLogic.moduleState(true, true, omkRunning = false)
        assertEquals(WorkingModule.AMBIGUOUS, s.working)
        assertNull(s.autoTarget)
        assertTrue(s.needsChoice)
    }

    @Test
    fun onlyOmkIdleStillAutoTargetsOmk() {
        val s = OnboardingLogic.moduleState(false, true, omkRunning = false)
        assertEquals(WorkingModule.OMK_IDLE, s.working)
        assertEquals(TrickyStoreScanner.OMK_TARGET, s.autoTarget)
        assertFalse(s.needsChoice)
    }

    @Test
    fun noModuleDoesNotPickTarget() {
        val s = OnboardingLogic.moduleState(false, false, false)
        assertEquals(WorkingModule.NONE, s.working)
        assertNull(s.autoTarget)
        assertFalse(s.needsChoice)
    }

    @Test
    fun remainingTextFormatsDaysHoursMinutes() {
        val now = 1_000_000L
        assertEquals("剩 2 天 3 小时", OnboardingLogic.remainingText(now + 2 * 86_400_000L + 3 * 3_600_000L + 10_000L, now))
        assertEquals("剩 5 小时 12 分钟", OnboardingLogic.remainingText(now + 5 * 3_600_000L + 12 * 60_000L, now))
        assertEquals("剩 1 分钟", OnboardingLogic.remainingText(now + 10_000L, now))
        assertEquals("已过期", OnboardingLogic.remainingText(now - 1L, now))
    }
}
