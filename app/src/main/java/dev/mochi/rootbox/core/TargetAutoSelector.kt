package dev.mochi.rootbox.core

/** 一次替换目标自动判定。 */
sealed interface TargetDecision {
    /** 只有这一个家族已启用且确实在运行，可以自动切换到它的写入路径。 */
    data class Active(val family: ModuleFamily, val path: String) : TargetDecision

    /** 两个家族都在运行：弹窗要求用户自行确认，不能自动替用户选。 */
    data object Conflict : TargetDecision

    /** 没有可确认的生效家族（无 Root、未安装、未运行、已禁用但进程残留）。 */
    data object Uncertain : TargetDecision
}

/**
 * 按运行证据决定替换目标。
 *
 * 只有「已安装、已启用、正在运行」三者同时成立才算生效；已禁用/待卸载但还有残留进程时
 * 不能当作生效，也不能当作干净地未运行，因此归入 [TargetDecision.Uncertain]。两个家族
 * 的进程都在运行时优先级最高，直接返回 [TargetDecision.Conflict]。
 */
object TargetAutoSelector {
    fun decide(load: ModuleLoadStatus): TargetDecision {
        if (load.tsRunning && load.omkRunning) return TargetDecision.Conflict
        if (load.tsRunning) {
            return if (load.tsInstalled && load.tsEnabled) {
                TargetDecision.Active(ModuleFamily.TRICKY_STORE, TrickyStoreScanner.TS_TARGET)
            } else {
                TargetDecision.Uncertain
            }
        }
        if (load.omkRunning) {
            return if (load.omkInstalled && load.omkEnabled) {
                TargetDecision.Active(ModuleFamily.OH_MY_KEYMINT, TrickyStoreScanner.OMK_TARGET)
            } else {
                TargetDecision.Uncertain
            }
        }
        return TargetDecision.Uncertain
    }
}
