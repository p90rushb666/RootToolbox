package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.I18n
import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.Context
import dev.mochi.rootbox.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class CatalogCategory(
    val id: String,
    val title: String,
    val order: Int,
    val titleEn: String? = null,
) {
    /** 当前语言下的分类名，缺英文时回退中文。 */
    fun displayTitle(): String =
        if (I18n.isEnglish) titleEn?.takeIf { it.isNotBlank() } ?: title else title
}

data class CatalogModule(
    val id: String,
    val name: String,
    val category: String,
    val repo: String,
    val description: String?,
    val note: String?,
    val nameEn: String? = null,
    val descriptionEn: String? = null,
) {
    fun displayName(): String =
        if (I18n.isEnglish) nameEn?.takeIf { it.isNotBlank() } ?: name else name

    fun displayDescription(): String? =
        if (I18n.isEnglish) descriptionEn?.takeIf { it.isNotBlank() } ?: description else description

    /**
     * 搜索匹配：中英文名称、简介、仓库、内部 id、备注与分类标题都算，忽略大小写。
     * 分类标题在 [CatalogIndex.search] 里额外拼进来，分类页 / 全局搜索共用这一套字段。
     */
    fun matches(
        query: String,
        categoryTitle: String? = null,
        categoryTitleEn: String? = null,
    ): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return name.contains(q, true) ||
            nameEn?.contains(q, true) == true ||
            description?.contains(q, true) == true ||
            descriptionEn?.contains(q, true) == true ||
            repo.contains(q, true) ||
            id.contains(q, true) ||
            note?.contains(q, true) == true ||
            (categoryTitle?.contains(q, true) == true) ||
            (categoryTitleEn?.contains(q, true) == true)
    }
}

data class CatalogIndex(
    val version: Int,
    val updatedAt: String?,
    val categories: List<CatalogCategory>,
    val modules: List<CatalogModule>,
) {
    /** 分组后在每个分类内按名称逐字母排序（a→b→c，与通讯录一致）。 */
    fun grouped(): List<Pair<CatalogCategory, List<CatalogModule>>> =
        categories.sortedBy { it.order }.mapNotNull { category ->
            val items = modules
                .filter { it.category == category.id }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            if (items.isEmpty()) null else category to items
        }

    fun categoryTitle(id: String): String =
        categories.firstOrNull { it.id == id }?.displayTitle() ?: id

    private fun rawCategory(id: String): CatalogCategory? = categories.firstOrNull { it.id == id }

    /**
     * 英文缺失兜底：旧缓存 / 远端索引可能还没有 titleEn / descriptionEn / nameEn，
     * 用内置（或另一份）索引里的同 id 词条补齐，避免切到 English 后回退中文。
     */
    fun withEnglishFallback(fallback: CatalogIndex): CatalogIndex {
        val cats = fallback.categories.associateBy { it.id }
        val mods = fallback.modules.associateBy { it.id }
        return copy(
            categories = categories.map { c ->
                if (!c.titleEn.isNullOrBlank()) c
                else c.copy(titleEn = cats[c.id]?.titleEn ?: c.titleEn)
            },
            modules = modules.map { m ->
                val fb = mods[m.id]
                if (!m.nameEn.isNullOrBlank() && !m.descriptionEn.isNullOrBlank()) m
                else m.copy(
                    nameEn = m.nameEn ?: fb?.nameEn,
                    descriptionEn = m.descriptionEn ?: fb?.descriptionEn,
                )
            },
        )
    }

    /**
     * 相关性排序：名称完全一致 > 名称前缀 > id 完全一致 > 名称包含 >
     * id 前缀 > 简介 > 仓库 > 备注 > 分类标题；同档再按名称不区分大小写排序。
     * 这样搜 magisk 时 Magisk 永远排第一，Magisk-Alpha 次之，描述 / 仓库里顺带提到
     * magisk 的 AdGuard、bindhosts 等排在后面，而不是按字母序把 AdGuard 顶到第一。
     */
    private fun relevance(m: CatalogModule, q: String, categoryTitle: String?, categoryTitleEn: String?): Int = when {
        m.name.equals(q, ignoreCase = true) || m.nameEn.equals(q, ignoreCase = true) -> 0
        m.name.startsWith(q, ignoreCase = true) || m.nameEn?.startsWith(q, ignoreCase = true) == true -> 1
        m.id.equals(q, ignoreCase = true) -> 2
        m.name.contains(q, ignoreCase = true) || m.nameEn?.contains(q, ignoreCase = true) == true -> 3
        m.id.startsWith(q, ignoreCase = true) -> 4
        m.description?.contains(q, ignoreCase = true) == true ||
            m.descriptionEn?.contains(q, ignoreCase = true) == true -> 5
        m.repo.contains(q, ignoreCase = true) -> 6
        m.note?.contains(q, ignoreCase = true) == true -> 7
        categoryTitle?.contains(q, ignoreCase = true) == true ||
            categoryTitleEn?.contains(q, ignoreCase = true) == true -> 8
        else -> Int.MAX_VALUE
    }

    /** 全局搜索：跨分类匹配中英文名称 / 简介 / 仓库 / 分类 / 备注，按相关性排序后同档按名称。 */
    fun search(query: String): List<CatalogModule> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return modules
            .filter {
                val c = rawCategory(it.category)
                it.matches(q, c?.title, c?.titleEn)
            }
            .sortedWith(
                compareBy<CatalogModule> {
                    val c = rawCategory(it.category)
                    relevance(it, q, c?.title, c?.titleEn)
                }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            )
    }
}

data class ReleaseAsset(val name: String, val size: Long, val url: String)

data class ModuleRelease(
    val repo: String,
    val tag: String = "",
    val title: String = "",
    val publishedAt: String? = null,
    val pageUrl: String = "",
    val asset: ReleaseAsset? = null,
    val fetchedAt: Long = 0L,
    val error: String? = null,
) {
    val ok: Boolean get() = error == null && asset != null
}

/**
 * 模块目录：索引来自远程 `modules/index.json`（仓库里的同一份文件同时打包进 APK 作兜底），
 * 最新版本通过 GitHub `releases/latest` 查询，结果本地缓存 6 小时，避免触发 API 限流。
 */
object ModuleCatalogStore {

    /** raw.githubusercontent 在部分网络不可用，按顺序尝试，最后回退内置副本。 */
    private val INDEX_URLS = listOf(
        "https://raw.githubusercontent.com/p90rushb666/RootToolbox/main/modules/index.json",
        "https://cdn.jsdelivr.net/gh/p90rushb666/RootToolbox@main/modules/index.json",
    )

    private const val RELEASE_TTL_MS = 6 * 60 * 60 * 1000L

    /** 查询失败（限流 / 网络错误等）只缓存 1 分钟：旧实现把 403 也按 6 小时缓存，用户无法重试。 */
    private const val RELEASE_ERROR_TTL_MS = 60 * 1000L

    /** 资产名里的 debug 标记（前后不能紧贴字母，避免误伤 nodebug 之类的名字）。 */
    private val DEBUG_NAME = Regex("(^|[^a-z])debug([^a-z]|$)", RegexOption.IGNORE_CASE)

    /**
     * 非默认变体标记：spoofed 是带机型伪装的 APK（KernelSU-Next 会同时发普通版与 spoofed 版，
     * 两者只差 2KB，只按体积最大选会碰巧拿到 spoofed）。默认一律排除，选标准版。
     */
    private val SPOOFED_NAME = Regex("(^|[^a-z])spoof(ed)?([^a-z]|$)", RegexOption.IGNORE_CASE)

    private fun dir(context: Context): File =
        File(context.filesDir, "catalog").apply { mkdirs() }

    private fun indexPath(context: Context) = File(dir(context), "index.json")
    private fun releasesPath(context: Context) = File(dir(context), "releases.json")

    // ---------------------------------------------------------------- 索引

    data class IndexResult(val index: CatalogIndex, val source: String, val fetchedAt: Long)

    fun cachedIndex(context: Context): IndexResult? = runCatching {
        val file = indexPath(context)
        if (!file.isFile) return null
        val fetchedAt = file.lastModified()
        IndexResult(parseIndex(file.readText()), T("网络"), fetchedAt)
    }.getOrNull()

    fun bundledIndex(context: Context): IndexResult = IndexResult(
        parseIndex(context.assets.open("index.json").bufferedReader().use { it.readText() }),
        T("内置"),
        0L,
    )

    fun loadIndex(context: Context): IndexResult {
        val cached = cachedIndex(context)
        val bundled = runCatching { bundledIndex(context) }.getOrNull()
        // 缓存可能来自旧版本（例如升级前缓存了 v1 的 23 条旧分类）：只有缓存版本不低于内置版本时才优先用缓存，
        // 否则用随 APK 打包的新索引，避免升级后仍显示旧目录。
        return when {
            cached != null && bundled != null -> {
                val chosen = if (cached.index.version >= bundled.index.version) cached else bundled
                val other = if (chosen === cached) bundled else cached
                chosen.copy(index = chosen.index.withEnglishFallback(other.index))
            }
            cached != null -> cached
            bundled != null -> bundled
            else -> IndexResult(CatalogIndex(1, null, emptyList(), emptyList()), T("内置"), 0L)
        }
    }

    suspend fun refreshIndex(context: Context): IndexResult = withContext(Dispatchers.IO) {
        val bundledVersion = runCatching { bundledIndex(context).index.version }.getOrDefault(0)
        var lastError: Throwable? = null
        for (url in INDEX_URLS) {
            val result = runCatching {
                // 手动刷新时索引只是锦上添花：raw / jsDelivr 在部分网络下会卡很久甚至不通，
                // 单个地址最多等 8 秒就换下一个，最后失败也静默回退到内置 / 缓存副本，不拖住版本查询。
                val text = Http.getText(url, totalTimeoutMs = 8_000L)
                val index = parseIndex(text)
                if (index.modules.isEmpty()) throw IllegalStateException(T("索引里没有模块"))
                // 远程索引比安装包内置的还旧（例如 3.0 发布前远端 main 仍是旧版索引）时拒绝覆盖，
                // 避免手动刷新反而把新分类 / 新条目刷回旧清单。
                if (index.version < bundledVersion) {
                    throw IllegalStateException(tf("远程索引版本 v%s 落后于内置 v%s，已保留内置索引", index.version, bundledVersion))
                }
                indexPath(context).writeText(text)
                DiagLog.info("catalog", "索引已更新：${index.modules.size} 个模块（$url）")
                val merged = runCatching { bundledIndex(context).index }.getOrNull()
                    ?.let { index.withEnglishFallback(it) } ?: index
                IndexResult(merged, T("网络"), System.currentTimeMillis())
            }
            result.getOrNull()?.let { return@withContext it }
            lastError = result.exceptionOrNull()
        }
        throw lastError ?: IllegalStateException(T("索引下载失败"))
    }

    private fun parseIndex(text: String): CatalogIndex {
        val root = JSONObject(text)
        val categories = root.optJSONArray("categories")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                CatalogCategory(
                    id = item.optString("id"),
                    title = item.optString("title"),
                    order = item.optInt("order", i),
                    titleEn = item.optString("titleEn").takeIf { it.isNotBlank() },
                )
            }
        }.orEmpty()
        val modules = root.optJSONArray("modules")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val repo = item.optString("repo").trim()
                if (repo.isBlank()) return@mapNotNull null
                CatalogModule(
                    id = item.optString("id").ifBlank { repo.replace('/', '-') },
                    name = item.optString("name").ifBlank { repo.substringAfter('/') },
                    category = item.optString("category"),
                    repo = repo,
                    description = item.optString("description").takeIf { it.isNotBlank() },
                    note = item.optString("note").takeIf { it.isNotBlank() },
                    nameEn = item.optString("nameEn").takeIf { it.isNotBlank() },
                    descriptionEn = item.optString("descriptionEn").takeIf { it.isNotBlank() },
                )
            }
        }.orEmpty()
        return CatalogIndex(
            version = root.optInt("version", 1),
            updatedAt = root.optString("updatedAt").takeIf { it.isNotBlank() },
            categories = categories,
            modules = modules,
        )
    }

    // ---------------------------------------------------------------- 最新版本

    fun loadReleases(context: Context): Map<String, ModuleRelease> = runCatching {
        val file = releasesPath(context)
        if (!file.isFile) return emptyMap()
        val root = JSONObject(file.readText())
        buildMap {
            root.keys().forEach { repo ->
                val item = root.optJSONObject(repo) ?: return@forEach
                put(repo, parseRelease(repo, item))
            }
        }
    }.getOrDefault(emptyMap())

    /** 只查缓存里没有或已过期的仓库；[force] 为 true 时全部重查。 */
    suspend fun refreshReleases(
        context: Context,
        repos: List<String>,
        force: Boolean,
        onProgress: ((done: Int, total: Int) -> Unit)? = null,
    ): Map<String, ModuleRelease> = withContext(Dispatchers.IO) {
        val cached = loadReleases(context).toMutableMap()
        val now = System.currentTimeMillis()
        val targets = repos.distinct().filter { repo ->
            if (force) return@filter true
            val entry = cached[repo] ?: return@filter true
            val ttl = if (entry.error != null) RELEASE_ERROR_TTL_MS else RELEASE_TTL_MS
            now - entry.fetchedAt > ttl
        }
        var done = 0
        onProgress?.invoke(0, targets.size)
        var rateLimited = false
        for (chunk in targets.chunked(4)) {
            // 已经限流就别再打后面的仓库了：只会继续消耗配额、且必然同样失败。
            if (rateLimited) break
            val results = coroutineScope {
                chunk.map { repo -> async { repo to queryRelease(repo) } }.awaitAll()
            }
            var hitLimit = false
            results.forEach { (repo, release) ->
                cached[repo] = release
                if (release.error?.contains(T("限流"), ignoreCase = true) == true) hitLimit = true
                done++
                onProgress?.invoke(done, targets.size)
            }
            saveReleases(context, cached)
            if (hitLimit) rateLimited = true
        }
        saveReleases(context, cached)
        cached.filterKeys { it in repos }
    }

    private suspend fun queryRelease(repo: String): ModuleRelease {
        return try {
            toRelease(repo, fetchReleaseJson(repo))
        } catch (t: kotlinx.coroutines.CancellationException) {
            // 取消不是查询失败：不能吞掉（否则搜索/刷新被取消后还继续跑完所有仓库）。
            throw t
        } catch (t: Throwable) {
            val message = t.message.orEmpty()
            ModuleRelease(
                repo = repo,
                fetchedAt = System.currentTimeMillis(),
                error = when {
                    message.contains("403") -> T("GitHub API 限流，请稍后再试")
                    message.contains("404") -> T("仓库或 Release 不存在")
                    else -> {
                        val detail = t.message?.replace('\n', ' ')?.trim()?.take(120)
                        tf("查询失败：%s", detail?.ifBlank { null } ?: t.javaClass.simpleName)
                    }
                },
            )
        }
    }

    /**
     * GitHub 未认证请求每小时只有 60 次；命中限流时给出可操作的提示，
     * 避免用户误以为是模块本身坏了。
     */
    class GitHubRateLimitException :
        Exception(T("GitHub API 限流（未登录每小时 60 次）。请稍后再试，或等缓存刷新后再查。"))

    private fun isRateLimited(t: Throwable): Boolean =
        t is dev.mochi.rootbox.data.Http.HttpException &&
            Regex("""HTTP (403|429)""").containsMatchIn(t.message.orEmpty())

    /**
     * 先看 Release 列表：取最新的**正式版**；只有预发布时才退回最新的预发布。
     *
     * 不用 `releases/latest` 的原因：某些仓库（例如 fork 或长期发 canary 的项目）
     * 的 latest 会指向一个很旧的版本，和实际在维护的版本线不一致。
     */
    private suspend fun fetchReleaseJson(repo: String): JSONObject {
        val listText = try {
            Http.getText("https://api.github.com/repos/$repo/releases?per_page=20")
        } catch (t: kotlinx.coroutines.CancellationException) {
            throw t
        } catch (t: Throwable) {
            // 已限流时不再打第二个端点：那只会继续消耗配额，且必然同样失败。
            if (isRateLimited(t)) throw GitHubRateLimitException()
            throw t
        }
        val list = runCatching { JSONArray(listText) }.getOrNull()
        if (list != null) {
            val all = (0 until list.length())
                .mapNotNull { list.optJSONObject(it) }
                .filter { !it.optBoolean("draft") }
                .sortedByDescending { it.optString("published_at") }
            val chosen = all.firstOrNull { !it.optBoolean("prerelease") } ?: all.firstOrNull()
            if (chosen != null) return chosen
            // 列表已成功拿到但没有可用 Release：不再打 /releases/latest（结果只会一样空/404），省一次配额。
            throw IllegalStateException(T("该仓库没有可用的 Release"))
        }
        return JSONObject(Http.getText("https://api.github.com/repos/$repo/releases/latest"))
    }

    private fun toRelease(repo: String, json: JSONObject): ModuleRelease {
        val assets = json.optJSONArray("assets")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                ReleaseAsset(
                    name = item.optString("name"),
                    size = item.optLong("size"),
                    url = item.optString("browser_download_url"),
                )
            }
        }.orEmpty()
        val asset = pickAsset(assets)
        return ModuleRelease(
            repo = repo,
            tag = json.optString("tag_name"),
            title = json.optString("name").ifBlank { json.optString("tag_name") },
            publishedAt = json.optString("published_at").takeIf { it.isNotBlank() },
            pageUrl = json.optString("html_url"),
            asset = asset,
            fetchedAt = System.currentTimeMillis(),
            error = if (asset == null) T("该 Release 没有可下载的 apk / zip") else null,
        )
    }

    /**
     * 同一个 Release 里常见 Debug、spoofed 等非标准产物（Debug 体积更大，spoofed 与普通版只差几 KB），
     * 直接取最大文件会选错，因此先排除非默认变体，再优先 apk、其次 zip。
     * 若整个 Release 只剩被排除的变体（极端情况），仍按原规则兜底，不让下载直接失效。
     */
    internal fun pickAsset(
        assets: List<ReleaseAsset>,
        primaryAbi: String = runCatching { android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty() }
            .getOrDefault(""),
    ): ReleaseAsset? {
        fun usable(asset: ReleaseAsset) =
            asset.name.endsWith(".apk", true) || asset.name.endsWith(".zip", true)
        fun isDebug(asset: ReleaseAsset) =
            DEBUG_NAME.containsMatchIn(asset.name)
        fun isVariant(asset: ReleaseAsset) =
            isDebug(asset) || SPOOFED_NAME.containsMatchIn(asset.name)

        val pool = assets.filter(::usable)
        if (pool.isEmpty()) return null
        val preferred = pool.filterNot(::isVariant)
            .ifEmpty { pool.filterNot(::isDebug) }
            .ifEmpty { pool }
        // 拆包仓库会为多个 ABI 各发一份（arm64-v8a / armeabi-v7a / x86_64…），
        // 只按体积最大选会选错：优先挑名称匹配设备主 ABI 的资产，没有匹配再按原规则。
        val abi = primaryAbi
        val abiKey = abi.substringBefore('-')
        val abiMatched = if (abi.isNotEmpty()) {
            preferred.filter {
                it.name.contains(abi, ignoreCase = true) ||
                    (abiKey.isNotEmpty() && it.name.contains(abiKey, ignoreCase = true))
            }
        } else {
            emptyList()
        }
        val candidates = abiMatched.ifEmpty { preferred }
        candidates.filter { it.name.endsWith(".apk", true) }.maxByOrNull { it.size }?.let { return it }
        return candidates.filter { it.name.endsWith(".zip", true) }.maxByOrNull { it.size }
    }

    private fun parseRelease(repo: String, item: JSONObject): ModuleRelease {
        val assetJson = item.optJSONObject("asset")
        return ModuleRelease(
            repo = repo,
            tag = item.optString("tag"),
            title = item.optString("title"),
            publishedAt = item.optString("publishedAt").takeIf { it.isNotBlank() },
            pageUrl = item.optString("pageUrl"),
            asset = assetJson?.let {
                ReleaseAsset(it.optString("name"), it.optLong("size"), it.optString("url"))
            },
            fetchedAt = item.optLong("fetchedAt"),
            error = item.optString("error").takeIf { it.isNotBlank() },
        )
    }

    private fun saveReleases(context: Context, releases: Map<String, ModuleRelease>) {
        val root = JSONObject()
        releases.forEach { (repo, release) ->
            root.put(repo, JSONObject().apply {
                put("tag", release.tag)
                put("title", release.title)
                put("publishedAt", release.publishedAt ?: "")
                put("pageUrl", release.pageUrl)
                put("fetchedAt", release.fetchedAt)
                put("error", release.error ?: "")
                release.asset?.let { asset ->
                    put("asset", JSONObject().apply {
                        put("name", asset.name)
                        put("size", asset.size)
                        put("url", asset.url)
                    })
                }
            })
        }
        runCatching { releasesPath(context).writeText(root.toString()) }
    }
}

/** 模块下载文件（apk / zip），独立于「模块更新」的临时目录。 */
data class CatalogDownload(
    val name: String,
    val path: String,
    val size: Long,
    val modifiedAt: Long,
    /** 下载完成时算出的 SHA-256；旧版本下载的文件没有旁注，显示「未知」。 */
    val sha256: String? = null,
)

object CatalogDownloadStore {

    /** 允许作为下载文件扩展名的取值；其余一律降级为 zip。 */
    private val ALLOWED_ASSET_EXTS = setOf("apk", "zip", "jar")

    private fun dir(context: Context): File =
        File(context.filesDir, "module-downloads").apply { mkdirs() }

    /** 每个包旁边放一个同名 `.sha256` 旁注文件；列目录时必须排除它本身。 */
    private fun sidecarOf(file: File): File = File(file.parentFile, "${file.name}.sha256")

    private fun readSidecar(file: File): String? = runCatching {
        val sidecar = sidecarOf(file)
        if (!sidecar.isFile) return null
        sidecar.readText().trim().takeIf { it.length == 64 }
    }.getOrNull()

    fun list(context: Context): List<CatalogDownload> =
        dir(context).listFiles().orEmpty()
            .filter {
                it.isFile && !it.name.endsWith(".sha256", ignoreCase = true) &&
                    !it.name.endsWith(".part", ignoreCase = true)
            }
            .map {
                CatalogDownload(
                    name = it.name,
                    path = it.absolutePath,
                    size = it.length(),
                    modifiedAt = it.lastModified(),
                    sha256 = readSidecar(it),
                )
            }
            .sortedByDescending { it.modifiedAt }

    /**
     * 文件名里模块 id 与 tag 之间的分隔符。
     *
     * 不能用 `-`：模块 id 自己就带 `-`（索引里有 5 对前缀重叠：magisk / magisk-alpha、
     * kernelsu / kernelsu-next、hma / hma-oss、tricky-store / tricky-store-oss、
     * teesimulator / teesimulator-rs），`magisk-alpha-1.0.zip` 会同时命中两个模块的前缀匹配，
     * 导致「Magisk 行显示打开却指向 Alpha 的 zip，且无法再下载」。
     * `@` 不在清洗后的字符集 [A-Za-z0-9._-] 里 —— 清洗过的 id 与 tag 都不可能出现它，天然唯一。
     */
    private const val ID_TAG_SEP = "@"

    private fun sanitizeId(moduleId: String): String =
        moduleId.replace(Regex("""[^A-Za-z0-9._-]"""), "_")

    fun fileName(moduleId: String, tag: String, assetName: String): String {
        // 扩展名必须走白名单：assetName 来自第三方 Release API，由仓库维护者可控。
        // 放任原样拼接可构造出含路径分隔符的「扩展名」，越过下载目录边界。
        val ext = assetName.substringAfterLast('.', "zip").lowercase(Locale.US)
            .takeIf { it in ALLOWED_ASSET_EXTS } ?: "zip"
        val safeTag = tag.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "latest" }
        return "${sanitizeId(moduleId)}$ID_TAG_SEP$safeTag.$ext"
    }

    fun find(context: Context, moduleId: String): CatalogDownload? = findIn(list(context), moduleId)

    /**
     * 在已列出的下载里找属于 [moduleId] 的文件。
     * 优先新格式 `id@tag.ext`；旧版本下载的 `id-tag.ext` 仅在没有新格式文件时才回退，
     * 并且传了 [knownIds] 时会排除「其实属于更长模块 id」的旧文件（如前缀重叠的 magisk / magisk-alpha）。
     */
    fun findIn(
        files: List<CatalogDownload>,
        moduleId: String,
        knownIds: List<String> = emptyList(),
    ): CatalogDownload? {
        val safeId = sanitizeId(moduleId)
        files.firstOrNull { it.name.startsWith("$safeId$ID_TAG_SEP") }?.let { return it }
        return files.firstOrNull { f ->
            // 旧格式名里没有 `@`：带 `@` 的是新格式（属于别的模块），不能被 `$id-` 前缀误命中。
            !f.name.contains(ID_TAG_SEP) && f.name.startsWith("$safeId-") && knownIds.none { other ->
                other != moduleId && other.length > moduleId.length &&
                    f.name.startsWith("${sanitizeId(other)}-")
            }
        }
    }

    /** 流式下载的目标文件。 */
    fun fileFor(context: Context, fileName: String): File = File(dir(context), fileName)

    /** 写入 SHA-256 旁注（流式下载完成后由调用方调用）。 */
    fun writeSidecar(file: File, sha256: String) {
        runCatching { sidecarOf(file).writeText(sha256) }
    }

    suspend fun save(context: Context, fileName: String, bytes: ByteArray): File =
        withContext(Dispatchers.IO) {
            val file = File(dir(context), fileName)
            file.writeBytes(bytes)
            // 模块包没有签名可验，至少记录 SHA-256 让用户能核对拿到的是什么。
            val digest = KeyboxMeta.sha256Hex(bytes)
            runCatching { sidecarOf(file).writeText(digest) }
            DiagLog.info("catalog", "已下载 $fileName (${bytes.size}B) sha256=${digest.take(16)}…")
            file
        }

    fun delete(path: String): Boolean = runCatching {
        val file = File(path)
        sidecarOf(file).delete()
        file.delete()
    }.getOrDefault(false)

    fun clear(context: Context): Int {
        val files = list(context)
        return files.count { delete(it.path) }
    }
}

/** 把下载目录里的文件通过 FileProvider 交给系统打开。 */
fun openCatalogFile(context: Context, path: String): Boolean = runCatching {
    val file = File(path)
    if (!file.isFile) return false
    val uri = androidx.core.content.FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
    )
    val mime = when {
        file.name.endsWith(".apk", true) -> "application/vnd.android.package-archive"
        file.name.endsWith(".zip", true) -> "application/zip"
        else -> "*/*"
    }
    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    true
}.getOrDefault(false)
