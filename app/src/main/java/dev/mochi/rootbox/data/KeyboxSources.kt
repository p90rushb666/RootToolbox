package dev.mochi.rootbox.data

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.Context
import android.content.SharedPreferences
import dev.mochi.rootbox.core.DiagLog
import dev.mochi.rootbox.core.KeyboxParser
import dev.mochi.rootbox.core.RkpBrand
import dev.mochi.rootbox.core.RkpBrandCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Remote keybox catalogues.
 *
 * evoker.qzz.io publishes a full JSON index plus per-file direct links, so its entries can be
 * downloaded and installed in one tap. keybox.kowx712.cc only exposes its list without
 * authentication; its file endpoint is guarded by a Cloudflare Turnstile challenge, so entries from
 * that source hand off to the browser instead of trying to bypass the challenge.
 */
object KeyboxRepository {

    const val EVOKER_ID = "evoker"
    const val KOWX712_ID = "kowx712"

    const val EVOKER_TITLE = "evoker.qzz.io"
    const val KOWX712_TITLE = "keybox.kowx712.cc"

    private const val EVOKER_INDEX = "https://evoker.qzz.io/keys.json"
    private const val EVOKER_BASE = "https://evoker.qzz.io/"
    private const val KOWX712_INDEX = "https://keybox.kowx712.cc/api/keyboxes"
    private const val KOWX712_RKP = "https://keybox.kowx712.cc/api/keyboxes/%d/rkp"

    // ------------------------------------------------------------ RKP 设备来源

    private const val BRAND_PREFS = "root_toolbox_rkp_brand_cache"
    private const val BRAND_PREFS_KEY = "manufacturers"

    private var brandPrefs: SharedPreferences? = null

    /**
     * 已查到的 RKP 厂商：cacheKey → manufacturer 原文。
     * 空串表示「查过了，证书 / 接口里确实没有厂商字段」，同样缓存，避免每次刷新重查。
     */
    private val brandCache = ConcurrentHashMap<String, String>()

    /** 在 Application.onCreate 调用一次：把上次的结果载入内存，密钥库刷新不必重查几十个条目。 */
    fun initBrandCache(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(BRAND_PREFS, Context.MODE_PRIVATE)
        brandPrefs = prefs
        runCatching {
            val raw = prefs.getString(BRAND_PREFS_KEY, null) ?: return@runCatching
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                brandCache[key] = obj.optString(key).orEmpty()
            }
        }.onFailure { DiagLog.warn("rkp", "读取设备来源缓存失败：${it.message}") }
    }

    /**
     * 补查某个条目的 RKP 品牌（索引没带厂商字段时才会调用）。
     *
     * 网络失败不写缓存，下次刷新还能重试；解析成功（包括确实没有厂商字段）写缓存。
     */
    suspend fun resolveBrand(lookup: RkpBrandLookup): RkpBrand? {
        brandCache[lookup.cacheKey]?.let { cached ->
            return RkpBrandCatalog.resolve(cached.ifBlank { null })
        }
        return when (lookup) {
            is RkpBrandLookup.RemoteXml -> resolveRemoteXml(lookup)
            is RkpBrandLookup.KowxRkp -> resolveKowx(lookup)
        }
    }

    /** 直接下载 evoker 的 keybox.xml，解析证书 provisioning 扩展里的厂商名。 */
    private suspend fun resolveRemoteXml(lookup: RkpBrandLookup.RemoteXml): RkpBrand? {
        val bytes = try {
            Http.getBytes(lookup.url)
        } catch (t: CancellationException) {
            throw t
        } catch (t: Throwable) {
            DiagLog.warn("rkp", "补查设备来源下载失败 ${lookup.url}：${t.message}")
            return null
        }
        val manufacturer = withContext(Dispatchers.IO) { KeyboxParser.parse(bytes).rkpManufacturer }.orEmpty()
        rememberManufacturer(lookup.cacheKey, manufacturer)
        return RkpBrandCatalog.resolve(manufacturer.ifBlank { null })
    }

    /** 查 kowx712 的 RKP 元数据接口。 */
    private suspend fun resolveKowx(lookup: RkpBrandLookup.KowxRkp): RkpBrand? {
        val text = try {
            Http.getText(KOWX712_RKP.format(lookup.id))
        } catch (t: CancellationException) {
            throw t
        } catch (t: Http.HttpException) {
            if (t.message?.startsWith("HTTP 404") == true) {
                // 接口明确表示这条没有 RKP 信息：记成「无来源」，别每次刷新都再问一遍。
                rememberManufacturer(lookup.cacheKey, "")
                return null
            }
            DiagLog.warn("rkp", "补查设备来源失败 kowx#${lookup.id}：${t.message}")
            return null
        } catch (t: Throwable) {
            DiagLog.warn("rkp", "补查设备来源失败 kowx#${lookup.id}：${t.message}")
            return null
        }
        val manufacturer = parseKowxRkpManufacturer(text).orEmpty()
        rememberManufacturer(lookup.cacheKey, manufacturer)
        return RkpBrandCatalog.resolve(manufacturer.ifBlank { null })
    }

    /** 解析 /api/keyboxes/{id}/rkp 的响应：优先顶层 manufacturer，退回 cbor 的 3 号字段。 */
    internal fun parseKowxRkpManufacturer(json: String): String? = runCatching {
        val obj = JSONObject(json)
        obj.nonNullString("manufacturer")
            ?: obj.optJSONObject("cbor")?.nonNullString("3")
    }.getOrNull()

    private fun JSONObject.nonNullString(key: String): String? = stringOrNull(key)

    /** 写回品牌缓存（内存 + SharedPreferences）。 */
    private fun rememberManufacturer(cacheKey: String, manufacturer: String) {
        val value = manufacturer.trim()
        val old = brandCache.put(cacheKey, value)
        if (old == value) return
        val prefs = brandPrefs ?: return
        synchronized(brandCache) {
            val obj = JSONObject()
            for ((key, mfr) in brandCache) obj.put(key, mfr)
            prefs.edit().putString(BRAND_PREFS_KEY, obj.toString()).apply()
        }
    }

    /**
     * 给条目定品牌：索引直接给了厂商就立刻用；没给但挂了补查键的，先看缓存；
     * 都没有就留给 [resolveBrand] 异步补。
     */
    private fun applyBrand(
        manufacturer: String?,
        lookup: RkpBrandLookup?,
    ): Pair<RkpBrand?, RkpBrandLookup?> {
        val direct = manufacturer?.trim()?.takeIf { it.isNotEmpty() }
        if (direct != null) return RkpBrandCatalog.resolve(direct) to null
        if (lookup == null) return null to null
        val cached = brandCache[lookup.cacheKey] ?: return null to lookup
        return RkpBrandCatalog.resolve(cached.ifBlank { null }) to null
    }

    suspend fun loadAll(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<SourceResult> = coroutineScope {
        val total = 2
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        fun step() = onProgress(done.incrementAndGet(), total)
        val evoker = async { runSource(EVOKER_ID, EVOKER_TITLE) { loadEvoker() }.also { step() } }
        val kowx = async { runSource(KOWX712_ID, KOWX712_TITLE) { loadKowx712() }.also { step() } }
        listOf(evoker.await(), kowx.await())
    }

    private suspend fun runSource(
        id: String,
        title: String,
        block: suspend () -> List<KeyboxItem>,
    ): SourceResult = try {
        val items = block()
        DiagLog.info("source", "$title 返回 ${items.size} 条")
        SourceResult(id, title, items)
    } catch (t: Throwable) {
        DiagLog.error("source", "$title 拉取失败", t)
        SourceResult(id, title, emptyList(), friendlyNetworkError(t))
    }

    private suspend fun loadEvoker(): List<KeyboxItem> {
        val array = JSONArray(Http.getText(EVOKER_INDEX))
        val items = ArrayList<KeyboxItem>(array.length())
        for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: continue
            val file = entry.optString("file").ifBlank { null }
            val filename = entry.optString("filename").ifBlank { file?.substringAfterLast('/') ?: "keybox-$index" }
            val green = entry.optInt("green", 0)
            val red = entry.optInt("red", 0)
            val statusCode = entry.optString("status").lowercase()
            val revoked = entry.optBoolean("crl_revoked", false)

            val status = when {
                revoked || statusCode == "revoked" -> KeyboxStatus.REVOKED
                statusCode == "expired" -> KeyboxStatus.EXPIRED
                statusCode == "strong" || statusCode == "valid" -> KeyboxStatus.USABLE
                else -> KeyboxStatus.UNKNOWN
            }
            val statusLabel = when {
                revoked && statusCode != "strong" -> T("已吊销")
                statusCode == "strong" -> "Strong"
                statusCode == "valid" -> T("有效")
                statusCode == "revoked" -> T("已吊销")
                statusCode == "expired" -> T("已过期")
                else -> T("未知")
            }
            val greenRating = when {
                green >= 3 -> GreenRating.THREE_GREEN
                green > 0 || red > 0 -> GreenRating.NOT_THREE
                else -> GreenRating.UNVERIFIED
            }
            val rootName = entry.optJSONObject("root")?.optString("name").orEmpty()
            val rootKind = entry.optJSONObject("root")?.optString("kind").orEmpty()
            val bytes = entry.optLong("xml_bytes", 0)
            val serials = entry.optJSONArray("serials")?.length() ?: 0

            val fileUrl = file?.let { EVOKER_BASE + it.trimStart('/') }
            val sha256 = entry.stringOrNull("sha256_xml")
            // 注意用 stringOrNull：Android 的 optString 会把 JSON null 读成字面量 "null"。
            val manufacturer = entry.stringOrNull("manufacturer")
            // 多数条目索引已带 manufacturer；少数老条目只有文件里证书带厂商字段，
            // 这时挂一个补查键，等列表展示后再下载 5KB 左右的小文件解析。
            val lookup = if (manufacturer == null && fileUrl != null && rootKind.equals("rkp", true)) {
                RkpBrandLookup.RemoteXml(url = fileUrl, cacheKey = "evoker:${sha256 ?: filename}")
            } else {
                null
            }
            val (brand, pending) = applyBrand(manufacturer, lookup)

            items += KeyboxItem(
                // uid 必须绝对唯一：索引里两条目 sha256_xml 相同（或字段缺失）时，旧实现会生成相同
                // uid → LazyColumn 重复 key 直接抛 IllegalArgumentException 崩溃。
                // 下标参与 uid 构造，从根上保证唯一。
                uid = "$EVOKER_ID:$index:${entry.optString("sha256_xml").ifBlank { filename }}",
                sourceId = EVOKER_ID,
                sourceTitle = EVOKER_TITLE,
                name = filename,
                updatedAt = parseIso(entry.optString("updated_at")),
                expiresAt = parseIso(entry.optString("expires_at")),
                status = status,
                statusLabel = statusLabel,
                green = greenRating,
                greenDetail = if (green > 0 || red > 0) tf("来源评级为 绿 %s 项、红 %s 项", green, red) else T("来源未给出评级"),
                detail = buildString {
                    if (rootKind.isNotBlank()) append(if (rootKind.equals("rkp", true)) "RKP" else rootKind)
                    if (rootName.isNotBlank()) append(T("，")).append(rootName)
                    if (bytes > 0) append(T("，")).append(bytes).append("B")
                    if (serials > 0) append(T("，链 ")).append(serials).append(T(" 项"))
                }.removePrefix(T("，")),
                downloadUrl = fileUrl,
                certCount = null,
                sizeBytes = bytes.takeIf { it > 0 },
                sha256 = sha256,
                sourcePageUrl = "https://evoker.qzz.io/keys",
                rkpBrand = brand,
                greenDetailKind = if (green > 0 || red > 0) GreenDetailKind.EVOKER_COUNTS else GreenDetailKind.EVOKER_NONE,
                greenGoodCount = green,
                greenBadCount = red,
                rkpLookup = pending,
            )
        }
        return items
    }

    private suspend fun loadKowx712(): List<KeyboxItem> {
        val root = JSONObject(Http.getText(KOWX712_INDEX))
        val array = root.optJSONArray("keyboxes") ?: JSONArray()
        val items = ArrayList<KeyboxItem>(array.length())
        for (index in 0 until array.length()) {
            val entry = array.optJSONObject(index) ?: continue
            val id = entry.optInt("id")
            val statusCode = entry.optString("status").lowercase()
            val status = when (statusCode) {
                "valid" -> KeyboxStatus.USABLE
                "expired" -> KeyboxStatus.EXPIRED
                "revoked" -> KeyboxStatus.REVOKED
                else -> KeyboxStatus.UNKNOWN
            }
            val statusLabel = when (status) {
                KeyboxStatus.USABLE -> T("有效")
                KeyboxStatus.EXPIRED -> T("已过期")
                KeyboxStatus.REVOKED -> T("已吊销")
                KeyboxStatus.UNKNOWN -> T("状态未知")
            }
            val isRkp = entry.optBoolean("is_rkp", false)
            val certCount = entry.optInt("cert_count", 0)
            val formats = entry.optString("key_format").ifBlank { null }
            // 列表接口不带厂商字段，RKP 条目的设备来源要问 /api/keyboxes/{id}/rkp（异步补查 + 缓存）。
            val lookup = if (isRkp && id > 0) {
                RkpBrandLookup.KowxRkp(id = id, cacheKey = "kowx:$id")
            } else {
                null
            }
            val (brand, pending) = applyBrand(null, lookup)

            items += KeyboxItem(
                // 同 Evoker：id 缺失时 optInt 全是 0 会撞 uid，下标参与构造保证唯一。
                uid = "$KOWX712_ID:$index:$id",
                sourceId = KOWX712_ID,
                sourceTitle = KOWX712_TITLE,
                name = "TAKR $id",
                updatedAt = parseIso(entry.optString("created_at")),
                expiresAt = parseIso(entry.optString("nearest_expiry")),
                status = status,
                statusLabel = statusLabel,
                green = GreenRating.UNVERIFIED,
                greenDetail = T("该来源只提供 valid/expired/revoked，没有三绿评级"),
                detail = buildString {
                    append(if (isRkp) "RKP" else "Hardware")
                    if (certCount > 0) append(T("，")).append(certCount).append(T(" 证书"))
                    if (formats != null) append(T("，")).append(formats.uppercase())
                },
                downloadUrl = null,
                certCount = certCount.takeIf { it > 0 },
                sizeBytes = null,
                sha256 = null,
                sourcePageUrl = "https://keybox.kowx712.cc/",
                rkpBrand = brand,
                greenDetailKind = GreenDetailKind.KOWX_VERDICT_ONLY,
                rkpLookup = pending,
            )
        }
        return items
    }

    private fun friendlyNetworkError(t: Throwable): String = when (t) {
        is java.net.UnknownHostException -> T("无法解析域名，请检查网络或 DNS 设置")
        is java.net.ConnectException -> T("无法建立连接，请检查网络或该站点是否可访问")
        is java.net.SocketTimeoutException -> T("连接超时，请稍后重试")
        is Http.HttpException -> tf("接口返回异常：%s", t.message)
        else -> "${t.javaClass.simpleName}: ${t.message}"
    }

    fun parseIso(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return try {
            OffsetDateTime.parse(raw).toInstant().toEpochMilli()
        } catch (_: Throwable) {
            try {
                Instant.parse(raw).toEpochMilli()
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/**
 * 读 JSON 字符串字段，把 JSON null / 缺省 / 空白都归一成 null。
 * 不能直接用 `optString(key).ifBlank { null }`：Android 的 org.json 对 JSON null 会返回字面量 "null"。
 */
internal fun JSONObject.stringOrNull(key: String): String? {
    val value = opt(key) ?: return null
    if (value == JSONObject.NULL) return null
    return (value as? String)?.trim()?.takeIf { it.isNotEmpty() }
}
