package dev.mochi.rootbox.data

import dev.mochi.rootbox.core.RkpBrand
import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

enum class KeyboxStatus { USABLE, EXPIRED, REVOKED, UNKNOWN }

enum class GreenRating { THREE_GREEN, NOT_THREE, UNVERIFIED }

/** 三绿说明的来源类型：切换语言时按它动态出文案，避免重新联网拉取列表。 */
enum class GreenDetailKind { EVOKER_COUNTS, EVOKER_NONE, KOWX_VERDICT_ONLY }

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
    /** 三绿说明的语义来源与原始计数（供切换语言后重新生成文案）。 */
    val greenDetailKind: GreenDetailKind? = null,
    val greenGoodCount: Int = 0,
    val greenBadCount: Int = 0,
) {
    val usable: Boolean get() = status == KeyboxStatus.USABLE

    /** 收藏用的稳定键：来源 + 文件名/编号，不受列表顺序和内容更新影响。 */
    val favoriteKey: String get() = "$sourceId:$name"

    /** 是否 RKP 条目（两个来源构造 detail 时都以 RKP / Hardware 开头）。 */
    val isRkp: Boolean get() = detail.startsWith("RKP")

    /** 当前语言下的状态文案；来源返回的 "Strong" 原样保留。 */
    fun displayStatusLabel(): String = if (statusLabel == "Strong") "Strong" else when (status) {
        KeyboxStatus.USABLE -> T("有效")
        KeyboxStatus.EXPIRED -> T("已过期")
        KeyboxStatus.REVOKED -> T("已吊销")
        KeyboxStatus.UNKNOWN -> T("状态未知")
    }

    /** 当前语言下的三绿说明；无新语义字段时回退原文。 */
    fun displayGreenDetail(): String? = when (greenDetailKind) {
        GreenDetailKind.EVOKER_COUNTS -> tf("来源评级为 绿 %s 项、红 %s 项", greenGoodCount, greenBadCount)
        GreenDetailKind.EVOKER_NONE -> T("来源未给出评级")
        GreenDetailKind.KOWX_VERDICT_ONLY -> T("该来源只提供 valid/expired/revoked，没有三绿评级")
        null -> greenDetail
    }
}

data class SourceResult(
    val sourceId: String,
    val sourceTitle: String,
    val items: List<KeyboxItem>,
    val error: String? = null,
)
