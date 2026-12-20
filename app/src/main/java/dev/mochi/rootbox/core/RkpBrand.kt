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

    // 配色原则：
    // 1) 主色尽量取品牌 Logo / 官方视觉规范里的颜色；
    // 2) 过深或过浅的原始色做少量明度修正，保证浅色/深色主题下胶囊文字都看得清；
    // 3) 同色系品牌错开色相/明度（如小米橙 / iQOO 橙黄 / Realme 金黄；OPPO 绿 / HTC 青绿），
    //    原本重复写死的同一个蓝/红也拆开，让不同品牌一眼可辨。
    private val specs: List<BrandSpec> = listOf(
        // 主要国产厂商
        BrandSpec("xiaomi", "Xiaomi", 0xFFFF6900, listOf("xiaomi", "redmi", "poco", "black shark", "blackshark")),
        BrandSpec("oneplus", "OnePlus", 0xFFEB0028, listOf("oneplus", "one plus")),
        // Nubia 官方红与 OnePlus 红几乎同色（ΔE≈9），胶囊上分不清，改用品牌衍生品红 #C026D3：
        // 与 OnePlus 红、华为深红、TCL / Lenovo 红都拉开色相，浅色与深色主题下都清晰可读。
        BrandSpec("nubia", "Nubia", 0xFFC026D3, listOf("nubia")),
        BrandSpec("oppo", "OPPO", 0xFF009B5F, listOf("oppo")),
        BrandSpec("vivo", "vivo", 0xFF415FFF, listOf("vivo")),
        // iQOO 官方 Logo 为橙黄色：偏橙一点，和小米的橙、Realme 的金黄拉开层次。
        BrandSpec("iqoo", "iQOO", 0xFFFF9000, listOf("iqoo")),
        // Realme 官方黄为 #FFC915，直接当文字色在浅色底上偏淡，压深一点保留金黄辨识度。
        BrandSpec("realme", "Realme", 0xFFE7AE00, listOf("realme")),
        // 荣耀品牌规范里的点缀蓝是 RGB(0,177,255)，比原 #007DFF 更青、更醒目。
        BrandSpec("honor", "HONOR", 0xFF00A9F2, listOf("honor")),
        // 华为 Logo 红 #C7000B，比 OnePlus / Nubia 的正红更沉，三者可以区分。
        BrandSpec("huawei", "Huawei", 0xFFC7000B, listOf("huawei")),
        BrandSpec("meizu", "Meizu", 0xFF1E88E5, listOf("meizu")),
        BrandSpec("zte", "ZTE", 0xFF0071CE, listOf("zte", "zhongxing")),
        BrandSpec("lenovo", "Lenovo", 0xFFE2231A, listOf("lenovo")),
        BrandSpec("tcl", "TCL", 0xFFD90429, listOf("tcl")),
        BrandSpec("coolpad", "Coolpad", 0xFFB8002E, listOf("coolpad", "yulong")),
        BrandSpec("gionee", "Gionee", 0xFFFF6B00, listOf("gionee")),
        BrandSpec("smartisan", "Smartisan", 0xFF5A6472, listOf("smartisan", "nut")),
        // 海外小众手机品牌：原先把 8 个品牌全写成同一个蓝，这里按各家 Logo 主色拆开。
        BrandSpec("blackview", "Blackview", 0xFF2F6FED, listOf("blackview")),
        BrandSpec("doogee", "Doogee", 0xFF2C6ECB, listOf("doogee")),
        BrandSpec("ulefone", "Ulefone", 0xFFFFC600, listOf("ulefone")),
        BrandSpec("oukitel", "Oukitel", 0xFFF28101, listOf("oukitel")),
        BrandSpec("umidigi", "UMIDIGI", 0xFF7C4DFF, listOf("umidigi")),
        BrandSpec("cubot", "Cubot", 0xFFD6457A, listOf("cubot")),
        BrandSpec("agm", "AGM", 0xFF2FA84F, listOf("agm")),
        BrandSpec("wiko", "Wiko", 0xFF00B3E6, listOf("wiko")),
        BrandSpec("lava", "Lava", 0xFFD7263D, listOf("lava")),
        BrandSpec("micromax", "Micromax", 0xFFE65100, listOf("micromax")),
        // 国际厂商
        BrandSpec("samsung", "Samsung", 0xFF1F45C8, listOf("samsung")),
        BrandSpec("google", "Google", 0xFF4285F4, listOf("google", "pixel")),
        BrandSpec("motorola", "Motorola", 0xFF0091FF, listOf("motorola", "moto")),
        BrandSpec("nothing", "Nothing", 0xFFD71921, listOf("nothing")),
        BrandSpec("asus", "ASUS", 0xFF0A5FC0, listOf("asus", "asustek", "asus computer")),
        // Sony Logo 是黑白，胶囊用中性石墨灰；提亮一点避免深色主题下看不见。
        BrandSpec("sony", "Sony", 0xFF5B6774, listOf("sony")),
        BrandSpec("htc", "HTC", 0xFF00B398, listOf("htc")),
        // LG 官方红偏洋红，提亮为 #C2185B，与正红阵营区分。
        BrandSpec("lg", "LG", 0xFFC2185B, listOf("lg", "lg electronics")),
        BrandSpec("nokia", "Nokia", 0xFF1B5FD1, listOf("nokia", "hmd")),
        BrandSpec("sharp", "Sharp", 0xFFE8382F, listOf("sharp")),
        BrandSpec("fujitsu", "Fujitsu", 0xFFD7002C, listOf("fujitsu")),
        BrandSpec("kyocera", "Kyocera", 0xFFC8102E, listOf("kyocera")),
        BrandSpec("fairphone", "Fairphone", 0xFF1E8E5A, listOf("fairphone")),
        BrandSpec("infinix", "Infinix", 0xFF00A88F, listOf("infinix")),
        BrandSpec("tecno", "TECNO", 0xFF0067B1, listOf("tecno")),
        BrandSpec("itel", "itel", 0xFFE85D04, listOf("itel")),
        BrandSpec("alcatel", "Alcatel", 0xFF0096D6, listOf("alcatel")),
        BrandSpec("essential", "Essential", 0xFF00B0B9, listOf("essential")),
        // 雷蛇绿原色 #44D62C 在浅色底上文字发虚，压深一点保留荧光绿观感。
        BrandSpec("razer", "Razer", 0xFF3FCB25, listOf("razer")),
        BrandSpec("panasonic", "Panasonic", 0xFF0B6CC4, listOf("panasonic")),
        BrandSpec("nec", "NEC", 0xFF2B3FD6, listOf("nec")),
        // 卡西欧 Logo 主色是蓝色（原先误写成和 Fairphone 一样的绿）。
        BrandSpec("casio", "Casio", 0xFF0075C2, listOf("casio")),
        BrandSpec("polaroid", "Polaroid", 0xFFE5007D, listOf("polaroid")),
        BrandSpec("blu", "BLU", 0xFF0057FF, listOf("blu")),
        BrandSpec("qualcomm", "Qualcomm", 0xFF3253DC, listOf("qualcomm", "qti")),
        BrandSpec("mediatek", "MediaTek", 0xFFD7272E, listOf("mediatek", "mtk")),
        BrandSpec("unisoc", "Unisoc", 0xFF0072C6, listOf("unisoc", "spreadtrum")),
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
