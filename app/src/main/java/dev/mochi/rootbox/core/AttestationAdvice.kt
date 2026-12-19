package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

/**
 * 替换 keybox 后的自动认证验证：把 [AttestationResult] 转成可展示的结论、可操作建议，
 * 以及「替换前 → 替换后」的会话内对比。纯函数，便于单测。
 */
object AttestationAdvice {

    /** 结论短标签。 */
    fun verdictLabel(result: AttestationResult): String = when (result.verdict) {
        AttestationVerdict.VALID -> T("通过")
        AttestationVerdict.INVALID -> T("未通过")
        AttestationVerdict.UNVERIFIED -> T("待确认")
        AttestationVerdict.UNSUPPORTED -> T("不支持检测")
    }

    /** 一行摘要，例如「通过 · 谷歌远程密钥配置」或「未通过 · 证书已被 Google 吊销」。 */
    fun summary(result: AttestationResult): String {
        val label = verdictLabel(result)
        return when (result.verdict) {
            AttestationVerdict.VALID -> "$label · ${result.grade}"
            AttestationVerdict.UNVERIFIED -> tf("%s · 吊销状态未确认", label)
            AttestationVerdict.UNSUPPORTED -> "$label · ${result.error ?: "当前环境不支持"}"
            AttestationVerdict.INVALID -> {
                val reason = when {
                    result.error.isNullOrBlank() -> result.grade
                    result.error.length > 46 -> result.error.take(45) + "…"
                    else -> result.error
                }
                "$label · $reason"
            }
        }
    }

    /**
     * 按实际命中的信号给出 1–3 条可操作建议。
     * 通过时只在存在提醒项（Bootloader 非锁定、吊销列表过期）时返回，否则为空。
     */
    fun advice(result: AttestationResult): List<String> {
        val out = mutableListOf<String>()
        val error = result.error.orEmpty()
        val certProblems = result.certs.filter { !it.valid }.flatMap { it.problems }.distinct()
        val rootNotGoogle = result.rootKind != null &&
            result.rootKind != RootKind.GOOGLE &&
            result.rootKind != RootKind.GOOGLE_RKP &&
            result.rootKind != RootKind.FAILED

        if (result.verdict == AttestationVerdict.VALID) {
            if (result.bootTone == BootTone.WARN) {
                out += T("认证已通过，但引导加载程序处于非锁定状态；若目标应用仍检测到解锁，请检查 TrickyStore 的生效范围并重启。")
            }
            if (result.revocationStale || result.revocationAt == null) {
                out += T("吊销列表未更新，吊销状态可能不是最新；建议到「密钥检测」页获取最新列表后再确认一次。")
            }
            return out
        }

        if (result.verdict == AttestationVerdict.UNSUPPORTED) {
            out += T("当前环境无法完成认证检测（例如设备或系统不支持密钥认证）。请确认设备已启用锁屏与 TEE 后重试。")
            return out
        }

        if (certProblems.any { it.contains(T("过期"), ignoreCase = true) || it.contains(T("未生效"), ignoreCase = true) } ||
            error.contains(T("证书已过期"), ignoreCase = true)
        ) {
            out += T("keybox 证书已过期或尚未生效：请重新下载一条仍在有效期内的 keybox 后再替换。")
        }
        if (error.contains(T("证书链校验未通过"), ignoreCase = true) || error.contains(T("不完整"), ignoreCase = true) ||
            certProblems.any { it.contains(T("签名"), ignoreCase = true) || it.contains(T("CA约束"), ignoreCase = true) || it.contains(T("根证书无效"), ignoreCase = true) }
        ) {
            out += T("证书链不完整或校验失败：keybox 文件可能已损坏，建议重新下载或从备份恢复。")
        }
        if (result.revocation?.contains(T("已吊销"), ignoreCase = true) == true || error.contains(T("已被 Google 吊销"), ignoreCase = true)) {
            out += T("该 keybox 已被 Google 吊销，无法恢复：请更换一条未被吊销的 keybox。")
        }
        if (rootNotGoogle) {
            out += T("根证书不是 Google 认证根：优先更换为 Google 硬件认证根或 Google RKP 根签发的 keybox。")
        }
        if (error.contains(T("质询"), ignoreCase = true)) {
            out += T("认证质询不匹配：可能命中了缓存的旧证书，请重启设备或重新检测一次。")
        }
        if (result.securityLevel == 0 || error.contains(T("软件层提供"), ignoreCase = true) ||
            error.contains(T("没有 KeyDescription"), ignoreCase = true)
        ) {
            out += T("当前证书不是硬件认证：请确认 TrickyStore 已生效并勾选了目标应用（含系统框架），然后重启设备。")
        }
        if (result.teeStatus == T("异常")) {
            out += T("认证数据标签顺序异常：可能被其它模块改写，请排查与 TrickyStore 冲突的模块。")
        }
        if (error.contains(T("吊销"), ignoreCase = true) && !error.contains(T("已被 Google 吊销"), ignoreCase = true)) {
            out += T("无法确认吊销状态：到「密钥检测」页联网获取最新 Google 吊销列表后重新检测。")
        }
        if (result.bootTone == BootTone.WARN) {
            out += T("引导加载程序处于解锁/未验证状态：keybox 本身不改变 Bootloader 状态，请配合 TrickyStore 隐藏目标应用，或锁定 Bootloader。")
        }
        if (out.isEmpty() && error.isNotBlank()) {
            out += T("重新检测一次；若仍失败，请核对替换的 keybox 是否完整，并在「密钥检测」页查看完整明细。")
        }
        return out.take(3)
    }

    /**
     * 会话内「替换前 → 替换后」对比；[before] 为空时返回空列表。
     * 只描述实际发生变化的项，全部一致时给出一行「与替换前一致」。
     */
    fun diff(before: AttestationResult?, after: AttestationResult): List<String> {
        if (before == null) return emptyList()
        val out = mutableListOf<String>()
        out += tf("结论：%s → %s", verdictLabel(before), verdictLabel(after))
        if (before.grade != after.grade) {
            out += tf("根证书：%s → %s", before.grade, after.grade)
        }
        if (before.bootTitle != after.bootTitle) {
            out += tf("引导加载程序：%s → %s", before.bootTitle, after.bootTitle)
        }
        val beforeRevocation = revocationState(before)
        val afterRevocation = revocationState(after)
        if (beforeRevocation != afterRevocation) {
            out += tf("吊销状态：%s → %s", beforeRevocation, afterRevocation)
        }
        if (out.size == 1) {
            out += T("其余关键项与替换前一致")
        }
        return out
    }

    private fun revocationState(result: AttestationResult): String {
        val text = result.revocation.orEmpty()
        return when {
            text.contains(T("已吊销"), ignoreCase = true) -> T("已吊销")
            text.contains(T("校验通过"), ignoreCase = true) -> T("未命中吊销记录")
            text.contains(T("未校验"), ignoreCase = true) || result.revocationAt == null -> T("未校验")
            text.contains(T("过期"), ignoreCase = true) -> T("列表过期")
            else -> T("未知")
        }
    }
}
