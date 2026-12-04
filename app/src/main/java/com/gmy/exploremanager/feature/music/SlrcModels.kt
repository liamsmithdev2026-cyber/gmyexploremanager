package com.gmy.exploremanager.feature.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

enum class SlrcTranslationMode(val label: String) {
    PURE_EN("英文模式"),
    PEEK("偷看模式"),
    BILINGUAL("翻译模式")
}

object SlrcJsonConfig {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }
}

@Serializable
data class SlrcChapter(
    val id: Int = 0,
    val title: String = "",
    val type: String = "content",
    val segRange: List<Int> = emptyList(),
    val start: Long = 0L,
    val end: Long = 0L,
    val defaultPlay: Boolean = true
)

@Serializable
data class SlrcDocument(
    val v: Int = 1,
    val meta: SlrcMeta = SlrcMeta(),
    val chapters: List<SlrcChapter> = emptyList(),
    val segments: List<SlrcSegment> = emptyList(),
    val isWordTimed: Boolean = true,
    val sourceLabel: String = "SLRC"
)

@Serializable
data class SlrcMeta(
    val title: String = "",
    val lang: String = "en",
    val trLang: String = "zh",
    val durationMs: Long = 0L,
    val targetLufs: Float? = null
)

/**
 * 紧凑词级时间令牌，兼容 JSON 数组格式 `["wordText", startMs, endMs]`。
 */
@Serializable(with = WordTokenSerializer::class)
data class WordToken(
    val text: String = "",
    val start: Long = 0L,
    val end: Long = 0L
)

object WordTokenSerializer : KSerializer<WordToken> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("WordToken")

    override fun deserialize(decoder: Decoder): WordToken {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("WordToken only supports JSON")
        val element = jsonDecoder.decodeJsonElement()
        val arr = element as? JsonArray
            ?: return WordToken(text = element.jsonPrimitive.content)
        val word = arr.getOrNull(0)?.jsonPrimitive?.content.orEmpty()
        val s = arr.getOrNull(1)?.jsonPrimitive?.longOrNull ?: 0L
        val e = arr.getOrNull(2)?.jsonPrimitive?.longOrNull ?: s
        return WordToken(text = word, start = s, end = e.coerceAtLeast(s))
    }

    override fun serialize(encoder: Encoder, value: WordToken) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("WordToken only supports JSON")
        val arr = JsonArray(
            listOf(
                JsonPrimitive(value.text),
                JsonPrimitive(value.start),
                JsonPrimitive(value.end)
            )
        )
        jsonEncoder.encodeJsonElement(arr)
    }
}

@Serializable
data class VocabItem(
    val idx: List<Int> = emptyList(),
    val lemma: String = "",
    val ipa: String = "",
    val pos: String = "",
    val mean: String = ""
)

@Serializable
data class PhraseItem(
    val idx: List<Int> = emptyList(),
    val expr: String = "",
    val mean: String = ""
)

@Serializable
data class GrammarChunk(
    val idx: List<Int> = emptyList(),
    val role: String = "",
    val note: String = ""
)

@Serializable
data class GrammarBreakdown(
    val summary: String = "",
    val chunks: List<GrammarChunk> = emptyList()
)

@Serializable
data class SlrcSegment(
    val id: Int = 0,
    val spk: String = "",
    val start: Long = 0L,
    val end: Long = 0L,
    val lufs: Float? = null,
    val isHard: Boolean = false,
    val text: String = "",
    val tr: String? = null,
    val w: List<WordToken> = emptyList(),
    val vocab: List<VocabItem> = emptyList(),
    val phrases: List<PhraseItem> = emptyList(),
    val grammar: GrammarBreakdown? = null
)

object GmySlrcSettings {
    private const val PREFS = "gmy_slrc_prefs_v1"
    private const val KEY_TR_MODE = "translation_mode"
    private const val KEY_LUFS_LEVELING = "lufs_leveling_enabled"
    private const val KEY_EXPAND_TRANSCRIPT = "expand_transcript_panel"
    private const val KEY_SHOW_TIMESTAMP = "show_timestamp"
    private const val KEY_SHOW_SPEAKER = "show_speaker"
    private const val KEY_SHOW_VOCAB = "show_vocab_highlight"
    private const val KEY_SHOW_PHRASE = "show_phrase_underline"
    private const val KEY_SHOW_GRAMMAR = "show_grammar_prompt"

    var translationMode by mutableStateOf(SlrcTranslationMode.PEEK)
        private set
    var lufsLevelingEnabled by mutableStateOf(true)
        private set
    var transcriptExpanded by mutableStateOf(false)
        private set
    var showTimestamp by mutableStateOf(true)
        private set
    var showSpeaker by mutableStateOf(true)
        private set
    var showVocabHighlight by mutableStateOf(true)
        private set
    var showPhraseUnderline by mutableStateOf(true)
        private set
    var showGrammarPrompt by mutableStateOf(true)
        private set

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val trName = prefs.getString(KEY_TR_MODE, SlrcTranslationMode.PEEK.name)
            ?: SlrcTranslationMode.PEEK.name
        translationMode = runCatching { SlrcTranslationMode.valueOf(trName) }
            .getOrDefault(SlrcTranslationMode.PEEK)
        lufsLevelingEnabled = prefs.getBoolean(KEY_LUFS_LEVELING, true)
        transcriptExpanded = prefs.getBoolean(KEY_EXPAND_TRANSCRIPT, false)
        showTimestamp = prefs.getBoolean(KEY_SHOW_TIMESTAMP, true)
        showSpeaker = prefs.getBoolean(KEY_SHOW_SPEAKER, true)
        showVocabHighlight = prefs.getBoolean(KEY_SHOW_VOCAB, true)
        showPhraseUnderline = prefs.getBoolean(KEY_SHOW_PHRASE, true)
        showGrammarPrompt = prefs.getBoolean(KEY_SHOW_GRAMMAR, true)
    }

    fun setTranslationMode(context: Context, mode: SlrcTranslationMode) {
        translationMode = mode
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TR_MODE, mode.name).apply()
    }

    fun cycleTranslationMode(context: Context): SlrcTranslationMode {
        val next = when (translationMode) {
            SlrcTranslationMode.PEEK -> SlrcTranslationMode.BILINGUAL
            SlrcTranslationMode.BILINGUAL -> SlrcTranslationMode.PURE_EN
            SlrcTranslationMode.PURE_EN -> SlrcTranslationMode.PEEK
        }
        setTranslationMode(context, next)
        return next
    }

    fun setLufsLeveling(context: Context, enabled: Boolean) {
        lufsLevelingEnabled = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_LUFS_LEVELING, enabled).apply()
    }

    fun setTranscriptExpanded(context: Context, expanded: Boolean) {
        transcriptExpanded = expanded
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_EXPAND_TRANSCRIPT, expanded).apply()
    }

    fun setShowTimestamp(context: Context, enabled: Boolean) {
        showTimestamp = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SHOW_TIMESTAMP, enabled).apply()
    }

    fun setShowSpeaker(context: Context, enabled: Boolean) {
        showSpeaker = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SHOW_SPEAKER, enabled).apply()
    }

    fun setShowVocabHighlight(context: Context, enabled: Boolean) {
        showVocabHighlight = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SHOW_VOCAB, enabled).apply()
    }

    fun setShowPhraseUnderline(context: Context, enabled: Boolean) {
        showPhraseUnderline = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SHOW_PHRASE, enabled).apply()
    }

    fun setShowGrammarPrompt(context: Context, enabled: Boolean) {
        showGrammarPrompt = enabled
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SHOW_GRAMMAR, enabled).apply()
    }
}
