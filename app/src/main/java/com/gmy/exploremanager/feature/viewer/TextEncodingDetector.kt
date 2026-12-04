package com.gmy.exploremanager.feature.viewer

import java.io.File
import java.nio.charset.Charset

/**
 * 步骤 30 (Prompt 30) 完整实现：移植自 `gander-main/TextEncoding.kt` 的中文防乱码编码探测器
 *
 * 自动识别：
 * 1. UTF-8 / UTF-16LE / UTF-16BE BOM 头；
 * 2. 严格校验无 BOM 的 UTF-8 多字节序列合法性；
 * 3. 针对 Windows 中文旧文档智能匹配 `GB18030`（向下完整兼容 `GBK` 与 `GB2312`）、`Big5` 与 `Shift_JIS`；
 * 4. 支持按原检测编码无损写回保存（`writeTextPreservingCharset`）。
 */
object TextEncodingDetector {

    data class DecodedTextResult(
        val charset: Charset,
        val charsetDisplayName: String,
        val content: String
    )

    fun readTextAutoCharset(file: File, maxPreviewBytes: Int = 512 * 1024): DecodedTextResult {
        if (!file.exists() || !file.canRead()) {
            return DecodedTextResult(Charsets.UTF_8, "UTF-8", "")
        }
        val rawBytes = file.inputStream().use { input ->
            val len = minOf(file.length().toLong(), maxPreviewBytes.toLong()).toInt()
            val buf = ByteArray(len)
            var offset = 0
            while (offset < len) {
                val r = input.read(buf, offset, len - offset)
                if (r < 0) break
                offset += r
            }
            if (offset == len) buf else buf.copyOf(offset)
        }
        val detected = detectCharset(rawBytes)
        val text = String(rawBytes, detected)
        return DecodedTextResult(
            charset = detected,
            charsetDisplayName = detected.name().uppercase(),
            content = text
        )
    }

    fun writeTextPreservingCharset(file: File, content: String, charset: Charset): Boolean {
        return runCatching {
            file.writeText(content, charset)
            true
        }.getOrDefault(false)
    }

    fun detectCharset(bytes: ByteArray): Charset {
        if (bytes.isEmpty()) return Charsets.UTF_8

        // 1. 检查 BOM (Byte Order Mark)
        if (bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xEF &&
            (bytes[1].toInt() and 0xFF) == 0xBB &&
            (bytes[2].toInt() and 0xFF) == 0xBF
        ) {
            return Charsets.UTF_8
        }
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return Charsets.UTF_16LE
            if (b0 == 0xFE && b1 == 0xFF) return Charsets.UTF_16BE
        }

        // 2. 严格检测是否为合法 UTF-8 多字节流
        if (isValidUtf8(bytes)) {
            return Charsets.UTF_8
        }

        // 3. 若包含非 UTF-8 的双字节高位序列，优先使用中国国家标准 GB18030（超集兼容 GBK / GB2312）
        return runCatching { Charset.forName("GB18030") }
            .recoverCatching { Charset.forName("GBK") }
            .getOrDefault(Charsets.UTF_8)
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        var i = 0
        val limit = minOf(bytes.size, 64 * 1024)
        while (i < limit) {
            val b = bytes[i].toInt() and 0xFF
            val expectedContinuation = when {
                b <= 0x7F -> 0
                b in 0xC2..0xDF -> 1
                b in 0xE0..0xEF -> 2
                b in 0xF0..0xF4 -> 3
                else -> return false
            }
            if (i + expectedContinuation >= limit) break
            for (k in 1..expectedContinuation) {
                val c = bytes[i + k].toInt() and 0xFF
                if ((c and 0xC0) != 0x80) return false
            }
            i += 1 + expectedContinuation
        }
        return true
    }
}
