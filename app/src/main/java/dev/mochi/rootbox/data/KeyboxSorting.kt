package dev.mochi.rootbox.data

import dev.mochi.rootbox.i18n.T

import java.util.Locale

/** 密钥库列表排序方式。 */
enum class KeySort(private val labelZh: String, private val descriptionZh: String) {
    // 枚举成员只存中文原文（getter 按当前语言翻译），不能在构造参数里调用 T()：
    // 枚举是静态单例，只在首次加载时求值一次，切换语言后标签不会跟着变。
    DEFAULT("默认排序", "收藏置顶，可用优先，最近更新在前"),
    LATEST_EXPIRY("最晚到期", "到期时间越晚越靠前，无到期时间排最后"),
    UPDATED("最近更新", "按索引更新时间倒序"),
    NAME("名称", "按文件名 / 编号字母序"),
    BRAND("品牌", "按 RKP 设备品牌字母序");

    val label: String get() = T(labelZh)
    val description: String get() = T(descriptionZh)
}

/** 收藏永远置顶（各自来源分组内）；其余按所选排序方式。 */
fun keyboxComparator(sort: KeySort, favorites: Set<String>): Comparator<KeyboxItem> {
    val favoriteFirst = compareByDescending<KeyboxItem> { it.favoriteKey in favorites }
    val secondary = when (sort) {
        KeySort.DEFAULT -> compareByDescending<KeyboxItem> { it.usable }
            .thenByDescending { it.updatedAt ?: 0L }
        KeySort.LATEST_EXPIRY -> compareByDescending<KeyboxItem> { it.expiresAt ?: Long.MIN_VALUE }
            .thenByDescending { it.updatedAt ?: 0L }
        KeySort.UPDATED -> compareByDescending<KeyboxItem> { it.updatedAt ?: 0L }
        KeySort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        KeySort.BRAND -> compareBy<KeyboxItem> {
            it.rkpBrand?.name?.uppercase(Locale.US) ?: "\uFFFF"
        }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    return favoriteFirst.then(secondary)
}
