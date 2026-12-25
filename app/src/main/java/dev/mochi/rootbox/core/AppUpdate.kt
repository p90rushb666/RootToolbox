package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import dev.mochi.rootbox.data.Http
import org.json.JSONObject

/** GitHub 上的最新 Release 信息。 */
data class AppRelease(
    val version: String,
    val tag: String,
    val name: String?,
    val notes: String?,
    val htmlUrl: String,
    val publishedAt: String?,
    val prerelease: Boolean,
)

/** 关于页「检查更新」的状态。 */
data class AppUpdateUi(
    val loading: Boolean = false,
    val checkedAt: Long? = null,
    val release: AppRelease? = null,
    val hasUpdate: Boolean = false,
    val error: String? = null,
)

object AppUpdateChecker {

    const val REPO = "p90rushb666/RootToolbox"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases/latest"
    private const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"

    /** 拉取最新 Release；失败抛出异常，由调用方转成友好提示。 */
    suspend fun latest(): AppRelease {
        val text = Http.getText(LATEST_API, totalTimeoutMs = 12_000L)
        return parseRelease(JSONObject(text))
    }

    internal fun parseRelease(json: JSONObject): AppRelease {
        val tag = json.optString("tag_name").trim()
        val version = tag.removePrefix("v").removePrefix("V").ifBlank {
            json.optString("name").trim().removePrefix("v").removePrefix("V")
        }
        return AppRelease(
            version = version,
            tag = tag,
            name = json.optString("name").takeIf { it.isNotBlank() },
            notes = json.optString("body").takeIf { it.isNotBlank() },
            htmlUrl = json.optString("html_url").takeIf { it.isNotBlank() } ?: RELEASES_PAGE,
            publishedAt = json.optString("published_at").takeIf { it.isNotBlank() },
            prerelease = json.optBoolean("prerelease", false),
        )
    }

    /** 线上版本是否比当前版本新；解析不了版本时按「没有更新」处理，不误报。 */
    fun isNewer(currentVersion: String, latestVersion: String): Boolean {
        val current = currentVersion.trim().removePrefix("v").removePrefix("V")
        val latest = latestVersion.trim().removePrefix("v").removePrefix("V")
        if (current.isBlank() || latest.isBlank()) return false
        val cmp = ModuleUpdateChecker.compareVersions(current, latest) ?: return false
        return cmp < 0
    }

    /** 冷启动自动检查的弹窗判定：只返回确实比当前版本新的 Release；无更新或版本无法比较时为 null。 */
    fun startupUpdate(currentVersion: String, release: AppRelease?): AppRelease? =
        release?.takeIf { isNewer(currentVersion, it.version) }

    /** 更新弹窗的纯文本摘要：去掉 Release 正文里的 HTML 标签与常见 Markdown 记号，避免把源码直接展示给用户。 */
    fun displayNotes(raw: String?, maxChars: Int = 1800): String {
        var text = raw.orEmpty().replace("\r\n", "\n").replace('\r', '\n')
        text = text.replace(Regex("""(?is)<!--.*?-->"""), "")
        text = text.replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), "")
        text = text.replace(Regex("""(?is)<img[^>]*>"""), "")
        text = text.replace(Regex("""(?is)<br\s*/?>"""), "\n")
        text = text.replace(Regex("""(?is)</(p|div|li|ul|ol|h[1-6]|details|summary)>"""), "\n")
        text = text.replace(Regex("""(?is)<[^>]+>"""), "")
        text = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
        text = text.replace(Regex("""(?m)^\s{0,3}#{1,6}\s*"""), "")
        text = text.replace(Regex("""\*\*(.+?)\*\*"""), "$1")
        text = text.replace(Regex("""__(.+?)__"""), "$1")
        text = text.replace(Regex("""`([^`]+)`"""), "$1")
        text = text.replace(Regex("""```[A-Za-z0-9_-]*\n?"""), "")
        text = text.replace(Regex("""!\[[^\]]*]\([^)]*\)"""), "")
        text = text.replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1")
        text = text.replace(Regex("""(?m)^\s*>\s?"""), "")
        text = text.replace(Regex("""(?m)^\s*[-*+]\s+"""), "• ")
        text = text.replace(Regex("""\n{3,}"""), "\n\n").trim()
        return if (text.length > maxChars) text.take(maxChars).trimEnd() + "…" else text
    }

    /** 把网络/限流错误转成面向用户的提示。 */
    fun friendlyError(t: Throwable): String {
        val msg = t.message.orEmpty()
        return when {
            msg.contains("403") || msg.contains("rate limit", ignoreCase = true) ->
                T("GitHub API 访问受限（可能是限流），请稍后再试，或直接前往 Releases 页面查看。")
            msg.contains("404") -> T("没有找到 Release 记录，请前往项目仓库查看。")
            msg.contains("timeout", ignoreCase = true) || msg.contains("timed out", ignoreCase = true) ->
                T("检查更新超时，请检查网络后重试。")
            else -> tf("检查更新失败：%s", t.message ?: t.javaClass.simpleName)
        }
    }
}
