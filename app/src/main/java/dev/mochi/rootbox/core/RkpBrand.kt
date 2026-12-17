package dev.mochi.rootbox.core

/**
 * 解析后的 RKP 设备来源品牌。
 *
 * [color] 是品牌 Logo 主色（ARGB），固定写死、不随应用主题变色。
 */
data class RkpBrand(
    /** 英文展示名，例如 Xiaomi / OnePlus / Nubia / Samsung。 */
    val name: String,
    /** 品牌 Logo 主色（0xAARRGGBB）。 */
    val color: Long,
    /** 规范化标识（测试与去重用）。 */
    val id: String,
    /** 证书 provisioning 扩展里的原始厂商字符串。 */
    val manufacturer: String,
)

/**
 * RKP 厂商名 → 英文品牌名 + Logo 主色。
 *
 * 匹配不区分大小写，并兼容 `Xiaomi Communications Co., Ltd.`、`OnePlus Technology ...`
 * 这类完整公司名；未收录的厂商仍会展示清理后的英文原值，使用固定中性色兜底。
 */
object RkpBrandCatalog {

    /** 未收录品牌的固定强调色（石板蓝灰）。 */
    const val FALLBACK_COLOR: Long = 0xFF607D8B

    private data class BrandSpec(
        val id: String,
        val name: String,
        val color: Long,
        val aliases: List<String>,
    )

    private val specs: List<BrandSpec> = listOf(
        // 主要国产厂商
        BrandSpec("xiaomi", "Xiaomi", 0xFFFF6900, listOf("xiaomi", "redmi", "poco", "black shark", "blackshark")),
        BrandSpec("oneplus", "OnePlus", 0xFFEB0028, listOf("oneplus", "one plus")),
        BrandSpec("nubia", "Nubia", 0xFFE60012, listOf("nubia")),
        BrandSpec("oppo", "OPPO", 0xFF009B5F, listOf("oppo")),
        BrandSpec("vivo", "vivo", 0xFF415FFF, listOf("vivo")),
        BrandSpec("iqoo", "iQOO", 0xFFF7A600, listOf("iqoo")),
        BrandSpec("realme", "realme", 0xFFE0A800, listOf("realme")),
        BrandSpec("honor", "HONOR", 0xFF007DFF, listOf("honor")),
        BrandSpec("huawei", "Huawei", 0xFFCF0A2C, listOf("huawei")),
        BrandSpec("meizu", "Meizu", 0xFF1E88E5, listOf("meizu")),
        BrandSpec("zte", "ZTE", 0xFF0071CE, listOf("zte", "zhongxing")),
        BrandSpec("lenovo", "Lenovo", 0xFFE2231A, listOf("lenovo")),
        BrandSpec("tcl", "TCL", 0xFFE4002B, listOf("tcl")),
        BrandSpec("coolpad", "Coolpad", 0xFFD7002C, listOf("coolpad", "yulong")),
        BrandSpec("gionee", "Gionee", 0xFFFF6B00, listOf("gionee")),
        BrandSpec("smartisan", "Smartisan", 0xFF5A6472, listOf("smartisan", "nut")),
        BrandSpec("blackview", "Blackview", 0xFF2F6FED, listOf("blackview")),
        BrandSpec("doogee", "Doogee", 0xFF2F6FED, listOf("doogee")),
        BrandSpec("ulefone", "Ulefone", 0xFF2F6FED, listOf("ulefone")),
        BrandSpec("oukitel", "Oukitel", 0xFF2F6FED, listOf("oukitel")),
        BrandSpec("umidigi", "UMIDIGI", 0xFF2F6FED, listOf("umidigi")),
        BrandSpec("cubot", "Cubot", 0xFF2F6FED, listOf("cubot")),
        BrandSpec("agm", "AGM", 0xFF2F6FED, listOf("agm")),
        BrandSpec("wiko", "Wiko", 0xFF2F6FED, listOf("wiko")),
        BrandSpec("lava", "Lava", 0xFFE2231A, listOf("lava")),
        BrandSpec("micromax", "Micromax", 0xFFF5A623, listOf("micromax")),
        // 国际厂商
        BrandSpec("samsung", "Samsung", 0xFF1428A0, listOf("samsung")),
        BrandSpec("google", "Google", 0xFF4285F4, listOf("google", "pixel")),
        BrandSpec("motorola", "Motorola", 0xFF0091FF, listOf("motorola", "moto")),
        BrandSpec("nothing", "Nothing", 0xFFD71921, listOf("nothing")),
        BrandSpec("asus", "ASUS", 0xFF00539B, listOf("asus", "asustek", "asus computer")),
        BrandSpec("sony", "Sony", 0xFF3A3A3A, listOf("sony")),
        BrandSpec("htc", "HTC", 0xFF00B398, listOf("htc")),
        BrandSpec("lg", "LG", 0xFFA50034, listOf("lg", "lg electronics")),
        BrandSpec("nokia", "Nokia", 0xFF124191, listOf("nokia", "hmd")),
        BrandSpec("sharp", "Sharp", 0xFFE60012, listOf("sharp")),
        BrandSpec("fujitsu", "Fujitsu", 0xFFD7002C, listOf("fujitsu")),
        BrandSpec("kyocera", "Kyocera", 0xFFD7002C, listOf("kyocera")),
        BrandSpec("fairphone", "Fairphone", 0xFF1E8E5A, listOf("fairphone")),
        BrandSpec("infinix", "Infinix", 0xFF00A88F, listOf("infinix")),
        BrandSpec("tecno", "TECNO", 0xFF0067B1, listOf("tecno")),
        BrandSpec("itel", "itel", 0xFFE85D04, listOf("itel")),
        BrandSpec("alcatel", "Alcatel", 0xFFE2231A, listOf("alcatel")),
        BrandSpec("essential", "Essential", 0xFF00B0B9, listOf("essential")),
        BrandSpec("razer", "Razer", 0xFF44D62C, listOf("razer")),
        BrandSpec("panasonic", "Panasonic", 0xFF00519E, listOf("panasonic")),
        BrandSpec("nec", "NEC", 0xFF1414A0, listOf("nec")),
        BrandSpec("casio", "Casio", 0xFF1E8E5A, listOf("casio")),
        BrandSpec("polaroid", "Polaroid", 0xFFE2231A, listOf("polaroid")),
        BrandSpec("blu", "BLU", 0xFF0057FF, listOf("blu")),
        BrandSpec("qualcomm", "Qualcomm", 0xFF3253DC, listOf("qualcomm", "qti")),
        BrandSpec("mediatek", "MediaTek", 0xFFD7272E, listOf("mediatek", "mtk")),
        BrandSpec("unisoc", "Unisoc", 0xFF0067B1, listOf("unisoc", "spreadtrum")),
    )

    private val separator = Regex("[^a-z0-9]+")

    /** 把证书扩展中的厂商字符串解析为品牌；空值返回 null。 */
    fun resolve(rawManufacturer: String?): RkpBrand? {
        val raw = rawManufacturer?.let { RkpExtension.sanitizeManufacturer(it) } ?: return null
        val norm = normalize(raw)
        if (norm.isEmpty()) return null
        val spec = specs.firstOrNull { spec -> spec.aliases.any { matches(norm, it) } }
        if (spec != null) {
            return RkpBrand(
                name = spec.name,
                color = spec.color,
                id = spec.id,
                manufacturer = raw,
            )
        }
        return RkpBrand(
            name = raw.take(24).trim(),
            color = FALLBACK_COLOR,
            id = "other:$norm",
            manufacturer = raw,
        )
    }

    private fun normalize(text: String): String =
        text.lowercase().replace(separator, " ").trim()

    private fun matches(normalized: String, alias: String): Boolean {
        val a = alias.lowercase()
        if (a.isEmpty()) return false
        if (a.contains(' ')) return normalized.contains(a)
        if (a.length <= 3) return normalized.split(' ').any { it == a }
        return normalized.contains(a)
    }
}
