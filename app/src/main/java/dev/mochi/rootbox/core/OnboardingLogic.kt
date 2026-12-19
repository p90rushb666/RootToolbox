package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

/** 引导第 2 页检测到的密钥模块工作状态。 */
enum class WorkingModule {
    NONE,
    TRICKY_STORE,
    OMK_RUNNING,
    OMK_IDLE,
    /** 两者同时安装且 OMK 未运行：无法确认由谁接管，需要用户选择替换目标。 */
    AMBIGUOUS,
}

data class OnboardingModuleState(
    val working: WorkingModule,
    /** 可自动确定的替换目标；无法确认 / 未安装时为 null。 */
    val autoTarget: String?,
    val needsChoice: Boolean,
)

object OnboardingLogic {

    fun moduleState(tsInstalled: Boolean, omkInstalled: Boolean, omkRunning: Boolean): OnboardingModuleState = when {
        tsInstalled && omkInstalled && omkRunning -> OnboardingModuleState(
            WorkingModule.OMK_RUNNING,
            TrickyStoreScanner.OMK_TARGET,
            needsChoice = false,
        )
        tsInstalled && omkInstalled -> OnboardingModuleState(
            WorkingModule.AMBIGUOUS,
            autoTarget = null,
            needsChoice = true,
        )
        tsInstalled -> OnboardingModuleState(
            WorkingModule.TRICKY_STORE,
            TrickyStoreScanner.TS_TARGET,
            needsChoice = false,
        )
        omkInstalled && omkRunning -> OnboardingModuleState(
            WorkingModule.OMK_RUNNING,
            TrickyStoreScanner.OMK_TARGET,
            needsChoice = false,
        )
        omkInstalled -> OnboardingModuleState(
            WorkingModule.OMK_IDLE,
            TrickyStoreScanner.OMK_TARGET,
            needsChoice = false,
        )
        else -> OnboardingModuleState(WorkingModule.NONE, autoTarget = null, needsChoice = false)
    }

    /** 当前 keybox 剩余时间的简短中文描述。 */
    fun remainingText(expiryAt: Long, now: Long): String {
        val rem = expiryAt - now
        if (rem <= 0L) return T("已过期")
        val days = rem / 86_400_000L
        val hours = (rem % 86_400_000L) / 3_600_000L
        val minutes = ((rem % 3_600_000L) / 60_000L).coerceAtLeast(1L)
        return when {
            days > 0L -> tf("剩 %s 天 %s 小时", days, hours)
            hours > 0L -> tf("剩 %s 小时 %s 分钟", hours, minutes)
            else -> tf("剩 %s 分钟", minutes)
        }
    }
}
