package dev.mochi.rootbox.data

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

/**
 * 把网络异常统一转成面向用户的提示。
 *
 * 原先 ViewModel 的详情加载和 KeyboxRepository 的来源拉取各写了一份几乎相同的 when，
 * 提示文案与 HttpException 前后缀还不同；所有网络提示统一走这里。
 */
fun friendlyNetworkError(t: Throwable): String = when (t) {
    is java.net.UnknownHostException -> T("无法解析域名，请检查网络或 DNS 设置")
    is java.net.ConnectException -> T("无法建立连接，请检查网络或该站点是否可访问")
    is java.net.SocketTimeoutException -> T("连接超时，请稍后重试")
    is Http.HttpException -> tf("接口返回异常：%s", t.message)
    else -> tf("接口返回异常：%s: %s", t.javaClass.simpleName, t.message)
}
