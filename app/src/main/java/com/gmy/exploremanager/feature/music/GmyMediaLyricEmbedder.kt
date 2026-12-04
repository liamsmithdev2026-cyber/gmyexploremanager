package com.gmy.exploremanager.feature.music

import android.util.Log
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class LyricEmbedOutcome(
    val embeddedInMediaFile: Boolean,
    val methodLabel: String,
    val message: String
)

/**
 * 纯 Kotlin 二进制媒体内嵌歌词读写引擎（无外部依赖，100% 离线）：
 * 1. MP3 (.mp3)          -> 读写标准 ID3v2.3 / ID3v2.4 `USLT`（Unsynchronised Lyrics）帧；
 * 2. MP4/M4A/MOV (.mp4/.m4a/.m4v/.mov) -> 读写标准 ISO-BMFF `moov/udta/meta/ilst/©lyr` 原子，并同步修正 faststart `stco`/`co64` chunk 偏移；
 * 3. FLAC (.flac)        -> 读写标准 `METADATA_BLOCK_VORBIS_COMMENT` `LYRICS=` 标签；
 * 4. 其余容器兜底         -> 在文件末尾追加无损自校验 `GMYLRCv1` 扩展盒，确保分享给其他设备依然可读。
 */
object GmyMediaLyricEmbedder {

    private const val TAG = "GmyLyricEmbedder"
    private const val SLRC_GEOB_DESC = "SLRC_V1"
    private const val SLRC_MP4_MEAN = "com.slrc"
    private const val SLRC_MP4_NAME = "data"
    private val GMY_TRAILER_MAGIC = byteArrayOf('G'.code.toByte(), 'M'.code.toByte(), 'Y'.code.toByte(), 'L'.code.toByte(), 'R'.code.toByte(), 'C'.code.toByte(), 'v'.code.toByte(), '1'.code.toByte())

    /**
     * 读取内嵌于音视频容器中的 SLRC v1.0 GZIP UTF-8 JSON：
     * 1. MP3 -> ID3v2 GEOB 帧（desc == "SLRC_V1"）
     * 2. MP4 / M4A / MOV -> 自定义自由原子 `----:com.slrc:data`
     */
    fun extractEmbeddedSlrcJson(mediaPath: String): String? {
        val file = File(mediaPath)
        if (!file.exists() || !file.isFile || file.length() < 32L) return null
        val ext = file.extension.lowercase()
        val raw = when (ext) {
            "mp3" -> extractMp3SlrcGeob(file)
            "mp4", "m4a", "m4v", "mov", "3gp" -> extractMp4SlrcFreeform(file)
            else -> null
        }
        if (!raw.isNullOrBlank()) return raw
        val trailer = extractGmyTrailerLyrics(file)?.trim()
        if (trailer != null && trailer.startsWith("{") && trailer.contains("\"segments\"")) {
            return trailer
        }
        return null
    }

    fun extractEmbeddedLyrics(mediaPath: String): String? {
        val file = File(mediaPath)
        if (!file.exists() || !file.isFile || file.length() < 32L) return null
        val ext = file.extension.lowercase()
        val nativeHit = when (ext) {
            "mp3" -> extractMp3Uslt(file)
            "mp4", "m4a", "m4v", "mov", "3gp" -> extractMp4LyricsAtom(file)
            "flac" -> extractFlacVorbisLyrics(file)
            else -> null
        }
        if (!nativeHit.isNullOrBlank()) return nativeHit
        return extractGmyTrailerLyrics(file)
    }

    fun embedLyricsIntoMediaFile(mediaPath: String, rawLyrics: String): LyricEmbedOutcome {
        val clean = rawLyrics.trim()
        if (clean.isEmpty()) {
            return LyricEmbedOutcome(false, "空内容", "歌词内容为空，未写入")
        }
        val file = File(mediaPath)
        if (!file.exists() || !file.isFile || !file.canWrite()) {
            return LyricEmbedOutcome(false, "只读目录", "当前媒体文件不可写")
        }
        val isSlrcJson = clean.startsWith("{") && clean.contains("\"segments\"")
        val ext = file.extension.lowercase()
        val ok = if (isSlrcJson) {
            when (ext) {
                "mp3" -> embedIntoMp3SlrcGeob(file, clean)
                "mp4", "m4a", "m4v", "mov" -> embedIntoMp4SlrcFreeform(file, clean) || embedGmyTrailer(file, clean)
                else -> embedGmyTrailer(file, clean)
            }
        } else {
            when (ext) {
                "mp3" -> embedIntoMp3Uslt(file, clean)
                "mp4", "m4a", "m4v", "mov" -> embedIntoMp4LyricsAtom(file, clean) || embedGmyTrailer(file, clean)
                "flac" -> embedIntoFlacVorbis(file, clean) || embedGmyTrailer(file, clean)
                else -> embedGmyTrailer(file, clean)
            }
        }
        return if (ok) {
            val label = when {
                isSlrcJson && ext == "mp3" -> "ID3v2 GEOB SLRC_V1"
                isSlrcJson && ext in setOf("mp4", "m4a", "m4v", "mov") -> "MP4 ----:com.slrc:data"
                ext == "mp3" -> "ID3v2 USLT"
                ext in setOf("mp4", "m4a", "m4v", "mov") -> "MP4 ©lyr"
                ext == "flac" -> "FLAC Vorbis LYRICS"
                else -> "文件内置扩展块"
            }
            LyricEmbedOutcome(true, label, "已静默写入媒体文件")
        } else {
            LyricEmbedOutcome(false, "写入失败", "仅保留本机挂载记录")
        }
    }

    private fun gunzipOrUtf8(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val isGzip = bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0x1F && (bytes[1].toInt() and 0xFF) == 0x8B
        return runCatching {
            val plain = if (isGzip) {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
            } else {
                bytes
            }
            String(plain, Charsets.UTF_8).trim('\u0000', ' ', '\r', '\n').takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun gzipUtf8(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gz ->
            gz.write(text.toByteArray(Charsets.UTF_8))
        }
        return out.toByteArray()
    }

    private fun readNullTerminatedString(
        data: ByteArray,
        start: Int,
        end: Int,
        doubleByte: Boolean,
        charset: java.nio.charset.Charset
    ): Pair<String, Int> {
        var idx = start
        if (doubleByte) {
            while (idx + 1 < end) {
                if (data[idx].toInt() == 0 && data[idx + 1].toInt() == 0) {
                    val text = String(data, start, idx - start, charset)
                    return text to (idx + 2)
                }
                idx += 2
            }
            return String(data, start, (end - start).coerceAtLeast(0), charset) to end
        } else {
            while (idx < end) {
                if (data[idx].toInt() == 0) {
                    val text = String(data, start, idx - start, charset)
                    return text to (idx + 1)
                }
                idx++
            }
            return String(data, start, (end - start).coerceAtLeast(0), charset) to end
        }
    }

    private fun isSlrcGeobFrame(data: ByteArray, payloadPos: Int, frameSize: Int): Boolean {
        if (frameSize <= 4 || payloadPos + frameSize > data.size) return false
        val encByte = data[payloadPos].toInt() and 0xFF
        val charset = when (encByte) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        val frameEnd = payloadPos + frameSize
        val (_, afterMime) = readNullTerminatedString(data, payloadPos + 1, frameEnd, false, Charsets.ISO_8859_1)
        val isDouble = encByte == 1 || encByte == 2
        val (_, afterFile) = readNullTerminatedString(data, afterMime, frameEnd, isDouble, charset)
        val (desc, _) = readNullTerminatedString(data, afterFile, frameEnd, isDouble, charset)
        return desc.trim('\u0000', ' ') == SLRC_GEOB_DESC
    }

    private fun extractMp3SlrcGeob(file: File): String? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(10)
                if (raf.read(header) != 10) return@use null
                if (header[0].toInt() != 'I'.code || header[1].toInt() != 'D'.code || header[2].toInt() != '3'.code) {
                    return@use null
                }
                val version = header[3].toInt() and 0xFF
                val tagSize = decodeSynchsafeInt(header, 6)
                val readLen = tagSize.coerceIn(0, 8 * 1024 * 1024)
                val data = ByteArray(readLen)
                raf.readFully(data)
                var pos = 0
                while (pos + 10 <= readLen) {
                    val frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                    if (frameId.all { it == '\u0000' }) break
                    val frameSize = if (version >= 4) decodeSynchsafeInt(data, pos + 4) else decodeBeInt(data, pos + 4)
                    pos += 10
                    if (frameSize <= 0 || pos + frameSize > readLen) break
                    if (frameId == "GEOB" && frameSize > 4) {
                        val encByte = data[pos].toInt() and 0xFF
                        val charset = when (encByte) {
                            1 -> Charsets.UTF_16
                            2 -> Charsets.UTF_16BE
                            3 -> Charsets.UTF_8
                            else -> Charsets.ISO_8859_1
                        }
                        val frameEnd = pos + frameSize
                        val (_, afterMime) = readNullTerminatedString(data, pos + 1, frameEnd, false, Charsets.ISO_8859_1)
                        val isDouble = encByte == 1 || encByte == 2
                        val (_, afterFile) = readNullTerminatedString(data, afterMime, frameEnd, isDouble, charset)
                        val (desc, afterDesc) = readNullTerminatedString(data, afterFile, frameEnd, isDouble, charset)
                        if (desc.trim('\u0000', ' ') == SLRC_GEOB_DESC && afterDesc < frameEnd) {
                            val payload = data.copyOfRange(afterDesc, frameEnd)
                            val decoded = gunzipOrUtf8(payload)
                            if (!decoded.isNullOrBlank()) return@use decoded
                        }
                    }
                    pos += frameSize
                }
                null
            }
        }.getOrNull()
    }

    private fun embedIntoMp3SlrcGeob(file: File, slrcJson: String): Boolean {
        return runCatching {
            val gzPayload = gzipUtf8(slrcJson)
            val geobPayload = ByteArrayOutputStream().apply {
                write(0x03) // UTF-8
                write("application/gzip".toByteArray(Charsets.ISO_8859_1))
                write(0x00)
                write("slrc_v1.json.gz".toByteArray(Charsets.UTF_8))
                write(0x00)
                write(SLRC_GEOB_DESC.toByteArray(Charsets.UTF_8))
                write(0x00)
                write(gzPayload)
            }.toByteArray()

            val header = ByteArray(10)
            var audioOffset = 0L
            val keptFrames = ByteArrayOutputStream()
            var targetVer = 4

            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() >= 10L && raf.read(header) == 10 &&
                    header[0].toInt() == 'I'.code && header[1].toInt() == 'D'.code && header[2].toInt() == '3'.code
                ) {
                    val ver = (header[3].toInt() and 0xFF).coerceIn(3, 4)
                    targetVer = ver
                    val tagSize = decodeSynchsafeInt(header, 6)
                    val safeTagSize = tagSize.coerceIn(0, (raf.length() - 10L).toInt().coerceAtMost(16 * 1024 * 1024))
                    val tagData = ByteArray(safeTagSize)
                    raf.readFully(tagData)
                    audioOffset = 10L + safeTagSize
                    var pos = 0
                    while (pos + 10 <= tagData.size) {
                        val frameId = String(tagData, pos, 4, Charsets.ISO_8859_1)
                        if (frameId.all { it == '\u0000' }) break
                        val fSize = if (ver >= 4) decodeSynchsafeInt(tagData, pos + 4) else decodeBeInt(tagData, pos + 4)
                        if (fSize <= 0 || pos + 10 + fSize > tagData.size) break
                        val dropExistingSlrc = (frameId == "GEOB" && isSlrcGeobFrame(tagData, pos + 10, fSize))
                        if (!dropExistingSlrc) {
                            keptFrames.write(tagData, pos, 10 + fSize)
                        }
                        pos += 10 + fSize
                    }
                }
            }

            val geobFrame = ByteArrayOutputStream().apply {
                write("GEOB".toByteArray(Charsets.ISO_8859_1))
                val sizeBytes = if (targetVer >= 4) encodeSynchsafeInt(geobPayload.size) else encodeBeInt(geobPayload.size)
                write(sizeBytes)
                write(0x00)
                write(0x00)
                write(geobPayload)
            }.toByteArray()

            val padding = ByteArray(128)
            val totalTagPayload = keptFrames.size() + geobFrame.size + padding.size
            val newHeader = ByteArray(10).apply {
                this[0] = 'I'.code.toByte()
                this[1] = 'D'.code.toByte()
                this[2] = '3'.code.toByte()
                this[3] = targetVer.toByte()
                this[4] = 0
                this[5] = 0
                val synch = encodeSynchsafeInt(totalTagPayload)
                System.arraycopy(synch, 0, this, 6, 4)
            }

            val tmpFile = File(file.parentFile, ".tmp_${System.currentTimeMillis()}_${file.name}")
            FileOutputStream(tmpFile).use { out ->
                out.write(newHeader)
                out.write(keptFrames.toByteArray())
                out.write(geobFrame)
                out.write(padding)
                FileInputStream(file).use { input ->
                    if (audioOffset > 0L) {
                        var skipped = 0L
                        while (skipped < audioOffset) {
                            val s = input.skip(audioOffset - skipped)
                            if (s <= 0) break
                            skipped += s
                        }
                    }
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            replaceFileSafely(tmpFile, file)
        }.onFailure {
            Log.w(TAG, "MP3 SLRC GEOB embed failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun extractMp4SlrcFreeform(file: File): String? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val len = raf.length()
                val moovRange = findBox(raf, 0L, len, "moov") ?: return@use null
                val metaRange = findBox(raf, moovRange.contentStart, moovRange.end, "udta")?.let { udta ->
                    findBox(raf, udta.contentStart, udta.end, "meta")
                } ?: findBox(raf, moovRange.contentStart, moovRange.end, "meta") ?: return@use null

                val ilstStart = (metaRange.contentStart + 4L).coerceAtMost(metaRange.end)
                val ilstRange = findBox(raf, ilstStart, metaRange.end, "ilst") ?: return@use null

                var pos = ilstRange.contentStart
                while (pos + 8L <= ilstRange.end) {
                    val box = readBoxHeader(raf, pos, ilstRange.end) ?: break
                    if (box.type == "----") {
                        val meanBox = findBox(raf, box.contentStart, box.end, "mean")
                        val nameBox = findBox(raf, box.contentStart, box.end, "name")
                        val dataBox = findBox(raf, box.contentStart, box.end, "data")
                        if (meanBox != null && nameBox != null && dataBox != null) {
                            val meanStr = readFullBoxString(raf, meanBox)
                            val nameStr = readFullBoxString(raf, nameBox)
                            if (meanStr == SLRC_MP4_MEAN && nameStr == SLRC_MP4_NAME) {
                                val dataStart = dataBox.contentStart + 8L
                                val dataLen = (dataBox.end - dataStart).toInt()
                                if (dataLen in 1..(8 * 1024 * 1024)) {
                                    val payload = ByteArray(dataLen)
                                    raf.seek(dataStart)
                                    raf.readFully(payload)
                                    val decoded = gunzipOrUtf8(payload)
                                    if (!decoded.isNullOrBlank()) return@use decoded
                                }
                            }
                        }
                    }
                    pos = box.end
                }
                null
            }
        }.getOrNull()
    }

    private fun readFullBoxString(raf: RandomAccessFile, box: Mp4BoxRange): String {
        val textStart = box.contentStart + 4L
        val len = (box.end - textStart).toInt()
        if (len <= 0 || len > 512) return ""
        val buf = ByteArray(len)
        raf.seek(textStart)
        raf.readFully(buf)
        return String(buf, Charsets.UTF_8).trim('\u0000', ' ')
    }

    private fun embedIntoMp4SlrcFreeform(file: File, slrcJson: String): Boolean {
        return runCatching {
            val len = file.length()
            if (len < 32L) return@runCatching false

            val moovBox: Mp4BoxRange
            val mdatPositions = mutableListOf<Long>()
            RandomAccessFile(file, "r").use { raf ->
                moovBox = findBox(raf, 0L, len, "moov") ?: return@runCatching false
                var pos = 0L
                while (pos + 8L <= len) {
                    val b = readBoxHeader(raf, pos, len) ?: break
                    if (b.type == "mdat") mdatPositions.add(b.start)
                    pos = b.end
                }
            }
            val moovSize = (moovBox.end - moovBox.start).toInt()
            if (moovSize <= 8 || moovSize > 64 * 1024 * 1024) return@runCatching false

            val moovBytes = ByteArray(moovSize)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(moovBox.start)
                raf.readFully(moovBytes)
            }

            val gzPayload = gzipUtf8(slrcJson)
            val meanBox = wrapBoxBytes("mean".toByteArray(Charsets.ISO_8859_1), ByteArray(4) + SLRC_MP4_MEAN.toByteArray(Charsets.UTF_8))
            val nameBox = wrapBoxBytes("name".toByteArray(Charsets.ISO_8859_1), ByteArray(4) + SLRC_MP4_NAME.toByteArray(Charsets.UTF_8))
            val dataBox = wrapBoxBytes("data".toByteArray(Charsets.ISO_8859_1), ByteArray(8) + gzPayload)
            val slrcFreeformAtom = wrapBoxBytes("----".toByteArray(Charsets.ISO_8859_1), meanBox + nameBox + dataBox)

            val updatedMoov = buildMoovWithCustomIlstAtom(moovBytes, slrcFreeformAtom) { chBytes, start, end ->
                isSlrcFreeformAtomInMemory(chBytes, start, end)
            } ?: return@runCatching false

            val delta = updatedMoov.size - moovBytes.size
            val moovBeforeMdat = mdatPositions.any { it > moovBox.start }
            val finalMoov = if (moovBeforeMdat && delta != 0) {
                shiftChunkOffsetsInMoov(updatedMoov, delta)
            } else {
                updatedMoov
            }

            val tmpFile = File(file.parentFile, ".tmp_${System.currentTimeMillis()}_${file.name}")
            FileOutputStream(tmpFile).use { out ->
                RandomAccessFile(file, "r").use { raf ->
                    copyStreamRange(raf, out, 0L, moovBox.start)
                    out.write(finalMoov)
                    copyStreamRange(raf, out, moovBox.end, len)
                }
            }
            replaceFileSafely(tmpFile, file)
        }.onFailure {
            Log.w(TAG, "MP4 SLRC freeform embed failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun isSlrcFreeformAtomInMemory(moovBytes: ByteArray, start: Int, end: Int): Boolean {
        if (end - start < 16) return false
        val type = String(moovBytes, start + 4, 4, Charsets.ISO_8859_1)
        if (type != "----") return false
        val inner = parseChildBoxesInMemory(moovBytes, start + 8, end)
        val mean = inner.firstOrNull { it.type == "mean" } ?: return false
        val name = inner.firstOrNull { it.type == "name" } ?: return false
        val meanStr = if (mean.contentStart + 4 < mean.end) {
            String(moovBytes, mean.contentStart + 4, mean.end - mean.contentStart - 4, Charsets.UTF_8).trim('\u0000', ' ')
        } else ""
        val nameStr = if (name.contentStart + 4 < name.end) {
            String(moovBytes, name.contentStart + 4, name.end - name.contentStart - 4, Charsets.UTF_8).trim('\u0000', ' ')
        } else ""
        return meanStr == SLRC_MP4_MEAN && nameStr == SLRC_MP4_NAME
    }

    // =========================================================================
    // 1. MP3 ID3v2.3 / ID3v2.4 USLT 读 & 写
    // =========================================================================

    private fun extractMp3Uslt(file: File): String? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(10)
                if (raf.read(header) != 10) return@use null
                if (header[0].toInt() != 'I'.code || header[1].toInt() != 'D'.code || header[2].toInt() != '3'.code) {
                    return@use null
                }
                val version = header[3].toInt() and 0xFF
                val tagSize = decodeSynchsafeInt(header, 6)
                val readLen = tagSize.coerceIn(0, 4 * 1024 * 1024)
                val data = ByteArray(readLen)
                raf.readFully(data)
                var pos = 0
                while (pos + 10 <= readLen) {
                    val frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                    if (frameId.all { it == '\u0000' }) break
                    val frameSize = if (version >= 4) decodeSynchsafeInt(data, pos + 4) else decodeBeInt(data, pos + 4)
                    pos += 10
                    if (frameSize <= 0 || pos + frameSize > readLen) break
                    if (frameId == "USLT" && frameSize > 4) {
                        val encByte = data[pos].toInt() and 0xFF
                        val charset = when (encByte) {
                            1 -> Charsets.UTF_16
                            2 -> Charsets.UTF_16BE
                            3 -> Charsets.UTF_8
                            else -> Charsets.ISO_8859_1
                        }
                        var idx = pos + 4
                        val isDoubleByte = encByte == 1 || encByte == 2
                        if (isDoubleByte) {
                            while (idx + 1 < pos + frameSize) {
                                if (data[idx].toInt() == 0 && data[idx + 1].toInt() == 0) {
                                    idx += 2
                                    break
                                }
                                idx += 2
                            }
                        } else {
                            while (idx < pos + frameSize) {
                                if (data[idx].toInt() == 0) {
                                    idx++
                                    break
                                }
                                idx++
                            }
                        }
                        if (idx < pos + frameSize) {
                            val text = String(data, idx, pos + frameSize - idx, charset).trim('\u0000', ' ', '\r', '\n')
                            if (text.isNotBlank()) return@use text
                        }
                    }
                    pos += frameSize
                }
                null
            }
        }.getOrNull()
    }

    private fun embedIntoMp3Uslt(file: File, lyrics: String): Boolean {
        return runCatching {
            val lrcBytes = lyrics.toByteArray(Charsets.UTF_8)
            val usltPayload = ByteArrayOutputStream().apply {
                write(0x03) // UTF-8
                write('u'.code)
                write('n'.code)
                write('d'.code)
                write(0x00) // empty content descriptor
                write(lrcBytes)
            }.toByteArray()

            val header = ByteArray(10)
            var audioOffset = 0L
            val keptFrames = ByteArrayOutputStream()
            var targetVer = 3

            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() >= 10L && raf.read(header) == 10 &&
                    header[0].toInt() == 'I'.code && header[1].toInt() == 'D'.code && header[2].toInt() == '3'.code
                ) {
                    val ver = (header[3].toInt() and 0xFF).coerceIn(3, 4)
                    targetVer = ver
                    val tagSize = decodeSynchsafeInt(header, 6)
                    val safeTagSize = tagSize.coerceIn(0, (raf.length() - 10L).toInt().coerceAtMost(16 * 1024 * 1024))
                    val tagData = ByteArray(safeTagSize)
                    raf.readFully(tagData)
                    audioOffset = 10L + safeTagSize
                    var pos = 0
                    while (pos + 10 <= tagData.size) {
                        val frameId = String(tagData, pos, 4, Charsets.ISO_8859_1)
                        if (frameId.all { it == '\u0000' }) break
                        val fSize = if (ver >= 4) decodeSynchsafeInt(tagData, pos + 4) else decodeBeInt(tagData, pos + 4)
                        if (fSize <= 0 || pos + 10 + fSize > tagData.size) break
                        if (frameId != "USLT") {
                            keptFrames.write(tagData, pos, 10 + fSize)
                        }
                        pos += 10 + fSize
                    }
                }
            }

            val usltFrame = ByteArrayOutputStream().apply {
                write("USLT".toByteArray(Charsets.ISO_8859_1))
                val sizeBytes = if (targetVer >= 4) encodeSynchsafeInt(usltPayload.size) else encodeBeInt(usltPayload.size)
                write(sizeBytes)
                write(0x00)
                write(0x00)
                write(usltPayload)
            }.toByteArray()

            val padding = ByteArray(128) // 预留填充字节方便后续改写
            val totalTagPayload = keptFrames.size() + usltFrame.size + padding.size
            val newHeader = ByteArray(10).apply {
                this[0] = 'I'.code.toByte()
                this[1] = 'D'.code.toByte()
                this[2] = '3'.code.toByte()
                this[3] = targetVer.toByte()
                this[4] = 0
                this[5] = 0
                val synch = encodeSynchsafeInt(totalTagPayload)
                System.arraycopy(synch, 0, this, 6, 4)
            }

            val tmpFile = File(file.parentFile, ".tmp_${System.currentTimeMillis()}_${file.name}")
            FileOutputStream(tmpFile).use { out ->
                out.write(newHeader)
                out.write(keptFrames.toByteArray())
                out.write(usltFrame)
                out.write(padding)
                FileInputStream(file).use { input ->
                    if (audioOffset > 0L) {
                        var skipped = 0L
                        while (skipped < audioOffset) {
                            val s = input.skip(audioOffset - skipped)
                            if (s <= 0) break
                            skipped += s
                        }
                    }
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            replaceFileSafely(tmpFile, file)
        }.onFailure {
            Log.w(TAG, "MP3 USLT embed failed: ${it.message}")
        }.getOrDefault(false)
    }

    // =========================================================================
    // 2. MP4 / M4A ISO-BMFF `moov/udta/meta/ilst/©lyr` 读 & 写
    // =========================================================================

    private fun extractMp4LyricsAtom(file: File): String? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val len = raf.length()
                val moovRange = findBox(raf, 0L, len, "moov") ?: return@use null
                val udtaRange = findBox(raf, moovRange.contentStart, moovRange.end, "udta") ?: return@use null
                val metaRange = findBox(raf, udtaRange.contentStart, udtaRange.end, "meta") ?: return@use null
                // FullBox header: 4 bytes (version + flags)
                val ilstStart = (metaRange.contentStart + 4L).coerceAtMost(metaRange.end)
                val ilstRange = findBox(raf, ilstStart, metaRange.end, "ilst") ?: return@use null
                val lyrTag = String(byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()), Charsets.ISO_8859_1)
                val lyrRange = findBox(raf, ilstRange.contentStart, ilstRange.end, lyrTag) ?: return@use null
                val dataRange = findBox(raf, lyrRange.contentStart, lyrRange.end, "data") ?: return@use null
                // `data` atom payload starts with 8 bytes (type/flags + locale)
                val textStart = dataRange.contentStart + 8L
                val textLen = (dataRange.end - textStart).toInt()
                if (textLen <= 0 || textLen > 4 * 1024 * 1024) return@use null
                val buf = ByteArray(textLen)
                raf.seek(textStart)
                raf.readFully(buf)
                String(buf, Charsets.UTF_8).trim('\u0000', ' ', '\r', '\n').takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun embedIntoMp4LyricsAtom(file: File, lyrics: String): Boolean {
        return runCatching {
            val len = file.length()
            if (len < 32L) return@runCatching false

            val moovBox: Mp4BoxRange
            val mdatPositions = mutableListOf<Long>()
            RandomAccessFile(file, "r").use { raf ->
                moovBox = findBox(raf, 0L, len, "moov") ?: return@runCatching false
                var pos = 0L
                while (pos + 8L <= len) {
                    val b = readBoxHeader(raf, pos, len) ?: break
                    if (b.type == "mdat") mdatPositions.add(b.start)
                    pos = b.end
                }
            }
            val moovSize = (moovBox.end - moovBox.start).toInt()
            if (moovSize <= 8 || moovSize > 64 * 1024 * 1024) return@runCatching false

            val moovBytes = ByteArray(moovSize)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(moovBox.start)
                raf.readFully(moovBytes)
            }

            val updatedMoov = buildMoovWithLyricsAtom(moovBytes, lyrics) ?: return@runCatching false
            val delta = updatedMoov.size - moovBytes.size
            val moovBeforeMdat = mdatPositions.any { it > moovBox.start }
            val finalMoov = if (moovBeforeMdat && delta != 0) {
                shiftChunkOffsetsInMoov(updatedMoov, delta)
            } else {
                updatedMoov
            }

            val tmpFile = File(file.parentFile, ".tmp_${System.currentTimeMillis()}_${file.name}")
            FileOutputStream(tmpFile).use { out ->
                RandomAccessFile(file, "r").use { raf ->
                    copyStreamRange(raf, out, 0L, moovBox.start)
                    out.write(finalMoov)
                    copyStreamRange(raf, out, moovBox.end, len)
                }
            }
            replaceFileSafely(tmpFile, file)
        }.onFailure {
            Log.w(TAG, "MP4 ©lyr embed failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun buildMoovWithLyricsAtom(moovBytes: ByteArray, lyrics: String): ByteArray? {
        val lyrTag = String(byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()), Charsets.ISO_8859_1)
        val lyrAtom = wrapBoxBytes(
            byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()),
            wrapBoxBytes("data".toByteArray(Charsets.ISO_8859_1), ByteArray(8).apply {
                this[3] = 1 // UTF-8 string type
            } + lyrics.toByteArray(Charsets.UTF_8))
        )
        return buildMoovWithCustomIlstAtom(moovBytes, lyrAtom) { bytes, start, end ->
            end - start >= 8 && String(bytes, start + 4, 4, Charsets.ISO_8859_1) == lyrTag
        }
    }

    private fun buildMoovWithCustomIlstAtom(
        moovBytes: ByteArray,
        newAtomBytes: ByteArray,
        shouldReplace: (ByteArray, Int, Int) -> Boolean
    ): ByteArray? {
        val moovContentStart = 8 // assumes standard 32-bit size moov box
        val children = parseChildBoxesInMemory(moovBytes, moovContentStart, moovBytes.size)
        val udtaIdx = children.indexOfFirst { it.type == "udta" }
        val newUdtaBytes = if (udtaIdx < 0) {
            val hdlr = buildMdirHdlrBox()
            val ilst = wrapBoxBytes("ilst".toByteArray(Charsets.ISO_8859_1), newAtomBytes)
            val meta = wrapBoxBytes("meta".toByteArray(Charsets.ISO_8859_1), ByteArray(4) + hdlr + ilst)
            wrapBoxBytes("udta".toByteArray(Charsets.ISO_8859_1), meta)
        } else {
            val udta = children[udtaIdx]
            val udtaChildren = parseChildBoxesInMemory(moovBytes, udta.contentStart, udta.end)
            val metaIdx = udtaChildren.indexOfFirst { it.type == "meta" }
            val newMetaBytes = if (metaIdx < 0) {
                val hdlr = buildMdirHdlrBox()
                val ilst = wrapBoxBytes("ilst".toByteArray(Charsets.ISO_8859_1), newAtomBytes)
                wrapBoxBytes("meta".toByteArray(Charsets.ISO_8859_1), ByteArray(4) + hdlr + ilst)
            } else {
                val meta = udtaChildren[metaIdx]
                val metaHeaderExtra = (meta.contentStart + 4).coerceAtMost(meta.end)
                val metaChildren = parseChildBoxesInMemory(moovBytes, metaHeaderExtra, meta.end)
                val ilstIdx = metaChildren.indexOfFirst { it.type == "ilst" }
                val newIlstBytes = if (ilstIdx < 0) {
                    wrapBoxBytes("ilst".toByteArray(Charsets.ISO_8859_1), newAtomBytes)
                } else {
                    val ilst = metaChildren[ilstIdx]
                    val ilstChildren = parseChildBoxesInMemory(moovBytes, ilst.contentStart, ilst.end)
                    val out = ByteArrayOutputStream()
                    ilstChildren.filter { !shouldReplace(moovBytes, it.start, it.end) }.forEach { ch ->
                        out.write(moovBytes, ch.start, ch.end - ch.start)
                    }
                    out.write(newAtomBytes)
                    wrapBoxBytes("ilst".toByteArray(Charsets.ISO_8859_1), out.toByteArray())
                }
                val metaOut = ByteArrayOutputStream()
                metaOut.write(ByteArray(4)) // version + flags
                var hasHdlr = false
                metaChildren.forEach { ch ->
                    if (ch.type == "hdlr") hasHdlr = true
                    if (ch.type != "ilst") {
                        metaOut.write(moovBytes, ch.start, ch.end - ch.start)
                    }
                }
                if (!hasHdlr) metaOut.write(buildMdirHdlrBox())
                metaOut.write(newIlstBytes)
                wrapBoxBytes("meta".toByteArray(Charsets.ISO_8859_1), metaOut.toByteArray())
            }
            val udtaOut = ByteArrayOutputStream()
            udtaChildren.filter { it.type != "meta" }.forEach { ch ->
                udtaOut.write(moovBytes, ch.start, ch.end - ch.start)
            }
            udtaOut.write(newMetaBytes)
            wrapBoxBytes("udta".toByteArray(Charsets.ISO_8859_1), udtaOut.toByteArray())
        }

        val moovOut = ByteArrayOutputStream()
        children.filter { it.type != "udta" }.forEach { ch ->
            moovOut.write(moovBytes, ch.start, ch.end - ch.start)
        }
        moovOut.write(newUdtaBytes)
        return wrapBoxBytes("moov".toByteArray(Charsets.ISO_8859_1), moovOut.toByteArray())
    }

    private fun shiftChunkOffsetsInMoov(moov: ByteArray, delta: Int): ByteArray {
        val copy = moov.clone()
        fun walk(start: Int, end: Int) {
            var pos = start
            while (pos + 8 <= end) {
                val sz = decodeBeInt(copy, pos)
                if (sz < 8 || pos + sz > end) break
                val type = String(copy, pos + 4, 4, Charsets.ISO_8859_1)
                when (type) {
                    "trak", "mdia", "minf", "stbl" -> walk(pos + 8, pos + sz)
                    "stco" -> {
                        if (pos + 16 <= pos + sz) {
                            val count = decodeBeInt(copy, pos + 12)
                            var p = pos + 16
                            for (i in 0 until count) {
                                if (p + 4 > pos + sz) break
                                val oldOff = decodeBeInt(copy, p)
                                val newOff = (oldOff.toLong() + delta.toLong()).toInt()
                                copy[p] = ((newOff ushr 24) and 0xFF).toByte()
                                copy[p + 1] = ((newOff ushr 16) and 0xFF).toByte()
                                copy[p + 2] = ((newOff ushr 8) and 0xFF).toByte()
                                copy[p + 3] = (newOff and 0xFF).toByte()
                                p += 4
                            }
                        }
                    }
                    "co64" -> {
                        if (pos + 16 <= pos + sz) {
                            val count = decodeBeInt(copy, pos + 12)
                            val bb = ByteBuffer.wrap(copy).order(ByteOrder.BIG_ENDIAN)
                            var p = pos + 16
                            for (i in 0 until count) {
                                if (p + 8 > pos + sz) break
                                val oldOff = bb.getLong(p)
                                bb.putLong(p, oldOff + delta.toLong())
                                p += 8
                            }
                        }
                    }
                }
                pos += sz
            }
        }
        walk(8, copy.size)
        return copy
    }

    private fun buildMdirHdlrBox(): ByteArray {
        val payload = ByteArrayOutputStream().apply {
            write(ByteArray(8)) // version/flags + pre_defined
            write("mdir".toByteArray(Charsets.ISO_8859_1))
            write("appl".toByteArray(Charsets.ISO_8859_1))
            write(ByteArray(9))
        }.toByteArray()
        return wrapBoxBytes("hdlr".toByteArray(Charsets.ISO_8859_1), payload)
    }

    private data class Mp4BoxRange(val type: String, val start: Long, val contentStart: Long, val end: Long)
    private data class MemBoxRange(val type: String, val start: Int, val contentStart: Int, val end: Int)

    private fun readBoxHeader(raf: RandomAccessFile, pos: Long, limit: Long): Mp4BoxRange? {
        if (pos + 8L > limit) return null
        raf.seek(pos)
        val hdr = ByteArray(8)
        if (raf.read(hdr) != 8) return null
        val size32 = ((hdr[0].toLong() and 0xFF) shl 24) or
            ((hdr[1].toLong() and 0xFF) shl 16) or
            ((hdr[2].toLong() and 0xFF) shl 8) or
            (hdr[3].toLong() and 0xFF)
        val type = String(hdr, 4, 4, Charsets.ISO_8859_1)
        var contentStart = pos + 8L
        val end = when {
            size32 == 1L -> {
                if (pos + 16L > limit) return null
                val ext = ByteArray(8)
                raf.readFully(ext)
                contentStart = pos + 16L
                val size64 = ByteBuffer.wrap(ext).order(ByteOrder.BIG_ENDIAN).long
                if (size64 < 16L) return null
                (pos + size64).coerceAtMost(limit)
            }
            size32 == 0L -> limit
            size32 < 8L -> return null
            else -> (pos + size32).coerceAtMost(limit)
        }
        return Mp4BoxRange(type, pos, contentStart, end)
    }

    private fun findBox(raf: RandomAccessFile, start: Long, end: Long, targetType: String): Mp4BoxRange? {
        var pos = start
        while (pos + 8L <= end) {
            val box = readBoxHeader(raf, pos, end) ?: return null
            if (box.type == targetType) return box
            if (box.end <= pos) return null
            pos = box.end
        }
        return null
    }

    private fun parseChildBoxesInMemory(buf: ByteArray, start: Int, end: Int): List<MemBoxRange> {
        val list = mutableListOf<MemBoxRange>()
        var pos = start
        while (pos + 8 <= end) {
            val sz = decodeBeInt(buf, pos)
            if (sz < 8 || pos + sz > end) break
            val type = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            list.add(MemBoxRange(type, pos, pos + 8, pos + sz))
            pos += sz
        }
        return list
    }

    private fun wrapBoxBytes(type4: ByteArray, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        val out = ByteArray(total)
        out[0] = ((total ushr 24) and 0xFF).toByte()
        out[1] = ((total ushr 16) and 0xFF).toByte()
        out[2] = ((total ushr 8) and 0xFF).toByte()
        out[3] = (total and 0xFF).toByte()
        System.arraycopy(type4, 0, out, 4, 4)
        System.arraycopy(payload, 0, out, 8, payload.size)
        return out
    }

    // =========================================================================
    // 3. FLAC VORBIS_COMMENT `LYRICS=` 读 & 写
    // =========================================================================

    private fun extractFlacVorbisLyrics(file: File): String? {
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                if (raf.read(magic) != 4 || String(magic, Charsets.ISO_8859_1) != "fLaC") return@use null
                while (raf.filePointer + 4 <= raf.length()) {
                    val hdr = ByteArray(4)
                    raf.readFully(hdr)
                    val isLast = (hdr[0].toInt() and 0x80) != 0
                    val blockType = hdr[0].toInt() and 0x7F
                    val blockLen = ((hdr[1].toInt() and 0xFF) shl 16) or ((hdr[2].toInt() and 0xFF) shl 8) or (hdr[3].toInt() and 0xFF)
                    if (blockType == 4 && blockLen in 8..(4 * 1024 * 1024)) {
                        val blockData = ByteArray(blockLen)
                        raf.readFully(blockData)
                        val bb = ByteBuffer.wrap(blockData).order(ByteOrder.LITTLE_ENDIAN)
                        val vendorLen = bb.int
                        if (vendorLen < 0 || 4 + vendorLen + 4 > blockLen) return@use null
                        bb.position(4 + vendorLen)
                        val commentCount = bb.int
                        for (i in 0 until commentCount) {
                            if (bb.remaining() < 4) break
                            val cLen = bb.int
                            if (cLen < 0 || cLen > bb.remaining()) break
                            val cBytes = ByteArray(cLen)
                            bb.get(cBytes)
                            val cStr = String(cBytes, Charsets.UTF_8)
                            if (cStr.startsWith("LYRICS=", ignoreCase = true) ||
                                cStr.startsWith("UNSYNCEDLYRICS=", ignoreCase = true)
                            ) {
                                return@use cStr.substringAfter('=').takeIf { it.isNotBlank() }
                            }
                        }
                    } else {
                        raf.seek(raf.filePointer + blockLen)
                    }
                    if (isLast) break
                }
                null
            }
        }.getOrNull()
    }

    private fun embedIntoFlacVorbis(file: File, lyrics: String): Boolean {
        return runCatching {
            val audioStartOffset: Long
            val keptBlocks = mutableListOf<Pair<Int, ByteArray>>()
            var vendorString = "GMYExploreManager".toByteArray(Charsets.UTF_8)
            val keptComments = mutableListOf<String>()

            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                if (raf.read(magic) != 4 || String(magic, Charsets.ISO_8859_1) != "fLaC") return@runCatching false
                while (raf.filePointer + 4 <= raf.length()) {
                    val hdr = ByteArray(4)
                    raf.readFully(hdr)
                    val isLast = (hdr[0].toInt() and 0x80) != 0
                    val blockType = hdr[0].toInt() and 0x7F
                    val blockLen = ((hdr[1].toInt() and 0xFF) shl 16) or ((hdr[2].toInt() and 0xFF) shl 8) or (hdr[3].toInt() and 0xFF)
                    val blockData = ByteArray(blockLen)
                    raf.readFully(blockData)
                    if (blockType == 4) {
                        val bb = ByteBuffer.wrap(blockData).order(ByteOrder.LITTLE_ENDIAN)
                        val vLen = bb.int
                        if (vLen in 0..4096 && 4 + vLen + 4 <= blockLen) {
                            vendorString = ByteArray(vLen).also { bb.get(it) }
                            val cnt = bb.int
                            for (i in 0 until cnt) {
                                if (bb.remaining() < 4) break
                                val cLen = bb.int
                                if (cLen in 0..bb.remaining()) {
                                    val cs = String(ByteArray(cLen).also { bb.get(it) }, Charsets.UTF_8)
                                    if (!cs.startsWith("LYRICS=", ignoreCase = true) &&
                                        !cs.startsWith("UNSYNCEDLYRICS=", ignoreCase = true)
                                    ) {
                                        keptComments.add(cs)
                                    }
                                }
                            }
                        }
                    } else if (blockType != 1) {
                        keptBlocks.add(blockType to blockData)
                    }
                    if (isLast) break
                }
                audioStartOffset = raf.filePointer
            }

            keptComments.add("LYRICS=$lyrics")
            val vorbisPayload = ByteArrayOutputStream().apply {
                write(encodeLeInt(vendorString.size))
                write(vendorString)
                write(encodeLeInt(keptComments.size))
                keptComments.forEach { comment ->
                    val b = comment.toByteArray(Charsets.UTF_8)
                    write(encodeLeInt(b.size))
                    write(b)
                }
            }.toByteArray()
            keptBlocks.add(4 to vorbisPayload)

            val tmpFile = File(file.parentFile, ".tmp_${System.currentTimeMillis()}_${file.name}")
            FileOutputStream(tmpFile).use { out ->
                out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
                keptBlocks.forEachIndexed { idx, (type, data) ->
                    val isLastFlag = if (idx == keptBlocks.lastIndex) 0x80 else 0x00
                    val len = data.size
                    out.write(byteArrayOf(
                        (isLastFlag or (type and 0x7F)).toByte(),
                        ((len ushr 16) and 0xFF).toByte(),
                        ((len ushr 8) and 0xFF).toByte(),
                        (len and 0xFF).toByte()
                    ))
                    out.write(data)
                }
                RandomAccessFile(file, "r").use { raf ->
                    copyStreamRange(raf, out, audioStartOffset, file.length())
                }
            }
            replaceFileSafely(tmpFile, file)
        }.onFailure {
            Log.w(TAG, "FLAC Vorbis embed failed: ${it.message}")
        }.getOrDefault(false)
    }

    // =========================================================================
    // 4. 自包含无损尾部扩展块 `GMYLRCv1`（用于任意音视频容器兜底携带 LRC）
    // Layout: [UTF-8 lyrics bytes][4B length BE][8B "GMYLRCv1"]
    // =========================================================================

    private fun extractGmyTrailerLyrics(file: File): String? {
        return runCatching {
            val len = file.length()
            if (len < 16L) return@runCatching null
            RandomAccessFile(file, "r").use { raf ->
                val tail = ByteArray(12)
                raf.seek(len - 12L)
                raf.readFully(tail)
                for (i in 0 until 8) {
                    if (tail[4 + i] != GMY_TRAILER_MAGIC[i]) return@use null
                }
                val lrcLen = decodeBeInt(tail, 0)
                if (lrcLen <= 0 || lrcLen > 4 * 1024 * 1024 || lrcLen + 12L > len) return@use null
                val buf = ByteArray(lrcLen)
                raf.seek(len - 12L - lrcLen)
                raf.readFully(buf)
                String(buf, Charsets.UTF_8).trim('\u0000', ' ', '\r', '\n').takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun embedGmyTrailer(file: File, lyrics: String): Boolean {
        return runCatching {
            val lrcBytes = lyrics.toByteArray(Charsets.UTF_8)
            var baseLen = file.length()
            RandomAccessFile(file, "r").use { raf ->
                if (baseLen >= 16L) {
                    val tail = ByteArray(12)
                    raf.seek(baseLen - 12L)
                    raf.readFully(tail)
                    val isTrailer = (0 until 8).all { i -> tail[4 + i] == GMY_TRAILER_MAGIC[i] }
                    if (isTrailer) {
                        val oldLrcLen = decodeBeInt(tail, 0)
                        if (oldLrcLen in 1..(4 * 1024 * 1024) && oldLrcLen + 12L <= baseLen) {
                            baseLen -= (oldLrcLen + 12L)
                        }
                    }
                }
            }
            RandomAccessFile(file, "rw").use { raf ->
                raf.setLength(baseLen)
                raf.seek(baseLen)
                raf.write(lrcBytes)
                raf.write(encodeBeInt(lrcBytes.size))
                raf.write(GMY_TRAILER_MAGIC)
            }
            true
        }.onFailure {
            Log.w(TAG, "GMY trailer embed failed: ${it.message}")
        }.getOrDefault(false)
    }

    private fun copyStreamRange(raf: RandomAccessFile, out: FileOutputStream, start: Long, end: Long) {
        if (end <= start) return
        raf.seek(start)
        var remaining = end - start
        val buf = ByteArray(64 * 1024)
        while (remaining > 0L) {
            val toRead = remaining.coerceAtMost(buf.size.toLong()).toInt()
            val n = raf.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun replaceFileSafely(tmpFile: File, targetFile: File): Boolean {
        if (!tmpFile.exists() || tmpFile.length() == 0L) return false
        if (targetFile.delete() && tmpFile.renameTo(targetFile)) return true
        return runCatching {
            FileInputStream(tmpFile).use { input ->
                FileOutputStream(targetFile, false).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            }
            tmpFile.delete()
            true
        }.getOrDefault(false)
    }

    private fun decodeSynchsafeInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or
            ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or
            (b[off + 3].toInt() and 0x7F)

    private fun encodeSynchsafeInt(v: Int): ByteArray = byteArrayOf(
        ((v ushr 21) and 0x7F).toByte(),
        ((v ushr 14) and 0x7F).toByte(),
        ((v ushr 7) and 0x7F).toByte(),
        (v and 0x7F).toByte()
    )

    private fun decodeBeInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun encodeBeInt(v: Int): ByteArray = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )

    private fun encodeLeInt(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 24) and 0xFF).toByte()
    )
}
