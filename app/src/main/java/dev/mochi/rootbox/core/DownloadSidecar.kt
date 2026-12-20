package dev.mochi.rootbox.core

import java.io.File

/**
 * 下载文件旁边的 SHA-256 旁注（`<文件名>.sha256`）。
 *
 * 模块下载（`files/module-downloads`）与模块更新（`files/module-updates`）共用同一套
 * 旁注命名、读取容错与删除规则，避免两边各维护一份实现。
 */
internal object FileSidecar {

    fun of(file: File): File = File(file.parentFile, "${file.name}.sha256")

    /** 读取旁注里的 64 位十六进制摘要；旁注缺失或长度不对时返回 null。 */
    fun read(file: File): String? = runCatching {
        val sidecar = of(file)
        if (!sidecar.isFile) return@runCatching null
        sidecar.readText().trim().takeIf { it.length == 64 }
    }.getOrNull()

    /** 写入 SHA-256 旁注；写失败不影响主流程（只是显示「未知」）。 */
    fun write(file: File, sha256: String) {
        runCatching { of(file).writeText(sha256) }
    }

    /** 删除文件时一并删掉它的旁注。 */
    fun delete(file: File) {
        runCatching { of(file).delete() }
    }
}
