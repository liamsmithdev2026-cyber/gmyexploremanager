package com.gmy.exploremanager.feature.music

import android.content.Context
import java.io.File
import java.nio.charset.Charset

/** 逐词卡拉OK时间片段 */
data class LyricWordSpan(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

/** 歌词行数据（兼容增强型逐字 LRC、说话人角色标签与双语翻译） */
data class LyricLine(
    val startMs: Long,
    val text: String,
    val translation: String = "",
    val endMs: Long = 0L,
    val speaker: String = "",
    val words: List<LyricWordSpan> = emptyList()
)

/** 歌词元数据（从 LRC / ID3 提取） */
data class LyricMeta(
    val artist: String = "",
    val album: String = "",
    val title: String = "",
    val lyricBy: String = "",
    val formatLabel: String = "LRC"
)

/** 同目录发现的歌词候选文件 */
data class DirectoryLyricCandidate(
    val file: File,
    val formatLabel: String,
    val isExactMatch: Boolean
)

/**
 * 本地多格式歌词解析与持久化管理（100% 离线单机）：
 * 支持 LRC（含双语同时间戳合并与 `[offset:]` 偏移）、SRT、TTML、VTT、ID3 内嵌 USLT 歌词与纯文本粘贴挂载。
 */
object GmyLyricParser {

    private val LYRIC_EXTENSIONS = setOf("lrc", "ttml", "srt", "vtt", "txt", "xml")

    /**
     * 在音频文件同目录查找最佳匹配歌词文件：
     * 1. 优先精确同名（.lrc > .ttml > .srt > .vtt）
     * 2. 次优先包含歌曲名关键字的同目录歌词文件
     */
    fun findBestLyricFile(audioPath: String, songTitle: String = ""): File? {
        val base = File(audioPath)
        val stem = base.nameWithoutExtension
        val dir = base.parentFile ?: return null
        if (!dir.exists() || !dir.isDirectory) return null

        val exact = listOf("lrc", "ttml", "srt", "vtt", "xml").firstNotNullOfOrNull { ext ->
            File(dir, "$stem.$ext").takeIf { it.exists() && it.isFile && it.length() > 0L }
        }
        if (exact != null) return exact

        val normalizedTitle = songTitle.trim().lowercase()
        val normalizedStem = stem.lowercase()
        val candidates = findDirectoryLyricCandidates(audioPath)
        return candidates.firstOrNull { cand ->
            val candStem = cand.file.nameWithoutExtension.lowercase()
            (normalizedStem.length >= 2 && (candStem.contains(normalizedStem) || normalizedStem.contains(candStem))) ||
                (normalizedTitle.length >= 2 && (candStem.contains(normalizedTitle) || normalizedTitle.contains(candStem)))
        }?.file
    }

    /**
     * 扫描音频所在同目录全部可用歌词文件，供用户手动搜索/切换挂载
     */
    fun findDirectoryLyricCandidates(audioPath: String): List<DirectoryLyricCandidate> {
        val base = File(audioPath)
        val dir = base.parentFile ?: return emptyList()
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val audioStem = base.nameWithoutExtension.lowercase()
        val files = dir.listFiles()?.asSequence()
            ?.filter { f ->
                f.isFile && f.length() in 1L..(4L * 1024L * 1024L) &&
                    (f.name.endsWith(".slrc.json", ignoreCase = true) || f.extension.lowercase() in LYRIC_EXTENSIONS) &&
                    !f.name.startsWith(".")
            }
            ?.filter { f ->
                val ext = f.extension.lowercase()
                if (ext == "xml") {
                    val head = runCatching { f.inputStream().bufferedReader().use { it.readLine().orEmpty() } }.getOrDefault("")
                    head.contains("tt", ignoreCase = true) || head.contains("ttml", ignoreCase = true)
                } else true
            }
            ?.map { f ->
                val ext = f.extension.lowercase()
                val isSlrc = f.name.endsWith(".slrc.json", ignoreCase = true)
                val fmt = when {
                    isSlrc -> "SLRC"
                    ext == "ttml" || ext == "xml" -> "TTML"
                    ext == "srt" -> "SRT"
                    ext == "vtt" -> "VTT"
                    ext == "txt" -> "文本"
                    else -> "LRC"
                }
                val candStem = if (isSlrc) f.name.dropLast(".slrc.json".length) else f.nameWithoutExtension
                val isExact = candStem.equals(audioStem, ignoreCase = true)
                DirectoryLyricCandidate(file = f, formatLabel = fmt, isExactMatch = isExact)
            }
            ?.sortedWith(compareByDescending<DirectoryLyricCandidate> { it.isExactMatch }.thenBy { it.file.name.lowercase() })
            ?.toList()
            ?: emptyList()
        return files
    }

    /** 解析歌词文件 */
    fun parse(file: File): Pair<List<LyricLine>, LyricMeta> {
        val raw = readTextSmart(file)
        if (raw.isBlank()) return emptyList<LyricLine>() to LyricMeta()
        return when (file.extension.lowercase()) {
            "lrc" -> parseLrc(raw)
            "srt" -> parseSrt(raw) to LyricMeta(formatLabel = "SRT")
            "vtt" -> parseSrt(raw) to LyricMeta(formatLabel = "VTT")
            "ttml", "xml" -> parseTtml(raw) to LyricMeta(formatLabel = "TTML")
            else -> parseRawContent(raw)
        }
    }

    /** 解析用户粘贴或内嵌的任意歌词文本（自动识别 LRC / SRT / TTML / 纯文本） */
    fun parseRawContent(raw: String): Pair<List<LyricLine>, LyricMeta> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList<LyricLine>() to LyricMeta()
        return when {
            lrcTimeRegex.containsMatchIn(trimmed) -> parseLrc(trimmed)
            srtTimeRegex.containsMatchIn(trimmed) -> parseSrt(trimmed) to LyricMeta(formatLabel = "SRT")
            trimmed.contains("<p", ignoreCase = true) && trimmed.contains("begin=", ignoreCase = true) ->
                parseTtml(trimmed) to LyricMeta(formatLabel = "TTML")
            else -> {
                val plainLines = trimmed.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .mapIndexed { idx, line -> LyricLine(startMs = idx * 3_500L, text = line) }
                plainLines to LyricMeta(formatLabel = "纯文本")
            }
        }
    }

    /** 提取音频或视频文件中真实内嵌的歌词（MP3 USLT / MP4·M4A ©lyr / FLAC LYRICS / GMYLRCv1） */
    fun extractEmbeddedLyrics(audioPath: String): String? {
        return GmyMediaLyricEmbedder.extractEmbeddedLyrics(audioPath)
    }

    private fun readTextSmart(file: File): String {
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return ""
        if (bytes.isEmpty()) return ""
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, Charsets.UTF_16BE)
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        return if (utf8.contains('\uFFFD')) {
            runCatching { String(bytes, Charset.forName("GBK")) }.getOrDefault(utf8)
        } else {
            utf8.removePrefix("\uFEFF")
        }
    }

    // ── Enhanced LRC (参考 Gramophone SemanticLyrics: 逐词 <mm:ss.xx> + 说话人标记) ──
    private val lrcTimeRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val lrcWordTimeRegex = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>""")
    private val lrcTagRegex = Regex("""\[([a-zA-Z#]+):([^]]*)]""")
    private val speakerPrefixRegex = Regex("""^(?:\[?(v\d+|speaker\s*\d+|旁白|主播|男|女|合|[A-Z][a-zA-Z0-9_ ]{0,18})\]?\s*[:：]\s*)(.+)$""", RegexOption.IGNORE_CASE)

    private fun toMillis(minStr: String, secStr: String, milliStr: String, offsetMs: Long): Long {
        val min = minStr.toLongOrNull() ?: 0L
        val sec = secStr.toLongOrNull() ?: 0L
        val milli = when (milliStr.length) {
            0 -> 0L
            1 -> (milliStr.toLongOrNull() ?: 0L) * 100L
            2 -> (milliStr.toLongOrNull() ?: 0L) * 10L
            else -> milliStr.take(3).toLongOrNull() ?: 0L
        }
        return (min * 60_000L + sec * 1_000L + milli + offsetMs).coerceAtLeast(0L)
    }

    private fun extractSpeakerAndCleanText(rawText: String): Pair<String, String> {
        val m = speakerPrefixRegex.matchEntire(rawText.trim()) ?: return "" to rawText.trim()
        val rawSpeaker = m.groupValues[1].trim()
        val friendly = when (rawSpeaker.lowercase()) {
            "v1" -> "Speaker 1"
            "v2" -> "Speaker 2"
            "v3" -> "Speaker 3"
            else -> rawSpeaker
        }
        return friendly to m.groupValues[2].trim()
    }

    private fun parseWordSpans(rawTextWithWordMarks: String, lineStartMs: Long, offsetMs: Long): Pair<String, List<LyricWordSpan>> {
        val wordMatches = lrcWordTimeRegex.findAll(rawTextWithWordMarks).toList()
        if (wordMatches.isEmpty()) {
            return rawTextWithWordMarks.trim() to emptyList()
        }
        val spans = mutableListOf<LyricWordSpan>()
        val cleanBuilder = StringBuilder()
        var lastCursor = 0
        if (wordMatches.first().range.first > 0) {
            val prefix = rawTextWithWordMarks.substring(0, wordMatches.first().range.first)
            if (prefix.isNotEmpty()) {
                cleanBuilder.append(prefix)
                spans.add(LyricWordSpan(lineStartMs, toMillis(wordMatches.first().groupValues[1], wordMatches.first().groupValues[2], wordMatches.first().groupValues[3], offsetMs), prefix))
            }
        }
        for (i in wordMatches.indices) {
            val wm = wordMatches[i]
            val tMs = toMillis(wm.groupValues[1], wm.groupValues[2], wm.groupValues[3], offsetMs)
            val segStart = wm.range.last + 1
            val segEnd = if (i + 1 < wordMatches.size) wordMatches[i + 1].range.first else rawTextWithWordMarks.length
            val segText = rawTextWithWordMarks.substring(segStart, segEnd)
            val nextMs = if (i + 1 < wordMatches.size) {
                val nm = wordMatches[i + 1]
                toMillis(nm.groupValues[1], nm.groupValues[2], nm.groupValues[3], offsetMs)
            } else {
                tMs + 600L
            }
            if (segText.isNotEmpty()) {
                cleanBuilder.append(segText)
                spans.add(LyricWordSpan(tMs, nextMs.coerceAtLeast(tMs + 120L), segText))
            }
            lastCursor = segEnd
        }
        if (lastCursor < rawTextWithWordMarks.length) {
            cleanBuilder.append(rawTextWithWordMarks.substring(lastCursor))
        }
        return cleanBuilder.toString().trim() to spans
    }

    private fun parseLrc(raw: String): Pair<List<LyricLine>, LyricMeta> {
        val rawEntries = mutableListOf<LyricLine>()
        var artist = ""
        var album = ""
        var title = ""
        var lyricBy = ""
        var offsetMs = 0L
        var hasWordTiming = false

        raw.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            val matches = lrcTimeRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) {
                val tagMatch = lrcTagRegex.matchEntire(trimmed)
                if (tagMatch != null) {
                    val key = tagMatch.groupValues[1].lowercase()
                    val value = tagMatch.groupValues[2].trim()
                    when (key) {
                        "ar" -> artist = value
                        "al" -> album = value
                        "ti" -> title = value
                        "by" -> lyricBy = value
                        "offset" -> offsetMs = value.toLongOrNull() ?: 0L
                    }
                }
                return@forEach
            }
            val textPartRaw = lrcTimeRegex.replace(trimmed, "").trim()
            if (textPartRaw.isEmpty()) return@forEach
            val (speaker, noSpeakerRaw) = extractSpeakerAndCleanText(textPartRaw)
            matches.forEach { m ->
                val ms = toMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3], offsetMs)
                val (cleanText, wordSpans) = parseWordSpans(noSpeakerRaw, ms, offsetMs)
                if (wordSpans.isNotEmpty()) hasWordTiming = true
                if (cleanText.isNotEmpty()) {
                    val endMs = wordSpans.lastOrNull()?.endMs ?: 0L
                    rawEntries.add(LyricLine(startMs = ms, text = cleanText, endMs = endMs, speaker = speaker, words = wordSpans))
                }
            }
        }

        // 合并相同时间戳的双语行（如原文 + 中文翻译），并回填每行自然结束时间供逐词高亮插值
        val merged = linkedMapOf<Long, LyricLine>()
        rawEntries.sortedBy { it.startMs }.forEach { entry ->
            val existing = merged[entry.startMs]
            if (existing == null) {
                merged[entry.startMs] = entry
            } else if (existing.translation.isEmpty() && entry.text != existing.text) {
                merged[entry.startMs] = existing.copy(translation = entry.text)
            }
        }
        val list = merged.values.toMutableList()
        for (i in list.indices) {
            if (list[i].endMs <= list[i].startMs) {
                val nextStart = if (i + 1 < list.size) list[i + 1].startMs else (list[i].startMs + 4000L)
                list[i] = list[i].copy(endMs = nextStart.coerceAtLeast(list[i].startMs + 500L))
            }
        }
        return list to LyricMeta(artist, album, title, lyricBy, formatLabel = if (hasWordTiming) "逐词 LRC" else "LRC")
    }

    // ── SRT / VTT ───────────────────────────────────────────────────────────
    private val srtTimeRegex = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})""")

    private fun parseSrt(raw: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        val blocks = raw.trim().split(Regex("""\r?\n\s*\r?\n"""))
        for (block in blocks) {
            val blockLines = block.trim().lines().filter { it.isNotBlank() }
            val timeIdx = blockLines.indexOfFirst { it.contains("-->") }
            if (timeIdx < 0) continue
            val startMatch = srtTimeRegex.find(blockLines[timeIdx]) ?: continue
            val h = startMatch.groupValues[1].toLongOrNull() ?: 0L
            val m = startMatch.groupValues[2].toLongOrNull() ?: 0L
            val s = startMatch.groupValues[3].toLongOrNull() ?: 0L
            val ms = startMatch.groupValues[4].toLongOrNull() ?: 0L
            val startMs = h * 3_600_000L + m * 60_000L + s * 1_000L + ms
            val textLines = blockLines.drop(timeIdx + 1)
                .map { it.replace(Regex("<[^>]+>"), "").trim() }
                .filter { it.isNotEmpty() }
            if (textLines.isNotEmpty()) {
                lines.add(
                    LyricLine(
                        startMs = startMs,
                        text = textLines.first(),
                        translation = if (textLines.size > 1) textLines.drop(1).joinToString(" ") else ""
                    )
                )
            }
        }
        lines.sortBy { it.startMs }
        return lines
    }

    // ── TTML ─────────────────────────────────────────────────────────────────
    private val ttmlTagRegex = Regex("""<p\b([^>]*)>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val beginAttrRegex = Regex("""begin\s*=\s*"([^"]+)"""")

    private fun parseTtml(raw: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        ttmlTagRegex.findAll(raw).forEach { m ->
            val attrs = m.groupValues[1]
            val body = m.groupValues[2].replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
            val beginStr = beginAttrRegex.find(attrs)?.groupValues?.get(1)?.trim() ?: return@forEach
            val startMs = parseTtmlTime(beginStr) ?: return@forEach
            if (body.isNotEmpty()) lines.add(LyricLine(startMs, body))
        }
        lines.sortBy { it.startMs }
        return lines
    }

    private fun parseTtmlTime(expr: String): Long? {
        if (expr.endsWith("s", ignoreCase = true) && !expr.endsWith("ms", ignoreCase = true)) {
            val sec = expr.dropLast(1).toDoubleOrNull() ?: return null
            return (sec * 1000.0).toLong().coerceAtLeast(0L)
        }
        if (expr.endsWith("ms", ignoreCase = true)) {
            return expr.dropLast(2).toDoubleOrNull()?.toLong()?.coerceAtLeast(0L)
        }
        val parts = expr.split(":")
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val sMs = parseSecFraction(parts[2]) ?: return null
                h * 3_600_000L + m * 60_000L + sMs
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val sMs = parseSecFraction(parts[1]) ?: return null
                m * 60_000L + sMs
            }
            else -> null
        }
    }

    private fun parseSecFraction(token: String): Long? {
        val norm = token.replace(',', '.')
        val secDouble = norm.toDoubleOrNull() ?: return null
        return (secDouble * 1000.0).toLong().coerceAtLeast(0L)
    }

    /** 格式化毫秒 -> mm:ss */
    fun formatMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return String.format(java.util.Locale.US, "%02d:%02d", min, sec)
    }

    /**
     * 解析 SLRC v1.0 JSON 字符串；失败返回 null。
     */
    fun parseSlrcJson(raw: String): SlrcDocument? {
        val clean = raw.trim().trimStart('\uFEFF')
        if (!clean.startsWith("{")) return null
        return runCatching {
            val doc = SlrcJsonConfig.json.decodeFromString(SlrcDocument.serializer(), clean)
            if (doc.segments.isEmpty()) return@runCatching null
            val hasWords = doc.segments.any { it.w.isNotEmpty() }
            doc.copy(
                chapters = doc.chapters.sortedBy { it.start },
                segments = doc.segments.sortedBy { it.start },
                isWordTimed = hasWords,
                sourceLabel = "SLRC v${doc.v}"
            )
        }.getOrNull()
    }

    /**
     * 将传统增强型 `.lrc`（含 `<mm:ss.xx>`）或普通 `.lrc`/`.srt` 降级转换为统一的 `SlrcDocument` 模型：
     * - 增强型 LRC 自动生成 `w` 词级时间戳（`isWordTimed = true`）；
     * - 普通 LRC 保留整句起止时间（`w` 为空，`isWordTimed = false`，UI 降级为整句高亮）。
     */
    fun convertLyricsToSlrcDocument(
        lines: List<LyricLine>,
        meta: LyricMeta,
        titleFallback: String = ""
    ): SlrcDocument {
        val hasWords = lines.any { it.words.isNotEmpty() }
        val segments = lines.mapIndexed { idx, line ->
            val endMs = if (line.endMs > line.startMs) line.endMs
            else lines.getOrNull(idx + 1)?.startMs?.takeIf { it > line.startMs } ?: (line.startMs + 4000L)
            val wordTokens = if (line.words.isNotEmpty()) {
                val merged = mutableListOf<WordToken>()
                line.words.forEach { span ->
                    val tokenText = span.text.trim()
                    if (tokenText.isNotEmpty()) {
                        merged.add(WordToken(tokenText, span.startMs, span.endMs.coerceAtLeast(span.startMs)))
                    }
                }
                merged
            } else {
                emptyList()
            }
            SlrcSegment(
                id = idx + 1,
                spk = line.speaker,
                start = line.startMs,
                end = endMs,
                text = line.text,
                tr = line.translation.takeIf { it.isNotBlank() },
                w = wordTokens
            )
        }
        return SlrcDocument(
            v = 1,
            meta = SlrcMeta(
                title = meta.title.ifBlank { titleFallback },
                durationMs = segments.lastOrNull()?.end ?: 0L
            ),
            segments = segments,
            isWordTimed = hasWords,
            sourceLabel = meta.formatLabel
        )
    }

    /**
     * 按优先级加载当前音视频的统一字幕模型：
     * 1. 读取内嵌 `SLRC v1.0`（MP3 ID3v2 GEOB `SLRC_V1` / MP4 `----:com.slrc:data` GZIP）
     * 2. 读取同目录同名 `<media_name>.slrc.json`
     * 3. 兼容读取用户挂载/粘贴、同目录同名 `.lrc`/`.srt` 或传统内嵌 `USLT`/`©lyr`（自动转为 `SlrcDocument`）
     */
    fun loadUnifiedTranscript(
        context: Context,
        mediaPath: String,
        titleFallback: String = ""
    ): Triple<SlrcDocument?, List<LyricLine>, LyricMeta> {
        // 1. 音视频内嵌 SLRC v1.0
        val embeddedSlrcRaw = GmyMediaLyricEmbedder.extractEmbeddedSlrcJson(mediaPath)
        val embeddedSlrc = embeddedSlrcRaw?.let { parseSlrcJson(it) }
        if (embeddedSlrc != null) {
            val compatLines = slrcToCompatLyricLines(embeddedSlrc)
            return Triple(embeddedSlrc, compatLines, LyricMeta(title = embeddedSlrc.meta.title, formatLabel = "SLRC"))
        }

        // 2. 同目录同名外挂 <media_name>.slrc.json
        val base = File(mediaPath)
        val sidecarSlrc = base.parentFile?.let { dir ->
            File(dir, "${base.nameWithoutExtension}.slrc.json").takeIf { it.exists() && it.isFile && it.length() > 0L }
        }
        if (sidecarSlrc != null) {
            val raw = readTextSmart(sidecarSlrc)
            val doc = parseSlrcJson(raw)
            if (doc != null) {
                val compatLines = slrcToCompatLyricLines(doc)
                return Triple(doc, compatLines, LyricMeta(title = doc.meta.title, formatLabel = "SLRC"))
            }
        }

        // 3. 优雅降级：用户手动挂载 / 粘贴（支持粘贴 SLRC JSON 或传统 LRC）/ 同目录 LRC / 传统内嵌 USLT/©lyr
        val pasted = GmyLyricMountStore.getPastedText(context, mediaPath)
        if (!pasted.isNullOrBlank()) {
            val pastedSlrc = parseSlrcJson(pasted)
            if (pastedSlrc != null) {
                return Triple(pastedSlrc, slrcToCompatLyricLines(pastedSlrc), LyricMeta(title = pastedSlrc.meta.title, formatLabel = "SLRC"))
            }
        }

        val mountedFile = GmyLyricMountStore.getMountedFile(context, mediaPath)
        val autoFile = findBestLyricFile(mediaPath, titleFallback)
        val parsed = when {
            mountedFile != null && mountedFile.exists() -> {
                if (mountedFile.name.endsWith(".slrc.json", ignoreCase = true)) {
                    parseSlrcJson(readTextSmart(mountedFile))?.let { doc ->
                        return Triple(doc, slrcToCompatLyricLines(doc), LyricMeta(title = doc.meta.title, formatLabel = "SLRC"))
                    }
                }
                parse(mountedFile)
            }
            !pasted.isNullOrBlank() -> parseRawContent(pasted)
            autoFile != null && autoFile.exists() -> parse(autoFile)
            else -> {
                val legacyEmbedded = GmyMediaLyricEmbedder.extractEmbeddedLyrics(mediaPath)
                if (!legacyEmbedded.isNullOrBlank()) {
                    parseSlrcJson(legacyEmbedded)?.let { doc ->
                        return Triple(doc, slrcToCompatLyricLines(doc), LyricMeta(title = doc.meta.title, formatLabel = "SLRC"))
                    }
                    parseRawContent(legacyEmbedded)
                } else {
                    emptyList<LyricLine>() to LyricMeta()
                }
            }
        }
        val lines = parsed.first
        val meta = parsed.second
        if (lines.isEmpty()) return Triple(null, emptyList(), meta)
        val doc = convertLyricsToSlrcDocument(lines, meta, titleFallback)
        return Triple(doc, lines, meta)
    }

    fun slrcToCompatLyricLines(doc: SlrcDocument): List<LyricLine> {
        return doc.segments.map { seg ->
            LyricLine(
                startMs = seg.start,
                text = seg.text,
                translation = seg.tr.orEmpty(),
                endMs = seg.end,
                speaker = seg.spk,
                words = seg.w.map { LyricWordSpan(it.start, it.end, it.text) }
            )
        }
    }
}

/** 本地挂载/粘贴歌词持久化存储（按歌曲文件路径记住用户选择的歌词文件或粘贴文本） */
object GmyLyricMountStore {
    private const val PREFS = "gmy_music_mounted_lyrics"

    fun saveMountedFile(context: Context, songPath: String, lyricPath: String) {
        val key = "file_${songPath.hashCode()}"
        val textKey = "text_${songPath.hashCode()}"
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key, lyricPath)
            .remove(textKey)
            .apply()
    }

    fun savePastedText(context: Context, songPath: String, text: String) {
        val key = "file_${songPath.hashCode()}"
        val textKey = "text_${songPath.hashCode()}"
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove(key)
            .putString(textKey, text)
            .apply()
    }

    fun getMountedFile(context: Context, songPath: String): File? {
        val path = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("file_${songPath.hashCode()}", null) ?: return null
        return File(path).takeIf { it.exists() && it.isFile }
    }

    fun getPastedText(context: Context, songPath: String): String? {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("text_${songPath.hashCode()}", null)
            ?.takeIf { it.isNotBlank() }
    }
}
