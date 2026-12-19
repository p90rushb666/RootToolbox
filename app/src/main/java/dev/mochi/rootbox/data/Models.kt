package dev.mochi.rootbox.data

import dev.mochi.rootbox.core.RkpBrand

enum class KeyboxStatus { USABLE, EXPIRED, REVOKED, UNKNOWN }

enum class GreenRating { THREE_GREEN, NOT_THREE, UNVERIFIED }

/**
 * 索引本身没给出厂商时，怎样补查 RKP 设备来源。
 *
 * 只对「确实是 RKP 但品牌还未知」的条目挂这个，非 RKP（hardware 根证书）不需要补查。
 */
sealed interface RkpBrandLookup {
    /** 进品牌缓存的键（同一份内容 / 同一条目只解析一次）。 */
    val cacheKey: String

    /** evoker：索引里的文件可直接下载，解析 keybox.xml 里证书的 provisioning 扩展。 */
    data class RemoteXml(val url: String, override val cacheKey: String) : RkpBrandLookup

    /** kowx712：文件下载有人机验证，改查站点自己的 RKP 元数据接口。 */
    data class KowxRkp(val id: Int, override val cacheKey: String) : RkpBrandLookup
}

data class KeyboxItem(
    val uid: String,
    val sourceId: String,
    val sourceTitle: String,
    val name: String,
    val updatedAt: Long?,
    val expiresAt: Long?,
    val status: KeyboxStatus,
    val statusLabel: String,
    val green: GreenRating,
    val greenDetail: String?,
    val detail: String,
    val downloadUrl: String?,
    val certCount: Int?,
    val sizeBytes: Long?,
    val sha256: String?,
    val sourcePageUrl: String,
    /** RKP 证书里的设备来源品牌（首页 / 密钥库的品牌胶囊）；非 RKP 或查不到时为 null。 */
    val rkpBrand: RkpBrand? = null,
    /** 品牌还没解析出来时的补查方式；已解析或本来就没有时为 null。 */
    val rkpLookup: RkpBrandLookup? = null,
) {
    val usable: Boolean get() = status == KeyboxStatus.USABLE

    /** 收藏用的稳定键：来源 + 文件名/编号，不受列表顺序和内容更新影响。 */
    val favoriteKey: String get() = "$sourceId:$name"

    /** 是否 RKP 条目（两个来源构造 detail 时都以 RKP / Hardware 开头）。 */
    val isRkp: Boolean get() = detail.startsWith("RKP")
}

data class SourceResult(
    val sourceId: String,
    val sourceTitle: String,
    val items: List<KeyboxItem>,
    val error: String? = null,
)
