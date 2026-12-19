package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import java.security.cert.X509Certificate
import java.util.Locale

/**
 * 设备信息（Provisioning Information 扩展里 map[5] 的嵌套字段）。
 *
 * 官方 schema 目前只公开了顶层字段，map[5] 属于 Google RKP 签发服务写入的附加元数据，
 * 从真实 keybox 反推的字段含义如下（取到哪个展示哪个，缺字段不影响其它项）。
 */
data class RkpDeviceInfo(
    /** 5/1：签发服务对这次预配的审批状态，如 APPROVED / NOT_APPROVED。 */
    val approvalStatus: String? = null,
    /** 5/2：vbmeta 摘要（十六进制字符串，32 字节）。 */
    val vbmetaDigest: String? = null,
    /** 5/3：第二项审批状态（实测与 5/1 同为 APPROVED）。 */
    val buildApprovalStatus: String? = null,
    /** 5/4：设备系统指纹（Build.FINGERPRINT），含品牌 / 代号 / 安卓版本 / 构建号。 */
    val fingerprint: String? = null,
    /** 5/6：设备类型，如 PHONE / TABLET。 */
    val deviceType: String? = null,
) {
    val isEmpty: Boolean
        get() = listOfNotNull(
            approvalStatus, vbmetaDigest, buildApprovalStatus, fingerprint, deviceType,
        ).isEmpty()

    /** 从系统指纹拆出的设备信息。 */
    val fingerprintParts: FingerprintParts? get() = FingerprintParts.parse(fingerprint)
}

/** 系统指纹 `brand/product/device:release/id/incremental:type/tags` 的拆解结果。 */
data class FingerprintParts(
    val brand: String? = null,
    val product: String? = null,
    val device: String? = null,
    val androidVersion: String? = null,
    val buildId: String? = null,
    val buildType: String? = null,
) {
    companion object {
        fun parse(raw: String?): FingerprintParts? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return null
            val groups = text.split(":")
            if (groups.isEmpty()) return null
            val ids = groups[0].split("/")
            // 格式：brand/product/device:release/id/incremental:type/tags
            // 第二段同时含 release / build id / incremental，用 "/" 再拆。
            val release = groups.getOrNull(1)?.substringBefore("/")?.trim()?.takeIf { it.isNotEmpty() }
            val buildId = groups.getOrNull(1)?.split("/")?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
            val buildType = groups.getOrNull(2)?.substringBefore("/")?.trim()?.takeIf { it.isNotEmpty() }
            val parts = FingerprintParts(
                brand = ids.getOrNull(0)?.trim()?.takeIf { it.isNotEmpty() },
                product = ids.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() },
                device = ids.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() },
                androidVersion = release,
                buildId = buildId,
                buildType = buildType,
            )
            if (parts == FingerprintParts()) return null
            return parts
        }
    }
}

/**
 * RKP 证书 Provisioning Information 扩展（OID 1.3.6.1.4.1.11129.2.1.30）的解析结果。
 *
 * 顶层 map 键：1 近 30 天签发证书数（约）、3 厂商（真实 keybox 常见，官方 schema 未列出）、
 * 4 认证对象（TEE / STRONG_BOX）、5 设备信息（嵌套 map）、6 是否上报丢失、7 系统补丁级别
 * （YYYYMMDD）、8 Verified Boot 状态（green / yellow / orange / red）。map 未版本化，
 * 新字段可能继续追加，这里只取已知键、其余跳过。
 */
data class RkpProvisioningInfo(
    val certificatesIssued: Int? = null,
    val manufacturer: String? = null,
    val attestedEntity: String? = null,
    val deviceInfo: RkpDeviceInfo? = null,
    val isLostDevice: Boolean? = null,
    val systemPatchLevel: Int? = null,
    val vbState: String? = null,
) {
    val isEmpty: Boolean
        get() = certificatesIssued == null && manufacturer == null && attestedEntity == null &&
            deviceInfo == null && isLostDevice == null && systemPatchLevel == null && vbState == null

    val patchLevelText: String? get() = formatRkpPatchLevel(systemPatchLevel)

    /** 认证对象的中文说明；未知值原样返回。 */
    val attestedEntityLabel: String?
        get() = when (attestedEntity?.trim()?.uppercase(Locale.US)) {
            null, "" -> null
            "TEE" -> T("TEE 可信执行环境")
            "STRONG_BOX", "STRONGBOX" -> T("StrongBox 独立安全芯片")
            else -> attestedEntity
        }

    /** Verified Boot 状态的中文说明；未知值原样返回。 */
    val vbStateLabel: String?
        get() = when (vbState?.trim()?.lowercase(Locale.US)) {
            null, "" -> null
            "green" -> T("green · 已锁定并通过校验")
            "yellow" -> T("yellow · 已锁定，使用自签密钥")
            "orange" -> T("orange · Bootloader 已解锁")
            "red" -> T("red · 校验失败")
            else -> vbState
        }
}

/**
 * RKP（Remote Key Provisioning）设备来源与预配信息解析。
 *
 * RKP keybox 的证书里带有 Provisioning Information 扩展（OID [OID]），其值为 CBOR map，
 * `map[3]` 是 Google 签发时记录的设备厂商名（如 `Xiaomi`、`OnePlus`、`nubia` 等），
 * 还可能有签发数量、补丁级别、Verified Boot 状态等字段。这里用最小 DER / CBOR 解析器
 * 自行解码，不依赖 BouncyCastle，也不校验整条证书链。
 */
object RkpExtension {

    const val OID = "1.3.6.1.4.1.11129.2.1.30"

    /** 从证书的 provisioning 扩展读出完整信息；非 RKP / 无扩展 / 格式异常都返回 null。 */
    fun provisioningInfoOf(certificate: X509Certificate): RkpProvisioningInfo? = try {
        provisioningInfoFromExtensionValue(certificate.getExtensionValue(OID))
    } catch (_: Throwable) {
        null
    }

    /** 从证书的 provisioning 扩展读取厂商名；非 RKP / 无扩展 / 格式异常都返回 null。 */
    fun manufacturerOf(certificate: X509Certificate): String? =
        provisioningInfoOf(certificate)?.manufacturer

    internal fun manufacturerFromExtensionValue(extensionValue: ByteArray?): String? =
        provisioningInfoFromExtensionValue(extensionValue)?.manufacturer

    /**
     * [X509Certificate.getExtensionValue] 返回 DER OCTET STRING 包着扩展值；
     * 扩展值本身按 AOSP 编码又可能再套一层 OCTET STRING 才是 CBOR。
     * 逐层拆 OCTET STRING，遇到 CBOR map（首位 0xA0..0xBF）就解析。
     */
    internal fun provisioningInfoFromExtensionValue(extensionValue: ByteArray?): RkpProvisioningInfo? {
        var data = extensionValue ?: return null
        repeat(4) {
            val first = data.firstOrNull()?.let { it.toInt() and 0xFF } ?: return null
            if (first in 0xA0..0xBF) return parseProvisioningCbor(data)
            if (first != 0x04) return null
            val tlv = readDer(0, data) ?: return null
            val content = data.copyOfRange(tlv.valueStart, tlv.valueEnd)
            if (content.isEmpty()) return null
            val next = content[0].toInt() and 0xFF
            if (next in 0xA0..0xBF) return parseProvisioningCbor(content)
            data = content
        }
        return null
    }

    internal fun parseManufacturerCbor(cbor: ByteArray): String? =
        parseProvisioningCbor(cbor)?.manufacturer

    internal fun parseProvisioningCbor(cbor: ByteArray): RkpProvisioningInfo? = runCatching {
        val map = CborReader(cbor).readTopMap() ?: return@runCatching null
        val deviceMap = map[5L] as? Map<*, *>
        val deviceInfo = deviceMap?.let { raw ->
            RkpDeviceInfo(
                approvalStatus = sanitizeToken(text(raw[1L]), 32),
                vbmetaDigest = bytesHex(raw[2L]) ?: sanitizeHexText(text(raw[2L])),
                buildApprovalStatus = sanitizeToken(text(raw[3L]), 32),
                fingerprint = sanitizeFingerprint(text(raw[4L])),
                deviceType = sanitizeToken(text(raw[6L]), 16),
            ).takeIf { !it.isEmpty }
        }
        val info = RkpProvisioningInfo(
            certificatesIssued = intOf(map[1L]),
            manufacturer = sanitizeManufacturer(text(map[3L])),
            attestedEntity = sanitizeToken(text(map[4L]), 24)?.uppercase(Locale.US),
            deviceInfo = deviceInfo,
            isLostDevice = map[6L] as? Boolean,
            systemPatchLevel = intOf(map[7L]),
            vbState = sanitizeToken(text(map[8L]), 16)?.lowercase(Locale.US),
        )
        // 空 map 或全是未知键：当作没有 provisioning 信息。
        info.takeIf { !it.isEmpty }
    }.getOrNull()

    internal fun sanitizeManufacturer(raw: String?): String? {
        val text = raw
            // 控制字符替换成空格而不是直接删掉，避免 "Communications\tCo." 粘成一个词。
            ?.map { if (it.code in 0x20..0x7E) it else ' ' }
            ?.joinToString("")
            ?.replace(whitespace, " ")
            ?.trim()
            ?.take(48)
            ?.trim()
        return text?.takeIf { it.isNotEmpty() }
    }

    private fun sanitizeToken(raw: String?, max: Int): String? {
        val text = raw
            ?.map { if (it.code in 0x20..0x7E) it else ' ' }
            ?.joinToString("")
            ?.replace(whitespace, " ")
            ?.trim()
            ?.take(max)
            ?.trim()
        return text?.takeIf { it.isNotEmpty() }
    }

    private fun sanitizeFingerprint(raw: String?): String? {
        val text = raw
            ?.map { if (it.code in 0x20..0x7E) it else ' ' }
            ?.joinToString("")
            ?.trim()
            ?.take(200)
        return text?.takeIf { it.isNotEmpty() }
    }

    private fun sanitizeHexText(raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 128 } ?: return null
        return text.lowercase(Locale.US).takeIf { s -> s.all { it in '0'..'9' || it in 'a'..'f' } }
    }

    private fun text(value: Any?): String? = value as? String

    private fun intOf(value: Any?): Int? {
        val number = when (value) {
            is Long -> value
            is Int -> value.toLong()
            else -> return null
        }
        if (number < 0 || number > Int.MAX_VALUE) return null
        return number.toInt()
    }

    private fun bytesHex(value: Any?): String? {
        val bytes = value as? ByteArray ?: return null
        if (bytes.isEmpty()) return null
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private val whitespace = Regex("\\s+")

    private data class DerTlv(val tag: Int, val valueStart: Int, val valueEnd: Int)

    private fun readDer(start: Int, data: ByteArray): DerTlv? {
        var p = start
        if (p >= data.size) return null
        var tag = data[p++].toInt() and 0xFF
        if ((tag and 0x1F) == 0x1F) {
            // 高位 tag 编号：跳过后续 tag 字节，这里只关心单字节 tag。
            while (p < data.size && (data[p].toInt() and 0x80) != 0) p++
            if (p >= data.size) return null
            p++
            tag = -1
        }
        if (p >= data.size) return null
        val lenByte = data[p++].toInt() and 0xFF
        val length: Int = when {
            lenByte < 0x80 -> lenByte
            lenByte == 0x80 || lenByte == 0xFF -> return null
            else -> {
                val count = lenByte and 0x7F
                if (count > 4 || p + count > data.size) return null
                var value = 0
                repeat(count) {
                    value = (value shl 8) or (data[p++].toInt() and 0xFF)
                }
                value
            }
        }
        if (length < 0) return null
        val valueStart = p
        val valueEnd = p + length
        if (valueEnd < valueStart || valueEnd > data.size) return null
        return DerTlv(tag, valueStart, valueEnd)
    }

    /**
     * 最小 CBOR 解码器：只支持 provisioning map 里会用到的类型（整数 / 字节串 / 文本 /
     * 数组 / map / 布尔 / null / tag）。带深度、集合大小与字符串长度上限，畸形输入直接抛错，
     * 由外层 runCatching 吞掉返回 null。
     */
    private class CborReader(private val data: ByteArray) {
        private var pos = 0

        private data class Head(val major: Int, val argument: Long)

        fun readTopMap(): Map<Any, Any?>? {
            val value = readValue(0) ?: return null
            return value as? Map<Any, Any?>
        }

        private fun readValue(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw CborFormatException(T("嵌套过深"))
            val head = readHead() ?: throw CborFormatException(T("数据不完整"))
            return when (head.major) {
                0 -> head.argument
                1 -> -1L - head.argument
                2 -> readBytes(head)
                3 -> readText(head)
                4 -> readArray(head, depth)
                5 -> readMap(head, depth)
                6 -> readValue(depth + 1)
                7 -> when (head.argument) {
                    20L -> false
                    21L -> true
                    22L, 23L -> null
                    // 浮点 / 其它 simple 值不属于已知字段，跳过并返回 null。
                    else -> null
                }
                else -> throw CborFormatException(tf("未知 major type %s", head.major))
            }
        }

        private fun readArray(head: Head, depth: Int): List<Any?> {
            if (head.argument < 0 || head.argument > MAX_ITEMS) throw CborFormatException(T("数组过大"))
            val list = ArrayList<Any?>(head.argument.toInt())
            repeat(head.argument.toInt()) { list += readValue(depth + 1) }
            return list
        }

        private fun readMap(head: Head, depth: Int): Map<Any, Any?> {
            if (head.argument < 0 || head.argument > MAX_ITEMS) throw CborFormatException(T("map 过大"))
            val map = LinkedHashMap<Any, Any?>(head.argument.toInt())
            repeat(head.argument.toInt()) {
                val key = readValue(depth + 1)
                val value = readValue(depth + 1)
                // 已知字段都用整数键；其它类型键转字符串键保存，留着被忽略。
                val normalized: Any = when (key) {
                    is Long, is String, is Boolean -> key
                    null -> throw CborFormatException(T("null 键"))
                    else -> key.toString()
                }
                map[normalized] = value
            }
            return map
        }

        private fun readBytes(head: Head): ByteArray {
            val length = head.argument
            if (length < 0 || length > MAX_BYTES || pos + length > data.size) {
                throw CborFormatException(T("字节串越界"))
            }
            val start = pos
            pos += length.toInt()
            return data.copyOfRange(start, pos)
        }

        private fun readText(head: Head): String {
            val length = head.argument
            if (head.major != 3 || length < 0 || length > MAX_TEXT || pos + length > data.size) {
                throw CborFormatException(T("文本越界"))
            }
            val start = pos
            pos += length.toInt()
            return String(data, start, length.toInt(), Charsets.UTF_8)
        }

        private fun readHead(): Head? {
            if (pos >= data.size) return null
            val b = data[pos++].toInt() and 0xFF
            val major = b ushr 5
            val ai = b and 0x1F
            val argument: Long = when {
                ai < 24 -> ai.toLong()
                ai == 24 -> {
                    if (pos + 1 > data.size) return null
                    (data[pos++].toLong() and 0xFF)
                }
                ai == 25 -> {
                    if (pos + 2 > data.size) return null
                    val v = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                    pos += 2
                    v.toLong()
                }
                ai == 26 -> {
                    if (pos + 4 > data.size) return null
                    var v = 0L
                    repeat(4) { v = (v shl 8) or (data[pos++].toLong() and 0xFF) }
                    v
                }
                ai == 27 -> {
                    if (pos + 8 > data.size) return null
                    var v = 0L
                    repeat(8) { v = (v shl 8) or (data[pos++].toLong() and 0xFF) }
                    v
                }
                // 不定长（31）不在已知字段里出现，直接当畸形处理，避免无界读取。
                else -> return null
            }
            return Head(major, argument)
        }

        private companion object {
            const val MAX_DEPTH = 16
            const val MAX_ITEMS = 1024
            const val MAX_BYTES = 512
            const val MAX_TEXT = 512
        }
    }

    private class CborFormatException(message: String) : Exception(message)
}

/** 把 RKP 的 YYYYMMDD 补丁级别格式化成 YYYY-MM-DD；格式异常时原样返回。 */
internal fun formatRkpPatchLevel(raw: Int?): String? {
    if (raw == null || raw <= 0) return null
    val text = raw.toString()
    if (text.length != 8 || text.any { !it.isDigit() }) return text
    val year = text.substring(0, 4).toIntOrNull() ?: return text
    val month = text.substring(4, 6).toIntOrNull() ?: return text
    val day = text.substring(6, 8).toIntOrNull() ?: return text
    if (year < 2000 || month !in 1..12 || day !in 1..31) return text
    return String.format(Locale.US, "%04d-%02d-%02d", year, month, day)
}
