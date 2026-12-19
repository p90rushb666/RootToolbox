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
