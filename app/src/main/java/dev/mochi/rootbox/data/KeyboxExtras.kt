package dev.mochi.rootbox.data

import android.content.Context
import androidx.core.content.edit
import dev.mochi.rootbox.core.KeyboxMeta
import dev.mochi.rootbox.core.KeyboxSecurityLevel
import org.json.JSONObject
import java.io.File

/** 收藏的密钥：按条目稳定键（来源 + 文件名 / 编号）保存在 SharedPreferences。 */
object KeyboxFavoritesStore {
    private const val PREFS = "root_toolbox_keybox_favorites"
    private const val KEY_KEYS = "keys"

    fun load(context: Context): Set<String> = runCatching {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_KEYS, null)
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
    }.getOrDefault(emptySet())

    fun save(context: Context, keys: Set<String>) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit { putStringSet(KEY_KEYS, keys) }
        }
    }
}

/** 列表中 evoker 密钥的安全等级解析结果；[fingerprint] 变化（例如远端重新签发）就让本地缓存失效。 */
data class KeyboxSecurityRecord(val fingerprint: String, val level: KeyboxSecurityLevel?)

/** 用文件名、内容 SHA、更新时间与下载地址共同标识当前解析所针对的那份 keybox。 */
fun keyboxSecurityFingerprint(item: KeyboxItem): String = listOf(
    item.sourceId,
    item.name,
    item.sha256.orEmpty(),
    item.updatedAt?.toString().orEmpty(),
    item.downloadUrl.orEmpty(),
).joinToString("|")

/**
 * 列表安全等级的本地结果缓存。
 *
 * 只保存「已解析成功」的结果（包括无法识别），网络失败不写入；下次进密钥库可先显示已缓存等级，
 * 不参与离线 keybox 文件缓存的大小统计与清理。安全等级是按证书 O 得出的展示用元数据，不是本地认证结论。
 */
object KeyboxSecurityStore {
    private const val PREFS = "root_toolbox_keybox_security"
    private const val KEY_VALUES = "values"
    private const val VERSION = 1
    private const val UNKNOWN_LEVEL = "UNKNOWN"

    @Synchronized
    fun load(context: Context): Map<String, KeyboxSecurityRecord> = runCatching {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_VALUES, null) ?: return@runCatching emptyMap<String, KeyboxSecurityRecord>()
        val root = JSONObject(raw)
        if (root.optInt("version") != VERSION) return@runCatching emptyMap<String, KeyboxSecurityRecord>()
        val values = root.optJSONObject("entries") ?: return@runCatching emptyMap<String, KeyboxSecurityRecord>()
        buildMap {
            for (key in values.keys()) {
                val record = values.optJSONObject(key) ?: continue
                val fingerprint = record.optString("fingerprint").takeIf { it.isNotBlank() } ?: continue
                val level = when (record.optString("level")) {
                    KeyboxSecurityLevel.TEE.name -> KeyboxSecurityLevel.TEE
                    KeyboxSecurityLevel.STRONGBOX.name -> KeyboxSecurityLevel.STRONGBOX
                    UNKNOWN_LEVEL -> null
                    else -> continue
                }
                put(key, KeyboxSecurityRecord(fingerprint, level))
            }
        }
    }.getOrDefault(emptyMap())

    @Synchronized
    fun update(context: Context, key: String, record: KeyboxSecurityRecord) {
        runCatching {
            val current = load(context).toMutableMap()
            current[key] = record
            val entries = JSONObject()
            current.forEach { (k, value) ->
                entries.put(
                    k,
                    JSONObject()
                        .put("fingerprint", value.fingerprint)
                        .put("level", value.level?.name ?: UNKNOWN_LEVEL),
                )
            }
            val root = JSONObject().put("version", VERSION).put("entries", entries)
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit { putString(KEY_VALUES, root.toString()) }
        }
    }
}

data class KeyboxCacheStats(val count: Int, val bytes: Long)

/**
 * 已下载 keybox 的本地离线缓存。
 *
 * 只缓存用户点开过的 keybox 原文件（几 KB 一份），放在应用私有目录 `files/keybox-cache/`；
 * 上限 [MAX_BYTES]，超出后按最久未使用（lastModified）淘汰；读取会刷新访问时间。
 * 设置页可查看占用并一键清理。
 */
object KeyboxCacheStore {
    /** 缓存总上限：16MB（单份约 5KB，足够存下几千份）。 */
    const val MAX_BYTES: Long = 16L * 1024 * 1024

    private fun dir(context: Context): File = File(context.applicationContext.filesDir, "keybox-cache")

    private fun fileFor(context: Context, key: String): File =
        File(dir(context), KeyboxMeta.sha256Hex(key.toByteArray(Charsets.UTF_8)) + ".xml")

    /** 读取缓存；命中时刷新 lastModified 作为 LRU 访问时间。 */
    fun read(context: Context, key: String): ByteArray? = runCatching {
        val file = fileFor(context, key)
        if (!file.isFile) return null
        val bytes = file.readBytes()
        if (bytes.isEmpty()) return null
        file.setLastModified(System.currentTimeMillis())
        bytes
    }.getOrNull()

    /** 写入缓存（先写临时文件再改名，避免半截文件）；随后按上限淘汰最久未用的条目。 */
    fun write(context: Context, key: String, bytes: ByteArray): KeyboxCacheStats {
        runCatching {
            val dir = dir(context).apply { mkdirs() }
            val target = fileFor(context, key)
            val tmp = File(dir, target.name + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
        }
        return prune(context, MAX_BYTES)
    }

    fun stats(context: Context): KeyboxCacheStats {
        val files = runCatching { dir(context).listFiles { f -> f.isFile && f.name.endsWith(".xml") } }.getOrNull()
            ?: return KeyboxCacheStats(0, 0L)
        return KeyboxCacheStats(files.size, files.sumOf { it.length() })
    }

    fun clear(context: Context): Pair<Int, Long> {
        val dir = dir(context)
        val files = runCatching { dir.listFiles() }.getOrNull().orEmpty()
        var count = 0
        var bytes = 0L
        files.forEach { f ->
            bytes += f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) count++
        }
        return count to bytes
    }

    /** 超出上限时按 lastModified 从旧到新删除，直到回到上限以内。 */
    private fun prune(context: Context, maxBytes: Long): KeyboxCacheStats {
        val files = runCatching {
            dir(context).listFiles { f -> f.isFile && f.name.endsWith(".xml") }
        }.getOrNull()?.sortedBy { it.lastModified() }?.toMutableList() ?: mutableListOf()
        var total = files.sumOf { it.length() }
        while (files.size > 1 && total > maxBytes) {
            val oldest = files.removeAt(0)
            val len = oldest.length()
            if (runCatching { oldest.delete() }.getOrDefault(false)) total -= len
        }
        return KeyboxCacheStats(files.size, total)
    }
}
